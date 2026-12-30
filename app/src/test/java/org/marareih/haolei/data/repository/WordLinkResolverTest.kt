package org.marareih.haolei.data.repository

import androidx.test.ext.junit.runners.AndroidJUnit4
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.marareih.haolei.data.local.DictionaryChanges
import org.marareih.haolei.data.local.DictionaryDao
import org.marareih.haolei.data.local.DictionaryDatabase
import org.marareih.haolei.data.local.DictionaryWriter
import org.marareih.haolei.domain.text.DictLang
import org.marareih.haolei.sync.FakeGate
import org.marareih.haolei.testing.TestData.entry
import org.marareih.haolei.testing.TestData.meaning
import org.marareih.haolei.testing.TestData.newDb
import org.marareih.haolei.testing.TestData.payload

/**
 * A link from the website, resolved on the phone: the word's page if the local dictionary has it (any capital letters, any accents),
 * otherwise the normal search. It uses the local dictionary only, sets the search direction, and never throws.
 */
@RunWith(AndroidJUnit4::class)
class WordLinkResolverTest {
    private lateinit var db: DictionaryDatabase
    private lateinit var prefs: UserPreferencesRepository
    private val site = "https://dic.marareih.org/word"

    @Before fun setUp() {
        db = newDb()
        prefs = mockk(relaxed = true)
        runBlocking {
            DictionaryWriter(db).apply(
                DictionaryChanges(
                    listOf(
                        payload(entry(1, "tomorrow", "zân"), meaning(10, 1, "The day after today.")),
                        payload(entry(2, "hello", "kâsâw"), meaning(20, 2, "A greeting.")),
                        payload(entry(3, "go out with sb", "mara3"), meaning(30, 3, "To date someone.")),
                        payload(entry(4, "be/go bananas", "mara4"), meaning(40, 4, "To go crazy.")),
                    )
                )
            )
        }
    }

    @After fun tearDown() { db.close() }

    private fun resolver(ready: Boolean = true) = WordLinkResolver(db.dictionaryDao(), FakeGate(ready), prefs)
    private fun resolve(url: String?, resolver: WordLinkResolver = resolver()) = runBlocking { resolver.resolve(url) }

    @Test fun `an English word that is on the phone opens its page`() =
        assertEquals(LinkTarget.Entry(1, DictLang.EN), resolve("$site/en/tomorrow"))

    @Test fun `capital letters do not matter`() {
        assertEquals(LinkTarget.Entry(1, DictLang.EN), resolve("$site/en/TOMORROW"))
        assertEquals(LinkTarget.Entry(1, DictLang.EN), resolve("$site/en/ToMoRRoW"))
    }

    @Test fun `a Mara word opens its page, with or without its accents`() {
        assertEquals(LinkTarget.Entry(2, DictLang.MRH), resolve("$site/mrh/k%C3%A2s%C3%A2w"))
        assertEquals(LinkTarget.Entry(2, DictLang.MRH), resolve("$site/mrh/K%C3%82S%C3%82W"))
        assertEquals(LinkTarget.Entry(2, DictLang.MRH), resolve("$site/mrh/kasaw"))
    }

    @Test fun `words with spaces and slashes`() {
        assertEquals(LinkTarget.Entry(3, DictLang.EN), resolve("$site/en/go%20out%20with%20sb"))
        assertEquals(LinkTarget.Entry(4, DictLang.EN), resolve("$site/en/be%2Fgo%20bananas"))
    }

    @Test fun `the language in the link decides where to look`() {
        // "zan" is a Mara word of entry 1: in the English direction it is not a headword.
        assertEquals(LinkTarget.NotFound("zân", DictLang.EN), resolve("$site/en/z%C3%A2n"))
        assertEquals(LinkTarget.Entry(1, DictLang.MRH), resolve("$site/mrh/z%C3%A2n"))
    }

    @Test fun `a word that is not there is the normal search with the term in it`() {
        assertEquals(LinkTarget.NotFound("nonexistent", DictLang.EN), resolve("$site/en/nonexistent"))
        assertEquals(LinkTarget.NotFound("tomorrowland", DictLang.EN), resolve("$site/en/tomorrowland")) // a prefix is not the word
    }

    @Test fun `a link is data, never SQL`() {
        val hostile = "x%27%3B%20DROP%20TABLE%20entries%3B--"
        assertEquals(LinkTarget.NotFound("x'; DROP TABLE entries;--", DictLang.EN), resolve("$site/en/$hostile"))
        assertEquals(LinkTarget.NotFound("%", DictLang.EN), resolve("$site/en/%25"))   // LIKE wildcards are plain text
        assertEquals(LinkTarget.NotFound("_", DictLang.EN), resolve("$site/en/_"))
        assertEquals(4, runBlocking { db.dictionaryDao().entryCount() })
    }

    @Test fun `anything that is not a word link is the home screen, and changes nothing`() {
        for (url in listOf(null, "", "https://dic.marareih.org/", "$site/fr/tomorrow", "$site/en/", "http://dic.marareih.org/word/en/tomorrow", "https://evil.example/word/en/tomorrow")) {
            assertEquals("$url", LinkTarget.Home, resolve(url))
        }
        coVerify(exactly = 0) { prefs.updateSearchDirection(any()) }
    }

    @Test fun `the search direction follows the link, found or not`() {
        resolve("$site/en/tomorrow")
        coVerify(exactly = 1) { prefs.updateSearchDirection(SearchDirection.EN_MRH) }
        resolve("$site/mrh/kasaw")
        coVerify(exactly = 1) { prefs.updateSearchDirection(SearchDirection.MRH_EN) }
        resolve("$site/mrh/nothing-here")
        coVerify(exactly = 2) { prefs.updateSearchDirection(SearchDirection.MRH_EN) }
    }

    @Test fun `it still looks when the dictionary says it is not ready`() =
        assertEquals(LinkTarget.Entry(1, DictLang.EN), resolve("$site/en/tomorrow", resolver(ready = false)))

    @Test fun `an unreadable database is the home screen, not a crash`() {
        val broken = mockk<DictionaryDao> { coEvery { findByTerm(any(), any()) } throws IllegalStateException("database is gone") }
        assertEquals(LinkTarget.Home, resolve("$site/en/tomorrow", WordLinkResolver(broken, FakeGate(), prefs)))
    }

    @Test fun `an empty dictionary finds nothing and says so`() {
        runBlocking { DictionaryWriter(db).apply(DictionaryChanges(emptyList(), deletedIds = setOf(1, 2, 3, 4))) }
        assertEquals(LinkTarget.NotFound("tomorrow", DictLang.EN), resolve("$site/en/tomorrow"))
    }
}
