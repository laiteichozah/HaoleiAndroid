package org.marareih.haolei.quicklookup

import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.marareih.haolei.data.local.DictionaryChanges
import org.marareih.haolei.data.local.DictionaryDatabase
import org.marareih.haolei.data.local.DictionaryWriter
import org.marareih.haolei.data.repository.SearchRepository
import org.marareih.haolei.domain.text.DictLang
import org.marareih.haolei.testing.TestData.entry
import org.marareih.haolei.testing.TestData.meaning
import org.marareih.haolei.testing.TestData.newDb
import org.marareih.haolei.testing.TestData.payload

@RunWith(AndroidJUnit4::class)
class LookupRepoTest {
    private lateinit var db: DictionaryDatabase
    private lateinit var repo: QuickLookupRepository

    @Before fun setUp() {
        db = newDb()
        repo = QuickLookupRepository(db.dictionaryDao(), SearchRepository(db.searchDao(), db.dictionaryDao()))
        runBlocking {
            DictionaryWriter(db).apply(
                DictionaryChanges(
                    listOf(
                        payload(entry(1, "hello", "samaw, chibai", "interjection"), meaning(10, 1, "A common greeting.", example = """["Hello, how are you?"]""")),
                        payload(entry(2, "walk", "lêng", "verb"), meaning(20, 2, "Move on foot.")),
                        payload(entry(3, "ice cream", "ai-si", "noun"), meaning(30, 3, "A frozen dessert.")),
                        payload(entry(4, "well-known", "hmingthang", "adjective"), meaning(40, 4, "Known by many.")),
                        payload(entry(5, "child", "naupang", "noun"), meaning(50, 5, "A young person.")),
                        payload(entry(6, "go", "kal", "verb"), meaning(60, 6, "Move from here.")),
                        payload(entry(7, "dog", "ui", "noun"), meaning(70, 7, "A pet animal.")),
                        payload(entry(8, "good", "tlâh, tlahpi", "adjective"), meaning(80, 8, "Of high quality.")),
                        payload(entry(9, "bank", "ngûl", "noun"), meaning(90, 9, "Edge of a river.")),
                        payload(entry(10, "bank", "sumdawh", "noun"), meaning(100, 10, "Where money is kept.")),
                        payload(entry(11, "walks", "lêng-te", "noun"), meaning(110, 11, "A path for walking.")),
                        payload(entry(12, "run", "tlai", "verb"), meaning(120, 12, "Move fast.")),
                        payload(entry(13, "make", "tuah", "verb"), meaning(130, 13, "Create.")),
                        payload(entry(14, "box", "bawm", "noun"), meaning(140, 14, "A container.")),
                    )
                )
            )
        }
    }

    @After fun tearDown() { db.close() }

    private fun look(text: String) = runBlocking { repo.lookup(text) }
    private fun found(text: String) = look(text) as LookupOutcome.Found
    private fun notFound(text: String) = look(text) as LookupOutcome.NotFound

    @Test fun `an English headword is found directly`() {
        val f = found("hello")
        assertEquals(DictLang.EN, f.lang)
        assertEquals("hello", f.headword)
        assertNull(f.matchedForm)
        assertEquals(listOf(1), f.entries.map { it.entry.id })
    }

    @Test fun `case does not matter and the dictionary's own spelling is shown`() {
        val f = found("HELLO")
        assertEquals("hello", f.headword)
        assertEquals("ice cream", found("Ice Cream").headword)
    }

    @Test fun `hyphen and space are interchangeable`() {
        assertEquals(3, found("ice-cream").entries.single().entry.id)
        assertEquals(4, found("well known").entries.single().entry.id)
        assertEquals("well-known", found("well known").headword)
    }

    @Test fun `an inflected form finds its base word and says so`() {
        val walked = found("walked")
        assertEquals(2, walked.entries.single().entry.id)
        assertEquals("walk", walked.matchedForm)
        assertEquals("child", found("children").matchedForm)
        assertEquals("go", found("went").matchedForm)
        assertEquals("dog", found("dogs").matchedForm)
        assertEquals("run", found("running").matchedForm)
        assertEquals("make", found("making").matchedForm)
        assertEquals("box", found("boxes").matchedForm)
        assertEquals("good", found("better").matchedForm)
    }

    @Test fun `an exact headword beats an inflected guess`() {
        val f = found("walks") // "walks" is its own entry (11); it must not be read as "walk" + s
        assertEquals(11, f.entries.single().entry.id)
        assertNull(f.matchedForm)
    }

    @Test fun `a Mara word is found in the other direction`() {
        val f = found("lêng")
        assertEquals(DictLang.MRH, f.lang)
        assertEquals("lêng", f.headword)
        assertEquals(2, f.entries.first().entry.id)
    }

    @Test fun `Mara accents are optional`() {
        val f = found("tlah")
        assertEquals(DictLang.MRH, f.lang)
        assertEquals("tlâh", f.headword)
        assertEquals(8, f.entries.single().entry.id)
    }

    @Test fun `every translation of an entry is findable`() {
        assertEquals(1, found("chibai").entries.single().entry.id)
        assertEquals(1, found("samaw").entries.single().entry.id)
    }

    @Test fun `homographs come back together in a stable order`() {
        assertEquals(listOf(9, 10), found("bank").entries.map { it.entry.id })
    }

    @Test fun `unknown text is not found, and says what it was`() {
        val n = notFound("zebra")
        assertEquals("zebra", n.query)
        assertTrue(n.suggestions.isEmpty())
        assertTrue(n.words.isEmpty())
    }

    @Test fun `a near miss suggests close headwords`() {
        assertTrue("hello" in notFound("helo").suggestions)
        assertTrue("hello" in notFound("hellp").suggestions)
    }

    @Test fun `an unknown phrase offers its separate words`() {
        val n = notFound("blue hello")
        assertEquals(listOf("blue", "hello"), n.words)
    }

    @Test fun `a phrase with too many words offers none`() {
        assertTrue(notFound("a b c d e f g h").words.isEmpty())
    }

    @Test fun `suggestions never repeat the query and are at most five`() {
        val n = notFound("gooo")
        assertTrue(n.suggestions.size <= 5)
        assertTrue(n.suggestions.none { it.equals("gooo", ignoreCase = true) })
    }

    @Test fun `the entry carries its meanings so nothing else has to be loaded`() {
        val m = found("hello").entries.single().meanings.single()
        assertEquals("A common greeting.", m.definition)
    }

    @Test fun `lookups stay fast on a large dictionary`() {
        runBlocking {
            DictionaryWriter(db).apply(
                DictionaryChanges((1000..6000).map { payload(entry(it, "word$it", "mara$it"), meaning(it * 10, it, "definition $it")) }),
            )
        }
        val start = System.nanoTime()
        repeat(100) {
            assertTrue(look("word${1000 + it * 37}") is LookupOutcome.Found)
            assertTrue(look("walked") is LookupOutcome.Found)
            assertTrue(look("nothinghere$it") is LookupOutcome.NotFound)
        }
        val millis = (System.nanoTime() - start) / 1_000_000
        // 300 lookups in 5,000+ entries; generous on purpose (a slow CI machine) but a full table scan each time would not fit.
        assertTrue("took ${millis}ms", millis < 15_000)
    }
}
