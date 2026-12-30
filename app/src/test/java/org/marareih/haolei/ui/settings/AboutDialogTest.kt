package org.marareih.haolei.ui.settings

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.text.LinkAnnotation
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.marareih.haolei.data.model.CreditLink
import org.marareih.haolei.data.model.CreditPerson
import org.marareih.haolei.data.model.CreditsList
import org.marareih.haolei.data.repository.CreditsState
import org.marareih.haolei.ui.theme.HaoleiTheme
import java.io.File
import java.nio.file.Files
import java.util.Base64

/**
 * Settings > About Haolei: who made the app and who owns it, each with a link, and below them the Credits, Contributors and Partners
 * that the developer dashboard manages - only the groups that have someone in them, and nothing until a list has arrived.
 */
@RunWith(AndroidJUnit4::class)
class AboutDialogTest {
    @get:Rule val compose = createComposeRule()

    private var closed = 0
    private val tempDirs = mutableListOf<File>()

    @After fun cleanUp() { tempDirs.forEach { it.deleteRecursively() } }

    private fun show(credits: CreditsState? = null, imageFile: (String) -> File? = { null }) {
        compose.setContent { HaoleiTheme(dynamicColor = false) { AboutDialog(credits = credits, imageFile = imageFile, onDismiss = { closed++ }) } }
    }

    private fun person(name: String, role: String? = null, links: List<CreditLink> = emptyList(), image: String? = null) = CreditPerson(name, role, links, image)
    private fun state(credits: List<CreditPerson> = emptyList(), contributors: List<CreditPerson> = emptyList(), partners: List<CreditPerson> = emptyList(), revision: Int = 1) =
        CreditsState(CreditsList("2026-11-19T10:00:00.000Z", credits, contributors, partners), revision)

    /** The words of the line that are a link, with the address each one opens. */
    private fun linksIn(lineText: String): List<Pair<String, String>> {
        val node = compose.onNodeWithText(lineText).fetchSemanticsNode()
        val text = node.config.getOrNull(SemanticsProperties.Text)!!.first()
        return text.getLinkAnnotations(0, text.length).map { range ->
            text.text.substring(range.start, range.end) to (range.item as LinkAnnotation.Url).url
        }
    }

    // a real 1x1 PNG, so the picture can be decoded
    private fun picture(): File {
        val dir = Files.createTempDirectory("about-picture").toFile().also(tempDirs::add)
        return File(dir, "p.png").apply {
            writeBytes(Base64.getDecoder().decode("iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVR42mNkYPhfDwAChwGA60e6kgAAAABJRU5ErkJggg=="))
        }
    }

    private fun count(tag: String) = compose.onAllNodesWithTag(tag).fetchSemanticsNodes().size

    @Test fun `it says the app was developed by Laitei, and Laitei is a link to laitei dev`() {
        show()
        compose.onNodeWithText("Developed by Laitei").assertIsDisplayed()
        assertEquals(listOf("Laitei" to "https://laitei.dev"), linksIn("Developed by Laitei"))
    }

    @Test fun `it says who holds the copyright, and the name is a link to marareih org`() {
        show()
        compose.onNodeWithText("Copyright Mara Language Preservation (MLP)").assertIsDisplayed()
        assertEquals(listOf("Mara Language Preservation (MLP)" to "https://marareih.org"), linksIn("Copyright Mara Language Preservation (MLP)"))
    }

    @Test fun `before any credits have arrived nothing about them is drawn, and the old made-up names are gone`() {
        show()
        for (heading in listOf("Credits", "Contributors", "Partners")) compose.onNodeWithText(heading).assertDoesNotExist()
        compose.onNodeWithText("Marareih Language Initiative", substring = true).assertDoesNotExist()
        compose.onNodeWithText("Mara Literature Committee", substring = true).assertDoesNotExist()
        compose.onNodeWithText("Marareih Tech Team", substring = true).assertDoesNotExist()
    }

    @Test fun `a list with nobody in it draws nothing either`() {
        show(state())
        for (heading in listOf("Credits", "Contributors", "Partners")) compose.onNodeWithText(heading).assertDoesNotExist()
    }

    @Test fun `each group that has someone in it gets its heading, and an empty group has none`() {
        show(state(credits = listOf(person("Ana")), partners = listOf(person("Org"))))
        compose.onNodeWithText("Credits").assertExists()
        compose.onNodeWithText("Partners").assertExists()
        compose.onNodeWithText("Contributors").assertDoesNotExist()
    }

    // The wording is the same as on the website (website-credits.test.mjs pins it there).
    private val creditsIntro = "With sincere appreciation for the people and teams whose work brought Haolei to life."
    private val contributorsIntro = "With gratitude to those who generously shared their knowledge, time and care to enrich the Mara dictionary."
    private val partnersIntro = "In proud collaboration with the organisations that support the preservation and promotion of the Mara language."

    @Test fun `each group that is shown opens with a line that says what the group is`() {
        show(state(credits = listOf(person("A")), contributors = listOf(person("B")), partners = listOf(person("C"))))
        compose.onNodeWithText(creditsIntro).assertExists()
        compose.onNodeWithText(contributorsIntro).assertExists()
        compose.onNodeWithText(partnersIntro).assertExists()
    }

    @Test fun `a group with nobody in it has neither heading nor line, and a lone group gets only its own line`() {
        show(state(contributors = listOf(person("B"))))
        compose.onNodeWithText("Contributors").assertExists()
        compose.onNodeWithText(contributorsIntro).assertExists()
        compose.onNodeWithText("Credits").assertDoesNotExist()
        compose.onNodeWithText(creditsIntro).assertDoesNotExist()
        compose.onNodeWithText("Partners").assertDoesNotExist()
        compose.onNodeWithText(partnersIntro).assertDoesNotExist()
    }

    @Test fun `with no credits at all none of the lines is drawn`() {
        show()
        for (line in listOf(creditsIntro, contributorsIntro, partnersIntro)) compose.onNodeWithText(line).assertDoesNotExist()
    }

    @Test fun `a list with nobody in it draws none of the lines either`() {
        show(state())
        for (line in listOf(creditsIntro, contributorsIntro, partnersIntro)) compose.onNodeWithText(line).assertDoesNotExist()
    }

    @Test fun `a person shows the name, the role, and a letter in place of a missing picture`() {
        show(state(contributors = listOf(person("Pu Lalhmangaiha", role = "Mara reviewer"))))
        compose.onNodeWithText("Pu Lalhmangaiha").assertExists()
        compose.onNodeWithText("Mara reviewer").assertExists()
        compose.onNodeWithText("P").assertExists()
        assertEquals(1, count("credit-initial"))
        assertEquals(0, count("credit-picture"))
    }

    @Test fun `a person without a role has no empty role line`() {
        show(state(credits = listOf(person("Ana"))))
        compose.onNodeWithText("Ana").assertExists()
        assertEquals(1, compose.onAllNodesWithTag("credit-initial").fetchSemanticsNodes().size)
    }

    @Test fun `links open the address they were given, one after another on one line`() {
        show(state(partners = listOf(person("MLP", links = listOf(CreditLink("Website", "https://marareih.org/"), CreditLink("Facebook", "https://facebook.com/mlp"))))))
        assertEquals(
            listOf("Website" to "https://marareih.org/", "Facebook" to "https://facebook.com/mlp"),
            linksIn("Website  ·  Facebook"),
        )
    }

    @Test fun `a picture that has been downloaded is shown instead of the letter`() {
        val file = picture()
        show(state(credits = listOf(person("Laitei", image = "https://api.marareih.org/api/credits/images/1?v=1"))), imageFile = { file })
        compose.waitUntil(5_000) { count("credit-picture") == 1 }
        assertEquals(0, count("credit-initial"))
    }

    @Test fun `a picture that is not on the device yet leaves the letter, and shows up when it arrives`() {
        var file: File? = null
        var current by mutableStateOf(state(credits = listOf(person("Laitei", image = "https://api.marareih.org/api/credits/images/1?v=1"))))
        compose.setContent { HaoleiTheme(dynamicColor = false) { AboutDialog(credits = current, imageFile = { file }, onDismiss = {}) } }
        compose.waitForIdle()
        assertEquals(1, count("credit-initial"))
        file = picture()
        current = current.copy(revision = current.revision + 1)       // what the repository does when a picture arrives
        compose.waitUntil(5_000) { count("credit-picture") == 1 }
        assertEquals(0, count("credit-initial"))
    }

    @Test fun `the description and the version are still there`() {
        show(state(credits = listOf(person("Ana"))))
        compose.onNodeWithText("About Haolei").assertIsDisplayed()
        compose.onNodeWithText("Haolei is an offline-first dictionary for the English and Mara languages.").assertIsDisplayed()
        assertTrue(compose.onAllNodesWithTag("credit-initial").fetchSemanticsNodes().isNotEmpty())
    }

    @Test fun `Close closes it`() {
        show()
        compose.onNodeWithText("Close").performClick()
        assertEquals(1, closed)
    }
}

/** The first letter of a name, for the avatar of someone without a picture. */
class CreditInitialTest {
    @Test fun `it is the first letter or digit in capitals, in any script`() {
        assertEquals("L", creditInitial("laitei"))
        assertEquals("M", creditInitial("  (MLP)"))
        assertEquals("Ñ", creditInitial("ñandú"))
        assertEquals("ပ", creditInitial("ပညာ"))
        assertEquals("7", creditInitial("7 Seas"))
        assertEquals("?", creditInitial("!!!"))
        assertEquals("?", creditInitial(""))
    }
}
