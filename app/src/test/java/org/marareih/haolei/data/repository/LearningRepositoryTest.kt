package org.marareih.haolei.data.repository

import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.marareih.haolei.data.local.DictionaryChanges
import org.marareih.haolei.data.local.DictionaryDatabase
import org.marareih.haolei.data.local.DictionaryWriter
import org.marareih.haolei.data.local.FavoriteEntry
import org.marareih.haolei.data.local.SrsEntry
import org.marareih.haolei.domain.learning.ReviewGrade
import org.marareih.haolei.domain.learning.Sm2Scheduler
import org.marareih.haolei.domain.learning.StudySessionState
import org.marareih.haolei.testing.FakeClock
import org.marareih.haolei.testing.TestData.entry
import org.marareih.haolei.testing.TestData.newDb
import org.marareih.haolei.testing.TestData.payload

@RunWith(AndroidJUnit4::class)
class LearningRepositoryTest {
    private lateinit var db: DictionaryDatabase
    private lateinit var clock: FakeClock
    private lateinit var learning: LearningRepository
    private val dao get() = db.learningDao()

    @Before fun setUp() {
        db = newDb(); clock = FakeClock(); learning = LearningRepository(db, clock)
        runBlocking { DictionaryWriter(db).apply(DictionaryChanges((1..10).map { payload(entry(it, "word$it", "mara$it")) })) }
    }

    @After fun tearDown() { db.close() }

    private fun answer(session: String, card: Int, grade: ReviewGrade) = runBlocking { learning.recordAnswer(session, card, grade) }

    @Test fun `a correct first answer schedules the card for tomorrow`() = runBlocking {
        assertTrue(answer("s1", 1, ReviewGrade.GOT_IT))
        val srs = dao.getSrsEntry(1)!!
        assertEquals(1, srs.repetition)
        assertEquals(1, srs.interval)
        assertEquals("LEARNING", srs.masteryLevel)
        assertEquals(Sm2Scheduler.dueAtMillis(clock.now, 1), srs.nextReviewAt)
        assertTrue(srs.nextReviewAt > clock.now)
    }

    @Test fun `the same card answered twice in one session is recorded once`() = runBlocking {
        assertTrue(answer("s1", 1, ReviewGrade.GOT_IT))
        assertFalse(answer("s1", 1, ReviewGrade.GOT_IT))
        assertFalse(answer("s1", 1, ReviewGrade.MISSED))
        assertEquals(1, dao.observeReviewCount().first())
        assertEquals(1, dao.getSrsEntry(1)!!.repetition) // not advanced a second time
    }

    @Test fun `the same card in a different session is a new review`() = runBlocking {
        answer("s1", 1, ReviewGrade.GOT_IT)
        clock.advanceDays(1)
        assertTrue(answer("s2", 1, ReviewGrade.GOT_IT))
        assertEquals(2, dao.getSrsEntry(1)!!.repetition)
        assertEquals(6, dao.getSrsEntry(1)!!.interval)
    }

    @Test fun `a miss resets the card and it comes back tomorrow`() = runBlocking {
        answer("s1", 1, ReviewGrade.GOT_IT); clock.advanceDays(1)
        answer("s2", 1, ReviewGrade.MISSED)
        val srs = dao.getSrsEntry(1)!!
        assertEquals(0, srs.repetition)
        assertEquals("LEARNING", srs.masteryLevel) // reviewed before: never "NEW" again
    }

    @Test fun `studying starts a streak and the next day extends it`() = runBlocking {
        answer("s1", 1, ReviewGrade.GOT_IT)
        assertEquals(1, dao.getUserStreak()!!.currentStreak)
        answer("s1", 2, ReviewGrade.GOT_IT)                     // same day: unchanged
        assertEquals(1, dao.getUserStreak()!!.currentStreak)
        clock.advanceDays(1); answer("s2", 3, ReviewGrade.GOT_IT)
        assertEquals(2, dao.getUserStreak()!!.currentStreak)
        clock.advanceDays(3); answer("s3", 4, ReviewGrade.GOT_IT)
        assertEquals(1, dao.getUserStreak()!!.currentStreak)
        assertEquals(2, dao.getUserStreak()!!.longestStreak)
    }

    @Test fun `completing a session twice stores one row`() = runBlocking {
        val session = StudySessionState.start("s1", listOf(1, 2, 3), clock.now).answer(1, ReviewGrade.GOT_IT).answer(2, ReviewGrade.MISSED).answer(3, ReviewGrade.GOT_IT)
        assertTrue(learning.completeSession(session))
        assertFalse(learning.completeSession(session))
        assertEquals(1, dao.observeSessionCount().first())
        val stored = dao.allSessions().single()
        assertEquals(3, stored.totalCards)
        assertEquals(2, stored.correctCount)
        assertEquals("s1", stored.sessionKey)
    }

    @Test fun `daily deck holds due cards then new words, without duplicates or studied words`() = runBlocking {
        answer("s0", 1, ReviewGrade.GOT_IT)                                      // card 1 studied, due tomorrow
        dao.upsertSrsEntry(SrsEntry(entryId = 2, nextReviewAt = clock.now - 1))  // card 2 is due now
        val deck = learning.buildDeck(StudyMode.DAILY, newWords = 3)
        assertEquals(2, deck.first())
        assertFalse(1 in deck)                                                   // not due yet, not "new"
        assertEquals(4, deck.size)                                               // 1 due + 3 new
        assertEquals(deck.distinct(), deck)
    }

    @Test fun `due cards whose entry was removed from the dictionary are skipped`() = runBlocking {
        dao.upsertSrsEntry(SrsEntry(entryId = 999, nextReviewAt = 0L))
        assertFalse(999 in learning.buildDeck(StudyMode.DAILY, newWords = 0))
        assertEquals(0, dao.dueCount(clock.now))
    }

    @Test fun `new word count is respected and may be zero`() = runBlocking {
        assertEquals(0, learning.buildDeck(StudyMode.DAILY, newWords = 0).size)
        assertEquals(5, learning.buildDeck(StudyMode.DAILY, newWords = 5).size)
    }

    @Test fun `favorites mode and missed mode build their own decks`() = runBlocking {
        db.userDataDao().addFavorite(FavoriteEntry(4)); db.userDataDao().addFavorite(FavoriteEntry(5))
        assertEquals(setOf(4, 5), learning.buildDeck(StudyMode.FAVORITES, 10).toSet())
        answer("s1", 6, ReviewGrade.MISSED); answer("s1", 7, ReviewGrade.GOT_IT)
        assertEquals(listOf(6), learning.buildDeck(StudyMode.MISSED, 10))
    }

    @Test fun `deck size is capped`() = runBlocking {
        assertTrue(learning.buildDeck(StudyMode.DAILY, newWords = 1000, maxCards = 4).size <= 4)
    }

    @Test fun `stats are computed from stored records only`() = runBlocking {
        assertEquals(0, learning.observeStats().first().totalReviews)
        answer("s1", 1, ReviewGrade.GOT_IT); answer("s1", 2, ReviewGrade.GOT_IT); answer("s1", 3, ReviewGrade.MISSED)
        learning.completeSession(StudySessionState.start("s1", listOf(1, 2, 3), clock.now).answer(1, ReviewGrade.GOT_IT).answer(2, ReviewGrade.GOT_IT).answer(3, ReviewGrade.MISSED))
        val stats = learning.observeStats().first()
        assertEquals(3, stats.totalReviews)
        assertEquals(1, stats.totalSessions)
        assertEquals(3, stats.studied)
        assertEquals(3, stats.learning)
        assertEquals(3, stats.reviewsToday)
        assertEquals(1, stats.currentStreak)
        assertEquals(7, stats.lastSevenDays.size)
        assertEquals(3, stats.lastSevenDays.last().cards)
        assertEquals(0, stats.lastSevenDays.first().cards)
        assertEquals(0, stats.dueNow) // all scheduled for tomorrow or later
    }

    @Test fun `a broken streak is displayed as zero`() = runBlocking {
        answer("s1", 1, ReviewGrade.GOT_IT)
        clock.advanceDays(5)
        // observeStats() reads "today" when called, so build it again after the clock moved
        val after = LearningRepository(db, clock).observeStats().first()
        assertEquals(0, after.currentStreak)
        assertEquals(1, after.longestStreak)
    }

    @Test fun `learning progress survives dictionary updates`() = runBlocking {
        answer("s1", 1, ReviewGrade.GOT_IT)
        DictionaryWriter(db).apply(DictionaryChanges(listOf(payload(entry(1, "word1 renamed", "mara1", updated = "2026-06-01T00:00:00Z")))))
        assertNotNull(dao.getSrsEntry(1))
        assertEquals(1, dao.getSrsEntry(1)!!.repetition)
    }
}
