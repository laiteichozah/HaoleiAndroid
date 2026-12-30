package org.marareih.haolei.quicklookup

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import javax.inject.Inject
import javax.inject.Singleton

/** Text on the clipboard that Haolei offers to look up. Held in memory only, and only until it is used or dismissed. */
data class ClipboardOffer(val text: String)

/**
 * What happens when Haolei itself is opened with something on the clipboard (the "When I open Haolei" setting).
 *
 * This is the only place Haolei looks at the clipboard on its own initiative, and it is deliberately narrow: only while a
 * Haolei window has focus (the one situation Android allows), only if the user turned it on, and a new copy is detected
 * from the clip's *timestamp* - read without touching its content and without Android's "pasted from your clipboard"
 * message - so the content is read once per copy, not on every focus change. There is no listener and no polling.
 * Nothing is stored: not the text, not a history; the last timestamp lives in memory and is gone when the process is.
 */
@Singleton
class ClipboardLookupManager @Inject constructor(
    private val settingsRepository: QuickLookupSettingsRepository,
    private val reader: ClipboardReader,
) {
    private val _offer = MutableStateFlow<ClipboardOffer?>(null)

    /** A pending suggestion for the "Offer to look it up" mode. */
    val offer: StateFlow<ClipboardOffer?> = _offer

    private var lastTimestamp: Long? = null
    private var lastKey: String? = null

    /**
     * Call when a Haolei window gains focus. Returns text to look up right away in "Look it up automatically" mode; in the
     * suggestion mode it publishes [offer] instead and returns null. Returns null whenever there is nothing new and
     * suitable: no new copy, Haolei's own copy, a flagged-sensitive copy, not text, or text that is not a word.
     */
    suspend fun onHaoleiFocused(): String? {
        val settings = settingsRepository.current()
        if (!settings.enabled || settings.onOpen == ClipboardOnOpen.OFF) {
            _offer.value = null
            return null
        }
        val meta = reader.describe() ?: return null
        val hasTimestamp = meta.timestamp > 0
        if (hasTimestamp) {
            if (meta.timestamp == lastTimestamp) return null
            lastTimestamp = meta.timestamp
        }
        if (!meta.isText || meta.isOwn || meta.isSensitive) return null

        val text = (reader.read() as? ClipRead.Text)?.text ?: return null
        val accepted = ClipboardTextProcessor.check(text, settings.maxChars) as? TextCheck.Accepted ?: return null
        // A device that reports no copy time cannot tell us "new copy"; fall back to "different words than last time".
        val key = ClipboardTextProcessor.key(accepted.text)
        if (!hasTimestamp && key == lastKey) return null
        lastKey = key
        return when (settings.onOpen) {
            ClipboardOnOpen.AUTO -> accepted.text
            ClipboardOnOpen.SUGGEST -> {
                _offer.value = ClipboardOffer(accepted.text)
                null
            }
            ClipboardOnOpen.OFF -> null
        }
    }

    /** The user dismissed the suggestion, or acted on it. */
    fun clearOffer() {
        _offer.value = null
    }
}
