package org.marareih.haolei.quicklookup

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.Density
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.marareih.haolei.ui.quicklookup.QuickLookupIntroDialog
import org.marareih.haolei.ui.quicklookup.QuickLookupIntroStage
import org.robolectric.annotation.Config

/** What the "turn on Quick Lookup?" dialog says and does. */
@RunWith(AndroidJUnit4::class)
class IntroDialogUiTest {
    @get:Rule val compose = createComposeRule()

    /** Every button press, in order. */
    private val taps = mutableListOf<String>()

    private fun show(stage: QuickLookupIntroStage) = compose.setContent {
        Themed {
            QuickLookupIntroDialog(
                stage = stage,
                onTurnOn = { taps += "turn on" },
                onNotNow = { taps += "not now" },
                onDone = { taps += "done" },
                onMoreOptions = { taps += "more" },
            )
        }
    }

    @Test fun `the question explains the feature and offers exactly two answers`() {
        show(QuickLookupIntroStage.ASK)
        compose.onNodeWithText("Look up words in any app").assertIsDisplayed()
        compose.onNodeWithText("Mara meaning", substring = true).assertIsDisplayed()
        compose.onNodeWithText("It needs no permission", substring = true).assertIsDisplayed()
        compose.onNodeWithTag("ql-intro-turn-on").assertIsDisplayed()
        compose.onNodeWithTag("ql-intro-not-now").assertIsDisplayed()
        compose.onNodeWithTag("ql-intro-done").assertDoesNotExist()
    }

    @Test fun `it says plainly that it will ask again`() {
        show(QuickLookupIntroStage.ASK)
        compose.onNodeWithText("will ask again each time you open it", substring = true).assertIsDisplayed()
    }

    @Test fun `Turn on and Not now each do one thing`() {
        show(QuickLookupIntroStage.ASK)
        compose.onNodeWithTag("ql-intro-turn-on").performClick()
        compose.onNodeWithTag("ql-intro-not-now").performClick()
        assertEquals(listOf("turn on", "not now"), taps)
    }

    @Test fun `after turning it on, it shows how to use it - without claiming it is automatic`() {
        show(QuickLookupIntroStage.ENABLED)
        compose.onNodeWithText("Quick Lookup is on").assertIsDisplayed()
        compose.onNodeWithText("Look up in Haolei", substring = true).assertIsDisplayed()
        compose.onNodeWithText("Quick Settings", substring = true).assertIsDisplayed()
        compose.onNodeWithText("never reads your clipboard on its own", substring = true).assertIsDisplayed()
        compose.onNodeWithTag("ql-intro-turn-on").assertDoesNotExist()

        compose.onNodeWithTag("ql-intro-more").performClick()
        compose.onNodeWithTag("ql-intro-done").performClick()
        assertEquals(listOf("more", "done"), taps)
    }

    @Test fun `nothing is drawn while undecided`() {
        show(QuickLookupIntroStage.UNDECIDED)
        compose.onNodeWithTag("ql-intro-turn-on").assertDoesNotExist()
        compose.onNodeWithTag("ql-intro-done").assertDoesNotExist()
    }

    @Test fun `nothing is drawn once hidden`() {
        show(QuickLookupIntroStage.HIDDEN)
        compose.onNodeWithTag("ql-intro-turn-on").assertDoesNotExist()
        compose.onNodeWithTag("ql-intro-done").assertDoesNotExist()
    }
}

/** A 2x system font on a small phone: the answers must still be reachable, because the question cannot be dismissed any other way. */
@RunWith(AndroidJUnit4::class)
// A separate SDK so these odd-sized-window tests get their own Robolectric sandbox and cannot be disturbed by other tests.
@Config(sdk = [35], qualifiers = "w320dp-h568dp")
class IntroDialogSmallScreenUiTest {
    @get:Rule val compose = createComposeRule()

    @Test fun `at twice the font size on a small phone both answers are reachable`() {
        val taps = mutableListOf<String>()
        compose.setContent {
            val base = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(base.density, fontScale = 2f)) {
                Themed {
                    QuickLookupIntroDialog(QuickLookupIntroStage.ASK, { taps += "turn on" }, { taps += "not now" }, {}, {})
                }
            }
        }
        compose.onNodeWithTag("ql-intro-turn-on").assertIsDisplayed()
        compose.onNodeWithTag("ql-intro-not-now").assertIsDisplayed().performClick()
        assertEquals(listOf("not now"), taps)
    }
}
