package org.marareih.haolei.ui.quicklookup

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import org.marareih.haolei.quicklookup.ClipboardOnOpen
import org.marareih.haolei.quicklookup.OverlayPermission
import org.marareih.haolei.quicklookup.PopupPosition
import org.marareih.haolei.quicklookup.PopupTextSize
import org.marareih.haolei.quicklookup.PopupTheme
import org.marareih.haolei.quicklookup.QuickLookupNotifier
import org.marareih.haolei.quicklookup.QuickLookupSettings
import org.marareih.haolei.quicklookup.QuickLookupSettingsRepository
import javax.inject.Inject

/** What Android currently allows. Re-read whenever the screen comes back from an Android settings page. */
data class AccessState(val overlay: Boolean = false, val notifications: Boolean = false)

@HiltViewModel
class QuickLookupSettingsViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    private val repository: QuickLookupSettingsRepository,
    private val notifier: QuickLookupNotifier,
) : ViewModel() {

    val settings: StateFlow<QuickLookupSettings> = repository.settings
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), QuickLookupSettings())

    private val _access = MutableStateFlow(readAccess())
    val access: StateFlow<AccessState> = _access

    private fun readAccess() = AccessState(overlay = OverlayPermission.isGranted(context), notifications = notifier.canPost())

    /** Call when the screen resumes: the user may have changed a permission in Android's settings meanwhile. */
    fun refreshAccess() {
        _access.value = readAccess()
        // The floating popup cannot stay "on" without its permission; show it as off rather than pretend.
        if (!_access.value.overlay && settings.value.floating) set { repository.setFloating(false) }
    }

    fun canPostNotifications(): Boolean = notifier.canPost()

    fun setEnabled(on: Boolean) = set { repository.setEnabled(on) }
    fun setFloating(on: Boolean) = set { repository.setFloating(on && OverlayPermission.isGranted(context)) }
    fun setOnOpen(mode: ClipboardOnOpen) = set { repository.setOnOpen(mode) }
    fun setNotificationShortcut(on: Boolean) = set { repository.setNotificationShortcut(on) }
    fun setShowPronunciation(on: Boolean) = set { repository.setShowPronunciation(on) }
    fun setShowExamples(on: Boolean) = set { repository.setShowExamples(on) }
    fun setDuration(seconds: Int) = set { repository.setDurationSeconds(seconds) }
    fun setPosition(position: PopupPosition) = set { repository.setPosition(position) }
    fun setTheme(theme: PopupTheme) = set { repository.setTheme(theme) }
    fun setTextSize(size: PopupTextSize) = set { repository.setTextSize(size) }
    fun setMaxChars(chars: Int) = set { repository.setMaxChars(chars) }
    fun reset() = set { repository.reset() }

    private fun set(block: suspend () -> Unit) {
        viewModelScope.launch { block() }
    }
}
