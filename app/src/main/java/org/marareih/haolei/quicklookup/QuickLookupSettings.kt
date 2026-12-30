package org.marareih.haolei.quicklookup

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import org.marareih.haolei.data.repository.dataStore
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton

/** What to do with whatever is on the clipboard when Haolei itself is opened. */
enum class ClipboardOnOpen { OFF, SUGGEST, AUTO }

enum class PopupPosition { TOP, MIDDLE, BOTTOM }

/** [APP] follows Haolei's own light/dark setting; the others override it for the popup only. */
enum class PopupTheme { APP, SYSTEM, LIGHT, DARK }

enum class PopupTextSize(val scale: Float) { SMALL(0.9f), DEFAULT(1f), LARGE(1.2f) }

/**
 * Every Quick Lookup preference. Everything is off by default: the feature does nothing - and Android does not even
 * list its entries (selection menu, share sheet, Quick Settings tile) - until [enabled] is switched on.
 */
data class QuickLookupSettings(
    val enabled: Boolean = false,
    /** Show the popup over other apps. Only effective while Android's "Display over other apps" permission is granted. */
    val floating: Boolean = false,
    val onOpen: ClipboardOnOpen = ClipboardOnOpen.OFF,
    /** Keep a "look up copied text" shortcut in the notification shade. */
    val notificationShortcut: Boolean = false,
    val showPronunciation: Boolean = true,
    val showExamples: Boolean = true,
    /** Seconds before the popup closes itself; 0 keeps it until closed. Any touch restarts the countdown. */
    val durationSeconds: Int = DEFAULT_DURATION_SECONDS,
    val position: PopupPosition = PopupPosition.BOTTOM,
    val theme: PopupTheme = PopupTheme.APP,
    val textSize: PopupTextSize = PopupTextSize.DEFAULT,
    /** Longest text, in characters, that is looked up. */
    val maxChars: Int = ClipboardTextProcessor.DEFAULT_MAX_CHARS,
) {
    companion object {
        const val DEFAULT_DURATION_SECONDS = 10
        val DURATION_CHOICES = listOf(5, 10, 20, 30, 0)
    }
}

/**
 * Quick Lookup preferences in the app's one DataStore (keys prefixed `ql_`). Reads tolerate missing or unrecognised
 * values by falling back to the default, so a preference file from another build can never crash the popup.
 */
@Singleton
class QuickLookupSettingsRepository internal constructor(
    private val store: DataStore<Preferences>,
) {
    @Inject constructor(@ApplicationContext context: Context) : this(context.dataStore)

    private object Keys {
        val ENABLED = booleanPreferencesKey("ql_enabled")
        val FLOATING = booleanPreferencesKey("ql_floating")
        val ON_OPEN = stringPreferencesKey("ql_on_open")
        val NOTIFICATION = booleanPreferencesKey("ql_notification")
        val PRONUNCIATION = booleanPreferencesKey("ql_pronunciation")
        val EXAMPLES = booleanPreferencesKey("ql_examples")
        val DURATION = intPreferencesKey("ql_duration")
        val POSITION = stringPreferencesKey("ql_position")
        val THEME = stringPreferencesKey("ql_theme")
        val TEXT_SIZE = stringPreferencesKey("ql_text_size")
        val MAX_CHARS = intPreferencesKey("ql_max_chars")

        val all: List<Preferences.Key<*>> = listOf(
            ENABLED, FLOATING, ON_OPEN, NOTIFICATION, PRONUNCIATION, EXAMPLES, DURATION, POSITION, THEME, TEXT_SIZE, MAX_CHARS,
        )
    }

    val settings: Flow<QuickLookupSettings> = store.data
        .catch { e -> if (e is IOException) emit(emptyPreferences()) else throw e }
        .map(::read)
        .distinctUntilChanged()

    suspend fun current(): QuickLookupSettings = settings.first()

    suspend fun setEnabled(value: Boolean) = edit { it[Keys.ENABLED] = value }
    suspend fun setFloating(value: Boolean) = edit { it[Keys.FLOATING] = value }
    suspend fun setOnOpen(value: ClipboardOnOpen) = edit { it[Keys.ON_OPEN] = value.name }
    suspend fun setNotificationShortcut(value: Boolean) = edit { it[Keys.NOTIFICATION] = value }
    suspend fun setShowPronunciation(value: Boolean) = edit { it[Keys.PRONUNCIATION] = value }
    suspend fun setShowExamples(value: Boolean) = edit { it[Keys.EXAMPLES] = value }
    suspend fun setDurationSeconds(value: Int) = edit { it[Keys.DURATION] = value.coerceIn(0, MAX_DURATION_SECONDS) }
    suspend fun setPosition(value: PopupPosition) = edit { it[Keys.POSITION] = value.name }
    suspend fun setTheme(value: PopupTheme) = edit { it[Keys.THEME] = value.name }
    suspend fun setTextSize(value: PopupTextSize) = edit { it[Keys.TEXT_SIZE] = value.name }
    suspend fun setMaxChars(value: Int) = edit {
        it[Keys.MAX_CHARS] = value.coerceIn(ClipboardTextProcessor.MIN_MAX_CHARS, ClipboardTextProcessor.MAX_MAX_CHARS)
    }

    /** Back to the defaults - which includes switching Quick Lookup off. Other Haolei settings are untouched. */
    suspend fun reset() = edit { prefs -> Keys.all.forEach { prefs.remove(it) } }

    private suspend fun edit(block: (androidx.datastore.preferences.core.MutablePreferences) -> Unit) {
        store.edit { block(it) }
    }

    private fun read(p: Preferences): QuickLookupSettings {
        val d = QuickLookupSettings()
        return QuickLookupSettings(
            enabled = p[Keys.ENABLED] ?: d.enabled,
            floating = p[Keys.FLOATING] ?: d.floating,
            onOpen = p.enum(Keys.ON_OPEN, d.onOpen),
            notificationShortcut = p[Keys.NOTIFICATION] ?: d.notificationShortcut,
            showPronunciation = p[Keys.PRONUNCIATION] ?: d.showPronunciation,
            showExamples = p[Keys.EXAMPLES] ?: d.showExamples,
            durationSeconds = (p[Keys.DURATION] ?: d.durationSeconds).coerceIn(0, MAX_DURATION_SECONDS),
            position = p.enum(Keys.POSITION, d.position),
            theme = p.enum(Keys.THEME, d.theme),
            textSize = p.enum(Keys.TEXT_SIZE, d.textSize),
            maxChars = (p[Keys.MAX_CHARS] ?: d.maxChars)
                .coerceIn(ClipboardTextProcessor.MIN_MAX_CHARS, ClipboardTextProcessor.MAX_MAX_CHARS),
        )
    }

    private inline fun <reified E : Enum<E>> Preferences.enum(key: Preferences.Key<String>, default: E): E =
        this[key]?.let { name -> enumValues<E>().firstOrNull { it.name == name } } ?: default

    private companion object {
        const val MAX_DURATION_SECONDS = 120
    }
}
