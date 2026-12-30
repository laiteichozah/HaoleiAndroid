package org.marareih.haolei.data.local

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.marareih.haolei.data.repository.SearchRepository
import org.marareih.haolei.domain.search.SearchQueryParser
import org.marareih.haolei.domain.text.DictLang

/**
 * On-device check of the bundled dictionary, using a SEPARATE database file so it never touches the user's real data
 * (favorites, progress). It exercises the production path: Room creating the database from the APK's asset.
 *
 * Run it with `adb shell am instrument -w ...` rather than `connectedAndroidTest`, which uninstalls the app afterwards.
 */
@RunWith(AndroidJUnit4::class)
class BundledDictionaryInstrumentedTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val name = "instrumented-seed-check"
    private lateinit var db: DictionaryDatabase

    @Before fun setUp() {
        context.deleteDatabase(name)
        db = Room.databaseBuilder(context, DictionaryDatabase::class.java, name)
            .createFromAsset(BundledDictionary.DATABASE_ASSET)
            .addMigrations(*DatabaseMigrations.ALL)
            .build()
    }

    @After fun tearDown() { db.close(); context.deleteDatabase(name) }

    @Test fun freshInstallHasADictionaryWithoutAnyNetworkAccess() = runBlocking {
        val count = db.dictionaryDao().entryCount()
        assertTrue("the bundled dictionary must not be empty", count > 0)
        assertEquals(0, db.dictionaryDao().entriesWithoutTerms())
        assertEquals(0, db.dictionaryDao().orphanMeanings())
    }

    @Test fun bundledWordsCanBeFoundByEitherLanguage() = runBlocking {
        val search = SearchRepository(db.searchDao(), db.dictionaryDao())
        val entry = db.dictionaryDao().entriesAfter(Int.MIN_VALUE, 1).single()
        val english = entry.englishWord.split(',').first().trim()
        val mara = entry.maraWord.split(',').first().trim()
        assertTrue(search.search(SearchQueryParser.parse(english), DictLang.EN).hits.any { it.entry.entry.id == entry.id })
        assertTrue(search.search(SearchQueryParser.parse(mara), DictLang.MRH).hits.any { it.entry.entry.id == entry.id })
    }

    @Test fun foreignKeysAreEnforcedOnDevice() = runBlocking {
        val before = db.dictionaryDao().entryCount()
        val victim = db.dictionaryDao().entriesAfter(Int.MIN_VALUE, 1).single()
        db.dictionaryDao().deleteEntries(listOf(victim.id))
        assertEquals(before - 1, db.dictionaryDao().entryCount())
        assertEquals(0, db.dictionaryDao().orphanMeanings()) // cascade removed its meanings
    }
}
