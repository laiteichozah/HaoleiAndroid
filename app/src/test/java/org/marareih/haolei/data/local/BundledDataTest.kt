package org.marareih.haolei.data.local

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.marareih.haolei.domain.search.SearchQueryParser
import org.marareih.haolei.data.repository.SearchRepository
import org.marareih.haolei.domain.text.DictLang
import org.marareih.haolei.testing.TestData
import org.marareih.haolei.testing.TestData.entry
import org.marareih.haolei.testing.TestData.meaning
import org.marareih.haolei.testing.TestData.payload
import java.io.File

/**
 * The dictionary shipped inside the APK. These tests are what stops a stale or hand-edited asset reaching users:
 * the asset must be a valid database of the CURRENT schema, internally consistent, and indexed exactly the way the
 * Kotlin code indexes (the build tool re-implements the indexer in Python).
 */
@RunWith(AndroidJUnit4::class)
class SeedDatabaseTest {
    private val context: Context = TestData.context()
    private lateinit var seedDb: DictionaryDatabase
    private lateinit var manifest: BundledManifest

    @Before fun setUp() {
        manifest = Json.decodeFromString(context.assets.open(BundledDictionary.MANIFEST_ASSET).reader().readText())
        // The real production path: Room creates the database from the asset on first open - no network involved.
        seedDb = Room.databaseBuilder(context, DictionaryDatabase::class.java, "seed-check")
            .createFromAsset(BundledDictionary.DATABASE_ASSET)
            .addMigrations(*DatabaseMigrations.ALL)
            .allowMainThreadQueries()
            .build()
    }

    @After fun tearDown() { seedDb.close(); context.deleteDatabase("seed-check") }

    @Test fun `a fresh install opens the bundled database and is populated without any network`() = runBlocking {
        val count = seedDb.dictionaryDao().entryCount()
        assertTrue("bundled dictionary is empty", count > 0)
        assertEquals(manifest.entryCount, count)
    }

    @Test fun `the asset carries the current schema version and identity`() {
        val file = File(context.cacheDir, "inspect.db").also { f -> context.assets.open(BundledDictionary.DATABASE_ASSET).use { i -> f.outputStream().use { i.copyTo(it) } } }
        SQLiteDatabase.openDatabase(file.path, null, SQLiteDatabase.OPEN_READONLY).use { raw ->
            assertEquals(DictionaryDatabase.VERSION.toLong(), raw.rawQuery("PRAGMA user_version", null).use { it.moveToFirst(); it.getLong(0) })
            val storedHash = raw.rawQuery("SELECT identity_hash FROM room_master_table WHERE id = 42", null).use { it.moveToFirst(); it.getString(0) }
            val schema = Json.parseToJsonElement(context.assets.open("org.marareih.haolei.data.local.DictionaryDatabase/${DictionaryDatabase.VERSION}.json").reader().readText())
            assertEquals(schema.jsonObject["database"]!!.jsonObject["identityHash"]!!.jsonPrimitive.content, storedHash)
        }
        file.delete()
    }

    @Test fun `the database is internally consistent`() = runBlocking {
        val raw = seedDb.openHelper.readableDatabase
        assertEquals("ok", raw.query("PRAGMA integrity_check").use { it.moveToFirst(); it.getString(0) })
        assertEquals(0, raw.query("PRAGMA foreign_key_check").use { it.count })
        assertEquals(0, seedDb.dictionaryDao().orphanMeanings())
        assertEquals(0, seedDb.dictionaryDao().entriesWithoutTerms())
    }

    @Test fun `search terms in the asset are exactly what the Kotlin indexer produces`() = runBlocking {
        val raw = seedDb.openHelper.readableDatabase
        fun stored(): Set<List<String>> = raw.query("SELECT entry_id, lang, term, folded, letter, sort_key FROM search_terms").use { c ->
            buildSet { while (c.moveToNext()) add((0 until 6).map { c.getString(it) }) }
        }
        val expected = buildSet {
            var after = Int.MIN_VALUE
            while (true) {
                val batch = seedDb.dictionaryDao().entriesAfter(after, 500)
                if (batch.isEmpty()) break
                batch.flatMap { EntryIndexer.termsFor(it) }.forEach { add(listOf(it.entryId.toString(), it.lang, it.term, it.folded, it.letter, it.sortKey)) }
                after = batch.last().id
            }
        }
        assertTrue(expected.isNotEmpty())
        assertEquals("Python build tool and Kotlin EntryIndexer have drifted apart", expected, stored())
    }

    @Test fun `the bundled words carry the Mara words of each sense`() = runBlocking {
        val past = seedDb.dictionaryDao().getEntries(seedDb.dictionaryDao().allEntryIds()).first { it.entry.englishWord == "fixturepast" }
        assertEquals(
            listOf("""["syntheticp1","syntheticp2","syntheticp3"]""", """["syntheticp4"]""", """["syntheticp5"]""", """["syntheticp6"]"""),
            past.meanings.map { it.maraWords },
        )
    }

    @Test fun `the sync state says what was shipped`() = runBlocking {
        val state = seedDb.syncDao().get()!!
        assertEquals(manifest.version, state.bundledVersion)
        assertEquals(manifest.label, state.bundledDataset)
        assertEquals(manifest.cursor, state.cursor)
        assertEquals(EntryIndexer.VERSION, state.indexVersion)
    }

    @Test fun `an incomplete sample dataset forces a full snapshot on the first online sync`() = runBlocking {
        // A delta on top of a partial dataset would silently skip every older word: no cursor must be shipped for one.
        if (manifest.cursor == null) assertNull(seedDb.syncDao().get()!!.cursor)
    }

    @Test fun `bundled words are searchable offline, with accent-insensitive Mara matching`() = runBlocking {
        val search = SearchRepository(seedDb.searchDao(), seedDb.dictionaryDao())
        val first = seedDb.dictionaryDao().entriesAfter(Int.MIN_VALUE, 1).single()
        val english = SearchQueryParser.parse(first.englishWord.split(',').first().trim())
        assertTrue(search.search(english, DictLang.EN).hits.any { it.entry.entry.id == first.id })
        val mara = first.maraWord.split(',').first().trim()
        assertTrue(search.search(SearchQueryParser.parse(mara), DictLang.MRH).hits.any { it.entry.entry.id == first.id })
    }

    @Test fun `the full-text index of definitions is populated`() = runBlocking {
        val word = seedDb.dictionaryDao().getEntries(seedDb.dictionaryDao().allEntryIds()).flatMap { it.meanings }.first().definition
            .split(' ').first { token -> token.count { it.isLetter() } >= 3 }.filter { it.isLetter() }
        assertTrue(seedDb.searchDao().meaningEntryIds("${word.lowercase()}*", 10).isNotEmpty())
    }
}

@RunWith(AndroidJUnit4::class)
class BundledDictionaryTest {
    private val context: Context = TestData.context()
    private lateinit var db: DictionaryDatabase
    private lateinit var writer: DictionaryWriter
    private lateinit var bundled: BundledDictionary
    private lateinit var manifest: BundledManifest

    @Before fun setUp() {
        db = TestData.newDb(); writer = DictionaryWriter(db); bundled = BundledDictionary(context, db, writer)
        manifest = runBlocking { bundled.readManifest()!! }
    }

    @After fun tearDown() { db.close() }

    @Test fun `an upgraded install with an empty dictionary - like the phone this was found on - gets the bundled words`() = runBlocking {
        // v9 -> v10 left sync_state with bundled_version 0 and no entries.
        db.syncDao().put(SyncState(lastFullSyncAt = 0, cursor = null))
        val result = bundled.mergeIfNewer()
        assertTrue(result is BundledMergeResult.Merged)
        assertEquals(manifest.entryCount, db.dictionaryDao().entryCount())
        val state = db.syncDao().get()!!
        assertEquals(manifest.version, state.bundledVersion)
        assertEquals(manifest.label, state.bundledDataset)
        assertEquals(manifest.cursor, state.cursor)
        assertEquals(0, db.dictionaryDao().entriesWithoutTerms())
    }

    @Test fun `merging the bundled words into an install keeps the Mara words of each sense`() = runBlocking {
        bundled.mergeIfNewer()
        val go = db.dictionaryDao().getEntries(db.dictionaryDao().allEntryIds()).first { it.entry.englishWord == "fixturego" }
        assertEquals(listOf("""["synthetica"]""", """["synthetica","syntheticb","syntheticc","syntheticd"]"""), go.meanings.map { it.maraWords })
    }

    @Test fun `a merge leaves the install without a cursor when the shipped words are only a sample`() = runBlocking {
        // A phone upgraded to the version that shows Mara words per sense has its cursor cleared so that the next sync downloads the
        // whole dictionary; a shipped SAMPLE must not bring a cursor back (a delta from it would miss every older word).
        db.syncDao().put(SyncState(cursor = null, bundledVersion = 0))
        bundled.mergeIfNewer()
        assertNull(db.syncDao().get()!!.cursor)
    }

    @Test fun `merging twice does nothing the second time`() = runBlocking {
        bundled.mergeIfNewer()
        assertEquals(BundledMergeResult.AlreadyCurrent(manifest.version), bundled.mergeIfNewer())
    }

    @Test fun `a merge never downgrades an entry that is already newer`() = runBlocking {
        val seeded = BundledDictionary(context, db, writer)
        seeded.mergeIfNewer()
        val victim = db.dictionaryDao().entriesAfter(Int.MIN_VALUE, 1).single()
        writer.apply(DictionaryChanges(listOf(payload(victim.copy(englishWord = "SERVER-EDITED", updatedAt = "2999-01-01T00:00:00.000Z"), meaning(7_000_001, victim.id, "server definition")))))
        db.syncDao().put(db.syncDao().get()!!.copy(bundledVersion = 0)) // pretend the APK was just updated
        bundled.mergeIfNewer()
        val after = db.dictionaryDao().getEntry(victim.id)!!
        assertEquals("SERVER-EDITED", after.entry.englishWord)
        assertEquals(listOf("server definition"), after.meanings.map { it.definition })
    }

    @Test fun `entries that only exist locally are kept`() = runBlocking {
        writer.apply(DictionaryChanges(listOf(payload(entry(999_999, "server-only", "x", updated = "2026-12-01T00:00:00Z")))))
        bundled.mergeIfNewer()
        assertNotNull(db.dictionaryDao().getEntry(999_999))
        assertEquals(manifest.entryCount + 1, db.dictionaryDao().entryCount())
    }

    @Test fun `the existing cursor of a synced install is preserved`() = runBlocking {
        db.syncDao().put(SyncState(cursor = "2026-11-01T00:00:00.000Z", lastSuccessAt = 5))
        bundled.mergeIfNewer()
        assertEquals("2026-11-01T00:00:00.000Z", db.syncDao().get()!!.cursor)
        assertEquals(5L, db.syncDao().get()!!.lastSuccessAt)
    }

    @Test fun `the temporary copy of the asset is cleaned up`() = runBlocking {
        bundled.mergeIfNewer()
        assertTrue(!File(context.cacheDir, "haolei_seed_merge.db").exists())
    }
}
