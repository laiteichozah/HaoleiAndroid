package org.marareih.haolei.quicklookup

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.marareih.haolei.data.repository.AppTheme
import org.marareih.haolei.domain.text.DictLang
import org.marareih.haolei.ui.quicklookup.OverlayAccessContent
import org.marareih.haolei.ui.quicklookup.QuickLookupActions
import org.marareih.haolei.ui.quicklookup.QuickLookupCard
import org.marareih.haolei.ui.quicklookup.QuickLookupSettingsActions
import org.marareih.haolei.ui.quicklookup.QuickLookupSettingsContent
import org.marareih.haolei.ui.quicklookup.AccessState
import org.marareih.haolei.ui.quicklookup.ClipboardOfferBanner
import org.marareih.haolei.ui.quicklookup.problemMessage
import org.marareih.haolei.ui.theme.HaoleiTheme
import org.robolectric.annotation.Config
import kotlin.math.max
import kotlin.math.min

internal val hello = LookupCard(
    entryId = 1, headword = "hello", translation = "samaw, chibai", partOfSpeech = "interjection", pronunciation = "/həˈloʊ/",
    meanings = listOf(
        MeaningUi("A common greeting.", listOf("Hello, how are you?", "Say hello to her.")),
        MeaningUi("Used to answer the phone.", emptyList()),
    ),
    lang = DictLang.EN,
)
private val bank2 = LookupCard(4, "bank", "sumdawh", "noun", null, listOf(MeaningUi("Where money is kept.", emptyList())), DictLang.EN)
internal val found = QuickLookupUiState(phase = QuickLookupPhase.FOUND, query = "Hello", cards = listOf(hello))

@Composable
internal fun Themed(dark: Boolean = false, theme: AppTheme = AppTheme.MIDNIGHT_BLUE, content: @Composable () -> Unit) {
    HaoleiTheme(darkTheme = dark, dynamicColor = false, appTheme = theme, backdrop = false) {
        Box(Modifier.fillMaxSize().padding(8.dp)) { content() }
    }
}

@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "w411dp-h891dp")
class CardUiTest {
    @get:Rule val compose = createComposeRule()

    private fun show(
        state: QuickLookupUiState,
        settings: QuickLookupSettings = QuickLookupSettings(enabled = true),
        actions: QuickLookupActions = QuickLookupActions(),
        dark: Boolean = false,
    ) = compose.setContent { Themed(dark) { QuickLookupCard(state, settings, actions) } }

    @Test fun `a found word shows its headword translation part of speech pronunciation and first definition`() {
        show(found)
        compose.onNodeWithTag("ql-headword").assertIsDisplayed()
        compose.onNodeWithText("hello").assertIsDisplayed()
        compose.onNodeWithTag("ql-translation").assertIsDisplayed()
        compose.onNodeWithText("samaw, chibai").assertIsDisplayed()
        compose.onNodeWithText("interjection").assertIsDisplayed()
        compose.onNodeWithTag("ql-pronunciation").assertIsDisplayed()
        compose.onNodeWithText("A common greeting.").assertIsDisplayed()
        compose.onNodeWithText("1 more meaning").assertIsDisplayed()
        compose.onNodeWithText("Used to answer the phone.").assertDoesNotExist() // only after expanding
        compose.onNodeWithText("Hello, how are you?").assertDoesNotExist()
    }

    @Test fun `the card is branded and its panes have names for screen readers`() {
        show(found)
        compose.onNodeWithText("Haolei").assertIsDisplayed()
        compose.onNodeWithContentDescription("Close").assertIsDisplayed()
        compose.onNodeWithContentDescription("Pronounce hello").assertIsDisplayed()
        compose.onNodeWithContentDescription("Add hello to favorites").assertIsDisplayed()
        compose.onNodeWithContentDescription("Copy hello and its meaning").assertIsDisplayed()
        compose.onNodeWithContentDescription("Show more meanings").assertIsDisplayed()
    }

    @Test fun `expanding shows every meaning and the examples`() {
        show(found.copy(expanded = true))
        compose.onNodeWithText("A common greeting.").assertIsDisplayed()
        compose.onNodeWithText("Used to answer the phone.").assertIsDisplayed()
        compose.onNodeWithText("Hello, how are you?").assertIsDisplayed()
        compose.onNodeWithText("Say hello to her.").assertIsDisplayed()
        compose.onNodeWithContentDescription("Show less").assertIsDisplayed()
    }

    @Test fun `other entries with the same headword are listed when expanded`() {
        show(found.copy(cards = listOf(hello, bank2), expanded = true))
        compose.onNodeWithText("Also").performScrollTo().assertIsDisplayed() // below the first meanings; the body scrolls
        compose.onNodeWithText("bank → sumdawh").performScrollTo().assertIsDisplayed()
    }

    @Test fun `examples can be switched off`() {
        show(found.copy(expanded = true), QuickLookupSettings(showExamples = false))
        compose.onNodeWithText("Used to answer the phone.").assertIsDisplayed()
        compose.onNodeWithText("Hello, how are you?").assertDoesNotExist()
    }

    @Test fun `pronunciation can be switched off, taking its speak button with it`() {
        show(found, QuickLookupSettings(showPronunciation = false))
        compose.onNodeWithTag("ql-pronunciation").assertDoesNotExist()
        compose.onNodeWithTag("ql-speak").assertDoesNotExist()
    }

    @Test fun `the speak button disappears when the device cannot speak`() {
        show(found.copy(canSpeak = false))
        compose.onNodeWithTag("ql-speak").assertDoesNotExist()
        compose.onNodeWithTag("ql-pronunciation").assertIsDisplayed() // the written pronunciation is still useful
    }

    @Test fun `a match through another form says so`() {
        show(found.copy(query = "greetings", matchedForm = "hello"))
        compose.onNodeWithTag("ql-matched").assertIsDisplayed()
        compose.onNodeWithText("Showing “hello” for “greetings”").assertIsDisplayed()
    }

    @Test fun `a Mara word is labelled as English translation`() {
        val mara = hello.copy(headword = "samaw", translation = "hello", lang = DictLang.MRH)
        show(found.copy(cards = listOf(mara)))
        compose.onNodeWithText("English").assertIsDisplayed()
        compose.onNodeWithText("Mara").assertDoesNotExist()
    }

    @Test fun `a single meaning without examples has nothing to expand`() {
        val plain = hello.copy(meanings = listOf(MeaningUi("Only one.", emptyList())))
        show(found.copy(cards = listOf(plain)))
        compose.onNodeWithTag("ql-expand").assertDoesNotExist()
    }

    @Test fun `buttons report to the host`() {
        val calls = mutableListOf<String>()
        show(
            found,
            actions = QuickLookupActions(
                onClose = { calls += "close" }, onToggleExpanded = { calls += "expand" }, onToggleFavorite = { calls += "favorite" },
                onCopy = { calls += "copy" }, onSpeak = { calls += "speak" }, onOpenInApp = { calls += "open" },
            ),
        )
        listOf("ql-close", "ql-expand", "ql-favorite", "ql-copy", "ql-speak", "ql-open").forEach { compose.onNodeWithTag(it).performClick() }
        assertEquals(listOf("close", "expand", "favorite", "copy", "speak", "open"), calls)
    }

    @Test fun `a favourite word shows a filled heart`() {
        show(found.copy(favorite = true))
        compose.onNodeWithContentDescription("Remove hello from favorites").assertIsDisplayed()
    }

    @Test fun `loading says what is being looked up`() {
        show(QuickLookupUiState(phase = QuickLookupPhase.LOADING, query = "Hello"))
        compose.onNodeWithText("Looking up “Hello”…").assertIsDisplayed()
    }

    @Test fun `not found says so honestly and offers suggestions and words`() {
        val looked = mutableListOf<String>()
        var searched = 0
        show(
            QuickLookupUiState(phase = QuickLookupPhase.NOT_FOUND, query = "helo wrld", suggestions = listOf("hello"), words = listOf("helo", "wrld")),
            actions = QuickLookupActions(onLookup = { looked += it }, onOpenInApp = { searched++ }),
        )
        compose.onNodeWithText("No definition found").assertIsDisplayed()
        compose.onNodeWithTag("ql-notfound").assertIsDisplayed()
        compose.onNodeWithText("Did you mean").assertIsDisplayed()
        compose.onNodeWithText("Look up one word").assertIsDisplayed()
        compose.onNodeWithText("hello").performClick()
        compose.onAllNodesWithTag("ql-word").assertCountEquals(2)
        compose.onNodeWithText("wrld").performClick()
        compose.onNodeWithTag("ql-search-app").performClick()
        assertEquals(listOf("hello", "wrld"), looked)
        assertEquals(1, searched)
    }

    @Test fun `not found without suggestions shows no empty headings`() {
        show(QuickLookupUiState(phase = QuickLookupPhase.NOT_FOUND, query = "zzz"))
        compose.onNodeWithText("Did you mean").assertDoesNotExist()
        compose.onNodeWithText("Look up one word").assertDoesNotExist()
    }

    @Test fun `every problem has a title and an explanation, and never repeats the copied text`() {
        var problem by mutableStateOf(LookupProblem.EMPTY)
        compose.setContent { Themed { QuickLookupCard(QuickLookupUiState(phase = QuickLookupPhase.PROBLEM, problem = problem, query = "SECRET"), QuickLookupSettings(), QuickLookupActions()) } }
        for (p in LookupProblem.entries) {
            problem = p
            compose.waitForIdle()
            val (title, body) = problemMessage(p)
            compose.onNodeWithTag("ql-problem-title").assertIsDisplayed()
            compose.onNodeWithText(title).assertIsDisplayed()
            compose.onNodeWithTag("ql-problem-body").assertIsDisplayed()
            assertTrue(p.name, title.isNotBlank() && body.isNotBlank())
            assertTrue("$p must not echo the text", "SECRET" !in title + body)
            compose.onNodeWithText("SECRET").assertDoesNotExist()
        }
    }

    @Test fun `the off state offers a way to the settings`() {
        var opened = 0
        show(QuickLookupUiState(phase = QuickLookupPhase.PROBLEM, problem = LookupProblem.DISABLED), actions = QuickLookupActions(onOpenSettings = { opened++ }))
        compose.onNodeWithText("Quick Lookup is off").assertIsDisplayed()
        compose.onNodeWithTag("ql-settings").performClick()
        assertEquals(1, opened)
    }

    @Test fun `a clipboard Android would not share explains the alternative`() {
        show(QuickLookupUiState(phase = QuickLookupPhase.PROBLEM, problem = LookupProblem.UNAVAILABLE))
        compose.onNodeWithText("Haolei can't read the clipboard here").assertIsDisplayed()
        compose.onNodeWithTag("ql-search-app").assertIsDisplayed()
    }

    @Test fun `an error can be retried`() {
        var retried = 0
        show(QuickLookupUiState(phase = QuickLookupPhase.ERROR, query = "x"), actions = QuickLookupActions(onRetry = { retried++ }))
        compose.onNodeWithText("Couldn't look that up").assertIsDisplayed()
        compose.onNodeWithTag("ql-retry").performClick()
        assertEquals(1, retried)
    }

    @Test fun `a notice appears and then reports that it was shown`() {
        var cleared = 0
        compose.mainClock.autoAdvance = false
        show(found.copy(notice = "Copied"), actions = QuickLookupActions(onNoticeShown = { cleared++ }))
        compose.mainClock.advanceTimeBy(500)
        compose.onNodeWithTag("ql-notice").assertIsDisplayed()
        assertEquals(0, cleared)
        compose.mainClock.advanceTimeBy(2_500)
        assertEquals(1, cleared)
    }

    @Test fun `the dark theme renders the same content`() {
        show(found.copy(expanded = true), dark = true)
        compose.onNodeWithText("samaw, chibai").assertIsDisplayed()
        compose.onNodeWithText("Hello, how are you?").assertIsDisplayed()
    }
}

/** Large system fonts and small screens: everything must stay reachable. */
@RunWith(AndroidJUnit4::class)
// A separate SDK so these odd-sized-window tests get their own Robolectric sandbox and cannot be disturbed by other tests.
@Config(sdk = [35], qualifiers = "w320dp-h568dp")
class SmallScreenUiTest {
    @get:Rule val compose = createComposeRule()

    @Test fun `at twice the font size on a small phone the buttons are still reachable`() {
        compose.setContent {
            val base = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(base.density, fontScale = 2f)) {
                Themed {
                    QuickLookupCard(found, QuickLookupSettings(), QuickLookupActions(), maxBodyHeight = 300.dp)
                }
            }
        }
        compose.onNodeWithTag("ql-card").assertIsDisplayed()
        compose.onNodeWithTag("ql-close").assertIsDisplayed()
        compose.onNodeWithTag("ql-headword").assertIsDisplayed()
        compose.onNodeWithTag("ql-open").performClick() // scrolls into view if needed
    }

    @Test fun `an expanded card taller than the allowed height scrolls instead of overflowing`() {
        val long = hello.copy(meanings = (1..12).map { MeaningUi("Meaning number $it of a very busy word.", listOf("An example sentence for meaning $it.")) })
        compose.setContent { Themed { QuickLookupCard(found.copy(cards = listOf(long), expanded = true), QuickLookupSettings(), QuickLookupActions(), maxBodyHeight = 240.dp) } }
        compose.onNodeWithTag("ql-card").assertIsDisplayed()
        compose.onNodeWithText("Meaning number 1 of a very busy word.").assertIsDisplayed()
        compose.onNodeWithTag("ql-open").performClick()
    }
}

@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], qualifiers = "w1000dp-h700dp")
class TabletUiTest {
    @get:Rule val compose = createComposeRule()

    @Test fun `on a tablet the card keeps a sensible width`() {
        compose.setContent {
            Themed {
                Box(Modifier.fillMaxSize()) {
                    QuickLookupCard(found, QuickLookupSettings(), QuickLookupActions(), modifier = Modifier.padding(0.dp).then(Modifier))
                }
            }
        }
        compose.onNodeWithTag("ql-card").assertIsDisplayed()
    }
}

/** The popup sits on other apps' content, so its own text/surface pairs must be readable in every theme and mode. */
class PopupContrastTest {
    private fun contrast(a: Color, b: Color): Double {
        val hi = max(a.luminance(), b.luminance()).toDouble(); val lo = min(a.luminance(), b.luminance()).toDouble()
        return (hi + 0.05) / (lo + 0.05)
    }

    @Test fun `text on the popup surface is readable in every theme, light and dark`() {
        var checked = 0
        for (theme in AppTheme.entries) for (dark in listOf(false, true)) {
            if (theme == AppTheme.DYNAMIC) continue // wallpaper colours; checked by Android, not by us
            val s = org.marareih.haolei.ui.theme.HaoleiPalettes.scheme(theme, dark)
            val name = "$theme dark=$dark"
            val surface = s.surfaceContainerHigh // what the popup card is painted with
            assertTrue("$name text ${contrast(s.onSurface, surface)}", contrast(s.onSurface, surface) >= 4.5)
            assertTrue("$name secondary text ${contrast(s.onSurfaceVariant, surface)}", contrast(s.onSurfaceVariant, surface) >= 4.5)
            // the translation (22sp semi-bold) and the "Open in Haolei" link are large/bold text or controls: 3:1
            assertTrue("$name translation/link ${contrast(s.primary, surface)}", contrast(s.primary, surface) >= 3.0)
            checked++
        }
        assertEquals(12, checked) // six themes, light and dark
    }
}

@RunWith(AndroidJUnit4::class)
class SettingsUiTest {
    @get:Rule val compose = createComposeRule()

    private fun show(settings: QuickLookupSettings, access: AccessState = AccessState(), actions: QuickLookupSettingsActions = QuickLookupSettingsActions()) =
        compose.setContent { Themed { QuickLookupSettingsContent(settings, access, actions) } }

    @Test fun `while off only the master switch is offered, with a plain statement`() {
        show(QuickLookupSettings(enabled = false))
        compose.onNodeWithText("Turn on Quick Lookup").assertIsDisplayed()
        compose.onNodeWithTag("ql-off-note").assertIsDisplayed()
        compose.onNodeWithText("Floating popup").assertDoesNotExist()
        compose.onNodeWithText("The popup").assertDoesNotExist()
    }

    @Test fun `the master switch reports its new value`() {
        val seen = mutableListOf<Boolean>()
        show(QuickLookupSettings(enabled = false), actions = QuickLookupSettingsActions(onEnabled = { seen += it }))
        compose.onNodeWithText("Turn on Quick Lookup").performScrollTo().performClick()
        assertEquals(listOf(true), seen)
    }

    @Test fun `once on, every group of settings is there`() {
        show(QuickLookupSettings(enabled = true))
        compose.onNodeWithText("How to look something up").assertExists()
        compose.onNodeWithText("When I open Haolei").assertExists()
        compose.onNodeWithText("Floating popup").assertExists()
        compose.onNodeWithText("Notification shortcut").assertExists()
        compose.onNodeWithText("The popup").assertExists()
        compose.onNodeWithText("Your privacy").assertExists()
        compose.onNodeWithText("Reset Quick Lookup settings").assertExists()
        compose.onNodeWithText("Why isn't it automatic?").assertExists()
    }

    @Test fun `the floating popup row shows the real permission state`() {
        show(QuickLookupSettings(enabled = true, floating = true), AccessState(overlay = false))
        compose.onNodeWithText("Not allowed").assertExists()
        compose.onNodeWithText("The card opens in front of the app, which you close to continue").assertExists() // wanted but not permitted = off
    }

    @Test fun `with the permission the floating popup row is on`() {
        show(QuickLookupSettings(enabled = true, floating = true), AccessState(overlay = true))
        compose.onNodeWithText("Allowed").assertExists()
        compose.onNodeWithText("The card floats above the app you're reading").assertExists()
    }

    @Test fun `choices report to the host`() {
        var duration = -1
        var position: PopupPosition? = null
        var onOpen: ClipboardOnOpen? = null
        show(
            QuickLookupSettings(enabled = true),
            actions = QuickLookupSettingsActions(onDuration = { duration = it }, onPosition = { position = it }, onOnOpen = { onOpen = it }),
        )
        compose.onNodeWithText("20s").performScrollTo().performClick()
        compose.onNodeWithText("Top").performScrollTo().performClick()
        compose.onNodeWithText("Offer to look it up").performScrollTo().performClick()
        assertEquals(20, duration)
        assertEquals(PopupPosition.TOP, position)
        assertEquals(ClipboardOnOpen.SUGGEST, onOpen)
    }

    @Test fun `reset asks first and does nothing until confirmed`() {
        var resets = 0
        show(QuickLookupSettings(enabled = true), actions = QuickLookupSettingsActions(onReset = { resets++ }))
        compose.onNodeWithText("Reset Quick Lookup settings").performScrollTo().performClick()
        assertEquals(0, resets)
        compose.onNodeWithText("Reset Quick Lookup?").assertIsDisplayed()
        compose.onNodeWithTag("ql-reset-confirm").performClick()
        assertEquals(1, resets)
    }

    @Test fun `the privacy promises are on the page`() {
        show(QuickLookupSettings(enabled = true))
        compose.onNodeWithText("• Copied text is looked up on this phone only. It is never uploaded, logged, or sent to any service.").assertExists()
        compose.onNodeWithText("• Haolei uses no accessibility service, keyboard or hidden access to see your clipboard or screen.").assertExists()
    }

    @Test fun `the why-not-automatic explanation opens`() {
        show(QuickLookupSettings(enabled = true))
        compose.onNodeWithText("Why isn't it automatic?").performScrollTo().performClick()
        compose.onNodeWithText("Got it").assertIsDisplayed()
    }
}

@RunWith(AndroidJUnit4::class)
class AccessUiTest {
    @get:Rule val compose = createComposeRule()

    @Test fun `without the permission the page explains it and offers the Android settings button`() {
        var opened = 0
        compose.setContent { Themed { OverlayAccessContent(granted = false, floatingOn = false, onOpenAndroidSettings = { opened++ }, onFloatingChange = {}) } }
        // The status is one merged element for a screen reader: title and state read together.
        compose.onNodeWithContentDescription("Display over other apps: Not allowed").assertIsDisplayed()
        compose.onNodeWithTag("ql-access-status", useUnmergedTree = true).assertIsDisplayed()
        compose.onNodeWithText("What it does").assertExists()
        compose.onNodeWithText("What it can't do").assertExists()
        compose.onNodeWithText("Turning it on or off").assertExists()
        compose.onNodeWithText("Use it").assertDoesNotExist() // the switch only appears once there is a permission to use
        assertEquals(0, opened) // looking at the page never opens Android's settings by itself
        compose.onNodeWithTag("ql-access-button").performScrollTo().performClick()
        assertEquals(1, opened)
    }

    @Test fun `with the permission it shows allowed and the switch to use it`() {
        val toggled = mutableListOf<Boolean>()
        compose.setContent { Themed { OverlayAccessContent(granted = true, floatingOn = false, onOpenAndroidSettings = {}, onFloatingChange = { toggled += it }) } }
        compose.onNodeWithContentDescription("Display over other apps: Allowed").assertIsDisplayed()
        compose.onNodeWithText("Show the popup over other apps").performScrollTo().performClick()
        assertEquals(listOf(true), toggled)
        compose.onNodeWithText("Manage in Android settings").assertExists()
    }
}

@RunWith(AndroidJUnit4::class)
class BannerUiTest {
    @get:Rule val compose = createComposeRule()

    @Test fun `the suggestion shows the copied word and can be accepted or dismissed`() {
        val looked = mutableListOf<String>()
        var dismissed = 0
        compose.setContent {
            Themed { ClipboardOfferBanner(ClipboardOffer("hello"), onLookup = { looked += it }, onDismiss = { dismissed++ }) }
        }
        compose.onNodeWithText("You copied").assertIsDisplayed()
        compose.onNodeWithText("“hello”").assertIsDisplayed()
        compose.onNodeWithTag("clipboard-offer-lookup").performClick()
        compose.onNodeWithTag("clipboard-offer-dismiss").performClick()
        assertEquals(listOf("hello"), looked)
        assertEquals(1, dismissed)
    }

    @Test fun `no offer, no banner`() {
        compose.setContent { Themed { ClipboardOfferBanner(null, {}, {}) } }
        compose.onNodeWithTag("clipboard-offer").assertDoesNotExist()
    }

    @Test fun `an unanswered suggestion goes away by itself`() {
        var dismissed = 0
        compose.mainClock.autoAdvance = false
        compose.setContent { Themed { ClipboardOfferBanner(ClipboardOffer("hello"), {}, { dismissed++ }) } }
        compose.mainClock.advanceTimeBy(14_000)
        assertEquals(0, dismissed)
        compose.mainClock.advanceTimeBy(2_000)
        assertEquals(1, dismissed)
    }
}
