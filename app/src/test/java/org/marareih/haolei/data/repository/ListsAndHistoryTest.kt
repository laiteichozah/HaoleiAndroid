package org.marareih.haolei.data.repository

import androidx.test.ext.junit.runners.AndroidJUnit4
import io.mockk.coEvery
import io.mockk.mockk
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.marareih.haolei.data.local.DictionaryChanges
import org.marareih.haolei.data.local.DictionaryDatabase
import org.marareih.haolei.data.local.DictionaryWriter
import org.marareih.haolei.data.local.FavoriteEntry
import org.marareih.haolei.testing.FakeClock
import org.marareih.haolei.testing.TestData.entry
import org.marareih.haolei.testing.TestData.meaning
import org.marareih.haolei.testing.TestData.newDb
import org.marareih.haolei.testing.TestData.payload
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream

private fun seedWords(db: DictionaryDatabase, count: Int = 5) = runBlocking {
    DictionaryWriter(db).apply(
        DictionaryChanges((1..count).map { payload(entry(it, "word$it", "mara$it"), meaning(it * 10, it, "def $it")) })
    )
}

@RunWith(AndroidJUnit4::class)
class WordListRepositoryTest {
    private lateinit var db: DictionaryDatabase
    private val clock = FakeClock()
    private lateinit var lists: WordListRepository

    @Before fun setUp() { db = newDb(); lists = WordListRepository(db, clock); seedWords(db) }
    @After fun tearDown() { db.close() }

    private fun summaries() = runBlocking { lists.observeSummaries().first() }
    private fun members(id: Long) = runBlocking { lists.observeEntries(id).first().map { it.entry.id }.sorted() }
    private fun create(name: String) = runBlocking { lists.create(name) }
    private fun problem(block: suspend () -> Unit): String? =
        runBlocking { try { block(); null } catch (e: InvalidListNameException) { e.message } }

    @Test fun `names are trimmed and collapsed`() {
        create("  Food   words  ")
        assertEquals("Food words", summaries().single().name)
    }

    @Test fun `bad names are refused`() {
        assertNotNull(problem { lists.create("   ") })
        assertNotNull(problem { lists.create("x".repeat(WordListRepository.MAX_NAME_LENGTH + 1)) })
        assertNotNull(problem { lists.create("bad\u0007name") })
        assertTrue(summaries().isEmpty())
        create("x".repeat(WordListRepository.MAX_NAME_LENGTH)) // exactly the limit is fine
    }

    @Test fun `duplicate names refused ignoring accents`() {
        create("Ôngô")
        assertNotNull(problem { lists.create("ongo") })
        assertNotNull(problem { lists.create("ÔNGÔ") })
        assertEquals(1, summaries().size)
    }

    @Test fun `rename allows own name in other case only`() {
        val food = create("Food"); val verbs = create("Verbs")
        assertNotNull(problem { lists.rename(verbs, "food") })
        assertNull(problem { lists.rename(food, "FOOD") })
        assertEquals(setOf("FOOD", "Verbs"), summaries().map { it.name }.toSet())
    }

    @Test fun `the number of lists is capped`() {
        repeat(WordListRepository.MAX_LISTS) { create("list $it") }
        assertNotNull(problem { lists.create("one too many") })
        assertEquals(WordListRepository.MAX_LISTS, summaries().size)
    }

    @Test fun `words are added removed and counted`() = runBlocking {
        val a = lists.create("A")
        lists.setMember(a, 1, true); lists.setMember(a, 2, true); lists.setMember(a, 2, true) // adding twice is harmless
        assertEquals(listOf(1, 2), members(a))
        lists.setMember(a, 1, false)
        assertEquals(listOf(2), members(a))
        assertEquals(1, summaries().single().itemCount)
    }

    @Test fun `one word can live in many lists`() = runBlocking {
        val a = lists.create("A"); val b = lists.create("B")
        lists.setMember(a, 1, true); lists.setMember(b, 1, true)
        assertEquals(setOf(a, b), lists.observeListIdsContaining(1).first())
        assertEquals(emptySet<Long>(), lists.observeListIdsContaining(3).first())
    }

    @Test fun `lists keep words that leave the dictionary`() = runBlocking {
        val a = lists.create("A")
        lists.addEntries(a, listOf(1, 2))
        DictionaryWriter(db).apply(DictionaryChanges(emptyList(), deletedIds = setOf(2)))
        assertEquals(listOf(1), members(a))                    // only what can be opened is shown and counted
        assertEquals(1, summaries().single().itemCount)
        DictionaryWriter(db).apply(DictionaryChanges(listOf(payload(entry(2, "word2", "mara2"), meaning(20, 2, "def 2")))))
        assertEquals(listOf(1, 2), members(a))                 // ...and it was never forgotten
    }

    @Test fun `entry rewrites leave membership alone`() = runBlocking {
        val a = lists.create("A")
        lists.setMember(a, 1, true)
        DictionaryWriter(db).apply(DictionaryChanges(listOf(payload(entry(1, "word1 revised", "mara1"), meaning(10, 1, "new")))))
        assertEquals(listOf(1), members(a))
    }

    @Test fun `deleting a list keeps words and favorites`() = runBlocking {
        val a = lists.create("A")
        lists.addEntries(a, listOf(1, 2))
        db.userDataDao().addFavorite(FavoriteEntry(1, 5L))
        lists.delete(a)
        assertTrue(summaries().isEmpty())
        assertTrue(db.wordListDao().allItems().isEmpty())      // cascaded
        assertEquals(5, db.dictionaryDao().entryCount())
        assertEquals(listOf(1), db.userDataDao().allFavorites().map { it.entryId })
    }

    @Test fun `createWith is all or nothing`() = runBlocking {
        val id = lists.createWith("Good", 3)
        assertEquals(listOf(3), members(id))
        assertNotNull(problem { lists.createWith("good", 4) })  // duplicate name
        assertNotNull(problem { lists.createWith("", 4) })
        assertEquals(1, summaries().size)
        assertEquals(1, db.wordListDao().allItems().size)       // the refused attempts left no stray word behind
    }
}

@RunWith(AndroidJUnit4::class)
class BackupListsTest {
    private lateinit var db: DictionaryDatabase
    private val clock = FakeClock()
    private val prefs = mockk<UserPreferencesRepository>(relaxed = true)
    private lateinit var backups: BackupRepository
    private lateinit var lists: WordListRepository

    @Before fun setUp() {
        db = newDb(); seedWords(db)
        coEvery { prefs.exportPortable() } returns PortablePreferences()
        backups = BackupRepository(db, prefs); lists = WordListRepository(db, clock)
        runBlocking {
            val food = lists.create("Food"); lists.addEntries(food, listOf(1, 2))
            val verbs = lists.create("Verbs"); lists.addEntries(verbs, listOf(3))
        }
    }

    @After fun tearDown() { db.close() }

    private fun export(scope: BackupScope = BackupScope()): ByteArray =
        ByteArrayOutputStream().also { out -> runBlocking { backups.export(scope, out) } }.toByteArray()
    private fun read(bytes: ByteArray) = runBlocking { backups.read(ByteArrayInputStream(bytes)) }
    private fun readText(text: String) = read(text.toByteArray())

    @Test fun `lists travel in the backup`() {
        val file = read(export())
        assertEquals(2, file.lists!!.size)
        assertEquals(listOf(1, 2), file.lists!!.first { it.name == "Food" }.items.map { it.entryId }.sorted())
        assertEquals(2, backups.preview(file).lists)
    }

    @Test fun `lists can be left out`() {
        assertNull(read(export(BackupScope(lists = false))).lists)
    }

    @Test fun `lists restore into a fresh install`() = runBlocking {
        val bytes = export()
        val fresh = newDb(); seedWords(fresh)
        val target = BackupRepository(fresh, prefs)
        val summary = target.restore(target.read(ByteArrayInputStream(bytes)), RestoreMode.MERGE)
        assertEquals(2, summary.lists)
        val restored = WordListRepository(fresh, clock).observeSummaries().first().associate { it.name to it.itemCount }
        assertEquals(mapOf("Food" to 2, "Verbs" to 1), restored)
        fresh.close()
    }

    @Test fun `merge matches lists by name`() = runBlocking {
        val bytes = export()
        val food = db.wordListDao().findIdByFoldedName("food")!!
        lists.setMember(food, 1, false)                         // locally Food lost word 1 and gained word 4
        lists.setMember(food, 4, true)
        backups.restore(read(bytes), RestoreMode.MERGE)
        assertEquals(2, db.wordListDao().allLists().size)       // no duplicate "Food"
        assertEquals(listOf(1, 2, 4), lists.observeEntries(food).first().map { it.entry.id }.sorted())
    }

    @Test fun `replace swaps in the backups lists`() = runBlocking {
        val bytes = export()
        lists.create("Local only")
        backups.restore(read(bytes), RestoreMode.REPLACE)
        assertEquals(setOf("Food", "Verbs"), lists.observeSummaries().first().map { it.name }.toSet())
    }

    @Test fun `old format 1 backup keeps current lists`() = runBlocking {
        val old = """{"format":"haolei-backup","formatVersion":1,"createdAt":"2026-01-01","appVersion":"1.0","schemaVersion":10,"favorites":[{"entryId":1,"addedAt":5}]}"""
        val file = readText(old)
        assertNull(file.lists)
        backups.restore(file, RestoreMode.REPLACE)              // REPLACE only touches categories the file contains
        assertEquals(2, lists.observeSummaries().first().size)
        assertEquals(listOf(1), db.userDataDao().allFavorites().map { it.entryId })
    }

    @Test fun `a newer backup format is refused`() {
        val future = """{"format":"haolei-backup","formatVersion":${BackupRepository.FORMAT_VERSION + 1},"createdAt":"x","appVersion":"9","schemaVersion":10}"""
        assertTrue(runCatching { readText(future) }.exceptionOrNull() is InvalidBackupException)
    }

    @Test fun `damaged list data is rejected`() {
        fun file(lists: String) = """{"format":"haolei-backup","formatVersion":2,"createdAt":"x","appVersion":"1","schemaVersion":11,"lists":$lists}"""
        listOf(
            """[{"name":"","createdAt":1,"updatedAt":1,"items":[]}]""",
            """[{"name":"ok","createdAt":-1,"updatedAt":1,"items":[]}]""",
            """[{"name":"ok","createdAt":1,"updatedAt":1,"items":[{"entryId":0,"addedAt":1}]}]""",
            """[{"name":"${"x".repeat(100)}","createdAt":1,"updatedAt":1,"items":[]}]""",
        ).forEach { bad ->
            assertTrue("accepted $bad", runCatching { readText(file(bad)) }.exceptionOrNull() is InvalidBackupException)
        }
        assertEquals(2, runBlocking { db.wordListDao().allLists().size })
    }

    @Test fun `replace with no lists clears them`() = runBlocking {
        val file = readText("""{"format":"haolei-backup","formatVersion":2,"createdAt":"x","appVersion":"1","schemaVersion":11,"favorites":[{"entryId":2,"addedAt":1}],"lists":[]}""")
        backups.restore(file, RestoreMode.REPLACE)              // "included, but empty" means: the backup has no lists
        assertTrue(db.wordListDao().allLists().isEmpty())
        assertEquals(listOf(2), db.userDataDao().allFavorites().map { it.entryId })
    }

    @Test fun `backup is also the personal data seam`() = runBlocking {
        val source: PersonalDataSource = backups
        val snapshot = source.capture(BackupScope(favorites = false, lists = true, learning = false, searchHistory = false, preferences = false))
        assertEquals(2, snapshot.lists!!.size)
        assertNull(snapshot.favorites)
    }
}

@RunWith(AndroidJUnit4::class)
class ListStudyDeckTest {
    private lateinit var db: DictionaryDatabase
    private val clock = FakeClock()

    @Before fun setUp() { db = newDb(); seedWords(db, 6) }
    @After fun tearDown() { db.close() }

    @Test fun `deck holds only listed existing words`() = runBlocking {
        val lists = WordListRepository(db, clock)
        val id = lists.create("Study")
        lists.addEntries(id, listOf(1, 2, 3))
        lists.addEntries(lists.create("Other"), listOf(4, 5))
        DictionaryWriter(db).apply(DictionaryChanges(emptyList(), deletedIds = setOf(3)))
        val deck = LearningRepository(db, clock).buildListDeck(id)
        assertEquals(listOf(1, 2), deck.sorted())
    }

    @Test fun `deck respects limit and has no duplicates`() = runBlocking {
        val lists = WordListRepository(db, clock)
        val id = lists.create("Study")
        lists.addEntries(id, listOf(1, 2, 3, 4, 5, 6))
        val deck = LearningRepository(db, clock).buildListDeck(id, maxCards = 4)
        assertEquals(4, deck.size)
        assertEquals(4, deck.toSet().size)
    }

    @Test fun `an empty list gives an empty deck`() = runBlocking {
        val id = WordListRepository(db, clock).create("Empty")
        assertTrue(LearningRepository(db, clock).buildListDeck(id).isEmpty())
    }
}
