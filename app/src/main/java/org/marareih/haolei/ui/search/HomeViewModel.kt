package org.marareih.haolei.ui.search

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import org.marareih.haolei.data.local.EntryWithMeanings
import org.marareih.haolei.data.local.SearchHistory
import org.marareih.haolei.data.model.WordOfTheDay
import org.marareih.haolei.data.repository.DictionaryRepository
import org.marareih.haolei.data.repository.LearningRepository
import org.marareih.haolei.data.repository.SearchDirection
import org.marareih.haolei.data.repository.SearchHit
import org.marareih.haolei.data.repository.SearchOutcome
import org.marareih.haolei.data.repository.SearchRepository
import org.marareih.haolei.data.repository.SearchSort
import org.marareih.haolei.data.repository.UserDataRepository
import org.marareih.haolei.data.repository.UserPreferencesRepository
import org.marareih.haolei.data.repository.WordOfTheDayRepository
import org.marareih.haolei.domain.search.SearchQueryParser
import org.marareih.haolei.domain.text.DictLang
import org.marareih.haolei.sync.SyncEngine
import org.marareih.haolei.sync.SyncOutcome
import org.marareih.haolei.sync.SyncStatus
import org.marareih.haolei.sync.SyncStatusRepository
import org.marareih.haolei.sync.SyncTrigger
import org.marareih.haolei.ui.common.EventChannel
import org.marareih.haolei.ui.common.SearchLauncher
import org.marareih.haolei.ui.common.UiEvent
import org.marareih.haolei.ui.detail.SpeakResult
import org.marareih.haolei.ui.detail.TtsManager
import javax.inject.Inject

sealed interface SearchUiState {
    data object Idle : SearchUiState
    data class Done(val query: String, val outcome: SearchOutcome) : SearchUiState
}

data class HomeContent(
    /** What the server chose for today (UTC), or null: no card. Never a word the phone picked itself. */
    val wordOfTheDay: WordOfTheDay? = null,
    val recentlyViewed: List<EntryWithMeanings> = emptyList(),
    val history: List<SearchHistory> = emptyList(),
    val entryCount: Int = 0,
    val status: SyncStatus = SyncStatus(),
    val dueCards: Int = 0,
    val reviewsToday: Int = 0,
    val dailyGoal: Int = UserPreferencesRepository.DEFAULT_DAILY_GOAL,
    val streak: Int = 0,
)

@OptIn(FlowPreview::class, ExperimentalCoroutinesApi::class)
@HiltViewModel
class HomeViewModel @Inject constructor(
    private val dictionary: DictionaryRepository,
    private val wordOfTheDay: WordOfTheDayRepository,
    private val search: SearchRepository,
    private val userData: UserDataRepository,
    private val learning: LearningRepository,
    private val preferences: UserPreferencesRepository,
    syncStatus: SyncStatusRepository,
    private val tts: TtsManager,
    private val syncEngine: SyncEngine,
    launcher: SearchLauncher,
) : ViewModel() {

    private val messages = EventChannel()
    val events: SharedFlow<UiEvent> = messages.events

    private val _focusSearch = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    /** Fires when another screen asked Home to open the search bar (e.g. tapping a history item). */
    val focusSearch: SharedFlow<Unit> = _focusSearch.asSharedFlow()

    private val _query = MutableStateFlow("")
    val query: StateFlow<String> = _query

    val lang: StateFlow<DictLang> = preferences.searchDirectionFlow
        .map { if (it == SearchDirection.EN_MRH) DictLang.EN else DictLang.MRH }
        .stateIn(viewModelScope, SharingStarted.Eagerly, DictLang.EN)

    val sort: StateFlow<SearchSort> = preferences.searchSortFlow
        .map { name -> SearchSort.entries.firstOrNull { it.name == name } ?: SearchSort.RELEVANCE }
        .stateIn(viewModelScope, SharingStarted.Eagerly, SearchSort.RELEVANCE)

    val favoriteIds: StateFlow<Set<Int>> = userData.observeFavoriteIds()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT), emptySet())

    /** Results for the current text. Runs the engine for each settled query and cancels it when the text changes again. */
    val searchState: StateFlow<SearchUiState> = combine(
        _query.debounce { if (it.isEmpty()) 0L else SEARCH_DEBOUNCE_MS }.distinctUntilChanged(),
        lang,
        sort,
    ) { text, lang, sort -> Triple(text, lang, sort) }
        .mapLatest { (text, lang, sort) ->
            if (text.isBlank()) {
                SearchUiState.Idle
            } else {
                SearchUiState.Done(text, search.search(SearchQueryParser.parse(text), lang, sort))
            }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT), SearchUiState.Idle)

    val content: StateFlow<HomeContent> = run {
        val dayContent: Flow<DayContent> = combine(
            dictionary.observeEntryCount(),
            wordOfTheDay.observeToday(),
            userData.observeRecentlyViewed(RECENT_LIMIT),
            userData.observeSearchHistory(HISTORY_LIMIT),
        ) { count, wotd, viewed, history -> DayContent(count, wotd, viewed, history) }
        val learningContent = combine(
            learning.observeStats(),
            preferences.dailyGoalFlow,
        ) { stats, goal -> Triple(stats.dueNow to stats.reviewsToday, goal, stats.currentStreak) }
        combine(dayContent, learningContent, syncStatus.status) { day, (counts, goal, streak), status ->
            HomeContent(
                wordOfTheDay = day.wotd,
                recentlyViewed = day.viewed,
                history = day.history,
                entryCount = day.count,
                status = status,
                dueCards = counts.first,
                reviewsToday = counts.second,
                dailyGoal = goal,
                streak = streak,
            )
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT), HomeContent())
    }

    private data class DayContent(
        val count: Int,
        val wotd: WordOfTheDay?,
        val viewed: List<EntryWithMeanings>,
        val history: List<SearchHistory>,
    )

    init {
        viewModelScope.launch {
            // Restore the last search - unless something (a Quick Lookup hand-off) has already asked for another one.
            if (preferences.resumeSessionFlow.first()) {
                val last = preferences.lastSearchQueryFlow.first()
                _query.update { current -> current.ifEmpty { last } }
            }
            // Persist what the user types, but not on every keystroke.
            _query.debounce(PERSIST_DEBOUNCE_MS).distinctUntilChanged().collect { preferences.updateLastSearchQuery(it) }
        }
        viewModelScope.launch {
            launcher.requests.collect { requested ->
                _query.value = requested
                _focusSearch.tryEmit(Unit)
            }
        }
    }

    fun onQueryChange(text: String) {
        _query.value = text
    }

    fun toggleLang() {
        viewModelScope.launch {
            preferences.updateSearchDirection(
                if (lang.value == DictLang.EN) SearchDirection.MRH_EN else SearchDirection.EN_MRH
            )
        }
    }

    fun onSortChange(sort: SearchSort) {
        viewModelScope.launch { preferences.updateSearchSort(sort.name) }
    }

    /** Called when the user opens a result: remembers the search and the word. */
    fun onResultOpened(hit: SearchHit) {
        viewModelScope.launch {
            userData.recordSearch(hit.headword)
            userData.recordViewed(hit.entry.entry.id)
        }
    }

    fun onEntryOpened(entryId: Int) {
        viewModelScope.launch { userData.recordViewed(entryId) }
    }

    /**
     * The card shows the word the server chose; its page is read from the local dictionary. A word this phone has not downloaded yet
     * (the server may choose one added since the last update) cannot be opened, so say so instead of opening "Word not found".
     */
    fun openWordOfTheDay(entryId: Int, open: () -> Unit) {
        viewModelScope.launch {
            if (dictionary.getEntry(entryId) != null) {
                userData.recordViewed(entryId)
                open()
            } else {
                messages.message("This word is not in your offline dictionary yet. It will be after the next update.")
            }
        }
    }

    fun toggleFavorite(entryId: Int) {
        viewModelScope.launch { userData.toggleFavorite(entryId) }
    }

    fun deleteHistory(query: String) {
        viewModelScope.launch { userData.deleteSearch(query) }
    }

    fun clearHistory() {
        viewModelScope.launch { userData.clearSearchHistory() }
    }

    /** Manual update from the dashboard. Works on any connection: the user asked for it explicitly. */
    fun syncNow() {
        viewModelScope.launch {
            when (val outcome = syncEngine.sync(SyncTrigger.MANUAL)) {
                is SyncOutcome.Success -> messages.message(
                    if (outcome.changes == 0) "Dictionary is up to date." else "Dictionary updated: ${outcome.changes} changes."
                )
                is SyncOutcome.Skipped -> messages.message(outcome.reason)
                is SyncOutcome.Failure -> messages.message(outcome.message)
            }
        }
    }

    fun speak(text: String, lang: DictLang) {
        viewModelScope.launch {
            when (val result = tts.speak(text, lang)) {
                SpeakResult.Spoken -> Unit
                SpeakResult.MaraInDevelopment -> messages.message("Mara voice is still in development.")
                is SpeakResult.VoiceMissing -> messages.message(
                    "This device has no ${if (result.lang == DictLang.MRH) "Mara" else "English"} voice, so it can't read this word aloud."
                )
                SpeakResult.NoEngine -> messages.message("No text-to-speech engine is available on this device.")
            }
        }
    }

    private companion object {
        const val SEARCH_DEBOUNCE_MS = 120L
        const val PERSIST_DEBOUNCE_MS = 600L
        const val STOP_TIMEOUT = 5_000L
        const val RECENT_LIMIT = 8
        const val HISTORY_LIMIT = 20
    }
}
