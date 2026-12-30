package org.marareih.haolei.data.local

import android.database.sqlite.SQLiteConstraintException
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.marareih.haolei.testing.TestData.entry
import org.marareih.haolei.testing.TestData.meaning
import org.marareih.haolei.testing.TestData.newDb
import org.marareih.haolei.testing.TestData.payload
import org.marareih.haolei.testing.TestData.payloadWithoutMeanings

@RunWith(AndroidJUnit4::class)
class DictionaryWriterTest {
    private lateinit var db: DictionaryDatabase
    private lateinit var writer: DictionaryWriter
    private val dao get() = db.dictionaryDao()

    @Before fun setUp() { db = newDb(); writer = DictionaryWriter(db) }
    @After fun tearDown() { db.close() }

    private fun apply(vararg payloads: EntryPayload, deleted: Set<Int> = emptySet(), snapshot: Boolean = false) = runBlocking {
        writer.apply(DictionaryChanges(payloads.toList(), deleted, snapshot))
    }

    private fun meaningsOf(id: Int) = runBlocking { dao.getEntry(id)?.meanings.orEmpty().map { it.definition } }

    @Test fun `foreign keys are really enforced`() {
        assertThrows(SQLiteConstraintException::class.java) {
            runBlocking { dao.insertMeanings(listOf(meaning(1, entryId = 999, definition = "orphan"))) }
        }
    }

    @Test fun `inserts entries with meanings and search terms`() {
        val result = apply(payload(entry(1, "hello", "samaw, chibai"), meaning(10, 1, "A greeting"), meaning(11, 1, "A salutation")))
        assertEquals(1, result.added)
        assertEquals(listOf("A greeting", "A salutation"), meaningsOf(1))
        assertEquals(0, runBlocking { dao.entriesWithoutTerms() })
        val terms = runBlocking { db.searchDao().exact("mrh", "chibai", 10) }
        assertEquals(1, terms.size)
    }

    @Test fun `the Mara words of a sense are stored with it, and a later update replaces them`() {
        apply(payload(entry(1, "past", "pai haw"), meaning(10, 1, "elapsed", maraWords = """["pai haw","lei haw"]"""), meaning(11, 1, "of earlier time", maraWords = """["hlâno"]""")))
        fun stored() = runBlocking { dao.getEntry(1)!!.meanings.associate { it.id to it.maraWords } }
        assertEquals(mapOf(10 to """["pai haw","lei haw"]""", 11 to """["hlâno"]"""), stored())
        apply(payload(entry(1, "past", "pai haw", updated = "2026-02-01T00:00:00.000Z"), meaning(10, 1, "elapsed", maraWords = """["pai haw","lei haw","khô haw"]"""), meaning(11, 1, "of earlier time")))
        assertEquals(mapOf(10 to """["pai haw","lei haw","khô haw"]""", 11 to null), stored())
    }

    @Test fun `an update that says nothing about the senses keeps their Mara words`() {
        apply(payload(entry(1, "past", "pai haw"), meaning(10, 1, "elapsed", maraWords = """["pai haw"]""")))
        apply(payloadWithoutMeanings(entry(1, "past", "pai haw, lei haw", updated = "2026-02-01T00:00:00.000Z")))
        assertEquals("""["pai haw"]""", runBlocking { dao.getEntry(1)!!.meanings.single().maraWords })
    }

    @Test fun `an entry update that carries meanings replaces them`() {
        apply(payload(entry(1, "hello", "samaw"), meaning(10, 1, "old definition")))
        val result = apply(payload(entry(1, "hello", "samaw", updated = "2026-02-01T00:00:00.000Z"), meaning(10, 1, "new definition"), meaning(12, 1, "an extra one")))
        assertEquals(1, result.updated)
        assertEquals(listOf("new definition", "an extra one"), meaningsOf(1))
    }

    /**
     * Regression test for the original sync bug: updating an entry used INSERT OR REPLACE, which deletes the old row first and
     * lets the foreign-key cascade silently wipe its meanings. A headword-only delta must leave definitions exactly as they were.
     */
    @Test fun `an entry update without a meanings payload keeps the stored meanings`() {
        apply(payload(entry(1, "hello", "samaw"), meaning(10, 1, "A greeting")))
        val result = apply(payloadWithoutMeanings(entry(1, "hello", "samaw, chibai", updated = "2026-02-01T00:00:00.000Z")))
        assertEquals(listOf("A greeting"), meaningsOf(1))
        assertEquals(1, result.entriesWithoutMeaningsPayload)
        assertEquals("samaw, chibai", runBlocking { dao.getEntry(1)!!.entry.maraWord })
    }

    @Test fun `an explicitly empty meanings list removes the definitions`() {
        apply(payload(entry(1, "hello", "samaw"), meaning(10, 1, "A greeting")))
        apply(payload(entry(1, "hello", "samaw", updated = "2026-02-01T00:00:00.000Z"))) // vararg empty -> meanings = []
        assertTrue(meaningsOf(1).isEmpty())
    }

    @Test fun `search terms follow a changed translation`() {
        apply(payload(entry(1, "hello", "samaw")))
        apply(payload(entry(1, "hello", "chibai", updated = "2026-02-01T00:00:00.000Z")))
        assertTrue(runBlocking { db.searchDao().exact("mrh", "samaw", 5) }.isEmpty())
        assertEquals(1, runBlocking { db.searchDao().exact("mrh", "chibai", 5) }.size)
    }

    @Test fun `full text index follows meaning replacement`() {
        apply(payload(entry(1, "hello", "samaw"), meaning(10, 1, "A common greeting")))
        assertEquals(listOf(1), runBlocking { db.searchDao().meaningEntryIds("greet*", 10) })
        apply(payload(entry(1, "hello", "samaw", updated = "2026-02-01T00:00:00.000Z"), meaning(10, 1, "Used when meeting someone")))
        assertTrue(runBlocking { db.searchDao().meaningEntryIds("greet*", 10) }.isEmpty())
        assertEquals(listOf(1), runBlocking { db.searchDao().meaningEntryIds("meeting", 10) })
    }

    @Test fun `deleting an entry removes its meanings, terms and index rows`() {
        apply(payload(entry(1, "hello", "samaw"), meaning(10, 1, "A greeting")), payload(entry(2, "water", "ti"), meaning(20, 2, "Liquid")))
        val result = apply(deleted = setOf(1))
        assertEquals(1, result.deleted)
        assertNull(runBlocking { dao.getEntry(1) })
        assertEquals(1, runBlocking { dao.meaningCount() }) // only water's meaning remains
        assertTrue(runBlocking { db.searchDao().exact("mrh", "samaw", 5) }.isEmpty())
        assertTrue(runBlocking { db.searchDao().meaningEntryIds("greeting", 5) }.isEmpty())
        assertNotNull(runBlocking { dao.getEntry(2) })
    }

    @Test fun `deleting an unknown id is harmless`() {
        assertEquals(0, apply(deleted = setOf(404)).deleted)
    }

    @Test fun `a tombstone wins over an upsert for the same id in one batch`() {
        apply(payload(entry(1, "hello", "samaw")))
        val result = apply(payload(entry(1, "hello", "samaw", updated = "2026-03-01T00:00:00.000Z")), deleted = setOf(1))
        assertEquals(1, result.deleted)
        assertNull(runBlocking { dao.getEntry(1) })
    }

    @Test fun `the same batch applied twice gives the same database`() {
        val batch = arrayOf(payload(entry(1, "hello", "samaw"), meaning(10, 1, "A greeting")), payload(entry(2, "water", "ti"), meaning(20, 2, "Liquid")))
        apply(*batch)
        val second = apply(*batch)
        assertEquals(0, second.added)
        assertEquals(2, runBlocking { dao.entryCount() })
        assertEquals(2, runBlocking { dao.meaningCount() })
        assertEquals(listOf("A greeting"), meaningsOf(1))
    }

    @Test fun `an entry delivered twice in one batch keeps the newest`() {
        apply(
            payload(entry(1, "old", "x", updated = "2026-01-01T00:00:00Z")),
            payload(entry(1, "new", "x", updated = "2026-02-01T00:00:00Z")),
            payload(entry(1, "older", "x", updated = "2025-12-01T00:00:00Z")),
        )
        assertEquals("new", runBlocking { dao.getEntry(1)!!.entry.englishWord })
    }

    @Test fun `a meaning id that moved to another entry is handled`() {
        apply(payload(entry(1, "a", "x"), meaning(10, 1, "belonged to a")), payload(entry(2, "b", "y")))
        apply(payload(entry(2, "b", "y", updated = "2026-02-01T00:00:00Z"), meaning(10, 2, "now belongs to b")))
        assertEquals("now belongs to b", runBlocking { dao.getEntry(2)!!.meanings.single().definition })
        // entry 1 was not in the batch, so it simply lost the id - nothing crashed and the database is consistent
        assertEquals(0, runBlocking { dao.orphanMeanings() })
    }

    @Test fun `an invalid batch is rejected and nothing at all is written`() {
        apply(payload(entry(1, "hello", "samaw"), meaning(10, 1, "A greeting")))
        val before = runBlocking { db.syncDao().get() }

        val bad = listOf(
            payload(entry(2, "water", "ti"), meaning(20, 2, "Liquid")),
            EntryPayload(entry(3, "fire", "mei"), listOf(meaning(30, entryId = 99, definition = "wrong owner"))), // belongs to another entry
        )
        assertThrows(InvalidDictionaryPayloadException::class.java) {
            runBlocking { writer.apply(DictionaryChanges(bad)) { current, _ -> current.copy(cursor = "SHOULD-NOT-BE-SAVED") } }
        }
        assertEquals(1, runBlocking { dao.entryCount() })
        assertNull(runBlocking { dao.getEntry(2) })
        assertEquals(before, runBlocking { db.syncDao().get() })
    }

    @Test fun `bad data is validated before anything is touched`() {
        val cases = listOf(
            payload(entry(-1, "x", "y")),
            payload(entry(5, "", "")),
            payload(entry(5, "x", "y", updated = "not a date")),
            payload(entry(5, "x", "y"), meaning(1, 5, "a"), meaning(1, 5, "duplicate id")),
        )
        cases.forEach { bad -> assertThrows(InvalidDictionaryPayloadException::class.java) { apply(bad) } }
        assertEquals(0, runBlocking { dao.entryCount() })
    }

    @Test fun `the sync state is committed together with the data or not at all`() {
        assertThrows(IllegalStateException::class.java) {
            runBlocking {
                writer.apply(DictionaryChanges(listOf(payload(entry(1, "hello", "samaw"))))) { _, _ -> error("crash while saving the cursor") }
            }
        }
        assertEquals(0, runBlocking { dao.entryCount() }) // the entry was rolled back with the failed state update
    }

    @Test fun `a complete snapshot removes entries that are no longer on the server`() {
        apply(*(1..30).map { payload(entry(it, "w$it", "m$it")) }.toTypedArray())
        // The server now lists 1..25 only -> 26..30 (5 of 30 = 17%) were removed server-side.
        apply(*(1..25).map { payload(entry(it, "w$it", "m$it")) }.toTypedArray(), snapshot = true)
        assertEquals(25, runBlocking { dao.entryCount() })
    }

    @Test fun `a snapshot that would delete most of the dictionary is refused as truncated`() {
        apply(*(1..30).map { payload(entry(it, "w$it", "m$it")) }.toTypedArray())
        assertThrows(InvalidDictionaryPayloadException::class.java) {
            apply(payload(entry(1, "w1", "m1")), snapshot = true)
        }
        assertEquals(30, runBlocking { dao.entryCount() })
    }

    @Test fun `personal data about an entry survives its deletion`() = runBlocking {
        apply(payload(entry(1, "hello", "samaw")))
        db.userDataDao().addFavorite(FavoriteEntry(1))
        db.learningDao().upsertSrsEntry(SrsEntry(entryId = 1, nextReviewAt = 5L))
        apply(deleted = setOf(1))
        assertEquals(1, db.userDataDao().allFavorites().size)
        assertNotNull(db.learningDao().getSrsEntry(1))
        assertTrue(db.userDataDao().observeFavorites().first().isEmpty()) // hidden while the entry is gone
    }

    @Test fun `rebuildSearchTerms recreates the derived index`() = runBlocking {
        apply(payload(entry(1, "hello", "samaw, chibai")), payload(entry(2, "water", "ti")))
        db.openHelper.writableDatabase.execSQL("DELETE FROM search_terms")
        assertEquals(2, dao.entriesWithoutTerms())
        assertEquals(2, writer.rebuildSearchTerms())
        assertEquals(0, dao.entriesWithoutTerms())
        assertEquals(EntryIndexer.VERSION, db.syncDao().get()!!.indexVersion)
    }

    @Test fun `large batches are chunked below SQLite's variable limit`() {
        val many = (1..1500).map { payload(entry(it, "word$it", "mara$it"), meaning(it, it, "definition $it")) }
        val result = apply(*many.toTypedArray())
        assertEquals(1500, result.added)
        apply(*many.toTypedArray()) // second pass exercises the IN (...) deletes with >999 ids
        assertEquals(1500, runBlocking { dao.meaningCount() })
        assertFalse(runBlocking { dao.getEntry(1500) } == null)
    }
}
