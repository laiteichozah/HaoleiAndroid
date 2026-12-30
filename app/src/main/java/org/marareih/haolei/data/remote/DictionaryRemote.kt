package org.marareih.haolei.data.remote

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import org.marareih.haolei.data.local.EntryPayload
import org.marareih.haolei.data.model.CreditsList
import org.marareih.haolei.data.model.WordOfTheDay
import org.marareih.haolei.data.remote.dto.AppSuggestionDto
import java.time.LocalDate
import javax.inject.Inject
import javax.inject.Singleton

/** A complete copy of the server's published dictionary. */
data class DictionarySnapshot(
    val version: Int,
    val payloads: List<EntryPayload>,
    /** Records that could not be mapped (and were left out). A snapshot with skipped records is never used to delete. */
    val skipped: Int,
    /** The server's change clock when this copy was made: where incremental updates continue from. */
    val dataUpdatedAt: String? = null,
)

/** Changes since a cursor. */
data class DictionaryDelta(
    val upserts: List<EntryPayload>,
    val deletedIds: Set<Int>,
    val skipped: Int,
    /** The server's change clock at the first page: the next update can start from here without missing anything. */
    val dataUpdatedAt: String? = null,
)

/** The answer of the cheap "did anything change?" probe. */
data class ServerVersion(val dataUpdatedAt: String?, val approvedEntries: Int)

/** What `GET /api/word-of-the-day` answered, once the failures (404, 503, timeouts, bad JSON) have been taken out. */
sealed interface WordOfTheDayFetch {
    /** A word, with the `ETag` that revalidates it (null if the server sent none). */
    data class Fresh(val word: WordOfTheDay, val etag: String?) : WordOfTheDayFetch

    /** `304`: the copy the phone sent the `ETag` of is still the word for that date. */
    data object NotModified : WordOfTheDayFetch
}

data class SuggestionSubmission(
    val englishWord: String,
    val maraWord: String,
    val definition: String,
    val exampleSentence: String?,
)

/**
 * What the sync engine needs from the backend, expressed in domain terms. The Retrofit implementation is the only
 * place that knows about DTOs and HTTP; tests substitute an in-memory fake.
 */
interface DictionaryRemote {
    suspend fun health(): RemoteResult<Unit>

    /** One tiny request: has anything public changed? */
    suspend fun serverVersion(): RemoteResult<ServerVersion>

    suspend fun fetchSnapshot(): RemoteResult<DictionarySnapshot>

    suspend fun fetchUpdates(sinceCursor: String): RemoteResult<DictionaryDelta>

    /** The Credits, Contributors and Partners of the About screen (a few kilobytes). */
    suspend fun fetchCredits(): RemoteResult<CreditsList>

    /**
     * The server's word of the day for the UTC [date]. [knownEtag] is the validator of the phone's copy for that same date (null when
     * there is none): the answer is then [WordOfTheDayFetch.NotModified] if it is still the word. `404 no_entries` (nothing suitable)
     * and `503 migration_required` come back as a [RemoteResult.Failure], like every other failure; nothing here throws.
     */
    suspend fun fetchWordOfTheDay(date: LocalDate, knownEtag: String?): RemoteResult<WordOfTheDayFetch>

    suspend fun submitSuggestion(suggestion: SuggestionSubmission): RemoteResult<Unit>
}

/**
 * The dictionary API (version 1, `https://api.marareih.org`) behind [DictionaryRemote].
 *
 *  * **Snapshot**: `GET /api/snapshot` names the latest complete file; it is downloaded, checked against its SHA-256 and
 *    read as a stream. If the server has not built one yet, the same result is assembled from `/api/updates` since the
 *    beginning of time, exactly as the API documents.
 *  * **Updates**: `/api/updates` with keyset paging (`cursor`, stable while the dictionary is being edited), the senses
 *    included, and - on the first page - the list of words that stopped being public.
 *  * **Suggestions**: `POST /api/app/suggestions` with the install token.
 */
@Singleton
class RetrofitDictionaryRemote @Inject constructor(
    private val api: DictionaryApiService,
    private val installId: InstallIdSource,
    private val baseUrl: HttpUrl,
) : DictionaryRemote {

    override suspend fun health(): RemoteResult<Unit> =
        remoteCall({ api.health() }) { body ->
            if (!body.status.equals("ok", ignoreCase = true)) throw IllegalArgumentException("health reported ${body.status}")
        }

    override suspend fun serverVersion(): RemoteResult<ServerVersion> =
        remoteCall({ api.version() }) { ServerVersion(it.dataUpdatedAt, it.approvedEntries) }

    override suspend fun fetchSnapshot(): RemoteResult<DictionarySnapshot> {
        val info = when (val result = remoteCall({ api.snapshotInfo() }) { it }) {
            is RemoteResult.Success -> result.value
            is RemoteResult.Failure -> {
                val error = result.error
                // 404 snapshot_not_ready (none built yet) and 503 snapshot_unavailable/migration_required: this server
                // cannot offer the file, but /api/updates can still deliver everything.
                val unavailable = (error is RemoteError.Rejected && error.code == 404) || (error is RemoteError.Server && error.code == 503)
                return if (unavailable) snapshotFromUpdates() else result
            }
        }
        val file = info.url.toHttpUrlOrNull()
        if (file == null || file.scheme != baseUrl.scheme || file.host != baseUrl.host || file.port != baseUrl.port || info.sha256.isBlank()) {
            // The file must come from the API's own host: an address the server sends is data, not an instruction.
            return RemoteResult.Failure(RemoteError.InvalidResponse("unexpected snapshot address"))
        }
        // Reading and decoding the file is real work: never on the caller's (possibly main) thread.
        return withContext(Dispatchers.IO) {
            remoteCall({ api.download(info.url) }) { body ->
                body.use { response ->
                    val parsed = SnapshotReader.read(response.byteStream(), info.sha256)
                    // The file must hold what the API said it holds; if not, treat it as incomplete (so it deletes nothing).
                    val countMismatch = if (info.entries > 0 && parsed.payloads.size + parsed.skipped != info.entries) 1 else 0
                    DictionarySnapshot(
                        version = info.version,
                        payloads = parsed.payloads,
                        skipped = parsed.skipped + countMismatch,
                        dataUpdatedAt = parsed.dataUpdatedAt ?: info.dataUpdatedAt,
                    )
                }
            }
        }
    }

    /** The whole published dictionary, read page by page from `/api/updates`. */
    private suspend fun snapshotFromUpdates(): RemoteResult<DictionarySnapshot> =
        when (val result = fetchUpdates(EPOCH)) {
            is RemoteResult.Failure -> result
            is RemoteResult.Success -> RemoteResult.Success(
                DictionarySnapshot(version = 0, payloads = result.value.upserts, skipped = result.value.skipped, dataUpdatedAt = result.value.dataUpdatedAt)
            )
        }

    override suspend fun fetchUpdates(sinceCursor: String): RemoteResult<DictionaryDelta> {
        val upserts = ArrayList<EntryPayload>()
        val removed = LinkedHashSet<Int>()
        var skipped = 0
        var watermark: String? = null
        var cursor: String? = null

        for (page in 0 until MAX_PAGES) {
            val first = page == 0
            val result = remoteCall(
                {
                    api.updates(
                        since = if (first) sinceCursor else null,
                        cursor = cursor,
                        limit = PAGE_SIZE,
                        include = "meanings",
                        includeRemoved = if (first) 1 else null,
                    )
                }
            ) { ApiMapping.page(it) to it }
            val (mapped, dto) = when (result) {
                is RemoteResult.Failure -> return result
                is RemoteResult.Success -> result.value
            }
            if (first) watermark = dto.dataUpdatedAt
            upserts += mapped.upserts
            removed += mapped.removed
            skipped += mapped.skipped
            val next = dto.nextCursor
            if (!dto.hasMore || next == null) return RemoteResult.Success(DictionaryDelta(upserts, removed, skipped, watermark))
            if (next == cursor) return RemoteResult.Failure(RemoteError.InvalidResponse("the server repeated a page cursor"))
            cursor = next
        }
        return RemoteResult.Failure(RemoteError.InvalidResponse("too many pages"))
    }

    override suspend fun fetchCredits(): RemoteResult<CreditsList> =
        remoteCall({ api.credits() }) { dto ->
            // Something that is not the credits list must never replace the list the device has (null -> an invalid response).
            ApiMapping.credits(dto, baseUrl) ?: throw IllegalArgumentException("not a credits list")
        }

    override suspend fun fetchWordOfTheDay(date: LocalDate, knownEtag: String?): RemoteResult<WordOfTheDayFetch> = guardedRemote {
        val day = date.toString() // ISO yyyy-MM-dd: exactly the API's `date`
        val response = api.wordOfTheDay(day, knownEtag)
        when {
            // Only meaningful if we sent a validator; a 304 to a request without one is not an answer we can use.
            response.code() == 304 ->
                if (knownEtag != null) RemoteResult.Success(WordOfTheDayFetch.NotModified)
                else RemoteResult.Failure(RemoteError.InvalidResponse("304 without a validator"))
            !response.isSuccessful -> failureOf(response)
            else -> {
                val word = response.body()?.let { ApiMapping.wordOfTheDay(it, day) }
                if (word == null) {
                    RemoteResult.Failure(RemoteError.InvalidResponse("not a word of the day for $day"))
                } else {
                    RemoteResult.Success(WordOfTheDayFetch.Fresh(word, response.headers()["ETag"]?.trim()?.takeIf { it.isNotEmpty() }))
                }
            }
        }
    }

    override suspend fun submitSuggestion(suggestion: SuggestionSubmission): RemoteResult<Unit> {
        // The API names the word being improved (`source_word`) and its language; the form already has both words.
        val (source, language) = if (suggestion.englishWord.isNotBlank()) suggestion.englishWord to "en" else suggestion.maraWord to "mrh"
        val body = AppSuggestionDto(
            sourceWord = source,
            sourceLang = language,
            suggestedDefinition = suggestion.definition,
            englishWord = suggestion.englishWord.takeIf { it.isNotBlank() },
            maraWord = suggestion.maraWord.takeIf { it.isNotBlank() },
            suggestedExample = suggestion.exampleSentence?.takeIf { it.isNotBlank() },
        )
        return remoteCall({ api.submitSuggestion(installId.get(), body) }) { ack ->
            // Success is a 2xx *and* no explicit failure flag: the UI only shows "submitted" after this returns.
            if (ack.success == false) throw IllegalArgumentException("the server did not accept the suggestion")
        }
    }

    private companion object {
        const val EPOCH = "1970-01-01T00:00:00.000Z"
        const val PAGE_SIZE = 200 // the API's maximum
        const val MAX_PAGES = 5_000 // 1,000,000 entries: a guard against a server that never stops, not a real limit
    }
}
