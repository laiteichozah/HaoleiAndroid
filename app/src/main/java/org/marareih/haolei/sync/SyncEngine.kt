package org.marareih.haolei.sync

import android.util.Log
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import org.marareih.haolei.core.network.DownloadCounter
import org.marareih.haolei.data.local.ApplyResult
import org.marareih.haolei.data.local.DictionaryChanges
import org.marareih.haolei.data.local.DictionaryDao
import org.marareih.haolei.data.local.DictionaryGate
import org.marareih.haolei.data.local.DictionaryWriter
import org.marareih.haolei.data.local.InvalidDictionaryPayloadException
import org.marareih.haolei.data.local.SyncDao
import org.marareih.haolei.data.local.SyncState
import org.marareih.haolei.data.remote.DictionaryRemote
import org.marareih.haolei.data.remote.RemoteError
import org.marareih.haolei.data.remote.RemoteResult
import javax.inject.Inject
import javax.inject.Singleton

enum class SyncTrigger { MANUAL, SCHEDULED, CONNECTIVITY }

enum class SyncMode { SNAPSHOT, DELTA }

sealed interface SyncOutcome {
    /** Data was fetched and applied (or the server had nothing new). */
    data class Success(val mode: SyncMode, val changes: Int) : SyncOutcome

    /** Nothing was attempted, e.g. the local dictionary is not ready yet. */
    data class Skipped(val reason: String) : SyncOutcome

    data class Failure(val message: String, val retryable: Boolean) : SyncOutcome
}

/**
 * Keeps the local dictionary in step with the server without ever putting it at risk.
 *
 * Guarantees:
 *  * **Local-first** - reads nothing from the network that the UI waits on; a failed sync changes nothing the user sees.
 *  * **Atomic** - fetched data, the new cursor and the sync bookkeeping are committed in ONE Room transaction
 *    ([DictionaryWriter.apply]); a validation error or crash mid-way leaves the previous dictionary untouched.
 *  * **Idempotent** - applying the same page twice is harmless, so a retry after an interrupted run is always safe.
 *  * **Serial** - only one sync runs at a time in the process (the WorkManager jobs are also unique), so two runs can
 *    never interleave their writes.
 *  * **Personal data is out of reach** - the writer only touches dictionary tables.
 *
 * Cursor: the server's own change clock (`data_updated_at`, or the newest row's `updated_at`), never the device clock
 * (see [SyncState.cursor]). A delta asks for everything *at or after* it, so nothing can fall between two syncs.
 */
@Singleton
class SyncEngine @Inject constructor(
    private val remote: DictionaryRemote,
    private val writer: DictionaryWriter,
    private val syncDao: SyncDao,
    private val dictionaryDao: DictionaryDao,
    private val initializer: DictionaryGate,
    private val clock: Clock,
    private val downloads: DownloadCounter = DownloadCounter(),
) {
    private val mutex = Mutex()
    private val _isRunning = MutableStateFlow(false)
    val isRunning: StateFlow<Boolean> = _isRunning

    /**
     * @param forceSnapshot download and merge the complete dictionary even if a delta would do - the user's
     *   "refresh everything". Still non-destructive: it merges, it never wipes.
     */
    suspend fun sync(trigger: SyncTrigger, forceSnapshot: Boolean = false): SyncOutcome {
        if (!initializer.awaitReady()) return SyncOutcome.Skipped("The local dictionary is not ready")
        // tryLock: if a sync is already running, joining it would only queue a redundant request behind it.
        if (!mutex.tryLock()) return SyncOutcome.Skipped("A synchronisation is already running")
        _isRunning.value = true
        val downloadedBefore = downloads.total()
        try {
            return runSync(trigger, forceSnapshot)
        } finally {
            // Counted even when the attempt failed: the bytes were still received and still cost data. Attempts that
            // downloaded nothing (offline, refused) leave the previous figure alone instead of overwriting it with 0.
            val received = downloads.total() - downloadedBefore
            if (received > 0) withContext(NonCancellable) { runCatching { syncDao.recordDownload(received) } }
            _isRunning.value = false
            mutex.unlock()
        }
    }

    private suspend fun runSync(trigger: SyncTrigger, forceSnapshot: Boolean): SyncOutcome {
        val now = clock.nowMillis()
        val state = syncDao.get() ?: SyncState()
        syncDao.put(state.copy(lastAttemptAt = now))

        val mode = if (forceSnapshot) SyncMode.SNAPSHOT else chooseMode(state, now)
        Log.i(TAG, "sync trigger=$trigger mode=$mode cursor=${state.cursor}")
        return try {
            when (mode) {
                SyncMode.SNAPSHOT -> snapshot(now)
                SyncMode.DELTA -> delta(now, requireNotNull(state.cursor))
            }
        } catch (e: InvalidDictionaryPayloadException) {
            // The server sent something inconsistent. Nothing was written; retrying immediately cannot help.
            fail(now, "The server sent inconsistent data (${e.message}).", retryable = false)
        }
    }

    private suspend fun chooseMode(state: SyncState, now: Long): SyncMode {
        val empty = dictionaryDao.entryCount() == 0
        val needsRefresh = state.staleMeaningEntries > 0 && now - state.lastFullSyncAt > SNAPSHOT_REFRESH_INTERVAL_MS
        return if (state.cursor == null || empty || needsRefresh) SyncMode.SNAPSHOT else SyncMode.DELTA
    }

    private suspend fun snapshot(now: Long): SyncOutcome =
        when (val result = remote.fetchSnapshot()) {
            is RemoteResult.Failure -> fail(now, result.error)
            is RemoteResult.Success -> {
                val snapshot = result.value
                if (snapshot.payloads.isEmpty()) {
                    // An empty "complete" dictionary is far more likely a server fault than reality.
                    fail(now, "The server returned an empty dictionary.", retryable = true)
                } else {
                    val applied = writer.apply(
                        DictionaryChanges(
                            upserts = snapshot.payloads,
                            // Entries are only removed for being absent when every record in the payload was usable.
                            isCompleteSnapshot = snapshot.skipped == 0,
                        )
                    ) { current, r ->
                        current.copy(
                            dictionaryVersion = snapshot.version,
                            // Continue from the server's clock at the time the copy was made (the API's own advice); the
                            // old cursor is not kept: a snapshot is the new truth, even if the server was rebuilt meanwhile.
                            cursor = listOfNotNull(snapshot.dataUpdatedAt, r.newestUpdatedAt).maxOrNull() ?: current.cursor,
                            lastFullSyncAt = now,
                            staleMeaningEntries = 0,
                        ).succeeded(now, r)
                    }
                    SyncOutcome.Success(SyncMode.SNAPSHOT, applied.totalChanges)
                }
            }
        }

    private suspend fun delta(now: Long, cursor: String): SyncOutcome {
        // One tiny request first: if the server's change clock has not moved past ours there is nothing to download.
        when (val probe = remote.serverVersion()) {
            is RemoteResult.Success -> {
                val serverClock = probe.value.dataUpdatedAt
                if (serverClock != null && serverClock <= cursor) return upToDate(now)
            }
            is RemoteResult.Failure -> {
                // A server that cannot answer the probe at all (an older deployment) can still deliver updates; but if the
                // network or the server is down, asking again for the updates would only fail a second time.
                if (probe.error !is RemoteError.Rejected) return fail(now, probe.error)
            }
        }
        return when (val result = remote.fetchUpdates(cursor)) {
            is RemoteResult.Failure ->
                // 410 resync_required: too much changed for a reliable incremental update. Download the whole thing instead.
                if (result.error == RemoteError.ResyncRequired) snapshot(now) else fail(now, result.error)
            is RemoteResult.Success -> {
                val delta = result.value
                val applied = writer.apply(
                    DictionaryChanges(upserts = delta.upserts, deletedIds = delta.deletedIds)
                ) { current, r ->
                    current.copy(
                        // Never move backwards: an overlapping page may carry older rows than we already have.
                        cursor = listOfNotNull(current.cursor, r.newestUpdatedAt, delta.dataUpdatedAt).maxOrNull(),
                        // Rows from /api/updates do not carry pronunciation, etymology, grammar or notes: those were kept as
                        // stored, and the next full download refreshes them.
                        staleMeaningEntries = current.staleMeaningEntries + r.entriesWithoutMeaningsPayload + r.partialEntriesUpdated,
                    ).succeeded(now, r)
                }
                SyncOutcome.Success(SyncMode.DELTA, applied.totalChanges)
            }
        }
    }

    private suspend fun upToDate(now: Long): SyncOutcome {
        val state = syncDao.get() ?: SyncState()
        syncDao.put(state.copy(lastSuccessAt = now, lastAttemptAt = now, lastError = null, lastChanges = 0))
        return SyncOutcome.Success(SyncMode.DELTA, 0)
    }

    private fun SyncState.succeeded(now: Long, result: ApplyResult) = copy(
        lastSuccessAt = now,
        lastError = null,
        lastChanges = result.totalChanges,
    )

    private suspend fun fail(now: Long, error: RemoteError): SyncOutcome = fail(now, error.describe(), error.retryable)

    private suspend fun fail(now: Long, message: String, retryable: Boolean): SyncOutcome {
        val state = syncDao.get() ?: SyncState()
        syncDao.put(state.copy(lastAttemptAt = now, lastError = message))
        return SyncOutcome.Failure(message, retryable)
    }

    private companion object {
        const val TAG = "SyncEngine"
        const val SNAPSHOT_REFRESH_INTERVAL_MS = 7L * 24 * 60 * 60 * 1000
    }
}

/** Injectable time source so scheduling logic is testable. */
fun interface Clock {
    fun nowMillis(): Long
}
