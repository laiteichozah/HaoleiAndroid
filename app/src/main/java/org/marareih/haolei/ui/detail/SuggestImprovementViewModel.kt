package org.marareih.haolei.ui.detail

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import org.marareih.haolei.data.model.DictionaryEntry
import org.marareih.haolei.data.repository.DictionaryRepository
import org.marareih.haolei.data.repository.SubmitResult
import org.marareih.haolei.data.repository.SuggestionDraft
import org.marareih.haolei.data.repository.SuggestionField
import org.marareih.haolei.data.repository.SuggestionRepository
import javax.inject.Inject

data class SuggestUiState(
    val entry: DictionaryEntry? = null,
    val loading: Boolean = true,
    val submitting: Boolean = false,
    val errors: Map<SuggestionField, String> = emptyMap(),
    /** A message to show above the form (server refusal, duplicate). */
    val banner: String? = null,
    /** Set once the suggestion was sent or queued; the screen shows [doneMessage] and closes. */
    val doneMessage: String? = null,
)

@HiltViewModel
class SuggestImprovementViewModel @Inject constructor(
    private val dictionary: DictionaryRepository,
    private val suggestions: SuggestionRepository,
    savedStateHandle: SavedStateHandle,
) : ViewModel() {

    private val entryId: Int = savedStateHandle.get<Int>("entryId") ?: -1

    private val _state = MutableStateFlow(SuggestUiState())
    val state: StateFlow<SuggestUiState> = _state

    init {
        viewModelScope.launch {
            val entry = dictionary.getEntry(entryId)?.entry
            _state.update { it.copy(entry = entry, loading = false) }
        }
    }

    fun submit(maraWord: String, definition: String, example: String) {
        val current = _state.value
        if (current.submitting) return // a second tap while the first is in flight must not create a duplicate
        val entry = current.entry
        val draft = SuggestionDraft(
            entryId = entry?.id,
            englishWord = entry?.englishWord.orEmpty(),
            maraWord = maraWord,
            definition = definition,
            exampleSentence = example,
        )
        _state.update { it.copy(submitting = true, errors = emptyMap(), banner = null) }
        viewModelScope.launch {
            val result = suggestions.submit(draft)
            _state.update { s ->
                when (result) {
                    SubmitResult.Sent -> s.copy(submitting = false, doneMessage = "Thank you! Your suggestion was received.")
                    SubmitResult.Queued -> s.copy(
                        submitting = false,
                        doneMessage = "Saved on this device. It will be sent automatically when you're online.",
                    )
                    is SubmitResult.Invalid -> s.copy(submitting = false, errors = result.errors)
                    SubmitResult.Duplicate -> s.copy(submitting = false, banner = "You have already sent this exact suggestion.")
                    is SubmitResult.Rejected -> s.copy(submitting = false, banner = result.message)
                }
            }
        }
    }
}
