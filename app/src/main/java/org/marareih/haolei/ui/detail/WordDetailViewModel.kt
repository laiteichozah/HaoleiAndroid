package org.marareih.haolei.ui.detail

import org.marareih.haolei.ui.lists.nameProblem
import org.marareih.haolei.data.repository.WordListRepository
import org.marareih.haolei.data.local.WordListSummary
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import org.marareih.haolei.data.local.EntryWithMeanings
import org.marareih.haolei.data.repository.DictionaryRepository
import org.marareih.haolei.data.repository.UserDataRepository
import org.marareih.haolei.domain.text.DictLang
import org.marareih.haolei.ui.common.EventChannel
import org.marareih.haolei.ui.common.UiEvent
import javax.inject.Inject

sealed interface DetailUiState {
    data object Loading : DetailUiState
    data class Success(val entries: List<EntryWithMeanings>) : DetailUiState
    data object NotFound : DetailUiState
    data class Error(val message: String) : DetailUiState
}

/** Which languages this device can actually speak. Null while the speech engine is still being probed. */
data class SpeechSupport(val english: Boolean?, val mara: Boolean?)

@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class WordDetailViewModel @Inject constructor(
    private val dictionary: DictionaryRepository,
    private val userData: UserDataRepository,
    private val wordLists: WordListRepository,
    private val tts: TtsManager,
    savedStateHandle: SavedStateHandle,
) : ViewModel() {

    private val word: String = savedStateHandle.get<String>("word").orEmpty()
    val lang: DictLang = DictLang.fromCode(savedStateHandle.get<String>("lang"))
    private val entryId: Int = savedStateHandle.get<Int>("id") ?: NO_ID

    private val _uiState = MutableStateFlow<DetailUiState>(DetailUiState.Loading)
    val uiState: StateFlow<DetailUiState> = _uiState

    private val _speech = MutableStateFlow(SpeechSupport(null, null))
    val speech: StateFlow<SpeechSupport> = _speech

    private val messages = EventChannel()
    val events: SharedFlow<UiEvent> = messages.events

    /** Favorite state of the primary entry, live from the database. */
    val isFavorite: StateFlow<Boolean> = _uiState.flatMapLatest { state ->
        if (state is DetailUiState.Success) userData.observeIsFavorite(state.entries.first().entry.id) else flowOf(false)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), false)

    /** All of the user's lists, and which of them contain the word on screen. */
    val lists: StateFlow<List<WordListSummary>> = wordLists.observeSummaries()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val listMembership: StateFlow<Set<Long>> = _uiState.flatMapLatest { state ->
        if (state is DetailUiState.Success) wordLists.observeListIdsContaining(state.entries.first().entry.id) else flowOf(emptySet())
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptySet())

    init {
        load()
        viewModelScope.launch {
            _speech.value = SpeechSupport(english = tts.canSpeak(DictLang.EN), mara = tts.canSpeak(DictLang.MRH))
        }
    }

    fun load() {
        viewModelScope.launch {
            _uiState.value = DetailUiState.Loading
            _uiState.value = try {
                val entries = if (entryId != NO_ID) {
                    listOfNotNull(dictionary.getEntry(entryId))
                } else {
                    dictionary.resolveWord(word, lang)
                }
                if (entries.isEmpty()) DetailUiState.NotFound else DetailUiState.Success(entries)
            } catch (e: Exception) {
                org.marareih.haolei.util.CrashReporter.reportError(e, "Loading word detail")
                DetailUiState.Error("This word could not be loaded.")
            }
            (_uiState.value as? DetailUiState.Success)?.let { userData.recordViewed(it.entries.first().entry.id) }
        }
    }

    fun toggleFavorite() {
        val state = _uiState.value as? DetailUiState.Success ?: return
        viewModelScope.launch { userData.toggleFavorite(state.entries.first().entry.id) }
    }

    fun setInList(listId: Long, member: Boolean) {
        val state = _uiState.value as? DetailUiState.Success ?: return
        viewModelScope.launch { wordLists.setMember(listId, state.entries.first().entry.id, member) }
    }

    /** Creates a list holding this word. Returns the message to show when the name is refused, null on success. */
    suspend fun createListWithWord(name: String): String? {
        val state = _uiState.value as? DetailUiState.Success ?: return "This word is not loaded yet."
        return nameProblem { wordLists.createWith(name, state.entries.first().entry.id) }
    }

    fun speak(text: String, language: DictLang) {
        viewModelScope.launch {
            when (val result = tts.speak(text, language)) {
                SpeakResult.Spoken -> Unit
                SpeakResult.MaraInDevelopment -> messages.message("Mara voice is still in development.")
                is SpeakResult.VoiceMissing -> messages.message(
                    if (result.lang == DictLang.MRH) {
                        "This device has no Mara voice. Haolei won't read Mara aloud with a different language's voice."
                    } else {
                        "This device has no English voice installed."
                    }
                )
                SpeakResult.NoEngine -> messages.message("No text-to-speech engine is available on this device.")
            }
        }
    }

    /** Resolves a related-word chip to an entry id, or tells the user it is not in the dictionary. */
    suspend fun resolveRelated(related: String): Int? {
        val found = dictionary.resolveWord(related, lang).firstOrNull()
        if (found == null) messages.message("“$related” isn't in the dictionary yet.")
        return found?.entry?.id
    }

    private companion object {
        const val NO_ID = -1
    }
}
