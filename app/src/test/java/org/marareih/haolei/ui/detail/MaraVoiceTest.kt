package org.marareih.haolei.ui.detail

import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.mockk.mockk
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.marareih.haolei.data.local.EntryWithMeanings
import org.marareih.haolei.domain.text.DictLang
import org.marareih.haolei.testing.TestData
import org.marareih.haolei.testing.TestData.entry
import org.marareih.haolei.testing.TestData.meaning
import org.marareih.haolei.ui.components.WotdHeroCard
import org.marareih.haolei.ui.model.EntryRowModel
import org.marareih.haolei.ui.theme.HaoleiTheme

/** Mara has no text-to-speech voice yet: nothing in the app may offer, probe or play one. */
@RunWith(AndroidJUnit4::class)
class MaraVoiceTest {
    @get:Rule val compose = createComposeRule()

    private val water = EntryWithMeanings(entry(1, "water", "ti"), listOf(meaning(10, 1, "Clear liquid to drink.")))

    @Test fun `Mara speech is switched off and English is not`() {
        assertFalse(SpeechFeatures.MARA_VOICE_AVAILABLE)
        assertFalse(SpeechFeatures.canSpeak(DictLang.MRH))
        assertTrue(SpeechFeatures.canSpeak(DictLang.EN))
    }

    @Test fun `the speech engine refuses Mara without starting`() = runBlocking {
        val tts = TtsManager(TestData.context(), mockk(relaxed = true))
        assertEquals(SpeakResult.MaraInDevelopment, tts.speak("tlâh", DictLang.MRH))
        assertEquals(SpeakResult.MaraInDevelopment, tts.speak("", DictLang.MRH)) // not even "nothing to say" - it is simply off
        assertFalse(tts.canSpeak(DictLang.MRH))
    }

    private fun showWordPage(lang: DictLang, onSpeak: (String, DictLang) -> Unit = { _, _ -> }) {
        compose.setContent {
            HaoleiTheme(dynamicColor = false) {
                LazyColumn { entrySection(water, lang, null, SpeechSupport(true, false), onSpeak, {}) }
            }
        }
    }

    @Test fun `English to Mara offers only Listen in English, which reads the English headword`() {
        val spoken = mutableListOf<Pair<String, DictLang>>()
        showWordPage(DictLang.EN) { text, language -> spoken += text to language }
        compose.onNodeWithText("Listen in English").assertIsDisplayed().assertIsEnabled()
        compose.onNodeWithText("Listen in English").performClick()
        assertEquals(listOf("water" to DictLang.EN), spoken)
        // Mara is not offered on an English headword, not even as "coming soon"
        compose.onNodeWithText("Listen in Mara", substring = true).assertDoesNotExist()
        compose.onNodeWithText("coming soon", substring = true).assertDoesNotExist()
    }

    @Test fun `Mara to English offers only Listen in Mara coming soon, which cannot be pressed, and no English button`() {
        var spoken = 0
        showWordPage(DictLang.MRH) { _, _ -> spoken++ }
        compose.onNodeWithText("Listen in Mara · coming soon").assertIsDisplayed().assertIsNotEnabled()
        compose.onNodeWithText("Listen in Mara · coming soon").performClick()
        assertEquals(0, spoken)
        compose.onNodeWithText("Listen in English").assertDoesNotExist()
    }

    @Test fun `the Word of the Day speaker is there for English and hidden when there is nothing speakable`() {
        val model = EntryRowModel(1, "water", "ti", "noun", "Clear liquid.", DictLang.EN)
        var with: (() -> Unit)? = {}
        compose.setContent {
            HaoleiTheme(dynamicColor = false) {
                WotdHeroCard(model, "Clear liquid.", null, false, {}, with, {})
            }
        }
        compose.onNodeWithContentDescription("Listen to water").assertIsDisplayed()
    }

    @Test fun `with no speaker offered the Word of the Day card has no listen button`() {
        val model = EntryRowModel(1, "ti", "water", "noun", "Clear liquid.", DictLang.MRH)
        compose.setContent {
            HaoleiTheme(dynamicColor = false) {
                WotdHeroCard(model, "Clear liquid.", null, false, {}, null, {})
            }
        }
        compose.onNodeWithContentDescription("Listen to ti").assertDoesNotExist()
        compose.onNodeWithContentDescription("Add ti to favorites").assertIsDisplayed() // the rest of the card is intact
    }
}
