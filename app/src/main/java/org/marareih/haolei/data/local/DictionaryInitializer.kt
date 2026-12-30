package org.marareih.haolei.data.local

import android.util.Log
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.marareih.haolei.di.ApplicationScope
import org.marareih.haolei.di.IoDispatcher
import java.util.concurrent.atomic.AtomicBoolean
import javax.inject.Inject
import javax.inject.Singleton

sealed interface DictionaryInitState {
    data object NotStarted : DictionaryInitState
    data class Working(val step: Step) : DictionaryInitState
    data class Ready(val recovery: RecoveryReport? = null) : DictionaryInitState
    data class Failed(val message: String) : DictionaryInitState

    enum class Step { OPENING, RECOVERING, CHECKING, INDEXING, MERGING_BUNDLED }
}

data class IntegrityReport(
    val sqliteCheckPassed: Boolean,
    val foreignKeyViolations: Int,
    val entriesWithoutSearchTerms: Int,
    val orphanMeanings: Int,
) {
    val isHealthy: Boolean
        get() = sqliteCheckPassed && foreignKeyViolations == 0 && entriesWithoutSearchTerms == 0 && orphanMeanings == 0
}

/** "Is the local dictionary usable yet?" - the only thing the sync engine needs to know about initialisation. */
interface DictionaryGate {
    val state: StateFlow<DictionaryInitState>
    suspend fun awaitReady(): Boolean
}

/**
 * Brings the local dictionary to a usable state at process start, without ever needing the network:
 *
 *  1. open the database (Room creates it from the bundled asset on a fresh install, or migrates it);
 *  2. if it cannot be opened, quarantine it and rebuild with the user's personal data salvaged ([DatabaseRecovery]);
 *  3. verify integrity;
 *  4. rebuild derived search terms if the indexing algorithm changed;
 *  5. merge a newer bundled dataset into an existing install.
 *
 * The UI observes [state]; sync workers call [awaitReady] so they never race the bundled merge.
 */
@Singleton
class DictionaryInitializer @Inject constructor(
    private val db: DictionaryDatabase,
    private val bundled: BundledDictionary,
    private val writer: DictionaryWriter,
    private val recovery: DatabaseRecovery,
    @ApplicationScope private val scope: CoroutineScope,
    @IoDispatcher private val io: CoroutineDispatcher,
) : DictionaryGate {
    private val started = AtomicBoolean(false)
    private val _state = MutableStateFlow<DictionaryInitState>(DictionaryInitState.NotStarted)
    override val state: StateFlow<DictionaryInitState> = _state

    /** Idempotent; safe to call from Application.onCreate and again from tests. */
    fun start() {
        if (started.compareAndSet(false, true)) scope.launch(io) { run() }
    }

    override suspend fun awaitReady(): Boolean {
        start()
        return _state.first { it is DictionaryInitState.Ready || it is DictionaryInitState.Failed } is DictionaryInitState.Ready
    }

    internal suspend fun run() {
        try {
            _state.value = DictionaryInitState.Working(DictionaryInitState.Step.OPENING)
            var report: RecoveryReport? = null
            try {
                db.openHelper.writableDatabase
            } catch (t: Throwable) {
                if (!recovery.isRecoverable(t)) throw t
                Log.w(TAG, "Database could not be opened, recovering: ${t.message}")
                _state.value = DictionaryInitState.Working(DictionaryInitState.Step.RECOVERING)
                report = recovery.recover(db)
            }

            _state.value = DictionaryInitState.Working(DictionaryInitState.Step.CHECKING)
            if (!quickCheckPasses() && report == null) {
                Log.w(TAG, "quick_check failed, recovering")
                _state.value = DictionaryInitState.Working(DictionaryInitState.Step.RECOVERING)
                report = recovery.recover(db)
            }

            val sync = db.syncDao().get()
            if (db.dictionaryDao().entryCount() > 0 && (sync?.indexVersion ?: 0) != EntryIndexer.VERSION) {
                _state.value = DictionaryInitState.Working(DictionaryInitState.Step.INDEXING)
                writer.rebuildSearchTerms()
            }

            _state.value = DictionaryInitState.Working(DictionaryInitState.Step.MERGING_BUNDLED)
            val merge = bundled.mergeIfNewer()
            Log.i(TAG, "Bundled merge: $merge")

            _state.value = DictionaryInitState.Ready(report)
        } catch (t: Throwable) {
            Log.e(TAG, "Dictionary initialisation failed", t)
            _state.value = DictionaryInitState.Failed(t.message ?: t.javaClass.simpleName)
        }
    }

    /** User-triggered "check data integrity" (Settings). Read-only. */
    suspend fun checkIntegrity(): IntegrityReport = withContext(io) {
        val raw = db.openHelper.readableDatabase
        val fkViolations = raw.query("PRAGMA foreign_key_check").use { it.count }
        IntegrityReport(
            sqliteCheckPassed = quickCheckPasses(),
            foreignKeyViolations = fkViolations,
            entriesWithoutSearchTerms = db.dictionaryDao().entriesWithoutTerms(),
            orphanMeanings = db.dictionaryDao().orphanMeanings(),
        )
    }

    /** Repairs what is repairable without the network: derived search terms. */
    suspend fun repairDerivedData(): Int = withContext(io) { writer.rebuildSearchTerms() }

    private fun quickCheckPasses(): Boolean =
        db.openHelper.readableDatabase.query("PRAGMA quick_check(1)").use { c ->
            c.moveToFirst() && c.getString(0).equals("ok", ignoreCase = true)
        }

    private companion object {
        const val TAG = "DictionaryInitializer"
    }
}
