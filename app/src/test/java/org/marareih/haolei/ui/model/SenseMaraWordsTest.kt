package org.marareih.haolei.ui.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.marareih.haolei.testing.TestData.entry
import org.marareih.haolei.testing.TestData.meaning

/**
 * Which Mara words are printed under ONE sense of a word. A word can have several senses with a different Mara word each
 * ("past": pai haw / hlâno / eikha nota / hnôhlâ); the headline of the page only shows the first.
 */
class SenseMaraWordsTest {
    private val past = entry(1, "past", "pai haw, lei haw, khô haw", pos = "adjective")

    @Test fun `every sense of a word with several senses shows its own Mara words, in order`() {
        val senses = listOf(
            meaning(10, 1, "elapsed", maraWords = """["pai haw","lei haw","khô haw"]"""),
            meaning(11, 1, "of earlier time", maraWords = """["hlâno"]"""),
            meaning(12, 1, "onetime", maraWords = """["eikha nota"]"""),
            meaning(13, 1, "expressing action that took place previously", maraWords = """["hnôhlâ"]"""),
        )
        assertEquals(
            listOf(listOf("pai haw", "lei haw", "khô haw"), listOf("hlâno"), listOf("eikha nota"), listOf("hnôhlâ")),
            senses.map { senseMaraWords(it, past, senseCount = senses.size) },
        )
    }

    @Test fun `with several senses a sense that only repeats the headline still shows it, so the list is complete`() {
        val sense = meaning(10, 1, "elapsed", maraWords = """["pai haw"]""")
        assertEquals(listOf("pai haw"), senseMaraWords(sense, entry(1, "past", "pai haw"), senseCount = 2))
    }

    @Test fun `a word with one sense does not repeat what the headline already says`() {
        val one = entry(1, "water", "ti")
        assertTrue(senseMaraWords(meaning(10, 1, "clear liquid", maraWords = """["ti"]"""), one, senseCount = 1).isEmpty())
        val several = entry(2, "hello", "samaw, chibai")
        assertTrue("same words, any order", senseMaraWords(meaning(11, 2, "a greeting", maraWords = """["chibai","samaw"]"""), several, senseCount = 1).isEmpty())
    }

    @Test fun `a word with one sense shows the Mara words the headline leaves out`() {
        val go = entry(1, "go", "sie, chakâ, charei")
        assertEquals(
            listOf("sie", "chakâ", "charei", "âdi"),
            senseMaraWords(meaning(10, 1, "depart", maraWords = """["sie","chakâ","charei","âdi"]"""), go, senseCount = 1),
        )
    }

    @Test fun `accents decide - a Mara word that differs only by an accent is a different word`() {
        val sense = meaning(10, 1, "x", maraWords = """["tlâh"]""")
        assertEquals(listOf("tlâh"), senseMaraWords(sense, entry(1, "good", "tlah"), senseCount = 1))
    }

    @Test fun `capital letters do not make a word new`() {
        assertTrue(senseMaraWords(meaning(10, 1, "x", maraWords = """["Ti"]"""), entry(1, "water", "ti"), senseCount = 1).isEmpty())
    }

    @Test fun `a sense without Mara words, or a value that cannot be read, shows nothing`() {
        assertTrue(senseMaraWords(meaning(10, 1, "x"), past, senseCount = 3).isEmpty())
        assertTrue(senseMaraWords(meaning(10, 1, "x", maraWords = ""), past, senseCount = 3).isEmpty())
        assertTrue(senseMaraWords(meaning(10, 1, "x", maraWords = "[]"), past, senseCount = 3).isEmpty())
    }

    @Test fun `a plain comma separated value is read too`() {
        assertEquals(listOf("sie", "chakâ"), senseMaraWords(meaning(10, 1, "x", maraWords = "sie, chakâ"), past, senseCount = 2))
    }

    @Test fun `a Mara word may itself contain a comma`() {
        assertEquals(listOf("phei, byh", "siku"), senseMaraWords(meaning(10, 1, "x", maraWords = """["phei, byh","siku"]"""), past, senseCount = 2))
    }
}
