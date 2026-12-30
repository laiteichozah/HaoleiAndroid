package org.marareih.haolei.data.repository

import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.marareih.haolei.data.local.DictionaryChanges
import org.marareih.haolei.data.local.DictionaryDao
import org.marareih.haolei.data.local.DictionaryDatabase
import org.marareih.haolei.data.local.DictionaryWriter
import org.marareih.haolei.data.local.UserDataDao
import org.marareih.haolei.data.remote.RemoteError
import org.marareih.haolei.data.remote.RemoteResult
import org.marareih.haolei.sync.FakeGate
import org.marareih.haolei.sync.FakeRemote
import org.marareih.haolei.testing.FakeClock
import org.marareih.haolei.testing.FakeNetwork
import org.marareih.haolei.testing.TestData.entry
import org.marareih.haolei.testing.TestData.meaning
import org.marareih.haolei.testing.TestData.newDb
import org.marareih.haolei.testing.TestData.payload
import java.io.File
import java.nio.file.Files

/**
 * "No code path chooses a word locally." The phone has a full dictionary; the Word of the Day must still be absent whenever the
 * server has not provided it. These tests pin that from three sides: behaviour, the shape of the API, and the source itself.
 */
@RunWith(AndroidJUnit4::class)
class NoLocalWordOfTheDayTest {
    private lateinit var db: DictionaryDatabase
    private lateinit var dir: File
    private val json = Json { ignoreUnknownKeys = true; coerceInputValues = true; explicitNulls = false }
    private val remote = FakeRemote()
    private val clock = FakeClock()

    @Before fun setUp() {
        db = newDb()
        dir = Files.createTempDirectory("wotd-local").toFile()
        runBlocking {
            DictionaryWriter(db).apply(DictionaryChanges((1..30).map { payload(entry(it, "word$it", "mara$it"), meaning(it * 10, it, "def $it")) }))
        }
    }

    @After fun tearDown() { db.close(); dir.deleteRecursively() }

    private fun repository(online: Boolean = true) =
        WordOfTheDayRepository(remote, FileWordOfTheDayStorage(File(dir, "wotd.json"), json), db.userDataDao(), FakeGate(), FakeNetwork(online), clock)

    @Test fun `with 30 words on the phone and no answer from the server there is no word of the day`() = runBlocking {
        for (error in listOf<RemoteError>(RemoteError.Offline, RemoteError.Timeout, RemoteError.Rejected(404, "no_entries"), RemoteError.Server(503), RemoteError.InvalidResponse("bad json"))) {
            remote.wordOfTheDay = { _, _ -> RemoteResult.Failure(error) }
            val r = repository()
            r.refresh(force = true)
            assertNull("$error", r.current())
            assertNull("$error", r.observeToday().first())
            assertTrue("$error", r.observeHistory().first().isEmpty())
        }
    }

    @Test fun `offline from the very first start there is no word of the day either`() = runBlocking {
        val r = repository(online = false)
        assertNull(r.current())
        assertNull(r.observeToday().first())
    }

    @Test fun `the picks the phone used to make are emptied, once the dictionary is open`() = runBlocking {
        val sql = db.openHelper.writableDatabase
        sql.execSQL("INSERT INTO wotd_history (epoch_day, entry_id, picked_at) VALUES (20000, 1, 3), (20001, 2, 4)")
        fun rows() = sql.query("SELECT COUNT(*) FROM wotd_history").use { it.moveToFirst(); it.getInt(0) }
        assertEquals(2, rows())
        repository().forgetLocalPicks()
        assertEquals(0, rows())
        repository().forgetLocalPicks() // idempotent
        assertEquals(0, rows())
    }

    @Test fun `forgetting the old picks never throws, even if the dictionary never opens`() = runBlocking {
        WordOfTheDayRepository(remote, FileWordOfTheDayStorage(File(dir, "x.json"), json), db.userDataDao(), FakeGate(ready = false), FakeNetwork(), clock).forgetLocalPicks()
    }

    @Test fun `the dictionary repository offers no word of the day and no positional pick`() {
        val repo = DictionaryRepository::class.java.methods.map { it.name.lowercase() }
        assertTrue(repo.toString(), repo.none { "wordoftheday" in it || "wotd" in it || "random" in it })
        val dao = DictionaryDao::class.java.methods.map { it.name.lowercase() }
        assertTrue(dao.toString(), dao.none { "offset" in it || "random" in it || "wotd" in it || "wordoftheday" in it })
        val user = UserDataDao::class.java.methods.map { it.name }.filter { it.contains("WordOfTheDay") }
        assertEquals(listOf("deleteAllWordOfTheDay"), user) // the legacy purge is the only thing left that touches the old table
    }

    @Test fun `the word of the day repository has no way to reach the local dictionary`() {
        val deps = WordOfTheDayRepository::class.java.declaredConstructors.flatMap { it.parameterTypes.toList() }
        assertTrue(deps.toString(), deps.none { it == DictionaryDao::class.java || it == DictionaryRepository::class.java })
    }

    @Test fun `no source file picks a word - the hash pick and the offset query are gone, and RANDOM stays where it is reviewed`() {
        val main = listOf(File("src/main/java"), File("app/src/main/java")).first { it.isDirectory }
        // Code only: a comment that explains why something is gone is not a use of it.
        val sources = main.walkTopDown().filter { it.isFile && it.extension == "kt" }.map { file ->
            file to file.readLines().filterNot { line -> line.trim().let { it.startsWith("*") || it.startsWith("//") || it.startsWith("/*") } }.joinToString("\n")
        }.toList()

        for ((file, text) in sources) {
            assertTrue("${file.name} still uses the local pick", !text.contains("wordOfTheDayOffset") && !text.contains("entryAtOffset"))
        }
        // `wotd_history` is the legacy table: only its definition, its creating migration and the one purge may touch it in SQL.
        // (NavGraph's route of the same name is a screen, not the table.)
        val touchesTable = Regex("""(FROM|INTO|TABLE|UPDATE|EXISTS)\s+`?wotd_history|tableName\s*=\s*"wotd_history"""")
        val namesTable = sources.filter { (_, text) -> touchesTable.containsMatchIn(text) }.map { it.first.name }.toSet()
        assertEquals(setOf("CollectionEntities.kt", "DatabaseMigrations.kt", "UserDataDao.kt"), namesTable)

        // Random SQL ordering exists only for study decks (the user starts a session). A new use must be reviewed for unprompted words.
        val random = sources.filter { (_, text) -> text.contains("RANDOM()") }.map { it.first.name }.toSet()
        assertEquals(setOf("LearningDao.kt", "WordListDao.kt"), random)
    }
}
