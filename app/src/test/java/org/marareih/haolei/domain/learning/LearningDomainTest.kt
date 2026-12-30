package org.marareih.haolei.domain.learning

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId

class Sm2SchedulerTest {

    private fun review(state: SrsState, vararg qualities: Int) = qualities.fold(state) { s, q -> Sm2Scheduler.next(s, q) }

    @Test
    fun `successful reviews follow 1 then 6 then ease-scaled intervals`() {
        val first = Sm2Scheduler.next(SrsState(), 5)
        assertEquals(1, first.repetition); assertEquals(1, first.intervalDays)
        val second = Sm2Scheduler.next(first, 5)
        assertEquals(2, second.repetition); assertEquals(6, second.intervalDays)
        val third = Sm2Scheduler.next(second, 5)
        assertEquals(3, third.repetition)
        assertEquals(Math.round(6 * third.easeFactor).toInt(), third.intervalDays) // rounded, not truncated
    }

    @Test
    fun `ease factor rises on perfect recall`() {
        val s = review(SrsState(), 5, 5, 5)
        assertEquals(2.5 + 3 * 0.1, s.easeFactor, 1e-9)
    }

    @Test
    fun `ease factor never drops below 1_3`() {
        val s = review(SrsState(), 3, 3, 3, 3, 3, 3, 3, 3, 3, 3, 3, 3, 3, 3, 3, 3, 3, 3, 3, 3)
        assertEquals(1.3, s.easeFactor, 1e-9)
    }

    @Test
    fun `a lapse resets repetition and returns tomorrow without touching the ease factor`() {
        val strong = review(SrsState(), 5, 5, 5)
        val lapsed = Sm2Scheduler.next(strong, 1)
        assertEquals(0, lapsed.repetition)
        assertEquals(1, lapsed.intervalDays)
        assertEquals(strong.easeFactor, lapsed.easeFactor, 1e-9)
    }

    @Test
    fun `interval is always at least one day`() {
        var s = SrsState(easeFactor = 1.3, intervalDays = 1, repetition = 2)
        s = Sm2Scheduler.next(s, 3)
        assertTrue(s.intervalDays >= 1)
    }

    @Test
    fun `quality is clamped`() {
        assertEquals(Sm2Scheduler.next(SrsState(), 5), Sm2Scheduler.next(SrsState(), 99))
        assertEquals(Sm2Scheduler.next(SrsState(), 0), Sm2Scheduler.next(SrsState(), -4))
    }

    @Test
    fun `mastery thresholds`() {
        fun level(rep: Int) = Sm2Scheduler.masteryFor(SrsState(repetition = rep))
        assertEquals(MasteryLevel.LEARNING, level(0)) // reviewed before, so relearning - never "NEW" again
        assertEquals(MasteryLevel.LEARNING, level(3))
        assertEquals(MasteryLevel.FAMILIAR, level(4))
        assertEquals(MasteryLevel.FAMILIAR, level(7))
        assertEquals(MasteryLevel.MASTERED, level(8))
        assertEquals(MasteryLevel.NEW, Sm2Scheduler.masteryFor(SrsState(), everReviewed = false))
    }

    @Test
    fun `due time is the start of the local day n days ahead`() {
        val zone = ZoneId.of("Asia/Yangon")
        val evening = LocalDate.of(2026, 3, 10).atTime(22, 15).atZone(zone).toInstant().toEpochMilli()
        val due = Sm2Scheduler.dueAtMillis(evening, 6, zone)
        assertEquals(LocalDate.of(2026, 3, 16).atStartOfDay(zone).toInstant().toEpochMilli(), due)
        // A card due "today" is due at midnight, so it is available all day regardless of when it was reviewed.
        assertTrue(Sm2Scheduler.dueAtMillis(evening, 0, zone) <= evening)
    }

    @Test
    fun `due time is correct across a daylight-saving change`() {
        val zone = ZoneId.of("America/New_York")
        val before = LocalDate.of(2026, 3, 7).atTime(12, 0).atZone(zone).toInstant().toEpochMilli()
        val due = Sm2Scheduler.dueAtMillis(before, 2, zone) // 9 March 2026 starts after the 8 March spring-forward
        assertEquals(LocalDate.of(2026, 3, 9).atStartOfDay(zone).toInstant().toEpochMilli(), due)
    }
}

class StreakCalculatorTest {
    private val zone = ZoneId.of("UTC")
    private val d = LocalDate.of(2026, 5, 10)

    @Test
    fun `first study starts a streak of one`() {
        val s = StreakCalculator.recordStudy(StreakState(), d, zone)
        assertEquals(1, s.current); assertEquals(1, s.longest)
    }

    @Test
    fun `studying again the same day changes nothing`() {
        val once = StreakCalculator.recordStudy(StreakState(), d, zone)
        assertSame(once, StreakCalculator.recordStudy(once, d, zone))
    }

    @Test
    fun `consecutive days extend the streak and update the longest`() {
        var s = StreakState()
        for (i in 0..4) s = StreakCalculator.recordStudy(s, d.plusDays(i.toLong()), zone)
        assertEquals(5, s.current); assertEquals(5, s.longest)
    }

    @Test
    fun `a missed day restarts the streak but keeps the longest`() {
        var s = StreakState()
        for (i in 0..2) s = StreakCalculator.recordStudy(s, d.plusDays(i.toLong()), zone)
        s = StreakCalculator.recordStudy(s, d.plusDays(5), zone)
        assertEquals(1, s.current); assertEquals(3, s.longest)
    }

    @Test
    fun `a clock moved backwards restarts rather than crashing`() {
        var s = StreakCalculator.recordStudy(StreakState(), d, zone)
        s = StreakCalculator.recordStudy(s, d.minusDays(3), zone)
        assertEquals(1, s.current)
    }

    @Test
    fun `displayed streak is zero once a full day was missed`() {
        val s = StreakCalculator.recordStudy(StreakCalculator.recordStudy(StreakState(), d, zone), d.plusDays(1), zone)
        assertEquals(2, StreakCalculator.displayedCurrent(s, d.plusDays(1), zone)) // studied today
        assertEquals(2, StreakCalculator.displayedCurrent(s, d.plusDays(2), zone)) // studied yesterday: still alive
        assertEquals(0, StreakCalculator.displayedCurrent(s, d.plusDays(3), zone)) // broken
        assertEquals(0, StreakCalculator.displayedCurrent(StreakState(), d, zone))
    }

    @Test
    fun `daylight saving does not break a streak`() {
        val ny = ZoneId.of("America/New_York")
        var s = StreakState()
        for (day in listOf(7L, 8L, 9L)) s = StreakCalculator.recordStudy(s, LocalDate.of(2026, 3, day.toInt()), ny)
        assertEquals(3, s.current)
    }
}

class StudySessionStateTest {
    private fun session() = StudySessionState.start("k", listOf(10, 20, 30), startedAt = 1L)

    @Test
    fun `deck is fixed and total never changes`() {
        var s = session()
        val deck = s.deck
        s = s.answer(10, ReviewGrade.GOT_IT).answer(20, ReviewGrade.MISSED)
        assertEquals(deck, s.deck)
        assertEquals(3, s.total)
    }

    @Test
    fun `answers advance exactly one card each and never skip`() {
        var s = session()
        assertEquals(10, s.currentCardId)
        s = s.answer(10, ReviewGrade.GOT_IT); assertEquals(1, s.index); assertEquals(20, s.currentCardId)
        s = s.answer(20, ReviewGrade.GOT_IT); assertEquals(2, s.index); assertEquals(30, s.currentCardId)
        s = s.answer(30, ReviewGrade.GOT_IT); assertEquals(3, s.index)
        assertTrue(s.isComplete)
    }

    @Test
    fun `a repeated or stale answer is ignored`() {
        val s = session().answer(10, ReviewGrade.GOT_IT)
        assertSame(s, s.answer(10, ReviewGrade.GOT_IT))   // double tap on the first card
        assertSame(s, s.answer(30, ReviewGrade.GOT_IT))   // a card that is not current
        assertEquals(1, s.correct)
    }

    @Test
    fun `answering after completion does nothing`() {
        var s = session()
        s = s.answer(10, ReviewGrade.GOT_IT).answer(20, ReviewGrade.GOT_IT).answer(30, ReviewGrade.GOT_IT)
        assertSame(s, s.answer(30, ReviewGrade.MISSED))
        assertEquals(3, s.correct)
    }

    @Test
    fun `correct count and missed list track grades`() {
        val s = session().answer(10, ReviewGrade.GOT_IT).answer(20, ReviewGrade.MISSED).answer(30, ReviewGrade.MISSED)
        assertEquals(1, s.correct)
        assertEquals(listOf(20, 30), s.missed)
    }

    @Test
    fun `answer returns a new value and leaves the old one untouched`() {
        val before = session()
        val after = before.answer(10, ReviewGrade.GOT_IT)
        assertNotSame(before, after)
        assertEquals(0, before.index)
    }

    @Test
    fun `duplicate ids in the deck are collapsed`() {
        assertEquals(listOf(1, 2), StudySessionState.start("k", listOf(1, 2, 1, 2), 0).deck)
    }

    @Test
    fun `an empty deck is complete immediately`() {
        assertTrue(StudySessionState.start("k", emptyList(), 0).isComplete)
    }
}
