package org.marareih.haolei.ui

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.espresso.Espresso
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.marareih.haolei.MainActivity

/**
 * Read-only smoke test of the real app: every top-level destination opens and shows its own content.
 *
 * It never changes favorites, history, lists or settings, so it is safe to run against a device with real data, and
 * it does not assume which screen the app resumes on ("Resume where I left off" may start it anywhere): it first
 * walks back to a screen that has the navigation bar, then uses the bar's stable tags rather than visible text.
 */
@RunWith(AndroidJUnit4::class)
class NavigationSmokeTest {
    @get:Rule
    val compose = createAndroidComposeRule<MainActivity>()

    private fun tag(route: String) = "nav-$route"

    /**
     * While Quick Lookup is off, Haolei asks about it at every launch, and that dialog cannot be dismissed with Back. "Not now"
     * changes no setting, so answering it keeps this test read-only.
     */
    private fun dismissQuickLookupOffer() {
        fun shown() = compose.onAllNodesWithTag("ql-intro-not-now").fetchSemanticsNodes().isNotEmpty()
        // The offer appears a moment after launch (the setting is read first); when Quick Lookup is already on, it never does.
        runCatching { compose.waitUntil(3_000) { shown() } }
        if (shown()) {
            compose.onNodeWithTag("ql-intro-not-now").performClick()
            compose.waitForIdle()
        }
    }

    /** Back out of any detail screen until the navigation bar is on screen. */
    private fun reachTopLevel() {
        dismissQuickLookupOffer()
        repeat(6) {
            compose.waitForIdle()
            if (compose.onAllNodesWithTag(tag("home")).fetchSemanticsNodes().isNotEmpty()) return
            Espresso.pressBack()
        }
    }

    private fun openTab(route: String) {
        compose.onNodeWithTag(tag(route)).performClick()
        compose.waitForIdle()
    }

    private fun waitForText(text: String) {
        compose.waitUntil(5_000) { compose.onAllNodesWithText(text, substring = true).fetchSemanticsNodes().isNotEmpty() }
    }

    @Test fun homeShowsTheDictionaryStatus() {
        reachTopLevel()
        openTab("home")
        compose.onNodeWithText("Haolei").assertIsDisplayed()
        waitForText("available offline") // exact count is data-dependent; the offline promise is not
    }

    @Test fun everyTabOpensItsOwnScreen() {
        reachTopLevel()

        openTab("browse")
        waitForText("Search words or meanings")

        openTab("learn")
        waitForText("Daily review")

        openTab("favorites")
        waitForText("My lists")
        compose.onNodeWithText("My lists").performClick()
        compose.waitForIdle()
        waitForText("Favorites") // the screen title / first tab is still there

        openTab("settings")
        waitForText("Appearance")

        openTab("home")
        compose.onNodeWithText("Haolei").assertIsDisplayed()
    }
}
