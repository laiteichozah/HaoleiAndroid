package org.marareih.haolei.data.remote

import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import org.marareih.haolei.data.remote.dto.ApiErrorDto
import retrofit2.Response
import java.io.IOException
import java.net.SocketTimeoutException
import java.net.UnknownHostException

/** Why a remote call failed, in terms the sync engine and the UI can act on - never a raw exception. */
sealed class RemoteError(val retryable: Boolean) {
    /** No usable connection. Normal for an offline-first app; never worth a retry loop. */
    data object Offline : RemoteError(retryable = true)
    data object Timeout : RemoteError(retryable = true)

    /** HTTP 5xx. The backend is having trouble; try again later with backoff. */
    data class Server(val code: Int) : RemoteError(retryable = true)

    data class RateLimited(val retryAfterSeconds: Long?) : RemoteError(retryable = true)

    /**
     * `410 resync_required`: too much changed (or the server's data was rebuilt) for an incremental update to be reliable.
     * The sync engine answers by downloading a fresh snapshot, so this never reaches the user.
     */
    data object ResyncRequired : RemoteError(retryable = false)

    /**
     * HTTP 4xx other than 408/429/410-resync: retrying the same request cannot succeed.
     * [detail] is the server's own explanation (its `fields` or `error`), when it sent one.
     */
    data class Rejected(val code: Int, val detail: String?) : RemoteError(retryable = false)

    /** The response arrived but was not what the contract promises (bad JSON, missing data, failed checksum). */
    data class InvalidResponse(val detail: String) : RemoteError(retryable = false)

    data class Unknown(val detail: String) : RemoteError(retryable = true)

    /** One sentence a user can understand. */
    fun describe(): String = when (this) {
        Offline -> "No internet connection."
        Timeout -> "The server took too long to respond."
        is Server -> "The dictionary server is having problems (error $code). Haolei will try again later."
        is RateLimited -> "The server asked Haolei to slow down. It will try again later."
        ResyncRequired -> "The dictionary changed too much for a quick update; Haolei needs to download it again."
        is Rejected -> "The server rejected the request (error $code)."
        is InvalidResponse -> "The server sent data Haolei could not read."
        is Unknown -> "Something went wrong while contacting the server."
    }
}

sealed interface RemoteResult<out T> {
    data class Success<T>(val value: T) : RemoteResult<T>
    data class Failure(val error: RemoteError) : RemoteResult<Nothing>
}

private val errorJson = Json { ignoreUnknownKeys = true; coerceInputValues = true; explicitNulls = false }

/** What the API says about a failure: its stable `code`, and a short human explanation (the bad `fields`, else `error`). */
internal data class ApiProblem(val code: String?, val detail: String?)

internal fun parseApiProblem(body: String?): ApiProblem {
    if (body.isNullOrBlank()) return ApiProblem(null, null)
    val parsed = try {
        errorJson.decodeFromString(ApiErrorDto.serializer(), body)
    } catch (_: SerializationException) {
        return ApiProblem(null, null) // not our JSON (an HTML error page from a proxy, say)
    } catch (_: IllegalArgumentException) {
        return ApiProblem(null, null)
    }
    val fields = parsed.fields?.entries?.joinToString("; ") { (name, reason) -> "$name $reason" }?.takeIf { it.isNotBlank() }
    return ApiProblem(parsed.code, fields ?: parsed.error)
}

/**
 * Runs a Retrofit call and turns every failure mode into a [RemoteResult.Failure]. Network trouble is an expected
 * condition for this app, so nothing here throws (except coroutine cancellation, which must propagate).
 */
internal suspend inline fun <T, R> remoteCall(
    crossinline call: suspend () -> Response<T>,
    crossinline transform: (T) -> R,
): RemoteResult<R> = guardedRemote {
    val response = call()
    if (response.isSuccessful) {
        val body = response.body()
        if (body == null) {
            RemoteResult.Failure(RemoteError.InvalidResponse("empty response body"))
        } else {
            RemoteResult.Success(transform(body))
        }
    } else {
        failureOf(response)
    }
}

/** The failure a non-2xx [response] stands for (its status, `Retry-After` and the server's own error `code`). */
internal fun failureOf(response: Response<*>): RemoteResult.Failure =
    RemoteResult.Failure(
        errorForStatus(
            response.code(),
            response.headers()["Retry-After"]?.toLongOrNull(),
            parseApiProblem(runCatching { response.errorBody()?.string() }.getOrNull()),
        )
    )

/**
 * Runs [block] and turns every way a network call can go wrong into a [RemoteResult.Failure]; only coroutine cancellation
 * propagates. [remoteCall] is this plus the status/body handling most calls need; a call that reads the status itself
 * (a `304`) uses this directly.
 */
internal suspend inline fun <R> guardedRemote(crossinline block: suspend () -> RemoteResult<R>): RemoteResult<R> = try {
    block()
} catch (e: kotlin.coroutines.cancellation.CancellationException) {
    throw e
} catch (e: SocketTimeoutException) {
    RemoteResult.Failure(RemoteError.Timeout)
} catch (e: UnknownHostException) {
    RemoteResult.Failure(RemoteError.Offline)
} catch (e: IOException) {
    RemoteResult.Failure(RemoteError.Offline)
} catch (e: SerializationException) {
    RemoteResult.Failure(RemoteError.InvalidResponse(e.message ?: "malformed JSON"))
} catch (e: IllegalArgumentException) {
    RemoteResult.Failure(RemoteError.InvalidResponse(e.message ?: "invalid response"))
} catch (e: Exception) {
    RemoteResult.Failure(RemoteError.Unknown(e.javaClass.simpleName))
}

internal fun errorForStatus(code: Int, retryAfter: Long?, problem: ApiProblem = ApiProblem(null, null)): RemoteError = when {
    code == 429 -> RemoteError.RateLimited(retryAfter)
    code == 410 && problem.code == "resync_required" -> RemoteError.ResyncRequired
    code == 408 || code == 425 -> RemoteError.Timeout
    code in 500..599 -> RemoteError.Server(code)
    else -> RemoteError.Rejected(code, problem.detail ?: problem.code)
}
