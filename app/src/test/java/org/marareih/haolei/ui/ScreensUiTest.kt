package org.marareih.haolei.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.windowsizeclass.WindowWidthSizeClass
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.filter
import androidx.compose.ui.test.isEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.Density
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.marareih.haolei.data.local.EntryWithMeanings
import org.marareih.haolei.data.local.WordListSummary
import org.marareih.haolei.data.repository.AppTheme
import org.marareih.haolei.domain.learning.ReviewGrade
import org.marareih.haolei.domain.learning.StudySessionState
import org.marareih.haolei.domain.text.DictLang
import org.marareih.haolei.sync.SyncPhase
import org.marareih.haolei.sync.SyncStatus
import org.marareih.haolei.testing.TestData.entry
import org.marareih.haolei.testing.TestData.meaning
import org.marareih.haolei.ui.components.DictionaryRow
import org.marareih.haolei.ui.components.EmptyState
import org.marareih.haolei.ui.components.FavoriteButton
import org.marareih.haolei.ui.components.SettingsSwitchItem
import org.marareih.haolei.ui.components.SyncStatusChip
import org.marareih.haolei.ui.components.statusPresentation
import org.marareih.haolei.ui.learn.LearnPhase
import org.marareih.haolei.ui.learn.LearnUiState
import org.marareih.haolei.ui.learn.Overview
import org.marareih.haolei.ui.learn.Studying
import org.marareih.haolei.ui.model.EntryRowModel
import org.marareih.haolei.ui.navigation.AdaptiveNavigationWrapper
import org.marareih.haolei.ui.navigation.NavigationType
import org.marareih.haolei.ui.navigation.navigationTypeFor
import org.marareih.haolei.ui.theme.HaoleiTheme
import org.robolectric.annotation.Config
import kotlin.math.max
import kotlin.math.min

private fun card(id: Int) = EntryWithMeanings(entry(id, "word$id", "mara$id"), listOf(meaning(id * 10, id, "definition $id")))

private fun studyingState(session: StudySessionState, cards: List<EntryWithMeanings>) =
    LearnUiState(phase = LearnPhase.STUDYING, session = session, cards = cards.associateBy { it.entry.id })

/** Flashcards: the screen the two critical bugs lived in, exercised through the real composables. */
@RunWith(AndroidJUnit4::class)
class FlashcardUiTest {
    @get:Rule val compose = createComposeRule()

    private val cards = listOf(card(1), card(2), card(3))

    @Test fun `shows the question and reveals answer buttons`() {
        val state = studyingState(StudySessionState.start("k", listOf(1, 2, 3), 0L), cards)
        compose.setContent { HaoleiTheme(dynamicColor = false) { Studying(state, onAnswer = { _, _ -> }, onLeave = {}) } }
        compose.onNodeWithText("Card 1 of 3").assertIsDisplayed()
        compose.onNodeWithText("word1").assertIsDisplayed()
        compose.onAllNodesWithText("Got it").assertCountEquals(0)         // nothing to grade before looking at the answer
        compose.onNodeWithText("Show answer").performClick()
        compose.onNodeWithText("Got it").assertIsDisplayed()
        compose.onNodeWithText("Missed it").assertIsDisplayed()
        compose.onNodeWithText("mara1").assertIsDisplayed()
    }

    @Test fun `the card announces whether the answer is shown`() {
        val state = studyingState(StudySessionState.start("k", listOf(1, 2, 3), 0L), cards)
        compose.setContent { HaoleiTheme(dynamicColor = false) { Studying(state, onAnswer = { _, _ -> }, onLeave = {}) } }
        compose.onNode(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "Question shown")).assertExists()
        compose.onNodeWithText("Show answer").performClick()
        compose.onNode(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "Answer shown")).assertExists()
    }

    @Test fun `pressing an answer twice is counted once`() {
        val answers = mutableListOf<Pair<Int, ReviewGrade>>()
        val state = studyingState(StudySessionState.start("k", listOf(1, 2, 3), 0L), cards)
        compose.setContent { HaoleiTheme(dynamicColor = false) { Studying(state, onAnswer = { id, g -> answers += id to g }, onLeave = {}) } }
        compose.onNodeWithText("Show answer").performClick()
        compose.onNodeWithText("Got it").performClick()
        compose.onNodeWithText("Got it").performClick()   // state was not advanced here, so the button is still on screen
        assertEquals(listOf(1 to ReviewGrade.GOT_IT), answers)
    }

    @Test fun `missed it reports a miss for the card on screen`() {
        val answers = mutableListOf<Pair<Int, ReviewGrade>>()
        val state = studyingState(StudySessionState.start("k", listOf(2, 1, 3), 0L), cards)
        compose.setContent { HaoleiTheme(dynamicColor = false) { Studying(state, onAnswer = { id, g -> answers += id to g }, onLeave = {}) } }
        compose.onNodeWithText("Show answer").performClick()
        compose.onNodeWithText("Missed it").performClick()
        assertEquals(listOf(2 to ReviewGrade.MISSED), answers)
    }

    @Test fun `the next card starts unflipped and the total never changes`() {
        var state by mutableStateOf(studyingState(StudySessionState.start("k", listOf(1, 2, 3), 0L), cards))
        compose.setContent {
            HaoleiTheme(dynamicColor = false) {
                Studying(state, onAnswer = { id, g -> state = state.copy(session = state.session!!.answer(id, g)) }, onLeave = {})
            }
        }
        compose.onNodeWithText("Show answer").performClick()
        compose.onNodeWithText("Got it").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("Card 2 of 3").assertIsDisplayed()          // advanced by exactly one; still 3 cards
        compose.onNodeWithText("Show answer").assertIsDisplayed()          // the flipped state did not leak to card 2
        compose.onNodeWithText("word2").assertIsDisplayed()
    }

    @Test fun `ending the session is one tap away and labelled`() {
        var left = 0
        val state = studyingState(StudySessionState.start("k", listOf(1), 0L), cards)
        compose.setContent { HaoleiTheme(dynamicColor = false) { Studying(state, onAnswer = { _, _ -> }, onLeave = { left++ }) } }
        compose.onNodeWithContentDescription("End session").performClick()
        assertEquals(1, left)
    }

    @Test fun `large system text still shows the controls`() {
        val state = studyingState(StudySessionState.start("k", listOf(1, 2, 3), 0L), cards)
        compose.setContent {
            CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, fontScale = 2f)) {
                HaoleiTheme(dynamicColor = false) { Studying(state, onAnswer = { _, _ -> }, onLeave = {}) }
            }
        }
        compose.onNodeWithText("Show answer").assertIsDisplayed()
        compose.onNodeWithText("Card 1 of 3").assertIsDisplayed()
    }
}

// The overview scrolls; a tall window keeps every section on screen so display can be asserted directly.
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "w411dp-h1600dp")
class LearnOverviewUiTest {
    @get:Rule val compose = createComposeRule()

    @Test fun `lists appear as study options and empty ones cannot be started`() {
        val started = mutableListOf<Long>()
        val state = LearnUiState(
            phase = LearnPhase.OVERVIEW,
            lists = listOf(WordListSummary(1, "Food", 3, 0), WordListSummary(2, "Empty", 0, 0)),
        )
        compose.setContent { HaoleiTheme(dynamicColor = false) { Overview(state, onStart = {}, onStartList = { started += it }) } }
        compose.onNodeWithText("Your lists").assertIsDisplayed()
        compose.onNodeWithText("Food").assertIsDisplayed()
        compose.onNodeWithText("3 words").assertIsDisplayed()
        compose.onNodeWithText("0 words").assertIsDisplayed()
        // Favorites has none saved and "Empty" has no words: exactly one "Practise" button can be pressed.
        val enabled = compose.onAllNodesWithText("Practise").filter(isEnabled())
        enabled.assertCountEquals(1)
        enabled[0].performClick()
        assertEquals(listOf(1L), started)
    }

    @Test fun `with no lists the section is not shown`() {
        compose.setContent { HaoleiTheme(dynamicColor = false) { Overview(LearnUiState(phase = LearnPhase.OVERVIEW), onStart = {}, onStartList = {}) } }
        compose.onAllNodesWithText("Your lists").assertCountEquals(0)
    }
}

@RunWith(AndroidJUnit4::class)
class ComponentsUiTest {
    @get:Rule val compose = createComposeRule()

    private val row = EntryRowModel(1, "water", "ti", "noun", "Clear liquid", DictLang.EN)

    @Test fun `the heart names its word and toggles`() {
        var favorite by mutableStateOf(false)
        compose.setContent { HaoleiTheme(dynamicColor = false) { FavoriteButton(favorite, "water", onToggle = { favorite = !favorite }) } }
        compose.onNodeWithContentDescription("Add water to favorites").performClick()
        compose.onNodeWithContentDescription("Remove water from favorites").assertIsDisplayed()
    }

    @Test fun `a result row shows its content and reports taps`() {
        var opened = 0; var hearts = 0; var longs = 0
        compose.setContent {
            HaoleiTheme(dynamicColor = false) {
                DictionaryRow(row, isFavorite = false, onFavoriteClick = { hearts++ }, onClick = { opened++ }, onLongClick = { longs++ })
            }
        }
        compose.onNodeWithText("water").assertIsDisplayed()
        compose.onNodeWithText("ti").assertIsDisplayed()
        compose.onNodeWithText("water").performClick()
        compose.onNodeWithContentDescription("Add water to favorites").performClick()
        compose.onNodeWithText("water").performTouchInput { longClick() }
        assertEquals(Triple(1, 1, 1), Triple(opened, hearts, longs))
    }

    @Test fun `an empty state explains itself and offers its action`() {
        var pressed = 0
        compose.setContent {
            HaoleiTheme(dynamicColor = false) {
                EmptyState(
                    icon = androidx.compose.material.icons.Icons.Default.Favorite,
                    title = "No lists yet", message = "Create one to start.",
                    action = { androidx.compose.material3.Button(onClick = { pressed++ }) { Text("Create a list") } },
                )
            }
        }
        compose.onNodeWithText("No lists yet").assertIsDisplayed()
        compose.onNodeWithText("Create one to start.").assertIsDisplayed()
        compose.onNodeWithText("Create a list").performClick()
        assertEquals(1, pressed)
    }

    @Test fun `the status chip says what is true about connectivity`() {
        val status = SyncStatus(phase = SyncPhase.OFFLINE, entryCount = 10)
        compose.setContent { HaoleiTheme(dynamicColor = false) { SyncStatusChip(status) } }
        compose.onNodeWithText(statusPresentation(status).second).assertIsDisplayed()
    }

    @Test fun `a settings switch reports the new value`() {
        val values = mutableListOf<Boolean>()
        compose.setContent { HaoleiTheme(dynamicColor = false) { SettingsSwitchItem("Wi-Fi only", "Skip mobile data", checked = false, onCheckedChange = { values += it }) } }
        compose.onNodeWithText("Wi-Fi only").performClick()
        assertEquals(listOf(true), values)
    }

    @Test fun `rows stay usable at twice the system font size`() {
        compose.setContent {
            CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, fontScale = 2f)) {
                HaoleiTheme(dynamicColor = false) { DictionaryRow(row, isFavorite = true, onFavoriteClick = {}, onClick = {}) }
            }
        }
        compose.onNodeWithText("water").assertIsDisplayed()
        compose.onNodeWithContentDescription("Remove water from favorites").assertIsDisplayed()
    }

    @Test fun `a disabled control is reported as disabled`() {
        compose.setContent { HaoleiTheme(dynamicColor = false) { androidx.compose.material3.Button(onClick = {}, enabled = false) { Text("Practise") } } }
        compose.onNodeWithText("Practise").assertIsNotEnabled()
    }
}

/** The three navigation layouts, driven through the real navigation wrapper. */
@RunWith(AndroidJUnit4::class)
class AdaptiveNavigationUiTest {
    @get:Rule val compose = createComposeRule()

    @Composable
    private fun Host(type: NavigationType) {
        val nav = rememberNavController()
        HaoleiTheme(dynamicColor = false) {
            AdaptiveNavigationWrapper(nav, type) {
                NavHost(nav, startDestination = "home") {
                    listOf("home", "browse", "learn", "favorites", "settings").forEach { route -> composable(route) { Text("page:$route") } }
                }
            }
        }
    }

    private fun everyDestinationOpens(type: NavigationType) {
        compose.setContent { Host(type) }
        compose.onNodeWithText("page:home").assertIsDisplayed()
        for (label in listOf("Browse", "Learn", "Favorites", "Settings", "Home")) {
            compose.onNodeWithText(label).performClick()
            compose.waitForIdle()
            compose.onNodeWithText("page:${label.lowercase()}").assertIsDisplayed()
        }
    }

    @Test fun `phones navigate with a bottom bar`() = everyDestinationOpens(NavigationType.BOTTOM_NAVIGATION)
    @Test fun `tablets navigate with a rail`() = everyDestinationOpens(NavigationType.NAVIGATION_RAIL)
    @Test fun `large tablets navigate with a drawer`() = everyDestinationOpens(NavigationType.PERMANENT_DRAWER)

    @Test fun `only the drawer carries the app name`() {
        compose.setContent { Host(NavigationType.PERMANENT_DRAWER) }
        compose.onNodeWithText("Haolei").assertIsDisplayed()
    }

    @Test fun `window width picks the layout`() {
        assertEquals(NavigationType.BOTTOM_NAVIGATION, navigationTypeFor(WindowWidthSizeClass.Compact))
        assertEquals(NavigationType.NAVIGATION_RAIL, navigationTypeFor(WindowWidthSizeClass.Medium))
        assertEquals(NavigationType.PERMANENT_DRAWER, navigationTypeFor(WindowWidthSizeClass.Expanded))
    }
}

/** Light and dark appearance, and whether text is readable on the colours it sits on. */
@RunWith(AndroidJUnit4::class)
class ThemeUiTest {
    @get:Rule val compose = createComposeRule()

    private fun contrast(a: Color, b: Color): Double {
        val hi = max(a.luminance(), b.luminance()).toDouble(); val lo = min(a.luminance(), b.luminance()).toDouble()
        return (hi + 0.05) / (lo + 0.05)
    }

    private class Sample(val theme: AppTheme, val dark: Boolean, val scheme: androidx.compose.material3.ColorScheme, val art: org.marareih.haolei.ui.theme.HaoleiArt)

    /** Renders every theme in both modes in one composition (a compose rule can only be set up once per test). */
    private fun allSchemes(): List<Sample> {
        val captured = mutableListOf<Sample>()
        compose.setContent {
            Column {
                for (theme in AppTheme.entries) for (dark in listOf(false, true)) {
                    HaoleiTheme(darkTheme = dark, dynamicColor = false, appTheme = theme) {
                        val scheme = MaterialTheme.colorScheme
                        val art = org.marareih.haolei.ui.theme.LocalHaoleiArt.current
                        androidx.compose.runtime.SideEffect { captured += Sample(theme, dark, scheme, art) }
                    }
                }
            }
        }
        compose.waitForIdle()
        return captured
    }

    @Test fun `dark themes are dark and light themes are light`() {
        val schemes = allSchemes()
        assertEquals(AppTheme.entries.size * 2, schemes.size)
        for (s in schemes) {
            if (s.dark) assertTrue("${s.theme} dark is not dark", s.scheme.background.luminance() < 0.2f)
            else assertTrue("${s.theme} light is not light", s.scheme.background.luminance() > 0.5f)
        }
    }

    @Test fun `text pairs are readable in every theme`() {
        val failures = mutableListOf<String>()
        for (x in allSchemes()) {
            val s = x.scheme
            val pairs = mapOf(
                "onBackground/background" to (s.onBackground to s.background),
                "onSurface/surface" to (s.onSurface to s.surface),
                "onSurfaceVariant/surface" to (s.onSurfaceVariant to s.surface),
                "onPrimary/primary" to (s.onPrimary to s.primary),
                "onPrimaryContainer/primaryContainer" to (s.onPrimaryContainer to s.primaryContainer),
                "onSecondaryContainer/secondaryContainer" to (s.onSecondaryContainer to s.secondaryContainer),
                "onTertiaryContainer/tertiaryContainer" to (s.onTertiaryContainer to s.tertiaryContainer),
                "onError/error" to (s.onError to s.error),
                "onErrorContainer/errorContainer" to (s.onErrorContainer to s.errorContainer),
                "primary/surface" to (s.primary to s.surface),
                "secondary/surface" to (s.secondary to s.surface),
                "tertiary/surface" to (s.tertiary to s.surface),
            )
            for ((name, colors) in pairs) {
                val ratio = contrast(colors.first, colors.second)
                if (ratio < 4.5) failures += "${x.theme} ${if (x.dark) "dark" else "light"} $name = ${"%.2f".format(ratio)}"
            }
        }
        assertTrue("Below 4.5:1 (WCAG AA for normal text):" + "\n" + failures.joinToString("\n"), failures.isEmpty())
    }

    /** The cards are translucent: what matters is the text on the blend of card and backdrop, at its worst point. */
    @Test fun `text is readable on glass cards over the whole backdrop`() {
        val failures = mutableListOf<String>()
        for (x in allSchemes()) {
            val s = x.scheme
            for ((where, backdrop) in listOf("top" to x.art.top, "middle" to x.art.middle, "bottom" to x.art.bottom)) {
                val glass = org.marareih.haolei.ui.components.glassEffectiveColor(s, x.dark, backdrop)
                val pairs = mapOf(
                    "onSurface" to s.onSurface, "onSurfaceVariant" to s.onSurfaceVariant,
                    "primary" to s.primary, "tertiary" to s.tertiary, "secondary" to s.secondary,
                )
                for ((name, fg) in pairs) {
                    val ratio = contrast(fg, glass)
                    if (ratio < 4.5) failures += "${x.theme} ${if (x.dark) "dark" else "light"} $name on glass@$where = ${"%.2f".format(ratio)}"
                }
            }
            // And plain text on the bare backdrop (headers, labels outside any card).
            for ((where, backdrop) in listOf("top" to x.art.top, "middle" to x.art.middle, "bottom" to x.art.bottom)) {
                for ((name, fg) in mapOf("onBackground" to s.onBackground, "onSurfaceVariant" to s.onSurfaceVariant, "primary" to s.primary)) {
                    val ratio = contrast(fg, backdrop)
                    if (ratio < 4.5) failures += "${x.theme} ${if (x.dark) "dark" else "light"} $name on backdrop@$where = ${"%.2f".format(ratio)}"
                }
            }
        }
        assertTrue("Below 4.5:1:" + "\n" + failures.joinToString("\n"), failures.isEmpty())
    }
}

@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "w360dp-h640dp")
class SmallPhoneUiTest {
    @get:Rule val compose = createComposeRule()

    @Test fun `a long headword wraps instead of pushing controls off screen`() {
        val long = EntryRowModel(1, "internationalisation and localisation", "tirnaw chi ngaw ei", "noun", "A very long teaser that goes on", DictLang.EN)
        compose.setContent { HaoleiTheme(dynamicColor = false) { Column { DictionaryRow(long, isFavorite = false, onFavoriteClick = {}, onClick = {}) } } }
        compose.onNodeWithContentDescription("Add internationalisation and localisation to favorites").assertIsDisplayed()
        compose.onNodeWithContentDescription("Add internationalisation and localisation to favorites").assertIsEnabled()
    }
}
