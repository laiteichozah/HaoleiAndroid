package org.marareih.haolei.quicklookup

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import org.marareih.haolei.data.local.EntryWithMeanings
import org.marareih.haolei.data.repository.UserDataRepository
import org.marareih.haolei.domain.text.DictLang
import org.marareih.haolei.domain.text.ListField
import org.marareih.haolei.domain.text.TextNormalizer
import org.marareih.haolei.ui.detail.SpeakResult
import org.marareih.haolei.ui.detail.SpeechFeatures
import org.marareih.haolei.ui.detail.TtsManager
import org.marareih.haolei.ui.model.headwordFor
import org.marareih.haolei.ui.model.translationFor
import javax.inject.Inject
import javax.inject.Singleton

/** What the popup is asked to show: a piece of text to look up, or the reason there is none. */
sealed interface LookupRequest {
    data class Text(val text: String) : LookupRequest
    data class Problem(val problem: LookupProblem) : LookupRequest
}

fun TextCheck.toRequest(): LookupRequest = when (this) {
    is TextCheck.Accepted -> LookupRequest.Text(text)
    is TextCheck.Rejected -> LookupRequest.Problem(problem)
}

data class MeaningUi(val definition: String, val examples: List<String>)

/** One dictionary entry, prepared for the popup. */
data class LookupCard(
    val entryId: Int,
    val headword: String,
    val translation: String,
    val partOfSpeech: String?,
    val pronunciation: String?,
    val meanings: List<MeaningUi>,
    val lang: DictLang,
)

enum class QuickLookupPhase { IDLE, LOADING, FOUND, NOT_FOUND, PROBLEM, ERROR }

data class QuickLookupUiState(
    val phase: QuickLookupPhase = QuickLookupPhase.IDLE,
    /** What was copied or selected, cleaned. Shown back to the user so they can see what Haolei looked up. */
    val query: String = "",
    /** The first card is the one the headline shows; the rest are other entries with the same headword. */
    val cards: List<LookupCard> = emptyList(),
    /** Set when the dictionary form differs from the copied text ("walk" for "walked"). */
    val matchedForm: String? = null,
    val suggestions: List<String> = emptyList(),
    val words: List<String> = emptyList(),
    val problem: LookupProblem? = null,
    val expanded: Boolean = false,
    val favorite: Boolean = false,
    /** Whether the device can speak the headword; null while that is still being checked. */
    val canSpeak: Boolean? = null,
    /** A short, transient status ("Copied", "No English voice installed"). */
    val notice: String? = null,
) {
    val primary: LookupCard? get() = cards.firstOrNull()
}

@Singleton
class QuickLookupSessionFactory @Inject constructor(
    private val repository: QuickLookupRepository,
    private val userData: UserDataRepository,
    private val tts: TtsManager,
    @ApplicationContext private val context: Context,
) {
    /** [scope] decides how long the session lives: a ViewModel's scope for the activity, the service's own for the overlay. */
    fun create(scope: CoroutineScope) = QuickLookupSession(scope, repository, userData, tts, context)
}

/**
 * The state and behaviour of one popup, independent of what hosts it (the translucent activity or the overlay window).
 * Holds the text only in memory, only for as long as the popup exists.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class QuickLookupSession(
    private val scope: CoroutineScope,
    private val repository: QuickLookupRepository,
    private val userData: UserDataRepository,
    private val tts: TtsManager,
    private val context: Context,
) {
    private val _state = MutableStateFlow(QuickLookupUiState())
    val state: StateFlow<QuickLookupUiState> = _state

    private var lookupJob: Job? = null
    private var spoke = false

    init {
        // The favourite heart follows the database, so it stays right if the word is changed elsewhere.
        scope.launch {
            _state.map { it.primary?.entryId }.distinctUntilChanged()
                // If the database goes away underneath (a repair, a restore) the heart just shows "not a favourite";
                // an error in this background watcher must never take the popup - or the app - down.
                .flatMapLatest { id -> if (id == null) flowOf(false) else userData.observeIsFavorite(id).catch { emit(false) } }
                .collect { favorite -> _state.update { it.copy(favorite = favorite) } }
        }
    }

    fun show(request: LookupRequest) {
        when (request) {
            is LookupRequest.Problem -> {
                lookupJob?.cancel()
                _state.value = QuickLookupUiState(phase = QuickLookupPhase.PROBLEM, problem = request.problem)
            }
            is LookupRequest.Text -> lookup(request.text)
        }
    }

    /** Looks [text] up. Showing the same text again (a second tap, a duplicate intent) does nothing. */
    fun lookup(text: String, force: Boolean = false) {
        val current = _state.value
        val settled = current.phase == QuickLookupPhase.FOUND || current.phase == QuickLookupPhase.NOT_FOUND
        if (!force && current.query == text && (settled || current.phase == QuickLookupPhase.LOADING)) return

        lookupJob?.cancel()
        _state.value = QuickLookupUiState(phase = QuickLookupPhase.LOADING, query = text)
        lookupJob = scope.launch {
            val next = try {
                when (val outcome = repository.lookup(text)) {
                    is LookupOutcome.Found -> QuickLookupUiState(
                        phase = QuickLookupPhase.FOUND, query = text,
                        cards = outcome.entries.map { it.toCard(outcome.lang, outcome.headword) },
                        matchedForm = outcome.matchedForm,
                        // Known up front, so a Mara word never shows a speaker that flashes and disappears.
                        canSpeak = if (SpeechFeatures.canSpeak(outcome.lang)) null else false,
                    )
                    is LookupOutcome.NotFound -> QuickLookupUiState(
                        phase = QuickLookupPhase.NOT_FOUND, query = text, suggestions = outcome.suggestions, words = outcome.words,
                    )
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                // A database problem must end in a message, not a crash; the dictionary itself is untouched.
                org.marareih.haolei.util.CrashReporter.reportError(e, "Quick lookup")
                QuickLookupUiState(phase = QuickLookupPhase.ERROR, query = text)
            }
            _state.value = next
            next.primary?.takeIf { SpeechFeatures.canSpeak(it.lang) }?.let { probeSpeech(it.lang) }
        }
    }

    fun retry() = lookup(_state.value.query, force = true)

    fun toggleExpanded() = _state.update { it.copy(expanded = !it.expanded) }

    fun toggleFavorite() {
        val id = _state.value.primary?.entryId ?: return
        scope.launch {
            try {
                userData.toggleFavorite(id)
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                org.marareih.haolei.util.CrashReporter.reportError(e, "Quick lookup favourite")
                notice("Couldn't update favorites")
            }
        }
    }

    fun copyMeaning() {
        val card = _state.value.primary ?: return
        val copied = ClipboardReader.copy(context, "${card.headword} — ${card.translation}")
        notice(if (copied) "Copied" else "Couldn't copy")
    }

    fun speak() {
        val card = _state.value.primary ?: return
        if (!SpeechFeatures.canSpeak(card.lang)) {
            notice("Mara voice is still in development")
            return
        }
        scope.launch {
            spoke = true
            when (val result = tts.speak(card.headword, card.lang)) {
                SpeakResult.Spoken -> Unit
                SpeakResult.MaraInDevelopment -> notice("Mara voice is still in development")
                is SpeakResult.VoiceMissing -> {
                    _state.update { it.copy(canSpeak = false) }
                    notice(if (result.lang == DictLang.MRH) "No Mara voice on this device" else "No English voice installed")
                }
                SpeakResult.NoEngine -> {
                    _state.update { it.copy(canSpeak = false) }
                    notice("No text-to-speech engine")
                }
            }
        }
    }

    fun clearNotice() = _state.update { it.copy(notice = null) }

    /** Frees what the session grabbed (the speech engine, if it was used). Call when the host goes away. */
    fun close() {
        lookupJob?.cancel()
        if (spoke) tts.release()
    }

    private fun notice(text: String) = _state.update { it.copy(notice = text) }

    private fun probeSpeech(lang: DictLang) {
        scope.launch {
            val can = runCatching { tts.canSpeak(lang) }.getOrDefault(false)
            _state.update { if (it.canSpeak == null) it.copy(canSpeak = can) else it }
        }
    }
}

/** Entries shown in the popup: the headword that matched, its translation and the full set of meanings. */
internal fun EntryWithMeanings.toCard(lang: DictLang, matchedHeadword: String): LookupCard {
    val shownHeadword = matchedHeadword.ifBlank { entry.headwordFor(lang) }
    return LookupCard(
        entryId = entry.id,
        headword = shownHeadword,
        translation = entry.translationFor(lang),
        partOfSpeech = entry.displayPartOfSpeech,
        pronunciation = entry.pronunciation?.let(TextNormalizer::clean)?.takeIf { it.isNotEmpty() },
        meanings = meanings.filter { it.definition.isNotBlank() }.map {
            MeaningUi(TextNormalizer.clean(it.definition), ListField.parseExamples(it.exampleSentence))
        },
        lang = lang,
    )
}
