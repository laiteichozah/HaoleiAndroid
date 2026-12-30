package org.marareih.haolei.domain.search

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.marareih.haolei.data.local.TermHit

class SearchQueryParserTest {

    @Test
    fun `plain text has no filters`() {
        val q = SearchQueryParser.parse("hello")
        assertEquals("hello", q.text)
        assertFalse(q.hasFilters)
        assertFalse(q.exact)
    }

    @Test
    fun `pos operator is extracted and removed from the text`() {
        val q = SearchQueryParser.parse("pos:Noun water")
        assertEquals("water", q.text)
        assertEquals("noun", q.partOfSpeech)
    }

    @Test
    fun `starts and has operators`() {
        val q = SearchQueryParser.parse("starts:CH has:example has:meaning")
        assertEquals("", q.text)
        assertEquals("ch", q.startsWith)
        assertTrue(q.requireExample)
        assertTrue(q.requireMeaning)
        assertFalse(q.isBlank) // a bare starts: filter is still a searchable query
    }

    @Test
    fun `quoted text means exact match`() {
        val q = SearchQueryParser.parse("\"water\"")
        assertTrue(q.exact)
        assertEquals("water", q.text)
    }

    @Test
    fun `unsupported operators are reported not silently dropped`() {
        val q = SearchQueryParser.parse("has:audio hello")
        assertEquals("hello", q.text)
        assertEquals(listOf("has:audio"), q.unsupported)
        assertFalse(q.requireExample)
    }

    @Test
    fun `an operator with no value is reported`() {
        assertEquals(listOf("pos:"), SearchQueryParser.parse("pos: tree").unsupported)
    }

    @Test
    fun `colon inside a normal word is not an operator`() {
        val q = SearchQueryParser.parse("re:start")
        assertEquals("re:start", q.text)
        assertTrue(q.unsupported.isEmpty())
    }

    @Test
    fun `blank input is blank`() {
        assertTrue(SearchQueryParser.parse("   ").isBlank)
    }

    @Test
    fun `folded text ignores accents`() {
        assertEquals("tlah", SearchQueryParser.parse("Tlâh").folded)
    }
}

class SearchRankerTest {

    @Test
    fun `kinds rank exact then prefix then word-prefix then definition then example then fuzzy`() {
        val scores = listOf(MatchKind.EXACT, MatchKind.PREFIX, MatchKind.WORD_PREFIX, MatchKind.DEFINITION, MatchKind.EXAMPLE, MatchKind.FUZZY)
            .map { SearchRanker.score(it, "x", "x", crossLanguage = false) }
        assertEquals(scores.sortedDescending(), scores)
        assertEquals(scores.size, scores.toSet().size)
    }

    @Test
    fun `among prefix matches the shorter completion wins`() {
        val short = SearchRanker.score(MatchKind.PREFIX, "abacus", "ab", false)
        val long = SearchRanker.score(MatchKind.PREFIX, "abandonment", "ab", false)
        assertTrue(short > long)
    }

    @Test
    fun `cross language hits rank below same-direction hits of the same kind`() {
        assertTrue(SearchRanker.score(MatchKind.PREFIX, "ab", "ab", false) > SearchRanker.score(MatchKind.PREFIX, "ab", "ab", true))
    }

    @Test
    fun `an exact cross-language match still beats a same-language fuzzy match`() {
        assertTrue(SearchRanker.score(MatchKind.EXACT, "a", "a", true) > SearchRanker.score(MatchKind.FUZZY, "a", "b", false))
    }
}

class FtsQueryTest {
    @Test
    fun `every word becomes a lower-case prefix term`() {
        assertEquals("fresh* wat*", FtsQuery.build("Fresh Wat"))
        assertEquals("definition:wat*", FtsQuery.build("wat", "definition"))
    }

    @Test
    fun `fts syntax in user input cannot get through`() {
        assertEquals("a* b*", FtsQuery.build("\"a\" -b*"))
        assertEquals("or*", FtsQuery.build("OR")) // operators are upper-case only; lower-casing makes it a word
        assertNull(FtsQuery.build("\"*()-"))
    }

    @Test
    fun `non-latin letters and digits are kept`() {
        assertEquals("tlâh* 42*", FtsQuery.build("Tlâh 42"))
    }

    @Test
    fun `like metacharacters are escaped`() {
        assertEquals("100\\%\\_\\\\", escapeLike("100%_\\"))
    }
}

class SpellingSuggesterTest {
    private fun hit(id: Int, word: String) = TermHit(id, word, word.lowercase())

    @Test
    fun `distance counts insert delete substitute and transposition as one`() {
        assertEquals(0, SpellingSuggester.distance("water", "water"))
        assertEquals(1, SpellingSuggester.distance("water", "watr"))
        assertEquals(1, SpellingSuggester.distance("water", "wader"))
        assertEquals(1, SpellingSuggester.distance("water", "wtaer")) // adjacent swap
        assertEquals(2, SpellingSuggester.distance("water", "waterxx"))
    }

    @Test
    fun `distance stops early past the limit`() {
        assertTrue(SpellingSuggester.distance("abcdef", "uvwxyz", limit = 2) > 2)
        assertTrue(SpellingSuggester.distance("a", "abcdefgh", limit = 2) > 2)
    }

    @Test
    fun `suggests closest words first and never the query itself`() {
        val candidates = listOf(hit(1, "water"), hit(2, "waiter"), hit(3, "wafer"), hit(4, "elephant"), hit(5, "watter"))
        val result = SpellingSuggester.suggest("watr", candidates)
        assertEquals("water", result.first())
        assertFalse(result.contains("elephant"))
        assertFalse(SpellingSuggester.suggest("water", candidates).contains("water"))
    }

    @Test
    fun `short words tolerate one slip long words two`() {
        assertEquals(1, SpellingSuggester.maxDistanceFor(4))
        assertEquals(2, SpellingSuggester.maxDistanceFor(8))
        assertTrue(SpellingSuggester.suggest("cat", listOf(hit(1, "dog"))).isEmpty())
    }

    @Test
    fun `result is limited and distinct`() {
        val candidates = (1..10).map { hit(it, "wate$it") } + hit(99, "wate1")
        val result = SpellingSuggester.suggest("wate", candidates, max = 3)
        assertEquals(3, result.size)
        assertEquals(result.distinct(), result)
    }
}
