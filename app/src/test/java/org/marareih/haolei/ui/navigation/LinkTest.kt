package org.marareih.haolei.ui.navigation

import android.content.Intent
import android.net.Uri
import androidx.activity.ComponentActivity
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.assertIsDisplayed
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import androidx.navigation.navDeepLink
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

class RestoreRuleTest {
    @Test fun `the last screen is reopened only when nothing else was asked for`() {
        assertTrue(shouldRestoreLastRoute(resumeEnabled = true, launchedByLink = false, lastRoute = "learn"))
    }

    @Test fun `a link wins over resume`() {
        assertFalse(shouldRestoreLastRoute(resumeEnabled = true, launchedByLink = true, lastRoute = "settings"))
    }

    @Test fun `resume can be switched off`() {
        assertFalse(shouldRestoreLastRoute(resumeEnabled = false, launchedByLink = false, lastRoute = "learn"))
    }

    @Test fun `nothing to restore, Home, and unfilled routes are not restored`() {
        assertFalse(shouldRestoreLastRoute(true, false, null))
        assertFalse(shouldRestoreLastRoute(true, false, "home"))
        assertFalse(shouldRestoreLastRoute(true, false, "entry/{id}?lang={lang}"))
    }
}

/** A link that arrives while the app is already open - Quick Lookup's "Open in Haolei", a notification, the widget. */
@RunWith(AndroidJUnit4::class)
class LinkTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private fun show() = compose.setContent {
        val nav = rememberNavController()
        ForwardNewIntents(nav)
        NavHost(nav, startDestination = "home") {
            composable("home", deepLinks = listOf(navDeepLink { uriPattern = "haolei-oss://search" })) { Text("home screen") }
            composable("settings") { Text("settings screen") }
            composable("learn", deepLinks = listOf(navDeepLink { uriPattern = "haolei-oss://learn" })) { Text("learn screen") }
            composable(
                "entry/{id}?lang={lang}",
                arguments = listOf(navArgument("id") { type = NavType.IntType }, navArgument("lang") { defaultValue = "en" }),
                deepLinks = listOf(navDeepLink { uriPattern = "haolei-oss://word/{id}?lang={lang}" }),
            ) { entry -> Text("entry ${entry.arguments?.getInt("id")} ${entry.arguments?.getString("lang")}") }
        }
    }

    private fun deliver(uri: String, newTask: Boolean = true) {
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(uri)).setPackage("org.marareih.haolei.oss")
        if (newTask) intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        compose.activityRule.scenario.onActivity { activity ->
            InstrumentationRegistry.getInstrumentation().callActivityOnNewIntent(activity, intent)
        }
        compose.waitForIdle()
    }

    private fun back() {
        compose.activityRule.scenario.onActivity { it.onBackPressedDispatcher.onBackPressed() }
        compose.waitForIdle()
    }

    @Test fun `a word link opens that word while the app is running`() {
        show()
        compose.onNodeWithText("home screen").assertIsDisplayed()
        deliver("haolei-oss://word/7?lang=en")
        compose.onNodeWithText("entry 7 en").assertIsDisplayed()
    }

    @Test fun `the language in the link is respected`() {
        show()
        deliver("haolei-oss://word/3?lang=mrh")
        compose.onNodeWithText("entry 3 mrh").assertIsDisplayed()
    }

    @Test fun `a link without a language still opens the word`() {
        show()
        deliver("haolei-oss://word/9")
        compose.onNodeWithText("entry 9 en").assertIsDisplayed()
    }

    @Test fun `back from the word goes to Home, not out of the app`() {
        show()
        deliver("haolei-oss://word/7?lang=en")
        back()
        compose.onNodeWithText("home screen").assertIsDisplayed()
    }

    @Test fun `a link wins over wherever the user was`() {
        show()
        compose.runOnUiThread { }
        deliver("haolei-oss://learn")
        compose.onNodeWithText("learn screen").assertIsDisplayed()
        deliver("haolei-oss://word/2?lang=en")
        compose.onNodeWithText("entry 2 en").assertIsDisplayed()
        deliver("haolei-oss://search")
        compose.onNodeWithText("home screen").assertIsDisplayed()
    }

    @Test fun `a second link replaces the first word`() {
        show()
        deliver("haolei-oss://word/1?lang=en")
        deliver("haolei-oss://word/4?lang=en")
        compose.onNodeWithText("entry 4 en").assertIsDisplayed()
    }

    @Test fun `a link nothing handles changes nothing and does not crash`() {
        show()
        deliver("haolei-oss://nowhere/at/all")
        compose.onNodeWithText("home screen").assertIsDisplayed()
    }

    @Test fun `links that are not new-task also work`() {
        show()
        deliver("haolei-oss://word/5?lang=en", newTask = false)
        compose.onNodeWithText("entry 5 en").assertIsDisplayed()
    }
}
