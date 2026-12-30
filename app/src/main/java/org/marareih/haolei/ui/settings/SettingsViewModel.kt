package org.marareih.haolei.ui.settings

import android.content.Context
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.marareih.haolei.data.local.DictionaryDatabase
import org.marareih.haolei.data.local.DictionaryInitializer
import org.marareih.haolei.data.local.IntegrityReport
import org.marareih.haolei.data.local.UserDataDao
import org.marareih.haolei.data.repository.AppTheme
import org.marareih.haolei.data.repository.BackupFile
import org.marareih.haolei.data.repository.BackupPreview
import org.marareih.haolei.data.repository.BackupRepository
import org.marareih.haolei.data.repository.BackupScope
import org.marareih.haolei.data.repository.CreditsRepository
import org.marareih.haolei.data.repository.CreditsState
import org.marareih.haolei.data.repository.InvalidBackupException
import org.marareih.haolei.data.repository.LayoutDensity
import org.marareih.haolei.data.repository.RestoreMode
import org.marareih.haolei.data.repository.SearchDirection
import org.marareih.haolei.data.repository.ThemeMode
import org.marareih.haolei.data.repository.UserDataRepository
import org.marareih.haolei.data.repository.UserPreferencesRepository
import org.marareih.haolei.domain.text.DictLang
import org.marareih.haolei.sync.SyncEngine
import org.marareih.haolei.sync.SyncOutcome
import org.marareih.haolei.sync.SyncStatus
import org.marareih.haolei.sync.SyncStatusRepository
import org.marareih.haolei.sync.SyncTrigger
import org.marareih.haolei.sync.UpdateNotifier
import org.marareih.haolei.ui.common.EventChannel
import org.marareih.haolei.ui.common.UiEvent
import org.marareih.haolei.ui.detail.SpeakResult
import org.marareih.haolei.ui.detail.TtsManager
import org.marareih.haolei.ui.detail.VoiceOption
import java.io.File
import javax.inject.Inject

data class StorageInfo(
    val dictionaryBytes: Long = 0,
    val cacheBytes: Long = 0,
    val favorites: Int = 0,
    val searchHistory: Int = 0,
    val pendingSuggestions: Int = 0,
)

sealed interface BackupUiState {
    data object Idle : BackupUiState
    data object Working : BackupUiState
    /** A file was read and validated; waiting for the user to choose how to restore it. */
    data class ReadyToRestore(val file: BackupFile, val preview: BackupPreview) : BackupUiState
    data class Done(val message: String) : BackupUiState
    data class Failed(val message: String) : BackupUiState
}

/** What the speech engine reported: installed offline English voices, and whether a Mara voice exists. */
data class SpeechInfo(val voices: List<VoiceOption>, val maraAvailable: Boolean)

/** All preference values the Settings screen shows, in one immutable value (one recomposition per change). */
data class SettingsPrefs(
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    val dynamicColor: Boolean = false,
    val theme: AppTheme = AppTheme.MIDNIGHT_BLUE,
    val density: LayoutDensity = LayoutDensity.DEFAULT,
    val fontSize: Float = 15f,
    val lineSpacing: Float = 1.4f,
    val reduceMotion: Boolean = false,
    val searchDirection: SearchDirection = SearchDirection.EN_MRH,
    val resumeSession: Boolean = true,
    val autoSync: Boolean = true,
    val wifiOnly: Boolean = true,
    val notifyOnUpdates: Boolean = false,
    val dailyGoal: Int = UserPreferencesRepository.DEFAULT_DAILY_GOAL,
    val newWordsPerSession: Int = UserPreferencesRepository.DEFAULT_NEW_WORDS,
    val reviewReminder: Boolean = false,
    val reminderHour: Int = 19,
    val speechRate: Float = 1f,
    /** Saved English voice id, or null for the engine default. */
    val englishVoice: String? = null,
)

@HiltViewModel
class SettingsViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    private val preferences: UserPreferencesRepository,
    private val syncEngine: SyncEngine,
    syncStatusRepository: SyncStatusRepository,
    private val backups: BackupRepository,
    private val userData: UserDataRepository,
    private val userDataDao: UserDataDao,
    private val initializer: DictionaryInitializer,
    private val notifier: UpdateNotifier,
    private val tts: TtsManager,
    private val credits: CreditsRepository,
) : ViewModel() {

    private val messages = EventChannel()
    val events: SharedFlow<UiEvent> = messages.events

    private fun <T> Flow<T>.state(initial: T): StateFlow<T> = stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), initial)

    val prefs: StateFlow<SettingsPrefs> = combine(
        combine(preferences.themeModeFlow, preferences.dynamicColorFlow, preferences.themeFlow, preferences.densityFlow, preferences.fontSizeFlow) { a, b, c, d, e -> listOf(a, b, c, d, e) },
        combine(preferences.lineSpacingFlow, preferences.reduceMotionFlow, preferences.searchDirectionFlow, preferences.resumeSessionFlow, preferences.autoSyncFlow) { a, b, c, d, e -> listOf(a, b, c, d, e) },
        combine(preferences.wifiOnlyFlow, preferences.notifyOnUpdatesFlow, preferences.dailyGoalFlow, preferences.newWordsPerSessionFlow, preferences.reviewReminderFlow) { a, b, c, d, e -> listOf(a, b, c, d, e) },
        combine(preferences.reviewReminderHourFlow, preferences.speechRateFlow, preferences.englishVoiceFlow) { a, b, c -> listOf(a, b, c) },
    ) { g1, g2, g3, g4 ->
        SettingsPrefs(
            themeMode = g1[0] as ThemeMode, dynamicColor = g1[1] as Boolean, theme = g1[2] as AppTheme,
            density = g1[3] as LayoutDensity, fontSize = g1[4] as Float,
            lineSpacing = g2[0] as Float, reduceMotion = g2[1] as Boolean, searchDirection = g2[2] as SearchDirection,
            resumeSession = g2[3] as Boolean, autoSync = g2[4] as Boolean,
            wifiOnly = g3[0] as Boolean, notifyOnUpdates = g3[1] as Boolean, dailyGoal = g3[2] as Int,
            newWordsPerSession = g3[3] as Int, reviewReminder = g3[4] as Boolean,
            reminderHour = g4[0] as Int, speechRate = g4[1] as Float, englishVoice = g4[2] as String?,
        )
    }.state(SettingsPrefs())

    val syncStatus: StateFlow<SyncStatus> = syncStatusRepository.status.state(SyncStatus())

    private val _storage = MutableStateFlow(StorageInfo())
    val storage: StateFlow<StorageInfo> = _storage

    private val _backup = MutableStateFlow<BackupUiState>(BackupUiState.Idle)
    val backup: StateFlow<BackupUiState> = _backup

    private val _integrity = MutableStateFlow<IntegrityReport?>(null)
    val integrity: StateFlow<IntegrityReport?> = _integrity

    /** What this device can actually speak. Null until the speech engine has answered. */
    private val _speech = MutableStateFlow<SpeechInfo?>(null)
    val speech: StateFlow<SpeechInfo?> = _speech

    private val _syncing = MutableStateFlow(false)
    val syncing: StateFlow<Boolean> = _syncing

    /** The About screen's Credits, Contributors and Partners (the copy on the device; null until it has been read). */
    val creditsState: StateFlow<CreditsState?> = credits.state

    init {
        refreshStorage()
        refreshSpeech()
        viewModelScope.launch { credits.load() }
    }

    // ---- about ----

    /** Asks the server whether the credits changed (at most once in 15 minutes); a failure changes nothing on screen. */
    fun refreshCredits() {
        viewModelScope.launch { credits.refresh() }
    }

    /** The downloaded picture of a person, or null. */
    fun creditImage(imageUrl: String): File? = credits.imageFile(imageUrl)

    // ---- speech ----

    /** Asks the engine which voices exist. Cheap after the first call; never blocks the UI. */
    fun refreshSpeech() {
        viewModelScope.launch {
            _speech.value = SpeechInfo(voices = tts.englishVoices(), maraAvailable = tts.canSpeak(DictLang.MRH))
        }
    }

    fun chooseEnglishVoice(name: String?) = launch { preferences.updateEnglishVoice(name) }

    fun previewEnglishVoice(name: String?) {
        viewModelScope.launch {
            when (tts.previewEnglish(name)) {
                SpeakResult.Spoken -> Unit
                SpeakResult.MaraInDevelopment -> Unit // only English voices are previewed
                is SpeakResult.VoiceMissing -> messages.message("This device has no English voice installed.")
                SpeakResult.NoEngine -> messages.message("No text-to-speech engine is available on this device.")
            }
        }
    }

    // ---- sync ----

    /** Manual sync: allowed on any connection - the user asked for it - and reports the real outcome. */
    fun syncNow(fullRefresh: Boolean = false) {
        if (_syncing.value) return
        viewModelScope.launch {
            _syncing.value = true
            val message = when (val outcome = syncEngine.sync(SyncTrigger.MANUAL, forceSnapshot = fullRefresh)) {
                is SyncOutcome.Success -> if (outcome.changes == 0) "Dictionary is up to date." else "Dictionary updated: ${outcome.changes} changes."
                is SyncOutcome.Skipped -> outcome.reason
                is SyncOutcome.Failure -> outcome.message
            }
            _syncing.value = false
            messages.message(message)
            refreshStorage()
        }
    }

    fun canPostNotifications(): Boolean = notifier.canPostNotifications()

    // ---- preference writes ----

    fun setThemeMode(v: ThemeMode) = launch { preferences.updateThemeMode(v) }
    fun setDynamicColor(v: Boolean) = launch { preferences.updateDynamicColor(v) }
    fun setTheme(v: AppTheme) = launch { preferences.updateTheme(v) }
    fun setDensity(v: LayoutDensity) = launch { preferences.updateDensity(v) }
    fun setFontSize(v: Float) = launch { preferences.updateFontSize(v) }
    fun setLineSpacing(v: Float) = launch { preferences.updateLineSpacing(v) }
    fun setReduceMotion(v: Boolean) = launch { preferences.updateReduceMotion(v) }
    fun setSearchDirection(v: SearchDirection) = launch { preferences.updateSearchDirection(v) }
    fun setResumeSession(v: Boolean) = launch { preferences.updateResumeSession(v) }
    fun setAutoSync(v: Boolean) = launch { preferences.updateAutoSync(v) }
    fun setWifiOnly(v: Boolean) = launch { preferences.updateWifiOnly(v) }
    fun setNotifyOnUpdates(v: Boolean) = launch { preferences.updateNotifyOnUpdates(v) }
    fun setDailyGoal(v: Int) = launch { preferences.updateDailyGoal(v) }
    fun setNewWordsPerSession(v: Int) = launch { preferences.updateNewWordsPerSession(v) }
    fun setReviewReminder(v: Boolean) = launch { preferences.updateReviewReminder(v) }
    fun setReminderHour(v: Int) = launch { preferences.updateReviewReminderHour(v) }
    fun setSpeechRate(v: Float) = launch { preferences.updateSpeechRate(v) }

    private fun launch(block: suspend () -> Unit) {
        viewModelScope.launch { block() }
    }

    // ---- data & storage ----

    fun refreshStorage() {
        viewModelScope.launch {
            val info = withContext(Dispatchers.IO) {
                val db = context.getDatabasePath(DictionaryDatabase.NAME)
                val dbBytes = listOf(db, File(db.path + "-wal"), File(db.path + "-shm")).sumOf { if (it.exists()) it.length() else 0L }
                StorageInfo(
                    dictionaryBytes = dbBytes,
                    cacheBytes = context.cacheDir.walkTopDown().filter { it.isFile }.sumOf { it.length() },
                    favorites = userDataDao.allFavorites().size,
                    searchHistory = userDataDao.allSearchHistory().size,
                    pendingSuggestions = userDataDao.suggestionsToSend(Int.MAX_VALUE).size,
                )
            }
            _storage.value = info
        }
    }

    fun clearCache() {
        viewModelScope.launch {
            withContext(Dispatchers.IO) { context.cacheDir.listFiles()?.forEach { it.deleteRecursively() } }
            refreshStorage()
            messages.message("Cache cleared.")
        }
    }

    fun clearSearchHistory() {
        viewModelScope.launch {
            userData.clearSearchHistory()
            refreshStorage()
            messages.message("Search history cleared.")
        }
    }

    fun clearRecentlyViewed() {
        viewModelScope.launch {
            userData.clearRecentlyViewed()
            messages.message("Recently viewed cleared.")
        }
    }

    fun checkIntegrity() {
        viewModelScope.launch { _integrity.value = initializer.checkIntegrity() }
    }

    fun repairIntegrity() {
        viewModelScope.launch {
            initializer.repairDerivedData()
            _integrity.value = initializer.checkIntegrity()
        }
    }

    fun dismissIntegrity() {
        _integrity.value = null
    }

    // ---- backup & restore (Storage Access Framework URIs) ----

    fun exportBackup(uri: Uri, scope: BackupScope) {
        viewModelScope.launch {
            _backup.value = BackupUiState.Working
            _backup.value = try {
                val stream = context.contentResolver.openOutputStream(uri, "wt") ?: error("Could not open the chosen file.")
                val preview = stream.use { backups.export(scope, it) }
                BackupUiState.Done(
                    "Backup saved: ${preview.favorites ?: 0} favorites, ${preview.lists ?: 0} lists, ${preview.srsCards ?: 0} study cards, ${preview.searchHistory ?: 0} searches."
                )
            } catch (e: Exception) {
                BackupUiState.Failed("The backup could not be saved: ${e.message ?: "unknown error"}")
            }
        }
    }

    fun readBackup(uri: Uri) {
        viewModelScope.launch {
            _backup.value = BackupUiState.Working
            _backup.value = try {
                val stream = context.contentResolver.openInputStream(uri) ?: error("Could not open the chosen file.")
                val file = stream.use { backups.read(it) }
                BackupUiState.ReadyToRestore(file, backups.preview(file))
            } catch (e: InvalidBackupException) {
                BackupUiState.Failed(e.message ?: "Invalid backup.")
            } catch (e: Exception) {
                BackupUiState.Failed("The file could not be read: ${e.message ?: "unknown error"}")
            }
        }
    }

    fun restore(file: BackupFile, mode: RestoreMode) {
        viewModelScope.launch {
            _backup.value = BackupUiState.Working
            _backup.value = try {
                val summary = backups.restore(file, mode)
                refreshStorage()
                BackupUiState.Done(
                    "Restored ${summary.favorites} favorites, ${summary.lists} lists, ${summary.srsCards} study cards and ${summary.searchHistory} searches."
                )
            } catch (e: InvalidBackupException) {
                BackupUiState.Failed(e.message ?: "Invalid backup.")
            } catch (e: Exception) {
                BackupUiState.Failed("Restore failed and nothing was changed: ${e.message ?: "unknown error"}")
            }
        }
    }

    fun dismissBackup() {
        _backup.value = BackupUiState.Idle
    }
}
