package org.marareih.haolei.ui

import android.graphics.Bitmap
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.PlaylistAdd
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.SearchBar
import androidx.compose.material3.SearchBarDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import android.graphics.Canvas
import androidx.compose.ui.unit.dp
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.marareih.haolei.data.local.EntryWithMeanings
import org.marareih.haolei.data.local.SearchHistory
import org.marareih.haolei.data.local.WordListSummary
import org.marareih.haolei.data.repository.AppTheme
import org.marareih.haolei.domain.learning.StudySessionState
import org.marareih.haolei.domain.text.DictLang
import org.marareih.haolei.sync.SyncPhase
import org.marareih.haolei.sync.SyncStatus
import org.marareih.haolei.testing.TestData.entry
import org.marareih.haolei.testing.TestData.meaning
import org.marareih.haolei.ui.components.DictionaryRow
import org.marareih.haolei.ui.components.EmptyState
import org.marareih.haolei.ui.components.InfoRow
import org.marareih.haolei.ui.components.SectionHeader
import org.marareih.haolei.ui.components.SettingsActionItem
import org.marareih.haolei.ui.components.SettingsSwitchItem
import org.marareih.haolei.ui.detail.SpeechSupport
import org.marareih.haolei.ui.detail.entrySection
import org.marareih.haolei.ui.learn.LearnPhase
import org.marareih.haolei.ui.learn.LearnUiState
import org.marareih.haolei.ui.learn.Overview
import org.marareih.haolei.ui.learn.Studying
import org.marareih.haolei.ui.model.EntryRowModel
import org.marareih.haolei.ui.navigation.AdaptiveNavigationWrapper
import org.marareih.haolei.ui.navigation.NavigationType
import org.marareih.haolei.ui.search.Dashboard
import org.marareih.haolei.data.model.WordOfTheDay
import org.marareih.haolei.ui.search.HomeContent
import org.marareih.haolei.ui.search.HomeHeader
import org.marareih.haolei.ui.settings.Group
import org.marareih.haolei.ui.settings.Header
import org.marareih.haolei.ui.settings.ThemeSwatches
import org.marareih.haolei.ui.theme.HaoleiTheme
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.io.FileOutputStream

/**
 * Renders the real composables with sample data to PNG files so the design can be reviewed without a device.
 * It does nothing unless `HAOLEI_GALLERY_DIR` is set, so normal test runs write no files:
 *
 *     HAOLEI_GALLERY_DIR=C:/some/folder ./gradlew testDebugUnitTest --tests "*DesignGalleryTest"
 *
 * The words are the same ten-entry sample the app ships; nothing here is Mara data beyond that.
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w411dp-h891dp-420dpi")
class DesignGalleryTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    private val dir: String? = System.getenv("HAOLEI_GALLERY_DIR")

    private val water = EntryWithMeanings(
        entry(8, "water", "ti", pos = "noun"),
        listOf(
            meaning(
                80, 8, "A rôh y leipa, a roh hnei leipa, a pahâna y leipa, hmohrohneipazy châta peimawh kawpa.",
                example = "[\"I want to drink water.\"]", synonyms = "[\"liquid\"]",
            ),
        ),
    )
    private val abc = EntryWithMeanings(entry(1, "A, a", "A, a", pos = "noun"), listOf(meaning(10, 1, "Monguyh hawrawh sâkhana")))
    private val android = EntryWithMeanings(entry(2, "android", "chyhsa pizie", pos = "noun"), listOf(meaning(20, 2, "(pachâ pachhina phôhpa liata) chyhsa pizie hneipa rôbaw.")))
    private val fine = EntryWithMeanings(entry(3, "I am fine", "ei tlâh", pos = "phrase"), listOf(meaning(30, 3, "Na tlâh ma tlâh ei tlâh")))

    private fun shoot(name: String, theme: AppTheme = AppTheme.MIDNIGHT_BLUE, dark: Boolean = true, content: @Composable () -> Unit) {
        assumeTrue("set HAOLEI_GALLERY_DIR to render the gallery", dir != null)
        compose.setContent { HaoleiTheme(darkTheme = dark, dynamicColor = false, appTheme = theme) { content() } }
        compose.waitForIdle()
        val view = compose.activity.window.decorView
        val bitmap = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
        view.draw(Canvas(bitmap))
        File(dir!!).mkdirs()
        FileOutputStream(File(dir, "$name.png")).use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    @Composable
    private fun Shell(route: String, content: @Composable () -> Unit) {
        val nav = rememberNavController()
        AdaptiveNavigationWrapper(nav, NavigationType.BOTTOM_NAVIGATION) {
            NavHost(nav, startDestination = "home") {
                listOf("home", "browse", "learn", "favorites", "settings").forEach { r -> composable(r) { content() } }
            }
        }
    }

    @OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
    @Composable
    private fun HomeScene() = Shell("home") {
        val content = HomeContent(
            wordOfTheDay = WordOfTheDay("2026-11-23", 1, "A, a", "A, a", "noun", "Monguyh hawrawh sâkhana"),
            recentlyViewed = listOf(water, android),
            history = listOf(SearchHistory("water", 1L), SearchHistory("chyh", 2L)),
            entryCount = 10, status = SyncStatus(phase = SyncPhase.FAILED, entryCount = 10),
            dueCards = 3, reviewsToday = 4, dailyGoal = 10, streak = 2,
        )
        Column(Modifier.fillMaxSize()) {
            HomeHeader(entryCount = 10, status = content.status, onStatusClick = {})
            SearchBar(
                query = "", onQueryChange = {}, onSearch = {}, active = false, onActiveChange = {},
                placeholder = { Text("Search English or Mara…") },
                leadingIcon = { Icon(Icons.Default.Search, null) },
                shape = androidx.compose.foundation.shape.RoundedCornerShape(28.dp),
                tonalElevation = 0.dp,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(bottom = 16.dp),
                colors = SearchBarDefaults.colors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.78f)),
                content = {},
            )
            Dashboard(
                content = content, lang = DictLang.EN, favoriteIds = setOf(2),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                onOpenEntry = {}, onOpenWordOfTheDay = {}, onFavorite = {}, onSpeak = { _, _ -> }, onHistoryChip = {},
                onNavigateToLearn = {}, onNavigateToFavorites = {}, onOpenWordHistory = {}, onSyncNow = {},
            )
        }
    }

    @Test fun home_midnight_dark() = shoot("home_midnight_dark") { HomeScene() }
    @Test fun home_midnight_light() = shoot("home_midnight_light", dark = false) { HomeScene() }
    @Test fun home_forest_dark() = shoot("home_forest_dark", AppTheme.FOREST) { HomeScene() }
    @Test fun home_paper_light() = shoot("home_paper_light", AppTheme.PAPER, dark = false) { HomeScene() }

    @Composable
    private fun DetailScene() {
        Column(Modifier.fillMaxSize().statusBarsPadding()) {
            org.marareih.haolei.ui.components.HaoleiTopAppBar(
                title = {},
                navigationIcon = { IconButton(onClick = {}) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") } },
                actions = {
                    IconButton(onClick = {}) { Icon(Icons.Default.FavoriteBorder, "Favorite") }
                    IconButton(onClick = {}) { Icon(Icons.AutoMirrored.Filled.PlaylistAdd, "List") }
                    IconButton(onClick = {}) { Icon(Icons.Default.Share, "Share") }
                },
            )
            LazyColumn(contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                entrySection(water, DictLang.EN, null, SpeechSupport(true, false), { _, _ -> }, {})
            }
        }
    }

    @Test fun detail_midnight_dark() = shoot("detail_midnight_dark") { DetailScene() }
    @Test fun detail_midnight_light() = shoot("detail_midnight_light", dark = false) { DetailScene() }

    @Test fun learn_overview_dark() = shoot("learn_overview_dark") {
        Shell("learn") {
            Column(Modifier.statusBarsPadding()) {
                Overview(
                    LearnUiState(
                        phase = LearnPhase.OVERVIEW, dailyGoal = 10, favoriteCount = 3,
                        stats = org.marareih.haolei.data.repository.LearningStats(dueNow = 3, studied = 10, reviewsToday = 4, currentStreak = 2, longestStreak = 5),
                        lists = listOf(WordListSummary(1, "Daily words", 4, 0), WordListSummary(2, "Church", 12, 0)),
                    ),
                    onStart = {}, onStartList = {},
                )
            }
        }
    }

    @Test fun flashcard_dark() = shoot("flashcard_dark") {
        val cards = listOf(water, abc, android)
        Column(Modifier.statusBarsPadding()) {
            Studying(
                LearnUiState(phase = LearnPhase.STUDYING, session = StudySessionState.start("k", listOf(8, 1, 2), 0L), cards = cards.associateBy { it.entry.id }),
                onAnswer = { _, _ -> }, onLeave = {},
            )
        }
    }

    @Test fun rows_dark() = shoot("rows_dark") {
        Shell("browse") {
            Column(Modifier.statusBarsPadding()) {
                SectionHeader("Results", modifier = Modifier.padding(horizontal = 20.dp))
                listOf(water, abc, android, fine).forEachIndexed { i, e ->
                    DictionaryRow(
                        model = EntryRowModel(e.entry.id, e.entry.englishWord, e.entry.maraWord, e.entry.partOfSpeech, e.meanings.first().definition, DictLang.EN),
                        isFavorite = i == 0, onFavoriteClick = {}, onClick = {}, note = if (i == 2) "Matches the definition" else null,
                    )
                }
            }
        }
    }

    @Test fun settings_dark() = shoot("settings_dark") {
        Shell("settings") {
            Column(Modifier.statusBarsPadding().padding(16.dp), verticalArrangement = Arrangement.spacedBy(20.dp)) {
                Header(SyncPhase.UP_TO_DATE)
                Group("Appearance") {
                    ThemeSwatches(current = AppTheme.MIDNIGHT_BLUE, enabled = true, onSelect = {})
                    SettingsSwitchItem("Reduce motion", "Skip card-flip and heart animations", false, {}, Icons.Default.Search)
                }
                Group("Updates") {
                    InfoRow("Words on this device", "10")
                    InfoRow("Last successful update", "Never")
                    SettingsSwitchItem("Wi-Fi only", "Automatic updates skip mobile data", true, {}, Icons.Default.Share)
                    SettingsActionItem("Privacy", "What stays on this device and what is sent", Icons.Default.Search, {})
                }
            }
        }
    }

    @Test fun empty_dark() = shoot("empty_dark") {
        Shell("favorites") { EmptyState(Icons.Default.FavoriteBorder, "No favorites yet", "Tap the heart on any word to save it here. Favorites stay on your device and work offline.") }
    }

    /** All six themes in both modes, side by side, to judge the family as a whole. */
    @Test fun palettes() = shoot("palettes") {
        Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            AppTheme.entries.filter { it != AppTheme.DYNAMIC }.chunked(3).forEach { row ->
                Row(Modifier.weight(1f).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    row.forEach { theme ->
                        listOf(true, false).forEach { dark ->
                            Box(Modifier.weight(1f).fillMaxSize()) {
                                HaoleiTheme(darkTheme = dark, dynamicColor = false, appTheme = theme) {
                                    Column(Modifier.padding(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                        Text(theme.name.take(7) + if (dark) " dark" else " light", style = MaterialTheme.typography.labelSmall)
                                        org.marareih.haolei.ui.components.WotdHeroCard(
                                            model = EntryRowModel(1, "water", "ti", "noun", null, DictLang.EN),
                                            definition = "A clear liquid.", example = null, isFavorite = false,
                                            onFavoriteClick = {}, onSpeakClick = {}, onClick = {},
                                        )
                                        DictionaryRow(EntryRowModel(2, "android", "chyhsa", "noun", "A robot.", DictLang.EN), false, {}, {})
                                        Box(Modifier.size(1.dp))
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
