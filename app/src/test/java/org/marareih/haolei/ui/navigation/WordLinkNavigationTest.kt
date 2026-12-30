package org.marareih.haolei.ui.navigation

import android.content.Intent
import android.net.Uri
import androidx.activity.ComponentActivity
import androidx.compose.material3.Text
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.marareih.haolei.data.repository.LinkTarget
import org.marareih.haolei.domain.text.DictLang

/**
 * What a link from the dictionary website does inside the app: the word on top of the home screen (so Back stays in the app), the
 * normal search for a word that is not there, the home screen for anything else - and never a crash.
 */
@RunWith(AndroidJUnit4::class)
class WordLinkNavigationTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private lateinit var nav: NavHostController
    private lateinit var scope: CoroutineScope
    private val searched = mutableListOf<String>()
    private val forwarded = mutableListOf<String>()

    private fun show(start: String = Screen.Home.route) {
        compose.setContent {
            nav = rememberNavController()
            scope = rememberCoroutineScope()
            ForwardNewIntents(nav) { url -> forwarded += url }
            NavHost(nav, startDestination = Screen.Home.route) {
                composable(Screen.Home.route) { Text("home screen") }
                composable(Screen.Settings.route) { Text("settings screen") }
                composable(
                    Routes.ENTRY,
                    arguments = listOf(navArgument("id") { type = NavType.IntType }, navArgument("lang") { defaultValue = "en" }),
                ) { e -> Text("entry ${e.arguments?.getInt("id")} ${e.arguments?.getString("lang")}") }
            }
        }
        if (start != Screen.Home.route) {
            compose.runOnIdle { nav.navigate(start) }
            compose.waitForIdle()
        }
    }

    private fun open(target: LinkTarget, url: String? = "https://dic.marareih.org/word/en/x") {
        compose.runOnIdle { scope.launch { openWordLink(nav, url, { target }, { searched += it }) } }
        compose.waitForIdle()
    }

    private fun shows(text: String) {
        try {
            compose.waitUntil(5_000) { compose.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty() }
        } catch (e: androidx.compose.ui.test.ComposeTimeoutException) {
            var where = ""
            compose.runOnIdle { where = "current=${nav.currentDestination?.route} stack=${nav.currentBackStack.value.map { it.destination.route }}" }
            throw AssertionError("'$text' is not shown; $where", e)
        }
    }

    private fun back() {
        compose.activityRule.scenario.onActivity { it.onBackPressedDispatcher.onBackPressed() }
        compose.waitForIdle()
    }

    private fun deliver(intent: Intent) {
        compose.activityRule.scenario.onActivity { InstrumentationRegistry.getInstrumentation().callActivityOnNewIntent(it, intent) }
        compose.waitForIdle()
    }

    @Test fun `a word opens on top of home, and Back returns to home`() {
        show()
        open(LinkTarget.Entry(42, DictLang.MRH))
        shows("entry 42 mrh")
        back()
        shows("home screen")
    }

    @Test fun `Back from a word never leaves the screen the person was on`() {
        show(start = Screen.Settings.route)
        open(LinkTarget.Entry(7, DictLang.EN))
        shows("entry 7 en")
        back()
        shows("settings screen")
    }

    @Test fun `the same link twice is one screen`() {
        show()
        open(LinkTarget.Entry(42, DictLang.EN))
        open(LinkTarget.Entry(42, DictLang.EN))
        shows("entry 42 en")
        back()
        shows("home screen")
    }

    @Test fun `a word that is not there is the home screen with the term in the search box`() {
        show(start = Screen.Settings.route)
        open(LinkTarget.NotFound("tomorrowland", DictLang.EN))
        shows("home screen")
        assertEquals(listOf("tomorrowland"), searched)
    }

    @Test fun `something that is not a word link is just the home screen`() {
        show(start = Screen.Settings.route)
        open(LinkTarget.Home, url = "https://dic.marareih.org/word/fr/x")
        shows("home screen")
        assertTrue(searched.isEmpty())
    }

    @Test fun `a lookup that fails is the home screen, not a crash`() {
        show(start = Screen.Settings.route)
        compose.runOnIdle { scope.launch { openWordLink(nav, "https://dic.marareih.org/word/en/x", { error("boom") }, { searched += it }) } }
        compose.waitForIdle()
        shows("home screen")
    }

    @Test fun `home is reached from a word page that is itself on top of home`() {
        show()
        open(LinkTarget.Entry(5, DictLang.EN))
        shows("entry 5 en")
        open(LinkTarget.Home)
        shows("home screen")
        var stack = emptyList<String?>()
        compose.runOnIdle { stack = nav.currentBackStack.value.map { it.destination.route } }
        assertEquals(listOf(null, Screen.Home.route), stack) // just Home: no word page left under it, no second Home
    }

    @Test fun `already on home, an unusable link changes nothing`() {
        show()
        open(LinkTarget.Home)
        shows("home screen")
        assertTrue(searched.isEmpty())
    }

    // ---- a link that arrives while the app is open ----

    @Test fun `an https link in a new intent goes to the word-link handler, whole`() {
        show()
        val url = "https://dic.marareih.org/word/en/go%20out%20with%20sb?utm_source=google"
        deliver(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        assertEquals(listOf(url), forwarded)
        shows("home screen") // the navigation graph itself was not asked to do anything with the address
    }

    @Test fun `an https address that is not a view link is ignored completely`() {
        show()
        deliver(Intent(Intent.ACTION_MAIN, Uri.parse("https://dic.marareih.org/word/en/tomorrow")))
        deliver(Intent(Intent.ACTION_SEND, Uri.parse("https://dic.marareih.org/word/en/tomorrow")))
        assertTrue(forwarded.isEmpty())
        shows("home screen")
    }

    @Test fun `links of the app's own scheme still work`() {
        show()
        deliver(Intent(Intent.ACTION_VIEW, Uri.parse("haolei-oss://word/9?lang=mrh")))
        assertTrue(forwarded.isEmpty())
    }
}
