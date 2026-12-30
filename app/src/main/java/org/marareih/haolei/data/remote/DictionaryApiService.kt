package org.marareih.haolei.data.remote

import okhttp3.ResponseBody
import org.marareih.haolei.data.remote.dto.AppAckDto
import org.marareih.haolei.data.remote.dto.AppSuggestionDto
import org.marareih.haolei.data.remote.dto.CreditsDto
import org.marareih.haolei.data.remote.dto.HealthDto
import org.marareih.haolei.data.remote.dto.SnapshotInfoDto
import org.marareih.haolei.data.remote.dto.UpdatesDto
import org.marareih.haolei.data.remote.dto.VersionDto
import org.marareih.haolei.data.remote.dto.WordOfTheDayDto
import retrofit2.Response
import retrofit2.http.Body
import retrofit2.http.GET
import retrofit2.http.Header
import retrofit2.http.POST
import retrofit2.http.Query
import retrofit2.http.Streaming
import retrofit2.http.Url

/**
 * Retrofit surface of the dictionary API (`https://api.marareih.org/api/...`, API version 1 - see the backend's API.md).
 *
 * Only what the app uses is declared. Every call returns [Response] so HTTP status is handled explicitly, not via exceptions.
 *
 * `X-Install-Id` is sent to the `/api/app/` endpoints only - never to the read endpoints, as the API requires.
 */
interface DictionaryApiService {

    @GET("api/health")
    suspend fun health(): Response<HealthDto>

    /** Cheap probe: `data_updated_at` says whether anything public changed since the last sync. */
    @GET("api/version")
    suspend fun version(): Response<VersionDto>

    /** Describes the latest complete dictionary file (`404 snapshot_not_ready` before the first one is built). */
    @GET("api/snapshot")
    suspend fun snapshotInfo(): Response<SnapshotInfoDto>

    /** The snapshot file itself: a raw `.gz`, streamed so it is never held in memory whole. [url] comes from [snapshotInfo]. */
    @Streaming
    @GET
    suspend fun download(@Url url: String): Response<ResponseBody>

    /**
     * Approved entries changed since [since] (inclusive) - or since the previous page when [cursor] is given, which
     * supersedes [since]. [includeRemoved] = 1 on the first page also returns the ids that stopped being public.
     */
    @GET("api/updates")
    suspend fun updates(
        @Query("since") since: String?,
        @Query("cursor") cursor: String?,
        @Query("limit") limit: Int,
        @Query("include") include: String,
        @Query("include_removed") includeRemoved: Int?,
    ): Response<UpdatesDto>

    /** The Credits, Contributors and Partners of the About screen. Public, tiny, and the same for everyone. */
    @GET("api/credits")
    suspend fun credits(): Response<CreditsDto>

    /**
     * The server's word of the day for the UTC [date] (`YYYY-MM-DD`; today +/- 1 day is accepted). [ifNoneMatch] is the ETag of the
     * copy the phone has: an unchanged word answers `304` with no body. Retrofit calls that "not successful", so the caller reads
     * [Response.code] itself. There is no HTTP cache in the OkHttp client, so nothing here is revalidated behind the app's back.
     */
    @GET("api/word-of-the-day")
    suspend fun wordOfTheDay(
        @Query("date") date: String,
        @Header("If-None-Match") ifNoneMatch: String?,
    ): Response<WordOfTheDayDto>

    @POST("api/app/suggestions")
    suspend fun submitSuggestion(
        @Header("X-Install-Id") installId: String,
        @Body body: AppSuggestionDto,
    ): Response<AppAckDto>
}
