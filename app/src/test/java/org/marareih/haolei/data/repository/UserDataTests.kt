package org.marareih.haolei.data.repository

import androidx.test.ext.junit.runners.AndroidJUnit4
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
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
import org.marareih.haolei.data.local.DictionaryChanges
import org.marareih.haolei.data.local.DictionaryDatabase
import org.marareih.haolei.data.local.DictionaryWriter
import org.marareih.haolei.data.local.FavoriteEntry
import org.marareih.haolei.data.local.PendingSuggestion
import org.marareih.haolei.data.local.SearchHistory
import org.marareih.haolei.data.local.SrsEntry
import org.marareih.haolei.data.local.StudySession
import org.marareih.haolei.data.local.SuggestionStatus
import org.marareih.haolei.data.remote.RemoteError
import org.marareih.haolei.data.remote.RemoteResult
import org.marareih.haolei.sync.FakeRemote
import org.marareih.haolei.testing.TestData.entry
import org.marareih.haolei.testing.TestData.newDb
import org.marareih.haolei.testing.TestData.payload
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream

@RunWith(AndroidJUnit4::class)
class UserDataRepositoryTest {
    private lateinit var db: DictionaryDatabase
    private lateinit var repo: UserDataRepository

    @Before fun setUp() {
        db = newDb(); repo = UserDataRepository(db.userDataDao())
        runBlocking { DictionaryWriter(db).apply(DictionaryChanges((1..60).map { payload(entry(it, "w$it", "m$it")) })) }
    }

    @After fun tearDown() { db.close() }

    @Test fun `toggling a favorite reports and stores the new state`() = runBlocking {
        assertTrue(repo.toggleFavorite(3))
        assertTrue(repo.observeIsFavorite(3).first())
        assertEquals(setOf(3), repo.observeFavoriteIds().first())
        assertFalse(repo.toggleFavorite(3))
        assertFalse(repo.observeIsFavorite(3).first())
    }

    @Test fun `favorites list newest first and bulk removal works`() = runBlocking {
        listOf(1, 2, 3).forEachIndexed { i, id -> db.userDataDao().addFavorite(FavoriteEntry(id, addedAt = 1000L + i)) }
        assertEquals(listOf(3, 2, 1), repo.observeFavorites().first().map { it.entry.id })
        repo.removeFavorites(listOf(1, 3))
        assertEquals(listOf(2), repo.observeFavorites().first().map { it.entry.id })
    }

    @Test fun `search history trims, ignores one-letter noise and moves repeats to the top`() = runBlocking {
        repo.recordSearch("  water ")
        repo.recordSearch("a")
        repo.recordSearch("   ")
        db.userDataDao().upsertSearchHistory(SearchHistory("water", searchedAt = 1L))
        repo.recordSearch("hello"); Thread.sleep(3)
        repo.recordSearch("water") // searched again: updates the same row, no duplicate
        val history = repo.observeSearchHistory().first()
        assertEquals(listOf("water", "hello"), history.map { it.query })
    }

    @Test fun `single history entries and the whole history can be deleted`() = runBlocking {
        repo.recordSearch("one"); repo.recordSearch("two"); repo.recordSearch("three")
        repo.deleteSearch("two")
        assertEquals(setOf("one", "three"), repo.observeSearchHistory().first().map { it.query }.toSet())
        repo.clearSearchHistory()
        assertTrue(repo.observeSearchHistory().first().isEmpty())
    }

    @Test fun `recently viewed is newest first, deduplicated and capped`() = runBlocking {
        (1..55).forEach { repo.recordViewed(it); Thread.sleep(1) }
        repo.recordViewed(3)
        val shown = repo.observeRecentlyViewed(limit = 100).first().map { it.entry.id }
        assertEquals(3, shown.first())
        assertEquals(50, shown.size)
        assertEquals(shown.distinct(), shown)
        repo.clearRecentlyViewed()
        assertTrue(repo.observeRecentlyViewed().first().isEmpty())
    }
}

@RunWith(AndroidJUnit4::class)
class SuggestionRepositoryTest {
    private lateinit var db: DictionaryDatabase
    private lateinit var remote: FakeRemote
    private var scheduled = 0
    private lateinit var repo: SuggestionRepository

    @Before fun setUp() {
        db = newDb(); remote = FakeRemote()
        repo = SuggestionRepository(db.userDataDao(), remote, object : SuggestionFlushScheduler { override fun schedule() { scheduled++ } })
    }

    @After fun tearDown() { db.close() }

    private fun draft(mara: String = "samaw", definition: String = "A friendly greeting", example: String? = null, english: String = "hello") =
        SuggestionDraft(entryId = 1, englishWord = english, maraWord = mara, definition = definition, exampleSentence = example)

    private fun pending() = runBlocking { db.userDataDao().suggestionsToSend(100) }

    @Test fun `the original bug - an empty Mara word - is rejected before anything is sent or stored`() = runBlocking {
        val result = repo.submit(draft(mara = ""))
        assertTrue(result is SubmitResult.Invalid)
        assertTrue(SuggestionField.MARA_WORD in (result as SubmitResult.Invalid).errors)
        assertTrue(remote.suggestions.isEmpty())
        assertTrue(pending().isEmpty())
    }

    @Test fun `every required field is validated`() {
        assertEquals(setOf(SuggestionField.ENGLISH_WORD, SuggestionField.MARA_WORD, SuggestionField.DEFINITION), SuggestionValidator.validate(draft("", "", english = " ")).keys)
        assertTrue(SuggestionField.DEFINITION in SuggestionValidator.validate(draft(definition = "ab")))
        assertTrue(SuggestionField.DEFINITION in SuggestionValidator.validate(draft(definition = "x".repeat(2001))))
        assertTrue(SuggestionField.EXAMPLE in SuggestionValidator.validate(draft(example = "x".repeat(1001))))
        assertTrue(SuggestionValidator.validate(draft()).isEmpty())
    }

    @Test fun `a confirmed submission is Sent and leaves nothing queued, with the real Mara word in the request`() = runBlocking {
        assertEquals(SubmitResult.Sent, repo.submit(draft(mara = " samaw ", definition = " A  friendly greeting ", example = "  ")))
        val sent = remote.suggestions.single()
        assertEquals("samaw", sent.maraWord)
        assertEquals("hello", sent.englishWord)
        assertEquals("A friendly greeting", sent.definition)
        assertNull(sent.exampleSentence) // blank example is not sent as ""
        assertTrue(pending().isEmpty())
    }

    @Test fun `offline the text is kept, marked pending, and a background send is scheduled`() = runBlocking {
        remote.suggestion = { RemoteResult.Failure(RemoteError.Offline) }
        assertEquals(SubmitResult.Queued, repo.submit(draft(definition = "Typed while offline")))
        val queued = pending().single()
        assertEquals("Typed while offline", queued.definition)
        assertEquals(SuggestionStatus.PENDING.name, queued.status)
        assertEquals(1, queued.attempts)
        assertEquals(1, scheduled)
    }

    @Test fun `when the network returns the queue is sent and emptied`() = runBlocking {
        remote.suggestion = { RemoteResult.Failure(RemoteError.Offline) }
        repo.submit(draft(definition = "first one")); repo.submit(draft(definition = "second one"))
        assertEquals(2, pending().size)
        remote.suggestion = { RemoteResult.Success(Unit) }
        assertTrue(repo.flushQueue())
        assertTrue(pending().isEmpty())
        assertEquals(setOf("first one", "second one"), remote.suggestions.map { it.definition }.toSet())
    }

    @Test fun `flushing stops at the first network failure instead of hammering the server`() = runBlocking {
        remote.suggestion = { RemoteResult.Failure(RemoteError.Timeout) }
        repo.submit(draft(definition = "one")); repo.submit(draft(definition = "two")); repo.submit(draft(definition = "three"))
        remote.suggestions.clear()
        assertFalse(repo.flushQueue())
        assertEquals(1, remote.suggestions.size)
    }

    @Test fun `the server refusing a suggestion is reported and nothing is queued`() = runBlocking {
        remote.suggestion = { RemoteResult.Failure(RemoteError.Rejected(400, null)) }
        val result = repo.submit(draft())
        assertTrue(result is SubmitResult.Rejected)
        assertTrue((result as SubmitResult.Rejected).message.contains("400"))
        assertTrue(pending().isEmpty())
        assertEquals(0, scheduled)
    }

    @Test fun `submitting the same text twice is blocked while it is waiting`() = runBlocking {
        remote.suggestion = { RemoteResult.Failure(RemoteError.Offline) }
        repo.submit(draft())
        assertEquals(SubmitResult.Duplicate, repo.submit(draft()))
        assertEquals(1, pending().size)
    }

    @Test fun `a repeatedly failing suggestion gives up after a bounded number of attempts instead of retrying forever`() = runBlocking {
        remote.suggestion = { RemoteResult.Failure(RemoteError.Server(503)) }
        repo.submit(draft())                      // attempt 1, queued
        repeat(20) { repo.flushQueue() }          // far more flushes than the limit
        val row = db.userDataDao().getSuggestion(1L)!!
        assertEquals(SuggestionStatus.FAILED.name, row.status)
        assertEquals(8, row.attempts)
        assertEquals(8, remote.suggestions.size)  // the server was contacted exactly 8 times, never more
        assertTrue(pending().isEmpty())
        // The text is not lost, and the user may send it again later.
        assertEquals("A friendly greeting", row.definition)
        remote.suggestion = { RemoteResult.Success(Unit) }
        assertEquals(SubmitResult.Sent, repo.submit(draft()))
    }

    @Test fun `rows interrupted mid-send are retried next time`() = runBlocking {
        val id = db.userDataDao().insertSuggestion(PendingSuggestion(entryId = 1, englishWord = "a", maraWord = "b", definition = "interrupted", exampleSentence = null, status = SuggestionStatus.SENDING.name))
        repo.scheduleFlushIfPending()
        assertEquals(SuggestionStatus.PENDING.name, db.userDataDao().getSuggestion(id)!!.status)
        assertEquals(1, scheduled)
    }
}

@RunWith(AndroidJUnit4::class)
class BackupRepositoryTest {
    private lateinit var db: DictionaryDatabase
    private val prefs = mockk<UserPreferencesRepository>(relaxed = true)
    private lateinit var backups: BackupRepository

    @Before fun setUp() {
        db = newDb()
        coEvery { prefs.exportPortable() } returns PortablePreferences(theme = "FOREST", fontSize = 18f, dailyGoal = 25)
        backups = BackupRepository(db, prefs)
        runBlocking {
            val u = db.userDataDao(); val l = db.learningDao()
            u.addFavorite(FavoriteEntry(1, 100L)); u.addFavorite(FavoriteEntry(2, 200L))
            u.upsertSearchHistory(SearchHistory("water", 300L))
            l.upsertSrsEntry(SrsEntry(1, 2.6, 6, 2, 5_000L, 4_000L, "LEARNING"))
            l.insertSession(StudySession(startedAt = 10L, endedAt = 20L, totalCards = 4, correctCount = 3, sessionType = "FLASHCARD", sessionKey = "k1"))
            l.insertReview(org.marareih.haolei.data.local.ReviewLog(sessionKey = "k1", entryId = 1, quality = 5, reviewedAt = 15L))
            l.upsertUserStreak(org.marareih.haolei.data.local.UserStreak(1, 3, 7, 99L))
        }
    }

    @After fun tearDown() { db.close() }

    private fun export(scope: BackupScope = BackupScope()): ByteArray = ByteArrayOutputStream().also { out -> runBlocking { backups.export(scope, out) } }.toByteArray()
    private fun read(bytes: ByteArray) = runBlocking { backups.read(ByteArrayInputStream(bytes)) }
    private fun readText(text: String) = read(text.toByteArray())

    @Test fun `export contains the selected personal data and no dictionary`() {
        val text = String(export())
        assertTrue(text.contains("\"format\":\"haolei-backup\""))
        assertTrue(text.contains("\"favorites\"") && text.contains("\"srs\"") && text.contains("\"preferences\""))
        assertFalse(text.contains("english_word"))
    }

    @Test fun `unselected categories are left out of the file`() {
        val file = read(export(BackupScope(favorites = true, searchHistory = false, learning = false, preferences = false)))
        assertEquals(2, file.favorites!!.size)
        assertNull(file.searchHistory); assertNull(file.srs); assertNull(file.sessions); assertNull(file.streak); assertNull(file.preferences)
    }

    @Test fun `a backup restores into a fresh install exactly`() = runBlocking {
        val bytes = export()
        val fresh = newDb()
        val target = BackupRepository(fresh, prefs)
        val summary = target.restore(target.read(ByteArrayInputStream(bytes)), RestoreMode.MERGE)
        assertEquals(2, summary.favorites)
        assertEquals(listOf(1, 2), fresh.userDataDao().allFavorites().map { it.entryId })
        assertEquals(100L, fresh.userDataDao().allFavorites().first().addedAt)
        assertEquals(6, fresh.learningDao().getSrsEntry(1)!!.interval)
        assertEquals("k1", fresh.learningDao().allSessions().single().sessionKey)
        assertEquals(7, fresh.learningDao().getUserStreak()!!.longestStreak)
        assertEquals(1, fresh.learningDao().allReviews().size)
        coVerify { prefs.importPortable(match { it.theme == "FOREST" && it.dailyGoal == 25 }) }
        fresh.close()
    }

    @Test fun `merge keeps newer local progress and does not duplicate sessions`() = runBlocking {
        val bytes = export()
        db.learningDao().upsertSrsEntry(SrsEntry(1, 3.0, 20, 5, 9_000L, 8_000L, "FAMILIAR")) // reviewed after the backup was taken
        backups.restore(read(bytes), RestoreMode.MERGE)
        assertEquals(5, db.learningDao().getSrsEntry(1)!!.repetition) // the backup's older record did not win
        assertEquals(1, db.learningDao().allSessions().size)
        assertEquals(1, db.learningDao().allReviews().size)
    }

    @Test fun `merge adds what is missing without removing anything`() = runBlocking {
        val bytes = export()
        db.userDataDao().removeFavorite(2)
        db.userDataDao().addFavorite(FavoriteEntry(9))
        backups.restore(read(bytes), RestoreMode.MERGE)
        assertEquals(setOf(1, 2, 9), db.userDataDao().allFavorites().map { it.entryId }.toSet())
    }

    @Test fun `replace swaps the selected categories for the backup`() = runBlocking {
        val bytes = export()
        db.userDataDao().addFavorite(FavoriteEntry(9))
        backups.restore(read(bytes), RestoreMode.REPLACE)
        assertEquals(setOf(1, 2), db.userDataDao().allFavorites().map { it.entryId }.toSet())
    }

    @Test fun `replace leaves categories that are not in the file alone`() = runBlocking {
        val bytes = export(BackupScope(favorites = true, searchHistory = false, learning = false, preferences = false))
        backups.restore(read(bytes), RestoreMode.REPLACE)
        assertEquals(1, db.userDataDao().allSearchHistory().size) // history was not part of the backup, so it is kept
        assertNotNull(db.learningDao().getSrsEntry(1))
    }

    @Test fun `files that are not backups are refused with a clear error`() {
        listOf("", "not json", "[]", """{"hello":"world"}""", """{"format":"something-else","formatVersion":1,"createdAt":"x","appVersion":"1","schemaVersion":10}""")
            .forEach { bad -> assertThrows(bad, InvalidBackupException::class.java) { readText(bad) } }
    }

    @Test fun `a backup from a newer app is refused`() {
        val future = """{"format":"haolei-backup","formatVersion":99,"createdAt":"2030-01-01","appVersion":"9.0","schemaVersion":10}"""
        assertTrue(assertThrows(InvalidBackupException::class.java) { readText(future) }.message!!.contains("newer"))
        val futureDb = """{"format":"haolei-backup","formatVersion":1,"createdAt":"2030-01-01","appVersion":"9.0","schemaVersion":99}"""
        assertThrows(InvalidBackupException::class.java) { readText(futureDb) }
    }

    @Test fun `damaged values are caught before anything is written`() {
        fun file(body: String) = """{"format":"haolei-backup","formatVersion":1,"createdAt":"x","appVersion":"1","schemaVersion":10,$body}"""
        listOf(
            file(""""favorites":[{"entryId":-5,"addedAt":1}]"""),
            file(""""srs":[{"entryId":1,"easeFactor":0.1,"interval":1,"repetition":1,"nextReviewAt":1,"masteryLevel":"LEARNING"}]"""),
            file(""""srs":[{"entryId":1,"easeFactor":2.5,"interval":1,"repetition":1,"nextReviewAt":1,"masteryLevel":"GENIUS"}]"""),
            file(""""sessions":[{"startedAt":5,"endedAt":1,"totalCards":1,"correctCount":1,"sessionType":"FLASHCARD"}]"""),
            file(""""reviews":[{"sessionKey":"a","entryId":1,"quality":9,"reviewedAt":1}]"""),
            file(""""streak":{"currentStreak":9,"longestStreak":2}"""),
        ).forEach { bad -> assertThrows(bad, InvalidBackupException::class.java) { readText(bad) } }
    }

    @Test fun `a truncated file is refused and the database is untouched`() = runBlocking {
        val bytes = export()
        assertThrows(InvalidBackupException::class.java) { read(bytes.copyOf(bytes.size / 2)) }
        assertEquals(2, db.userDataDao().allFavorites().size)
    }

    @Test fun `an unreasonably large file is refused`() {
        val huge = ByteArray(51 * 1024 * 1024) { ' '.code.toByte() }
        assertThrows(InvalidBackupException::class.java) { read(huge) }
    }

    @Test fun `preview describes the file without applying it`() {
        val preview = backups.preview(read(export()))
        assertEquals(2, preview.favorites); assertEquals(1, preview.srsCards); assertEquals(1, preview.sessions); assertEquals(1, preview.searchHistory)
        assertTrue(preview.hasPreferences)
    }

    @Test fun `a failure part-way through restore rolls everything back, including the deletes of replace mode`() = runBlocking {
        val bytes = export()
        db.userDataDao().addFavorite(FavoriteEntry(9))   // local data that REPLACE would delete
        // The streak is written last; make that write fail so the earlier changes have already happened inside the transaction.
        db.openHelper.writableDatabase.execSQL("CREATE TRIGGER fail_streak BEFORE INSERT ON user_streaks BEGIN SELECT RAISE(ABORT, 'boom'); END")
        val file = read(bytes).let { it.copy(favorites = it.favorites!! + BackupFavorite(entryId = 77, addedAt = 1L)) }

        assertThrows(Exception::class.java) { runBlocking { backups.restore(file, RestoreMode.REPLACE) } }

        val favorites = db.userDataDao().allFavorites().map { it.entryId }.toSet()
        assertEquals(setOf(1, 2, 9), favorites)          // 9 was not deleted, 77 was not added
    }
}
