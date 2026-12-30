package org.marareih.haolei.data.local

import android.content.Context
import android.database.DatabaseErrorHandler
import android.database.sqlite.SQLiteDatabase
import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.marareih.haolei.testing.TestData
import java.io.File

/**
 * "The app must not crash on every launch, and must not erase the user's data, because the database file is bad."
 * Each test plants a broken file where Room expects its database, then runs the real start-up sequence.
 */
@RunWith(AndroidJUnit4::class)
class DatabaseRecoveryTest {
    private val context: Context = TestData.context()
    private lateinit var db: DictionaryDatabase
    private val file: File get() = context.getDatabasePath(DictionaryDatabase.NAME)

    @Before fun setUp() {
        context.deleteDatabase(DictionaryDatabase.NAME)
        file.parentFile?.mkdirs()
    }

    @After fun tearDown() {
        if (::db.isInitialized) db.close()
        context.deleteDatabase(DictionaryDatabase.NAME)
        file.parentFile?.listFiles { f -> f.name.contains("quarantine") }?.forEach { it.delete() }
    }

    private fun openProductionDatabase(): DictionaryDatabase =
        Room.databaseBuilder(context, DictionaryDatabase::class.java, DictionaryDatabase.NAME)
            .openHelperFactory(NonDestructiveOpenHelperFactory())
            .createFromAsset(BundledDictionary.DATABASE_ASSET)
            .addMigrations(*DatabaseMigrations.ALL)
            .build().also { db = it }

    private fun initializer(): DictionaryInitializer {
        val writer = DictionaryWriter(db)
        return DictionaryInitializer(db, BundledDictionary(context, db, writer), writer, DatabaseRecovery(context), CoroutineScope(Dispatchers.Default), Dispatchers.IO)
    }

    private fun listing() = file.parentFile!!.listFiles()!!.joinToString { "${it.name}(${it.length()})" }

    private fun quarantined() = file.parentFile!!.listFiles { f -> f.name.startsWith(DictionaryDatabase.NAME + ".quarantine") }!!.toList()

    /**
     * Plants an old-schema (user_version 3) database whose committed data lives ONLY in the -wal file - what an app killed in
     * WAL mode leaves behind, and what the phone this was developed against had: a 4 KB main file next to a 60 KB WAL.
     * The two files in src/test/resources/old_wal_v3 were generated with SQLite and verified independently: with the WAL
     * the 4 tables hold their rows, without it the main file has no tables at all.
     */
    private fun plantOldDatabase() {
        for (suffix in listOf("", "-wal")) {
            val source = javaClass.classLoader!!.getResourceAsStream("old_wal_v3/haolei_database$suffix")
                ?: error("missing test resource old_wal_v3/haolei_database$suffix")
            source.use { input -> File(file.path + suffix).outputStream().use { input.copyTo(it) } }
        }
        assertTrue("test setup: data must be in the WAL", File(file.path + "-wal").length() > 0)
    }

    @Test fun `a fresh install initialises from the bundled asset and needs nothing else`() = runBlocking {
        openProductionDatabase()
        val init = initializer()
        init.run()
        assertTrue(init.state.value is DictionaryInitState.Ready)
        assertTrue((init.state.value as DictionaryInitState.Ready).recovery == null)
        assertTrue(db.dictionaryDao().entryCount() > 0)
        assertTrue(quarantined().isEmpty())
    }

    // NOTE: keep test names short. Robolectric names its temp dir after the test and SQLite's Windows layer cannot open a
    // path longer than MAX_PATH (260), which a 100-character test name pushes the quarantined file past.
    @Test fun `unsupported old schema is quarantined and its data salvaged`() = runBlocking {
        plantOldDatabase() // user_version 3: no migration path from it exists

        openProductionDatabase()
        val init = initializer()
        init.run()

        val state = init.state.value
        assertTrue("expected Ready but was $state", state is DictionaryInitState.Ready)
        val report = (state as DictionaryInitState.Ready).recovery
        assertNotNull(report)
        assertEquals(1, quarantined().size)                                  // the old file was kept, not deleted
        // The quarantined copy must itself still hold everything - opened read-write, as someone inspecting it would.
        val keptFile = quarantined().single()
        val kept = try { SQLiteDatabase.openDatabase(keptFile.path, null, SQLiteDatabase.OPEN_READWRITE, DatabaseErrorHandler { }) } catch (e: Exception) { throw AssertionError("cannot open the quarantined copy; files: ${listing()}; report=$report", e) }
        kept.use { assertEquals(2L, it.rawQuery("SELECT COUNT(*) FROM favorites", null).use { c -> c.moveToFirst(); c.getLong(0) }) }
        assertTrue("salvaged=${report!!.salvagedTables} failed=${report.failedTables}", report.salvagedTables.containsAll(listOf("favorites", "search_history", "srs_entries", "user_streaks")))

        assertEquals(setOf(1, 2), db.userDataDao().allFavorites().map { it.entryId }.toSet())
        assertEquals(100L, db.userDataDao().allFavorites().first { it.entryId == 1 }.addedAt)
        assertEquals("water", db.userDataDao().allSearchHistory().single().query)
        assertEquals(6, db.learningDao().getSrsEntry(1)!!.interval)
        assertEquals(8, db.learningDao().getUserStreak()!!.longestStreak)
        assertTrue("dictionary must be usable after recovery", db.dictionaryDao().entryCount() > 0)
    }

    @Test fun `a corrupted file is recovered instead of crashing`() = runBlocking {
        file.writeBytes(ByteArray(4096) { (it * 31).toByte() }) // not a SQLite file at all

        openProductionDatabase()
        val init = initializer()
        init.run()

        assertTrue("expected Ready but was ${init.state.value}", init.state.value is DictionaryInitState.Ready)
        assertEquals("files: ${listing()}; state=${init.state.value}", 1, quarantined().size)
        assertTrue(db.dictionaryDao().entryCount() > 0)
        assertEquals(0, db.userDataDao().allFavorites().size) // nothing readable to salvage, and nothing invented
    }

    @Test fun `integrity check reports a healthy database`() = runBlocking {
        openProductionDatabase()
        val init = initializer()
        init.run()
        val report = init.checkIntegrity()
        assertTrue(report.isHealthy)
    }

    @Test fun `integrity check finds and repair fixes missing search data`() = runBlocking {
        openProductionDatabase()
        val init = initializer()
        init.run()
        db.openHelper.writableDatabase.execSQL("DELETE FROM search_terms")
        assertTrue(!init.checkIntegrity().isHealthy)
        init.repairDerivedData()
        assertTrue(init.checkIntegrity().isHealthy)
    }

    @Test fun `a changed indexing algorithm rebuilds the search terms at start-up`() = runBlocking {
        openProductionDatabase()
        val first = initializer(); first.run()
        db.syncDao().put(db.syncDao().get()!!.copy(indexVersion = 0))
        db.openHelper.writableDatabase.execSQL("DELETE FROM search_terms")
        initializer().run()
        assertEquals(0, db.dictionaryDao().entriesWithoutTerms())
        assertEquals(EntryIndexer.VERSION, db.syncDao().get()!!.indexVersion)
    }
}
