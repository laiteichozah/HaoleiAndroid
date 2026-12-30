package org.marareih.haolei.ui.learn

import org.marareih.haolei.data.repository.WordListRepository
import org.marareih.haolei.data.local.WordListSummary
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.marareih.haolei.data.local.EntryWithMeanings
import org.marareih.haolei.data.repository.DictionaryRepository
import org.marareih.haolei.data.repository.LearningRepository
import org.marareih.haolei.data.repository.LearningStats
import org.marareih.haolei.data.repository.SearchDirection
import org.marareih.haolei.data.repository.StudyMode
import org.marareih.haolei.data.repository.UserDataRepository
import org.marareih.haolei.data.repository.UserPreferencesRepository
import org.marareih.haolei.domain.learning.ReviewGrade
import org.marareih.haolei.domain.learning.StudySessionState
import org.marareih.haolei.domain.text.DictLang
import org.marareih.haolei.sync.Clock
import java.util.UUID
import javax.inject.Inject

enum class LearnPhase { LOADING, OVERVIEW, STUDYING, FINISHED }

data class LearnUiState(
    val phase: LearnPhase = LearnPhase.LOADING,
    val stats: LearningStats = LearningStats(),
    val dailyGoal: Int = UserPreferencesRepository.DEFAULT_DAILY_GOAL,
    val newWordsPerSession: Int = UserPreferencesRepository.DEFAULT_NEW_WORDS,
    val favoriteCount: Int = 0,
    /** The user's lists, for "study a list". */
    val lists: List<WordListSummary> = emptyList(),
    val lang: DictLang = DictLang.EN,
    /** Non-null while STUDYING or FINISHED. Its deck never changes after the session starts. */
    val session: StudySessionState? = null,
    /** Full entries of the deck, loaded once at session start. */
    val cards: Map<Int, EntryWithMeanings> = emptyMap(),
    val notice: String? = null,
) {
    val currentCard: EntryWithMeanings? get() = session?.currentCardId?.let { cards[it] }
    val missedCards: List<EntryWithMeanings> get() = session?.missed?.mapNotNull { cards[it] }.orEmpty()
}

@HiltViewModel
class LearnViewModel @Inject constructor(
    private val learning: LearningRepository,
    private val dictionary: DictionaryRepository,
    userData: UserDataRepository,
    wordLists: WordListRepository,
    preferences: UserPreferencesRepository,
    private val clock: Clock,
    private val handle: SavedStateHandle,
) : ViewModel() {

    private val _state = MutableStateFlow(LearnUiState())
    val state: StateFlow<LearnUiState> = _state

    /** All database writes of a session go through this lock, in the order the answers were given. */
    private val writes = Mutex()

    init {
        // Overview numbers stay live; they never touch the running session.
        viewModelScope.launch {
            combine(
                learning.observeStats(),
                preferences.dailyGoalFlow,
                preferences.newWordsPerSessionFlow,
                userData.observeFavoriteIds().map { it.size },
                preferences.searchDirectionFlow.map { if (it == SearchDirection.EN_MRH) DictLang.EN else DictLang.MRH },
            ) { stats, goal, newWords, favorites, lang -> Overview(stats, goal, newWords, favorites, lang) }
                .collect { o ->
                    _state.update {
                        it.copy(
                            stats = o.stats,
                            dailyGoal = o.dailyGoal,
                            newWordsPerSession = o.newWords,
                            favoriteCount = o.favorites,
                            lang = o.lang,
                            phase = if (it.phase == LearnPhase.LOADING) LearnPhase.OVERVIEW else it.phase,
                        )
                    }
                }
        }
        viewModelScope.launch {
            wordLists.observeSummaries().collect { lists -> _state.update { it.copy(lists = lists) } }
        }
        restoreSession()
    }

    private data class Overview(val stats: LearningStats, val dailyGoal: Int, val newWords: Int, val favorites: Int, val lang: DictLang)

    fun startSession(mode: StudyMode) {
        viewModelScope.launch {
            val deck = learning.buildDeck(mode, _state.value.newWordsPerSession)
            if (deck.isEmpty()) {
                _state.update { it.copy(notice = emptyDeckMessage(mode)) }
            } else {
                begin(deck)
            }
        }
    }

    /** Study one of the user's lists. The deck is a one-time snapshot, like every other session. */
    fun startListSession(listId: Long) {
        viewModelScope.launch {
            val deck = learning.buildListDeck(listId)
            if (deck.isEmpty()) {
                _state.update { it.copy(notice = "That list has no words to practise yet.") }
            } else {
                begin(deck)
            }
        }
    }

    /** Practise exactly the words missed in the session that just finished. */
    fun practiseMissed() {
        val ids = _state.value.session?.missed.orEmpty()
        if (ids.isNotEmpty()) viewModelScope.launch { begin(ids) }
    }

    /** The only way an answer enters the system. Ignored unless it is for the card currently on screen. */
    fun answer(cardId: Int, grade: ReviewGrade) {
        val before = _state.value.session ?: return
        val after = before.answer(cardId, grade)
        if (after === before) return // double tap / stale callback: not counted, index does not move

        _state.update { it.copy(session = after) }
        persist(after)
        viewModelScope.launch {
            writes.withLock { learning.recordAnswer(before.sessionKey, cardId, grade) }
            if (after.isComplete) finish(after)
        }
    }

    fun leaveSession() {
        clearPersisted()
        _state.update { it.copy(phase = LearnPhase.OVERVIEW, session = null, cards = emptyMap()) }
    }

    fun dismissNotice() {
        _state.update { it.copy(notice = null) }
    }

    private suspend fun begin(deckIds: List<Int>) {
        val entries = dictionary.getEntries(deckIds).associateBy { it.entry.id }
        // Only cards that still exist can be shown; the snapshot is fixed from here on.
        val deck = deckIds.filter { it in entries }
        if (deck.isEmpty()) {
            _state.update { it.copy(notice = "Those words are no longer in the dictionary.") }
            return
        }
        val session = StudySessionState.start(UUID.randomUUID().toString(), deck, clock.nowMillis())
        persist(session)
        _state.update { it.copy(phase = LearnPhase.STUDYING, session = session, cards = entries, notice = null) }
    }

    private suspend fun finish(session: StudySessionState) {
        // Waiting for the lock means every answer of this session has been written before the session is closed.
        writes.withLock { learning.completeSession(session) } // idempotent: unique session_key
        clearPersisted()
        _state.update { if (it.session?.sessionKey == session.sessionKey) it.copy(phase = LearnPhase.FINISHED) else it }
    }

    // ---- surviving process death ----

    private fun persist(s: StudySessionState) {
        handle[KEY] = s.sessionKey
        handle[DECK] = s.deck.toIntArray()
        handle[INDEX] = s.index
        handle[CORRECT] = s.correct
        handle[MISSED] = s.missed.toIntArray()
        handle[STARTED] = s.startedAt
    }

    private fun clearPersisted() {
        listOf(KEY, DECK, INDEX, CORRECT, MISSED, STARTED).forEach { handle.remove<Any>(it) }
    }

    private fun restoreSession() {
        val key = handle.get<String>(KEY) ?: return
        val deck = handle.get<IntArray>(DECK)?.toList() ?: return
        val session = StudySessionState(
            sessionKey = key,
            deck = deck,
            startedAt = handle.get<Long>(STARTED) ?: clock.nowMillis(),
            index = handle.get<Int>(INDEX) ?: 0,
            correct = handle.get<Int>(CORRECT) ?: 0,
            missed = handle.get<IntArray>(MISSED)?.toList().orEmpty(),
        )
        viewModelScope.launch {
            if (session.isComplete) {
                finish(session)
            } else {
                val entries = dictionary.getEntries(deck).associateBy { it.entry.id }
                _state.update { it.copy(phase = LearnPhase.STUDYING, session = session, cards = entries) }
            }
        }
    }

    private fun emptyDeckMessage(mode: StudyMode) = when (mode) {
        StudyMode.DAILY -> "Nothing to practise right now. Come back later, or add words to your dictionary."
        StudyMode.FAVORITES -> "Add some favorites first - tap the heart on any word."
        StudyMode.MISSED -> "No missed words. Nicely done!"
    }

    private companion object {
        const val KEY = "session_key"
        const val DECK = "session_deck"
        const val INDEX = "session_index"
        const val CORRECT = "session_correct"
        const val MISSED = "session_missed"
        const val STARTED = "session_started"
    }
}
