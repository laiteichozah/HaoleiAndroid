package org.marareih.haolei.ui.detail

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.marareih.haolei.data.local.EntryWithMeanings
import org.marareih.haolei.domain.text.DictLang
import org.marareih.haolei.testing.TestData.entry
import org.marareih.haolei.testing.TestData.meaning

/**
 * What the Share button sends. Its last line is the link the website's own share button makes, so with the app installed and the
 * domain verified the same link opens the word in Haolei - and elsewhere, the website.
 */
class ShareTextTest {
    private fun word(english: String, mara: String, definition: String? = "A definition.") =
        EntryWithMeanings(entry(1, english, mara), listOfNotNull(definition?.let { meaning(10, 1, it) }))

    @Test fun `an English word links to its English page`() {
        assertEquals(
            "tomorrow — zân\nThe day after today.\nhttps://dic.marareih.org/word/en/tomorrow",
            shareText(word("tomorrow", "zân", "The day after today."), DictLang.EN),
        )
    }

    @Test fun `a Mara word links to its Mara page, accents as UTF-8`() {
        assertEquals(
            "kâsâw — hello\nA greeting.\nhttps://dic.marareih.org/word/mrh/k%C3%A2s%C3%A2w",
            shareText(word("hello", "kâsâw", "A greeting."), DictLang.MRH),
        )
    }

    @Test fun `a word with spaces uses %20, and a slash %2F`() {
        assertEquals("https://dic.marareih.org/word/en/go%20out%20with%20sb", shareText(word("go out with sb", "x"), DictLang.EN).lines().last())
        assertEquals("https://dic.marareih.org/word/en/be%2Fgo%20bananas", shareText(word("be/go bananas", "x"), DictLang.EN).lines().last())
    }

    @Test fun `the old query-string link is gone`() {
        val text = shareText(word("tomorrow", "zân"), DictLang.EN)
        assertTrue(text, "?word=" !in text && "&lang=" !in text)
    }

    @Test fun `the link follows the language of the headword that is shown`() {
        // Shown Mara -> English: the Mara word leads, and the link is the Mara page of that word.
        assertEquals("https://dic.marareih.org/word/mrh/samaw", shareText(word("hello", "samaw, chibai"), DictLang.MRH).lines().last())
        // Shown English -> Mara: the English word leads and is linked as English.
        assertEquals("https://dic.marareih.org/word/en/hello", shareText(word("hello", "samaw, chibai"), DictLang.EN).lines().last())
    }

    @Test fun `a long definition is still cut, and without one there is no empty line`() {
        val lines = shareText(word("a", "b", "x".repeat(300)), DictLang.EN).lines()
        assertEquals(3, lines.size)
        assertEquals("x".repeat(200) + "…", lines[1])
        assertEquals(2, shareText(word("a", "b", definition = null), DictLang.EN).lines().size)
    }
}
