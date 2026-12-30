package org.marareih.haolei.data.repository

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton

/** The one DataStore for the whole app. A second instance on the same file would throw, so other preference classes share this. */
internal val Context.dataStore: DataStore<Preferences> by preferencesDataStore(name = "user_preferences")

enum class AppTheme { MIDNIGHT_BLUE, ABYSS, SLATE, FOREST, PAPER, ARCTIC, DYNAMIC }

enum class ThemeMode { SYSTEM, LIGHT, DARK }

enum class SearchDirection { EN_MRH, MRH_EN }

enum class LayoutDensity { COMPACT, DEFAULT, COMFORTABLE }

/**
 * Local-only user preferences (DataStore). Preferences never leave the device; if account sync is ever added they
 * would be a separate, opt-in set of keys.
 *
 * Every flow tolerates a missing or unrecognised stored value by falling back to its default, so a preference file
 * written by a newer or older build can never crash the app.
 */
@Singleton
class UserPreferencesRepository @Inject constructor(
    @ApplicationContext private val context: Context,
) {
    private object Keys {
        val THEME = stringPreferencesKey("theme")
        val THEME_MODE = stringPreferencesKey("theme_mode")
        val DYNAMIC_COLOR = booleanPreferencesKey("dynamic_color")
        val DENSITY = stringPreferencesKey("density")
        val FONT_SIZE = floatPreferencesKey("font_size")
        val LINE_SPACING = floatPreferencesKey("line_spacing")
        val SEARCH_SORT = stringPreferencesKey("search_sort")
        val SEARCH_DIRECTION = stringPreferencesKey("search_direction")
        val AUTO_SYNC = booleanPreferencesKey("auto_sync")
        val WIFI_ONLY = booleanPreferencesKey("wifi_only")
        val NOTIFY_ON_UPDATES = booleanPreferencesKey("notify_on_updates")
        val RESUME_SESSION = booleanPreferencesKey("resume_session")
        val LAST_ROUTE = stringPreferencesKey("last_route")
        val LAST_SEARCH_QUERY = stringPreferencesKey("last_search_query")
        val LAST_BROWSE_LETTER = stringPreferencesKey("last_browse_letter")
        val DAILY_GOAL = intPreferencesKey("daily_goal")
        val NEW_WORDS_PER_SESSION = intPreferencesKey("new_words_per_session")
        val REVIEW_REMINDER = booleanPreferencesKey("review_reminder")
        val REVIEW_REMINDER_HOUR = intPreferencesKey("review_reminder_hour")
        val SPEECH_RATE = floatPreferencesKey("speech_rate")
        /** Name of the chosen English text-to-speech voice. Device-specific, so never part of a backup. */
        val ENGLISH_VOICE = stringPreferencesKey("english_voice")
        val REDUCE_MOTION = booleanPreferencesKey("reduce_motion")
    }

    private val data: Flow<Preferences> = context.dataStore.data.catch { e ->
        if (e is IOException) emit(emptyPreferences()) else throw e
    }

    private fun <T> pref(read: (Preferences) -> T): Flow<T> = data.map(read).distinctUntilChanged()

    private suspend fun edit(block: (androidx.datastore.preferences.core.MutablePreferences) -> Unit) {
        context.dataStore.edit { block(it) }
    }

    private inline fun <reified E : Enum<E>> Preferences.enum(key: Preferences.Key<String>, default: E): E =
        this[key]?.let { name -> enumValues<E>().firstOrNull { it.name == name } } ?: default

    // ---- appearance ----
    val themeFlow: Flow<AppTheme> = pref { it.enum(Keys.THEME, AppTheme.MIDNIGHT_BLUE) }
    val themeModeFlow: Flow<ThemeMode> = pref { it.enum(Keys.THEME_MODE, ThemeMode.SYSTEM) }
    val dynamicColorFlow: Flow<Boolean> = pref { it[Keys.DYNAMIC_COLOR] ?: false }
    val densityFlow: Flow<LayoutDensity> = pref { it.enum(Keys.DENSITY, LayoutDensity.DEFAULT) }
    val fontSizeFlow: Flow<Float> = pref { it[Keys.FONT_SIZE] ?: 15f }
    val lineSpacingFlow: Flow<Float> = pref { it[Keys.LINE_SPACING] ?: 1.4f }
    val reduceMotionFlow: Flow<Boolean> = pref { it[Keys.REDUCE_MOTION] ?: false }

    // ---- dictionary ----
    val searchSortFlow: Flow<String> = pref { it[Keys.SEARCH_SORT] ?: "RELEVANCE" }
    val searchDirectionFlow: Flow<SearchDirection> = pref { it.enum(Keys.SEARCH_DIRECTION, SearchDirection.EN_MRH) }
    val resumeSessionFlow: Flow<Boolean> = pref { it[Keys.RESUME_SESSION] ?: true }
    val lastRouteFlow: Flow<String?> = pref { it[Keys.LAST_ROUTE] }
    val lastSearchQueryFlow: Flow<String> = pref { it[Keys.LAST_SEARCH_QUERY] ?: "" }
    val lastBrowseLetterFlow: Flow<String> = pref { it[Keys.LAST_BROWSE_LETTER] ?: "A" }

    // ---- sync ----
    val autoSyncFlow: Flow<Boolean> = pref { it[Keys.AUTO_SYNC] ?: true }
    val wifiOnlyFlow: Flow<Boolean> = pref { it[Keys.WIFI_ONLY] ?: true }
    val notifyOnUpdatesFlow: Flow<Boolean> = pref { it[Keys.NOTIFY_ON_UPDATES] ?: false }

    // ---- learning ----
    val dailyGoalFlow: Flow<Int> = pref { (it[Keys.DAILY_GOAL] ?: DEFAULT_DAILY_GOAL).coerceIn(1, 200) }
    val newWordsPerSessionFlow: Flow<Int> = pref { (it[Keys.NEW_WORDS_PER_SESSION] ?: DEFAULT_NEW_WORDS).coerceIn(0, 50) }
    val reviewReminderFlow: Flow<Boolean> = pref { it[Keys.REVIEW_REMINDER] ?: false }
    val reviewReminderHourFlow: Flow<Int> = pref { (it[Keys.REVIEW_REMINDER_HOUR] ?: 19).coerceIn(0, 23) }

    // ---- speech ----
    val speechRateFlow: Flow<Float> = pref { (it[Keys.SPEECH_RATE] ?: 1f).coerceIn(0.5f, 2f) }
    /** Null = let the engine pick (the default). */
    val englishVoiceFlow: Flow<String?> = pref { it[Keys.ENGLISH_VOICE] }

    suspend fun updateTheme(theme: AppTheme) = edit { it[Keys.THEME] = theme.name }
    suspend fun updateThemeMode(mode: ThemeMode) = edit { it[Keys.THEME_MODE] = mode.name }
    suspend fun updateDynamicColor(enabled: Boolean) = edit { it[Keys.DYNAMIC_COLOR] = enabled }
    suspend fun updateDensity(density: LayoutDensity) = edit { it[Keys.DENSITY] = density.name }
    suspend fun updateFontSize(size: Float) = edit { it[Keys.FONT_SIZE] = size }
    suspend fun updateLineSpacing(spacing: Float) = edit { it[Keys.LINE_SPACING] = spacing }
    suspend fun updateReduceMotion(enabled: Boolean) = edit { it[Keys.REDUCE_MOTION] = enabled }
    suspend fun updateSearchSort(sort: String) = edit { it[Keys.SEARCH_SORT] = sort }
    suspend fun updateSearchDirection(direction: SearchDirection) = edit { it[Keys.SEARCH_DIRECTION] = direction.name }
    suspend fun updateAutoSync(enabled: Boolean) = edit { it[Keys.AUTO_SYNC] = enabled }
    suspend fun updateWifiOnly(enabled: Boolean) = edit { it[Keys.WIFI_ONLY] = enabled }
    suspend fun updateNotifyOnUpdates(enabled: Boolean) = edit { it[Keys.NOTIFY_ON_UPDATES] = enabled }
    suspend fun updateResumeSession(enabled: Boolean) = edit { it[Keys.RESUME_SESSION] = enabled }
    suspend fun updateLastSearchQuery(query: String) = edit { it[Keys.LAST_SEARCH_QUERY] = query }
    suspend fun updateLastBrowseLetter(letter: String) = edit { it[Keys.LAST_BROWSE_LETTER] = letter }
    suspend fun updateDailyGoal(cards: Int) = edit { it[Keys.DAILY_GOAL] = cards.coerceIn(1, 200) }
    suspend fun updateNewWordsPerSession(count: Int) = edit { it[Keys.NEW_WORDS_PER_SESSION] = count.coerceIn(0, 50) }
    suspend fun updateReviewReminder(enabled: Boolean) = edit { it[Keys.REVIEW_REMINDER] = enabled }
    suspend fun updateReviewReminderHour(hour: Int) = edit { it[Keys.REVIEW_REMINDER_HOUR] = hour.coerceIn(0, 23) }
    suspend fun updateSpeechRate(rate: Float) = edit { it[Keys.SPEECH_RATE] = rate.coerceIn(0.5f, 2f) }

    suspend fun updateEnglishVoice(name: String?) = edit { if (name == null) it.remove(Keys.ENGLISH_VOICE) else it[Keys.ENGLISH_VOICE] = name }

    suspend fun updateLastRoute(route: String?) = edit {
        if (route != null) it[Keys.LAST_ROUTE] = route else it.remove(Keys.LAST_ROUTE)
    }

    /** The preferences worth carrying to another phone. Sync/notification settings are device-specific and excluded. */
    suspend fun exportPortable(): PortablePreferences = data.first().let { p ->
        PortablePreferences(
            theme = p[Keys.THEME],
            themeMode = p[Keys.THEME_MODE],
            dynamicColor = p[Keys.DYNAMIC_COLOR],
            density = p[Keys.DENSITY],
            fontSize = p[Keys.FONT_SIZE],
            lineSpacing = p[Keys.LINE_SPACING],
            searchDirection = p[Keys.SEARCH_DIRECTION],
            dailyGoal = p[Keys.DAILY_GOAL],
            newWordsPerSession = p[Keys.NEW_WORDS_PER_SESSION],
        )
    }

    /** Unknown or out-of-range values from an imported file are ignored, never stored. */
    suspend fun importPortable(prefs: PortablePreferences) = edit { e ->
        prefs.theme?.takeIf { v -> AppTheme.entries.any { it.name == v } }?.let { e[Keys.THEME] = it }
        prefs.themeMode?.takeIf { v -> ThemeMode.entries.any { it.name == v } }?.let { e[Keys.THEME_MODE] = it }
        prefs.dynamicColor?.let { e[Keys.DYNAMIC_COLOR] = it }
        prefs.density?.takeIf { v -> LayoutDensity.entries.any { it.name == v } }?.let { e[Keys.DENSITY] = it }
        prefs.fontSize?.takeIf { it in 12f..24f }?.let { e[Keys.FONT_SIZE] = it }
        prefs.lineSpacing?.takeIf { it in 1f..2f }?.let { e[Keys.LINE_SPACING] = it }
        prefs.searchDirection?.takeIf { v -> SearchDirection.entries.any { it.name == v } }?.let { e[Keys.SEARCH_DIRECTION] = it }
        prefs.dailyGoal?.takeIf { it in 1..200 }?.let { e[Keys.DAILY_GOAL] = it }
        prefs.newWordsPerSession?.takeIf { it in 0..50 }?.let { e[Keys.NEW_WORDS_PER_SESSION] = it }
    }

    companion object {
        const val DEFAULT_DAILY_GOAL = 10
        const val DEFAULT_NEW_WORDS = 15
    }
}

@kotlinx.serialization.Serializable
data class PortablePreferences(
    val theme: String? = null,
    val themeMode: String? = null,
    val dynamicColor: Boolean? = null,
    val density: String? = null,
    val fontSize: Float? = null,
    val lineSpacing: Float? = null,
    val searchDirection: String? = null,
    val dailyGoal: Int? = null,
    val newWordsPerSession: Int? = null,
)
