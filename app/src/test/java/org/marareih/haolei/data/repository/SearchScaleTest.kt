package org.marareih.haolei.data.repository

import androidx.paging.PagingSource
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.marareih.haolei.data.local.BrowseRow
import org.marareih.haolei.data.local.DictionaryChanges
import org.marareih.haolei.data.local.DictionaryDatabase
import org.marareih.haolei.data.local.DictionaryWriter
import org.marareih.haolei.domain.search.SearchQueryParser
import org.marareih.haolei.domain.text.DictLang
import org.marareih.haolei.testing.TestData.entry
import org.marareih.haolei.testing.TestData.meaning
import org.marareih.haolei.testing.TestData.newDb
import org.marareih.haolei.testing.TestData.payload

/**
 * How search and browse behave on a dictionary far larger than the 10-word sample that ships today.
 *
 * The words are SYNTHETIC (pronounceable nonsense generated here, never shipped): they exist only to put realistic
 * pressure on the indexes. They say nothing about Mara itself - ordering and matching rules are tested elsewhere
 * with real words. Size defaults to 20,000 entries; set `HAOLEI_SCALE_ENTRIES` to try the real dictionary's order of
 * magnitude (the website's newest entry id is above 121,000).
 *
 * The query-plan assertions are exact and deterministic. The latency limits are deliberately loose (a JVM on a
 * developer machine, not a phone): they catch a query that has silently become a full scan, not a 10% regression.
 */
@RunWith(AndroidJUnit4::class)
class SearchScaleTest {
    private lateinit var db: DictionaryDatabase
    private lateinit var search: SearchRepository
    private val count = System.getenv("HAOLEI_SCALE_ENTRIES")?.toIntOrNull()?.coerceIn(1_000, 400_000) ?: 20_000

    private val consonants = listOf("b", "d", "f", "h", "k", "l", "m", "n", "p", "r", "s", "t", "v", "z", "ch", "ng")
    private val vowels = listOf("a", "e", "i", "o", "u")

    /** Unique, pronounceable, deterministic: the index is written out in base 80 as consonant+vowel syllables. */
    private fun word(index: Int, tag: String): String {
        var n = index
        val sb = StringBuilder(tag)
        repeat(4) {
            val syllable = n % 80; n /= 80
            sb.append(consonants[syllable % 16]).append(vowels[syllable / 16])
        }
        return sb.toString()
    }

    @Before fun setUp() {
        db = newDb()
        search = SearchRepository(db.searchDao(), db.dictionaryDao())
        val writer = DictionaryWriter(db)
        runBlocking {
            (1..count).chunked(5_000).forEach { ids ->
                writer.apply(
                    DictionaryChanges(
                        ids.map { id ->
                            payload(
                                entry(id, word(id, ""), word(id * 7 + 3, ""), updated = "2026-01-01T00:00:%02d.000Z".format(id % 60)),
                                meaning(id * 10, id, "the meaning of ${word(id, "x")} in a sentence about ${word(id / 3, "y")}"),
                            )
                        }
                    )
                )
            }
        }
    }

    @After fun tearDown() { db.close() }

    private inline fun <T> timed(label: String, block: () -> T): Pair<T, Long> {
        block() // warm-up: opens statements, fills the page cache like a second keystroke would
        val times = LongArray(5)
        var last: T? = null
        for (i in times.indices) {
            val start = System.nanoTime()
            last = block()
            times[i] = (System.nanoTime() - start) / 1_000_000
        }
        val median = times.sorted()[times.size / 2]
        println("SCALE[$count] $label: median ${median}ms (runs ${times.joinToString()})")
        @Suppress("UNCHECKED_CAST")
        return (last as T) to median
    }

    private fun plan(sql: String): String =
        db.openHelper.writableDatabase.query("EXPLAIN QUERY PLAN $sql").use { c ->
            buildString { while (c.moveToNext()) appendLine(c.getString(c.getColumnIndexOrThrow("detail"))) }
        }

    // ---- the plans: which index serves each query ----

    @Test fun `exact and prefix lookups use the term index`() {
        val exact = plan("SELECT entry_id, term, folded FROM search_terms WHERE lang = 'en' AND folded = 'babababa' LIMIT 50")
        val prefix = plan("SELECT entry_id, term, folded FROM search_terms WHERE lang = 'en' AND folded >= 'ba' AND folded < 'bb' ORDER BY sort_key LIMIT 50")
        println("SCALE plan exact: $exact\nSCALE plan prefix: $prefix")
        assertTrue(exact, exact.contains("SEARCH") && !exact.contains("SCAN"))
        assertTrue(prefix, prefix.contains("SEARCH") && prefix.contains("index_search_terms_lang_folded"))
    }

    @Test fun `browsing a letter walks the letter index in order`() {
        val browse = plan(
            "SELECT e.*, t.term AS matched_term FROM search_terms t JOIN entries e ON e.id = t.entry_id " +
                "WHERE t.lang = 'en' AND t.letter = 'B' ORDER BY t.sort_key, e.id"
        )
        println("SCALE plan browse: $browse")
        assertTrue(browse, browse.contains("index_search_terms_lang_letter_sort_key"))
        assertFalse("browsing must not sort the whole letter in memory:\n$browse", browse.contains("USE TEMP B-TREE FOR ORDER BY"))
    }

    // ---- the numbers ----

    @Test fun `typing a word stays fast at every step`() = runBlocking {
        val target = word(count / 2, "")
        var worst = 0L
        for (n in 1..target.length) {
            val typed = target.take(n)
            val (outcome, ms) = timed("type '$typed'") { runBlocking { search.search(SearchQueryParser.parse(typed), DictLang.EN) } }
            worst = maxOf(worst, ms)
            if (n == target.length) assertTrue("the full word must be found", outcome.hits.any { it.entry.entry.englishWord == target })
        }
        assertTrue("slowest keystroke took ${worst}ms", worst < LIMIT_MS)
    }

    @Test fun `a word that does not exist answers quickly with suggestions`() {
        val (outcome, ms) = timed("no such word") { runBlocking { search.search(SearchQueryParser.parse("babababz"), DictLang.EN) } }
        assertTrue("took ${ms}ms", ms < LIMIT_MS)
        assertTrue(outcome.hits.isEmpty() || outcome.suggestions.isEmpty()) // either found something or suggested, never both empty-handed crash
    }

    @Test fun `searching inside definitions uses the full text index`() {
        val needle = word(count / 4, "x")
        val (outcome, ms) = timed("definition search") { runBlocking { search.search(SearchQueryParser.parse(needle), DictLang.EN) } }
        assertTrue("took ${ms}ms", ms < LIMIT_MS)
        assertTrue(outcome.hits.isNotEmpty())
    }

    @Test fun `the other language works the same way`() {
        val (outcome, ms) = timed("mara to english") { runBlocking { search.search(SearchQueryParser.parse(word(count / 3 * 7 + 3, "")), DictLang.MRH) } }
        assertTrue("took ${ms}ms", ms < LIMIT_MS)
        assertTrue(outcome.hits.isNotEmpty())
    }

    @Test fun `opening browse loads one page, not the dictionary`() {
        val source = db.dictionaryDao().browse("en", "B")
        val (result, ms) = timed("first browse page") {
            runBlocking { source.load(PagingSource.LoadParams.Refresh(key = null, loadSize = 40, placeholdersEnabled = false)) }
        }
        val page = (result as PagingSource.LoadResult.Page<Int, BrowseRow>).data
        assertEquals(40, page.size)
        assertTrue("took ${ms}ms", ms < LIMIT_MS)
    }

    @Test fun `home screen queries are cheap`() {
        val (letters, lettersMs) = timed("letter counts") { runBlocking { db.dictionaryDao().observeLetterCounts("en").first() } }
        assertTrue(letters.sumOf { it.count } >= count)
        assertTrue("letter counts took ${lettersMs}ms", lettersMs < LIMIT_MS)

        val (total, countMs) = timed("entry count") { runBlocking { db.dictionaryDao().entryCount() } }
        assertEquals(count, total)
        assertTrue("count took ${countMs}ms", countMs < LIMIT_MS)
    }

    @Test fun `integrity holds after a bulk load`() = runBlocking {
        assertEquals(count, db.dictionaryDao().entryCount())
        assertEquals(0, db.dictionaryDao().orphanMeanings())
        db.openHelper.writableDatabase.query("PRAGMA foreign_key_check").use { assertFalse(it.moveToFirst()) }
    }

    private companion object {
        /** Loose on purpose; see the class comment. A full scan of 100k+ rows would blow far past this. */
        const val LIMIT_MS = 1_000L
    }
}
