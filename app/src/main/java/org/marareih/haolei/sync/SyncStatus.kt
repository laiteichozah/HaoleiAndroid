package org.marareih.haolei.sync

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import org.marareih.haolei.core.network.NetworkMonitor
import org.marareih.haolei.data.local.DictionaryDao
import org.marareih.haolei.data.local.DictionaryInitState
import org.marareih.haolei.data.local.DictionaryGate
import org.marareih.haolei.data.local.SyncDao
import org.marareih.haolei.data.local.SyncState
import org.marareih.haolei.data.repository.UserPreferencesRepository
import javax.inject.Inject
import javax.inject.Singleton

enum class SyncPhase {
    /** Opening / migrating / merging the local database. Usually over in well under a second. */
    INITIALIZING,
    OFFLINE,
    /** Online, but only on mobile data while "Wi-Fi only" is on. */
    WAITING_FOR_WIFI,
    SYNCING,
    /** A sync just brought changes. */
    UPDATED,
    /** Synced successfully at least once. */
    UP_TO_DATE,
    /** The dictionary on this phone is the one shipped with the app; no successful server sync yet. */
    NOT_YET_SYNCED,
    FAILED,
    AUTO_SYNC_OFF,
}

data class SyncStatus(
    val phase: SyncPhase = SyncPhase.INITIALIZING,
    val entryCount: Int = 0,
    val lastSuccessAt: Long = 0L,
    val lastChanges: Int = 0,
    val lastError: String? = null,
    val datasetLabel: String? = null,
    val dictionaryVersion: Int = 0,
    val staleMeaningEntries: Int = 0,
    val autoSync: Boolean = true,
    val wifiOnly: Boolean = true,
    val isOnline: Boolean = false,
    val isMetered: Boolean = false,
    val initError: String? = null,
    val lastDownloadBytes: Long = 0L,
    val totalDownloadBytes: Long = 0L,
)

/** Folds every moving part (connectivity, init, running sync, stored state, settings) into one observable status. */
@Singleton
class SyncStatusRepository @Inject constructor(
    private val syncDao: SyncDao,
    private val dictionaryDao: DictionaryDao,
    private val engine: SyncEngine,
    private val network: NetworkMonitor,
    private val initializer: DictionaryGate,
    private val preferences: UserPreferencesRepository,
    private val clock: Clock,
) {
    val status: Flow<SyncStatus> = combine(
        combine(initializer.state, engine.isRunning, network.status) { init, running, net -> Triple(init, running, net) },
        syncDao.observe(),
        dictionaryDao.observeEntryCount(),
        combine(preferences.autoSyncFlow, preferences.wifiOnlyFlow) { auto, wifi -> auto to wifi },
    ) { (init, running, net), state, count, (auto, wifiOnly) ->
        val s = state ?: SyncState()
        SyncStatus(
            phase = phaseFor(init, running, net.isOnline, net.isMetered, s, auto, wifiOnly),
            entryCount = count,
            lastSuccessAt = s.lastSuccessAt,
            lastChanges = s.lastChanges,
            lastError = s.lastError,
            datasetLabel = s.bundledDataset,
            dictionaryVersion = s.dictionaryVersion,
            staleMeaningEntries = s.staleMeaningEntries,
            autoSync = auto,
            wifiOnly = wifiOnly,
            isOnline = net.isOnline,
            isMetered = net.isMetered,
            initError = (init as? DictionaryInitState.Failed)?.message,
            lastDownloadBytes = s.lastDownloadBytes,
            totalDownloadBytes = s.totalDownloadBytes,
        )
    }.distinctUntilChanged()

    private fun phaseFor(
        init: DictionaryInitState,
        running: Boolean,
        online: Boolean,
        metered: Boolean,
        s: SyncState,
        auto: Boolean,
        wifiOnly: Boolean,
    ): SyncPhase = when {
        init is DictionaryInitState.Failed -> SyncPhase.FAILED
        init !is DictionaryInitState.Ready -> SyncPhase.INITIALIZING
        running -> SyncPhase.SYNCING
        !online -> SyncPhase.OFFLINE
        auto && wifiOnly && metered && s.lastSuccessAt == 0L -> SyncPhase.WAITING_FOR_WIFI
        s.lastError != null && s.lastAttemptAt >= s.lastSuccessAt -> SyncPhase.FAILED
        s.lastChanges > 0 && clock.nowMillis() - s.lastSuccessAt < RECENT_UPDATE_WINDOW_MS && s.lastSuccessAt > 0 -> SyncPhase.UPDATED
        s.lastSuccessAt == 0L -> SyncPhase.NOT_YET_SYNCED
        !auto -> SyncPhase.AUTO_SYNC_OFF
        else -> SyncPhase.UP_TO_DATE
    }

    private companion object {
        const val RECENT_UPDATE_WINDOW_MS = 10 * 60 * 1000L
    }
}
