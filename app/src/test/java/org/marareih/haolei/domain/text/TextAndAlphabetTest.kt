package org.marareih.haolei.domain.text

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TextNormalizerTest {

    @Test
    fun `fold removes accents and case`() {
        assertEquals("tlah", TextNormalizer.fold("Tlâh"))
        assertEquals("hnohla a sy.", TextNormalizer.fold("Hnôhlâ  a   sy."))
    }

    @Test
    fun `composed and decomposed input fold to the same string`() {
        val composed = "tâh"          // â precomposed
        val decomposed = "tâh"       // a + combining circumflex
        assertEquals(TextNormalizer.fold(composed), TextNormalizer.fold(decomposed))
        assertEquals(TextNormalizer.clean(composed), TextNormalizer.clean(decomposed)) // NFC makes them identical for storage
    }

    @Test
    fun `clean trims and collapses whitespace`() {
        assertEquals("a b", TextNormalizer.clean("  a \t b\n"))
    }

    @Test
    fun `splitTerms splits on commas and semicolons and dedupes case and accent insensitively`() {
        assertEquals(listOf("samaw", "chibai"), TextNormalizer.splitTerms("samaw, chibai"))
        assertEquals(listOf("A"), TextNormalizer.splitTerms("A, a"))
        assertEquals(listOf("tlâh", "tlahpi"), TextNormalizer.splitTerms("tlâh; tlah ,tlahpi"))
        assertTrue(TextNormalizer.splitTerms("  ,; ").isEmpty())
        assertTrue(TextNormalizer.splitTerms(null).isEmpty())
    }
}

class MaraAlphabetTest {

    @Test
    fun `alphabet is exactly the documented Mara alphabet`() {
        assertEquals(
            listOf("A", "AW", "Y", "B", "CH", "D", "E", "F", "H", "I", "K", "L", "M", "N", "NG", "Ô", "O", "P", "R", "S", "T", "U", "V", "Z"),
            MaraAlphabet.letters,
        )
    }

    @Test
    fun `digraphs are single letters`() {
        assertEquals("AW", MaraAlphabet.bucketOf("awlai"))
        assertEquals("CH", MaraAlphabet.bucketOf("chibai"))
        assertEquals("CH", MaraAlphabet.bucketOf("Chavyh phokha moh"))
        assertEquals("NG", MaraAlphabet.bucketOf("ngaw"))
        assertEquals("N", MaraAlphabet.bucketOf("nâ"))
    }

    @Test
    fun `A-circumflex belongs to A but O-circumflex is its own letter`() {
        assertEquals("A", MaraAlphabet.bucketOf("âh"))
        assertEquals("Ô", MaraAlphabet.bucketOf("ôhmo"))
        assertEquals("O", MaraAlphabet.bucketOf("ohmo"))
        assertEquals("Ô", MaraAlphabet.bucketOf("Ôhmo")) // decomposed input
    }

    @Test
    fun `letters outside the alphabet and digits go to the other bucket`() {
        assertEquals(Alphabet.OTHER, MaraAlphabet.bucketOf("gaw"))
        assertEquals(Alphabet.OTHER, MaraAlphabet.bucketOf("123"))
        assertEquals(Alphabet.OTHER, MaraAlphabet.bucketOf("...."))
    }

    @Test
    fun `sorting follows Mara order not code point order`() {
        val words = listOf("zawn", "o", "ô", "ng", "n", "chyh", "b", "y", "aw", "ang", "a")
        val sorted = words.sortedBy { MaraAlphabet.sortKey(it) }
        // a < ang (A < NG after A) < aw < y < b < chyh < n < ng < ô < o < zawn
        assertEquals(listOf("a", "ang", "aw", "y", "b", "chyh", "n", "ng", "ô", "o", "zawn"), sorted)
    }

    @Test
    fun `N then A sorts before NG`() {
        assertTrue(MaraAlphabet.sortKey("nana") < MaraAlphabet.sortKey("nga"))
    }

    @Test
    fun `accents other than O-circumflex do not change order`() {
        assertEquals(MaraAlphabet.sortKey("tlâh"), MaraAlphabet.sortKey("tlah"))
    }

    @Test
    fun `punctuation and spaces are ignored in the sort key`() {
        assertEquals(MaraAlphabet.sortKey("hnôhlâ a sy."), MaraAlphabet.sortKey("hnôhlâasy"))
    }

    @Test
    fun `digits sort before letters`() {
        assertTrue(MaraAlphabet.sortKey("9a") < MaraAlphabet.sortKey("a"))
    }
}

class EnglishAlphabetTest {
    @Test
    fun `buckets by first letter ignoring accents and punctuation`() {
        assertEquals("A", EnglishAlphabet.bucketOf("aardvark"))
        assertEquals("E", EnglishAlphabet.bucketOf("Éclair"))
        assertEquals("I", EnglishAlphabet.bucketOf("\"I am fine\""))
        assertEquals(Alphabet.OTHER, EnglishAlphabet.bucketOf("42"))
    }

    @Test
    fun `sort key orders alphabetically`() {
        assertEquals(listOf("a", "aback", "abacus", "b"), listOf("b", "abacus", "a", "aback").sortedBy { EnglishAlphabet.sortKey(it) })
    }
}

class HighlightMatcherTest {
    @Test
    fun `finds matches ignoring case and accents in original offsets`() {
        assertEquals(listOf(0..2), HighlightMatcher.ranges("Tlâh", "tla"))
        assertEquals(listOf(0..0, 2..2), HighlightMatcher.ranges("a-a", "a"))
    }

    @Test
    fun `empty query or no match gives no ranges`() {
        assertTrue(HighlightMatcher.ranges("hello", "").isEmpty())
        assertTrue(HighlightMatcher.ranges("hello", "xyz").isEmpty())
    }
}

class ListFieldTest {
    @Test
    fun `parses JSON arrays`() {
        assertEquals(listOf("a", "b"), ListField.parseWords("""["a","b"]"""))
        assertEquals(listOf("One book.", "Two, books."), ListField.parseExamples("""["One book.","Two, books."]"""))
    }

    @Test
    fun `plain text words split on commas but examples stay whole`() {
        assertEquals(listOf("big", "large"), ListField.parseWords("big, large"))
        assertEquals(listOf("Samaw, na tlâh ma?"), ListField.parseExamples("Samaw, na tlâh ma?"))
    }

    @Test
    fun `malformed or empty input never throws`() {
        assertTrue(ListField.parseWords(null).isEmpty())
        assertTrue(ListField.parseWords("   ").isEmpty())
        assertEquals(listOf("[broken"), ListField.parseExamples("[broken"))
    }
}
