package org.marareih.haolei.quicklookup

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

/** Where the text to look up comes from. */
sealed interface LookupInput {
    /** Text handed over directly: the selection menu, the share sheet, or text Haolei already read itself. */
    data class Text(val raw: CharSequence?) : LookupInput

    /** The clipboard. Only valid while the host window has input focus - Android answers "empty" otherwise. */
    data object Clipboard : LookupInput
}

/**
 * Drives the translucent Quick Lookup activity: turns an input into a request, then either shows it itself or - when
 * the floating popup is on and permitted - hands it to the overlay service ([handOff]).
 */
@HiltViewModel
class QuickLookupViewModel @Inject constructor(
    sessions: QuickLookupSessionFactory,
    private val settingsRepository: QuickLookupSettingsRepository,
    private val reader: ClipboardReader,
    @ApplicationContext private val context: Context,
) : ViewModel() {

    val session: QuickLookupSession = sessions.create(viewModelScope)

    val settings: StateFlow<QuickLookupSettings> = settingsRepository.settings
        .stateIn(viewModelScope, SharingStarted.Eagerly, QuickLookupSettings())

    // A channel, not a shared flow: the request is produced in onCreate, before the activity has started collecting.
    private val _handOff = Channel<LookupRequest>(Channel.BUFFERED)

    /** Emitted when the overlay service should show the request instead of this activity. */
    val handOff: Flow<LookupRequest> = _handOff.receiveAsFlow()

    fun open(input: LookupInput) {
        viewModelScope.launch {
            val settings = settingsRepository.current()
            val request = if (settings.enabled) requestFor(input, settings) else LookupRequest.Problem(LookupProblem.DISABLED)
            if (settings.enabled && settings.floating && OverlayPermission.isGranted(context)) {
                _handOff.send(request)
                return@launch
            }
            session.show(request)
        }
    }

    private suspend fun requestFor(input: LookupInput, settings: QuickLookupSettings): LookupRequest = when (input) {
        is LookupInput.Text -> ClipboardTextProcessor.check(input.raw, settings.maxChars).toRequest()
        LookupInput.Clipboard -> {
            var read = reader.read()
            if (read == ClipRead.Empty) {
                // Android reports "no clip" rather than an error when the window's focus has not been registered with the
                // clipboard service yet. One short retry covers that; a genuinely empty clipboard just waits 0.2 s.
                delay(FOCUS_RETRY_MS)
                read = reader.read()
            }
            when (read) {
                is ClipRead.Text -> ClipboardTextProcessor.check(read.text, settings.maxChars).toRequest()
                else -> LookupRequest.Problem(read.problem() ?: LookupProblem.EMPTY)
            }
        }
    }

    private companion object {
        const val FOCUS_RETRY_MS = 200L
    }

    override fun onCleared() {
        session.close()
        super.onCleared()
    }
}
