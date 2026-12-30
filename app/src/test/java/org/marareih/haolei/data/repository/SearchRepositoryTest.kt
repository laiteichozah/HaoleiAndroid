package org.marareih.haolei.data.repository

import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.marareih.haolei.data.local.DictionaryChanges
import org.marareih.haolei.data.local.DictionaryDatabase
import org.marareih.haolei.data.local.DictionaryWriter
import org.marareih.haolei.domain.search.MatchKind
import org.marareih.haolei.domain.search.SearchQuery
import org.marareih.haolei.domain.search.SearchQueryParser
import org.marareih.haolei.domain.text.DictLang
import org.marareih.haolei.testing.TestData.entry
import org.marareih.haolei.testing.TestData.meaning
import org.marareih.haolei.testing.TestData.newDb
import org.marareih.haolei.testing.TestData.payload

@RunWith(AndroidJUnit4::class)
class SearchRepositoryTest {
    private lateinit var db: DictionaryDatabase
    private lateinit var search: SearchRepository

    @Before fun setUp() {
        db = newDb()
        search = SearchRepository(db.searchDao(), db.dictionaryDao())
        runBlocking {
            DictionaryWriter(db).apply(
                DictionaryChanges(
                    listOf(
                        payload(entry(1, "hello", "samaw, chibai", "interjection", "2026-01-01T00:00:00Z"),
                            meaning(10, 1, "A common greeting.", example = "Samaw, na tlâh ma? (Hello, how are you?)")),
                        payload(entry(2, "water", "ti", "noun", "2026-03-01T00:00:00Z"),
                            meaning(20, 2, "Clear liquid to drink.", example = """["I want to drink water."]""")),
                        payload(entry(3, "waterfall", "ti tlâh", "noun", "2026-02-01T00:00:00Z"), meaning(30, 3, "Water falling from a height.")),
                        payload(entry(4, "fresh water", "ti thlai", "noun", "2026-01-15T00:00:00Z")),
                        payload(entry(5, "good", "tlâh, tlahpi", "adjective", "2026-01-20T00:00:00Z"), meaning(50, 5, "Of high quality.")),
                        payload(entry(6, "road", "lôh", "noun"), meaning(60, 6, "A way between places.")),
                        payload(entry(7, "to run", "tlai", "verb"), meaning(70, 7, "Move fast on foot.")),
                        payload(entry(8, "abacus", "hihsâna phokha", "noun"), meaning(80, 8, "A counting frame.")),
                    )
                )
            )
        }
    }

    @After fun tearDown() { db.close() }

    private fun find(text: String, lang: DictLang = DictLang.EN, sort: SearchSort = SearchSort.RELEVANCE) =
        runBlocking { search.search(SearchQueryParser.parse(text), lang, sort) }

    private fun ids(text: String, lang: DictLang = DictLang.EN) = find(text, lang).hits.map { it.entry.entry.id }

    @Test fun `exact match first, then prefix, then later-word match`() {
        val hits = find("water").hits
        assertEquals(listOf(2, 3, 4), hits.take(3).map { it.entry.entry.id })
        assertEquals(listOf(MatchKind.EXACT, MatchKind.PREFIX, MatchKind.WORD_PREFIX), hits.take(3).map { it.kind })
    }

    @Test fun `search is case insensitive`() {
        assertEquals(ids("water"), ids("WATER"))
    }

    @Test fun `accents are ignored in both directions`() {
        assertEquals(5, ids("tlah", DictLang.MRH).first())   // exact translation "tlâh" of "good"
        assertTrue(ids("tlâh", DictLang.MRH).containsAll(listOf(5, 3)))
        assertEquals(listOf(6), ids("loh", DictLang.MRH))     // plain o finds ô
    }

    @Test fun `each translation of an entry is searchable on its own`() {
        assertEquals(1, ids("chibai", DictLang.MRH).single())
        assertEquals(1, ids("samaw", DictLang.MRH).single())
    }

    @Test fun `the shown headword is the term that matched`() {
        val hit = find("chibai", DictLang.MRH).hits.single()
        assertEquals("chibai", hit.headword)
        assertEquals("hello", hit.translation)
    }

    @Test fun `a word of the other language falls back to the other direction`() {
        val hit = find("samaw", DictLang.EN).hits.first()
        assertEquals(1, hit.entry.entry.id)
        assertTrue(hit.crossLanguage)
        // The English example sentence contains "Samaw"; that meaning-only match must not suppress the translation.
        assertEquals(MatchKind.EXACT, hit.kind)
    }

    @Test fun `definitions are searched`() {
        val hits = find("greeting").hits
        assertEquals(listOf(1), hits.map { it.entry.entry.id })
        assertEquals(MatchKind.DEFINITION, hits.single().kind)
    }

    @Test fun `examples are searched and rank below definitions`() {
        val hits = find("drink").hits
        assertEquals(2, hits.first().entry.entry.id)
        assertEquals(MatchKind.DEFINITION, hits.first().kind) // "Clear liquid to drink." is the definition
        assertEquals(MatchKind.EXAMPLE, find("how are you").hits.first().kind)
    }

    @Test fun `meaning search folds accents too`() {
        assertEquals(listOf(8), ids("hihsana", DictLang.MRH).take(1))
    }

    @Test fun `a headword hit outranks a meaning hit for the same entry`() {
        val hit = find("water").hits.first { it.entry.entry.id == 2 }
        assertEquals(MatchKind.EXACT, hit.kind)
    }

    @Test fun `pos operator filters`() {
        assertEquals(listOf(3, 4), ids("pos:noun water").filter { it != 2 })
        assertTrue(ids("pos:verb water").isEmpty())
        assertEquals(listOf(7), ids("pos:verb tlai", DictLang.MRH))
    }

    @Test fun `starts operator filters by the shown headword`() {
        assertEquals(listOf(4), ids("starts:fre water"))
        // "ti tlâh" also matches the text, but its headword does not START with "tlah", so the filter drops it.
        assertEquals(listOf(5), ids("starts:tlah tlah", DictLang.MRH))
    }

    @Test fun `starts alone lists everything beginning that way`() {
        assertEquals(setOf(2, 3), ids("starts:water").toSet())
    }

    @Test fun `has example and has meaning operators`() {
        val withExample = ids("has:example water")
        assertTrue(2 in withExample)
        assertFalse(3 in withExample)
        assertTrue(4 !in ids("has:meaning water")) // "fresh water" has no definition
        assertTrue(3 in ids("has:meaning water"))
    }

    @Test fun `quotes mean exact only`() {
        assertEquals(listOf(2), ids("\"water\""))
        assertTrue(ids("\"wat\"").isEmpty())
    }

    @Test fun `unsupported operators are reported`() {
        val outcome = find("has:audio hello")
        assertEquals(listOf("has:audio"), outcome.unsupportedOperators)
        assertEquals(1, outcome.hits.first().entry.entry.id)
    }

    @Test fun `typos produce suggestions only when nothing matched`() {
        val outcome = find("watr")
        assertTrue(outcome.hits.isEmpty() || outcome.hits.all { it.kind != MatchKind.EXACT })
        val none = find("watrr")
        assertTrue(none.hits.isEmpty())
        assertTrue("water" in none.suggestions)
        assertTrue(find("water").suggestions.isEmpty())
    }

    @Test fun `like wildcards typed by the user are literal`() {
        assertTrue(ids("%").isEmpty())
        assertTrue(ids("_ater").isEmpty())
    }

    @Test fun `nonsense and blank queries are harmless`() {
        assertTrue(find("   ").hits.isEmpty())
        assertTrue(ids("\"\"\"").isEmpty())
        assertTrue(ids("((((").isEmpty())
        assertTrue(ids("a\"b-c*d").size >= 0)
    }

    @Test fun `sort options reorder the same results`() {
        val relevance = find("water", sort = SearchSort.RELEVANCE).hits.map { it.entry.entry.id }
        val alphabetical = find("water", sort = SearchSort.ALPHABETICAL).hits.map { it.headword }
        val recent = find("water", sort = SearchSort.RECENT).hits.map { it.entry.entry.id }
        assertEquals(setOf(2, 3, 4), relevance.toSet())
        assertEquals(listOf("fresh water", "water", "waterfall"), alphabetical)
        assertEquals(listOf(2, 3, 4), recent) // updated_at 2026-03, 2026-02, 2026-01-15
    }

    @Test fun `autocomplete returns shortest completions first`() = runBlocking {
        assertEquals(listOf("water", "waterfall"), search.autocomplete("wat", DictLang.EN))
        assertTrue(search.autocomplete("", DictLang.EN).isEmpty())
    }

    @Test fun `results are capped`() {
        runBlocking {
            DictionaryWriter(db).apply(DictionaryChanges((100..400).map { payload(entry(it, "bulk$it", "m$it")) }))
        }
        val outcome = runBlocking { search.search(SearchQuery(text = "bulk"), DictLang.EN, limit = 50) }
        assertEquals(50, outcome.hits.size)
    }
}
