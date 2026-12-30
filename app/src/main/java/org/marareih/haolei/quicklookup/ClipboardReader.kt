package org.marareih.haolei.quicklookup

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

/** The outcome of one look at the clipboard. The text is carried only by [Text]; nothing here is ever logged. */
sealed interface ClipRead {
    data class Text(val text: String) : ClipRead

    /** Nothing copied - or Android is not letting this app see it (it reports "no clip" rather than refusing loudly). */
    data object Empty : ClipRead

    /** An image, a file or another non-text clip. Haolei never opens URIs from the clipboard. */
    data object NotText : ClipRead

    /** The app that copied it flagged it as sensitive (password managers do). */
    data object Sensitive : ClipRead

    /** Haolei's own "copy meaning". */
    data object OwnCopy : ClipRead

    /** The clipboard service threw (a SecurityException on a restricted device, say). */
    data object Unavailable : ClipRead

    fun problem(): LookupProblem? = when (this) {
        is Text -> null
        Empty -> LookupProblem.EMPTY
        NotText -> LookupProblem.NOT_TEXT
        Sensitive -> LookupProblem.SENSITIVE
        OwnCopy -> LookupProblem.OWN_COPY
        Unavailable -> LookupProblem.UNAVAILABLE
    }
}

/** What the clipboard holds, without its content: reading this never shows Android's "pasted from your clipboard" message. */
data class ClipMeta(
    /** When the clip was copied (epoch millis). A new value means the user copied something new. */
    val timestamp: Long,
    val isText: Boolean,
    val isOwn: Boolean,
    val isSensitive: Boolean,
)

/**
 * Reads the clipboard once, on request - there is no listener and no polling.
 *
 * Android 10+ only lets the default keyboard and the app that currently has input focus read the clipboard. So this is
 * called from a window that has just gained focus (the Quick Lookup screen opened from the Quick Settings tile, a
 * notification action or a shortcut; or Haolei itself being opened). Called any other time, Android answers "empty".
 * Android 12+ also shows its own "Haolei pasted from your clipboard" message when an app reads a clip another app
 * copied; that is the system telling the user, and cannot be switched off by the app.
 */
@Singleton
class ClipboardReader @Inject constructor(
    @ApplicationContext private val context: Context,
) {
    /**
     * The clip's description - when it was copied, whether it is text, whether Haolei or a password manager made it - but
     * not the content. Null when there is no clip, or when Android is not letting this app look.
     */
    fun describe(): ClipMeta? = try {
        describeOrThrow()
    } catch (_: RuntimeException) {
        null
    }

    private fun describeOrThrow(): ClipMeta? {
        val manager = context.getSystemService(ClipboardManager::class.java)
        val description = manager?.takeIf { it.hasPrimaryClip() }?.primaryClipDescription ?: return null
        return ClipMeta(
            timestamp = description.timestamp,
            isText = description.hasMimeType("text/*"),
            isOwn = description.label?.toString() == OWN_LABEL,
            isSensitive = description.extras?.getBoolean(EXTRA_IS_SENSITIVE, false) == true,
        )
    }

    fun read(): ClipRead = try {
        val meta = describeOrThrow()
        when {
            meta == null -> ClipRead.Empty
            meta.isOwn -> ClipRead.OwnCopy
            meta.isSensitive -> ClipRead.Sensitive
            !meta.isText -> ClipRead.NotText
            else -> {
                // Only the item's own text. coerceToText() would open a content:// URI, and Haolei has no business doing that.
                val item = context.getSystemService(ClipboardManager::class.java)?.primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)
                val text = item?.text?.toString()
                when {
                    !text.isNullOrBlank() -> ClipRead.Text(text)
                    item?.uri != null || item?.intent != null -> ClipRead.NotText // a copied file or link target, not words
                    else -> ClipRead.Empty
                }
            }
        }
    } catch (_: RuntimeException) {
        ClipRead.Unavailable // never let the clipboard take the popup (or the app) down
    }

    companion object {
        /** Marks clips Haolei wrote itself so they are not looked up again. */
        const val OWN_LABEL = "Haolei lookup"

        /** `ClipDescription.EXTRA_IS_SENSITIVE`: the constant is API 33+, the extra is honoured by password managers earlier. */
        const val EXTRA_IS_SENSITIVE = "android.content.extra.IS_SENSITIVE"

        /** Puts [text] on the clipboard, labelled as Haolei's own. */
        fun copy(context: Context, text: String): Boolean = try {
            val manager = context.getSystemService(ClipboardManager::class.java)
            manager?.setPrimaryClip(ClipData.newPlainText(OWN_LABEL, text))
            manager != null
        } catch (_: RuntimeException) {
            false
        }
    }
}
