package org.marareih.haolei.data.repository

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import org.marareih.haolei.core.network.NetworkMonitor
import org.marareih.haolei.data.local.DictionaryGate
import org.marareih.haolei.data.local.UserDataDao
import org.marareih.haolei.data.model.CachedWordOfTheDay
import org.marareih.haolei.data.model.WordOfTheDay
import org.marareih.haolei.data.remote.DictionaryRemote
import org.marareih.haolei.data.remote.RemoteError
import org.marareih.haolei.data.remote.RemoteResult
import org.marareih.haolei.data.remote.WordOfTheDayFetch
import org.marareih.haolei.sync.Clock
import java.io.File
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import javax.inject.Inject
import javax.inject.Singleton

/** What one [WordOfTheDayRepository.refresh] did to the word shown today. */
sealed interface WordOfTheDayRefresh {
    /** The word for today is now a different one, or there is now none (a new day, a replaced word, "nothing suitable"). */
    data object Changed : WordOfTheDayRefresh

    /** The server confirmed what the phone already shows (or there was, and is, nothing). */
    data object Unchanged : WordOfTheDayRefresh

    /** Asked a moment ago: nothing was sent. */
    data object Skipped : WordOfTheDayRefresh

    /** The server could not be asked or sent something unusable; what the phone shows was not touched by this attempt. */
    data class Failed(val error: RemoteError) : WordOfTheDayRefresh
}

/** Where the words the server returned are kept on the device. */
interface WordOfTheDayStorage {
    /** Everything saved, or an empty list when there is nothing or the file is damaged. */
    suspend fun read(): List<CachedWordOfTheDay>
    suspend fun write(entries: List<CachedWordOfTheDay>)
}

/**
 * `wotd/wotd.json` under the app's private files: the server's answers, a few days of them, each with its `ETag`. Private files are
 * not in the cloud backup (it is an allow-list of the settings file only) and everything here is fetched again from the server.
 * Written beside the target and renamed over it, so a crash in the middle never leaves a half file.
 */
@Singleton
class FileWordOfTheDayStorage internal constructor(private val file: File, private val json: Json) : WordOfTheDayStorage {
    @Inject constructor(@ApplicationContext context: Context, json: Json) : this(File(File(context.filesDir, "wotd"), "wotd.json"), json)

    private val serializer = ListSerializer(CachedWordOfTheDay.serializer())

    override suspend fun read(): List<CachedWordOfTheDay> = withContext(Dispatchers.IO) {
        try {
            file.takeIf { it.isFile }?.readText()?.let { json.decodeFromString(serializer, it) } ?: emptyList()
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            emptyList() // damaged: the next refresh replaces it
        }
    }

    override suspend fun write(entries: List<CachedWordOfTheDay>) = withContext(Dispatchers.IO) {
        file.parentFile?.mkdirs()
        val temp = File(file.parentFile, "${file.name}.tmp")
        temp.writeText(json.encodeToString(serializer, entries))
        if (!temp.renameTo(file)) {
            file.delete()
            check(temp.renameTo(file)) { "could not save ${file.name}" }
        }
    }
}

/**
 * The Word of the Day. **The server is the only source**: the phone never picks a word itself, from the local dictionary or
 * anywhere else. The server chooses one word per UTC date, the same for everyone, and screens it (no offensive or distressing
 * word is returned); the app holds no word lists of its own, so it cannot drift from the server's.
 *
 *  * **Date**: the UTC date of the device clock; the request names it and an answer for another date is rejected.
 *  * **Cache**: the last answer per date, with its `ETag`, so the word can be shown with no connection. Offline, the word the
 *    server returned for *today's* UTC date is shown; for any other date, nothing - never a substitute from the local dictionary.
 *  * **Revalidation**: [refresh] sends `If-None-Match` (a `304` costs almost nothing). It runs when the app starts, whenever it
 *    returns to the foreground, every [REVALIDATE_EVERY_MILLIS] while Home is shown, and in the widget's background job. The server
 *    may replace a stored word that it finds unsuitable, so a changed `id` replaces the cached word and the card.
 *  * **Trust**: while online a cached word is trusted for [TRUST_MILLIS] after the server last confirmed it (and while that
 *    confirmation is in flight). Past that, without a confirmation, it is not shown. Offline it is shown whatever its age.
 *  * **Failure**: `404` (nothing suitable), `400` and `503` mean the server has no word for the date, so none is shown and the cached
 *    one is dropped. Anything else - a timeout, no connection, another `4xx`/`5xx`, a malformed body - changes nothing except that the
 *    word ages. No error is ever shown and nothing here throws.
 */
@Singleton
class WordOfTheDayRepository @Inject constructor(
    private val remote: DictionaryRemote,
    private val storage: WordOfTheDayStorage,
    private val userData: UserDataDao,
    private val gate: DictionaryGate,
    private val network: NetworkMonitor,
    private val clock: Clock,
) {
    private data class State(
        /** By UTC date (`YYYY-MM-DD`). */
        val entries: Map<String, CachedWordOfTheDay> = emptyMap(),
        /** A request for today's word is on its way: the cached word is shown meanwhile instead of flickering away. */
        val revalidating: Boolean = false,
        /** Bumped by every attempt, so observers re-check the age of the word even when nothing else changed. */
        val attempts: Int = 0,
    )

    /** Reading the saved file (once). Held only for that, so showing the card never waits for the network. */
    private val loadLock = Mutex()

    /** One request at a time. Held across the network call - and only [refresh] ever waits on it. */
    private val refreshLock = Mutex()
    private val state = MutableStateFlow(State())
    private var loaded = false
    private var lastAttemptAt: Long? = null

    private val online: Flow<Boolean> = network.status.map { it.isOnline }.distinctUntilChanged()

    /** The word for today's UTC date, or null; follows every refresh. While observed it revalidates itself now and then. */
    fun observeToday(): Flow<WordOfTheDay?> = flow {
        load()
        coroutineScope {
            val ticker = launch {
                while (true) {
                    delay(REVALIDATE_EVERY_MILLIS)
                    refresh()
                }
            }
            try {
                emitAll(combine(state, online) { s, isOnline -> shown(s, clock.nowMillis(), isOnline) }.distinctUntilChanged())
            } finally {
                ticker.cancel()
            }
        }
    }

    /**
     * Today's word as of this moment (for the widget): from the saved copy, with no request. Same rules as [observeToday].
     */
    suspend fun current(): WordOfTheDay? {
        load()
        return shown(state.value, clock.nowMillis(), network.status.value.isOnline)
    }

    /** The words the server returned on earlier dates (and today's), newest first, at most [limit]. */
    fun observeHistory(limit: Int = HISTORY_DAYS): Flow<List<WordOfTheDay>> = flow {
        load()
        emitAll(
            combine(state, online) { s, isOnline ->
                val now = clock.nowMillis()
                val today = utcDate(now).toString()
                s.entries.values
                    .filter { it.word.date < today || (it.word.date == today && shown(s, now, isOnline) != null) }
                    .sortedByDescending { it.word.date }
                    .take(limit)
                    .map { it.word }
            }.distinctUntilChanged()
        )
    }

    /**
     * Asks the server whether today's word is still the one the phone has, and brings what the phone holds in line with the answer.
     * Never throws. At most one request per [MIN_GAP_MILLIS] unless [force], so a burst of foreground events sends one.
     */
    suspend fun refresh(force: Boolean = false): WordOfTheDayRefresh = refreshLock.withLock {
        load()
        val now = clock.nowMillis()
        val last = lastAttemptAt
        if (!force && last != null && now - last in 0 until MIN_GAP_MILLIS) return@withLock WordOfTheDayRefresh.Skipped
        lastAttemptAt = now

        val date = utcDate(now)
        val key = date.toString()
        val known = state.value.entries[key]
        state.update { it.copy(revalidating = true) }

        val result = try {
            remote.fetchWordOfTheDay(date, known?.etag)
        } catch (e: CancellationException) {
            state.update { it.copy(revalidating = false) }
            throw e
        } catch (e: Exception) {
            RemoteResult.Failure(RemoteError.Unknown(e.javaClass.simpleName)) // the contract says it never throws; belt and braces
        }

        val outcome: WordOfTheDayRefresh
        val next: Map<String, CachedWordOfTheDay>
        val entries = state.value.entries
        when (result) {
            is RemoteResult.Success -> when (val fetch = result.value) {
                is WordOfTheDayFetch.Fresh -> {
                    next = entries + (key to CachedWordOfTheDay(fetch.word, fetch.etag, now))
                    outcome = if (known?.word == fetch.word) WordOfTheDayRefresh.Unchanged else WordOfTheDayRefresh.Changed
                }
                WordOfTheDayFetch.NotModified -> {
                    // Our own copy is still the word. (Without one a 304 cannot happen: the remote layer rejects it.)
                    next = if (known != null) entries + (key to known.copy(confirmedAt = now)) else entries
                    outcome = WordOfTheDayRefresh.Unchanged
                }
            }
            is RemoteResult.Failure -> {
                val error = result.error
                if (hasNoWord(error)) {
                    // The server has no suitable word for this date: show none, keep none.
                    next = entries - key
                    outcome = if (known != null) WordOfTheDayRefresh.Changed else WordOfTheDayRefresh.Unchanged
                } else {
                    next = entries
                    outcome = WordOfTheDayRefresh.Failed(error)
                }
            }
        }
        val kept = prune(next, date)
        state.update { it.copy(entries = kept, revalidating = false, attempts = it.attempts + 1) }
        if (kept != entries) save(kept)
        outcome
    }

    /**
     * Before this fix the phone chose the word itself and wrote it into a table of its own (see [org.marareih.haolei.data.local.WordOfTheDayRecord]).
     * Nothing reads that table any more; this empties it once the dictionary is open, so none of those unscreened picks stays on the
     * device. Never throws.
     */
    suspend fun forgetLocalPicks() {
        try {
            if (gate.awaitReady()) userData.deleteAllWordOfTheDay()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // Nothing reads the table; a database that is busy or being rebuilt just means it is emptied on the next start.
        }
    }

    /** Reads the saved words (once). Cheap to call again. */
    suspend fun load() = loadLock.withLock {
        if (!loaded) {
            // A saved entry whose date is not a date (a damaged or edited file) is ignored rather than trusted.
            val saved = storage.read().filter { runCatching { LocalDate.parse(it.word.date) }.isSuccess }
            state.update { s -> s.copy(entries = saved.associateBy { it.word.date } + s.entries) }
            loaded = true
        }
    }

    private suspend fun save(entries: Map<String, CachedWordOfTheDay>) {
        try {
            storage.write(entries.values.sortedBy { it.word.date })
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // A full disk must not crash the app or the background job; the word is still held in memory.
        }
    }

    companion object {
        /** About an hour: the server's own `Cache-Control: max-age=3600`. */
        const val TRUST_MILLIS = 60 * 60 * 1000L

        /** Home revalidates this often while it is shown, so a word is never trusted unconfirmed for longer than [TRUST_MILLIS]. */
        const val REVALIDATE_EVERY_MILLIS = 15 * 60 * 1000L

        /** A burst of foreground events (rotation, a permission dialog, a quick app switch) sends one request, not many. */
        const val MIN_GAP_MILLIS = 60 * 1000L

        /** Days of earlier words kept for "Previous words". They cannot be revalidated once the server stops accepting their date. */
        const val HISTORY_DAYS = 14

        /** The UTC date the server keys its word by. */
        internal fun utcDate(nowMillis: Long): LocalDate = Instant.ofEpochMilli(nowMillis).atZone(ZoneOffset.UTC).toLocalDate()

        /**
         * The three answers the contract defines as "the server has no word for this date": `404 no_entries` (nothing approved, or
         * nothing suitable), `400` (a date it does not accept: the phone's clock is more than a day off) and `503 migration_required`.
         * Any other failure - a proxy's `403`, a `500`, a timeout - says nothing about the word, so it does not take it away.
         */
        private fun hasNoWord(error: RemoteError): Boolean = when (error) {
            is RemoteError.Rejected -> error.code == 404 || error.code == 400
            is RemoteError.Server -> error.code == 503
            else -> false
        }

        private fun prune(entries: Map<String, CachedWordOfTheDay>, today: LocalDate): Map<String, CachedWordOfTheDay> {
            val oldest = today.minusDays(HISTORY_DAYS.toLong()).toString()
            val newest = today.plusDays(1).toString() // the server accepts today +/- 1; a later date can only come from a wrong clock
            return entries.filterKeys { it in oldest..newest }
        }

        /** The word to show on [nowMillis]'s UTC date: today's cached word if it may still be trusted, else null. */
        private fun shown(state: State, nowMillis: Long, online: Boolean): WordOfTheDay? {
            val entry = state.entries[utcDate(nowMillis).toString()] ?: return null
            val age = nowMillis - entry.confirmedAt
            val trusted = !online || state.revalidating || age in 0..TRUST_MILLIS
            return entry.word.takeIf { trusted }
        }
    }
}
