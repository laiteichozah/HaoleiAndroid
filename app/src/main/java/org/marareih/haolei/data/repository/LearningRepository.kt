package org.marareih.haolei.data.repository

import androidx.room.withTransaction
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import org.marareih.haolei.data.local.DictionaryDatabase
import org.marareih.haolei.data.local.ReviewLog
import org.marareih.haolei.data.local.SrsEntry
import org.marareih.haolei.data.local.StudySession
import org.marareih.haolei.data.local.UserStreak
import org.marareih.haolei.domain.learning.MasteryLevel
import org.marareih.haolei.domain.learning.ReviewGrade
import org.marareih.haolei.domain.learning.Sm2Scheduler
import org.marareih.haolei.domain.learning.SrsState
import org.marareih.haolei.domain.learning.StreakCalculator
import org.marareih.haolei.domain.learning.StreakState
import org.marareih.haolei.domain.learning.StudySessionState
import org.marareih.haolei.sync.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import javax.inject.Inject
import javax.inject.Singleton

enum class StudyMode {
    /** Cards due for review plus a few never-studied words. */
    DAILY,
    /** Only words saved to favorites. */
    FAVORITES,
    /** Words answered wrongly the last time. */
    MISSED,
}

data class DayActivity(val date: LocalDate, val cards: Int)

/** Every number on the Learn / Progress screens, computed from stored records - never from placeholders. */
data class LearningStats(
    val dueNow: Int = 0,
    val studied: Int = 0,
    val learning: Int = 0,
    val familiar: Int = 0,
    val mastered: Int = 0,
    val totalSessions: Int = 0,
    val totalReviews: Int = 0,
    val currentStreak: Int = 0,
    val longestStreak: Int = 0,
    val reviewsToday: Int = 0,
    /** Last 7 days, oldest first, today last. */
    val lastSevenDays: List<DayActivity> = emptyList(),
)

@Singleton
class LearningRepository @Inject constructor(
    private val db: DictionaryDatabase,
    private val clock: Clock,
) {
    private val dao = db.learningDao()

    /**
     * Picks the cards for a session. Called once per session; the result is the session's stable deck.
     * `ORDER BY RANDOM()` inside the queries is therefore harmless - it is evaluated a single time, not re-evaluated
     * whenever a table changes the way a Flow-backed query would be.
     */
    suspend fun buildDeck(mode: StudyMode, newWords: Int, maxCards: Int = MAX_SESSION_CARDS): List<Int> {
        val now = clock.nowMillis()
        val ids = when (mode) {
            StudyMode.DAILY -> dao.dueEntryIds(now, maxCards) + dao.newEntryIds(newWords.coerceAtLeast(0))
            StudyMode.FAVORITES -> dao.favoriteEntryIds(maxCards)
            StudyMode.MISSED -> dao.missedEntryIds(maxCards)
        }
        return ids.distinct().take(maxCards)
    }

    /** Cards for studying one of the user's lists. Same rule as [buildDeck]: a one-time snapshot taken at session start. */
    suspend fun buildListDeck(listId: Long, maxCards: Int = MAX_SESSION_CARDS): List<Int> =
        db.wordListDao().studyEntryIds(listId, maxCards).distinct()

    /**
     * Records one answer: review log row, new SRS schedule and streak, in ONE transaction.
     * Returns false (and writes nothing) if this card was already answered in this session.
     */
    suspend fun recordAnswer(sessionKey: String, entryId: Int, grade: ReviewGrade): Boolean = db.withTransaction {
        val now = clock.nowMillis()
        val inserted = dao.insertReview(ReviewLog(sessionKey = sessionKey, entryId = entryId, quality = grade.quality, reviewedAt = now))
        if (inserted == -1L) return@withTransaction false

        val previous = dao.getSrsEntry(entryId)
        val state = previous?.let { SrsState(it.easeFactor, it.interval, it.repetition) } ?: SrsState()
        val next = Sm2Scheduler.next(state, grade.quality)
        dao.upsertSrsEntry(
            SrsEntry(
                entryId = entryId,
                easeFactor = next.easeFactor,
                interval = next.intervalDays,
                repetition = next.repetition,
                nextReviewAt = Sm2Scheduler.dueAtMillis(now, next.intervalDays),
                lastReviewedAt = now,
                masteryLevel = Sm2Scheduler.masteryFor(next, everReviewed = true).name,
            )
        )
        updateStreak(now)
        true
    }

    /** Idempotent: calling it twice for the same session stores one row. Returns true only for the call that stored it. */
    suspend fun completeSession(session: StudySessionState, type: String = "FLASHCARD"): Boolean =
        dao.insertSession(
            StudySession(
                startedAt = session.startedAt,
                endedAt = clock.nowMillis(),
                totalCards = session.total,
                correctCount = session.correct,
                sessionType = type,
                sessionKey = session.sessionKey,
            )
        ) != -1L

    fun observeStats(): Flow<LearningStats> {
        val now = clock.nowMillis()
        val zone = ZoneId.systemDefault()
        val today = Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
        val weekStart = today.minusDays(6).atStartOfDay(zone).toInstant().toEpochMilli()
        val dayStart = today.atStartOfDay(zone).toInstant().toEpochMilli()

        val masteries = combine(
            dao.observeMasteryCount(MasteryLevel.LEARNING.name),
            dao.observeMasteryCount(MasteryLevel.FAMILIAR.name),
            dao.observeMasteryCount(MasteryLevel.MASTERED.name),
            dao.observeStudiedCount(),
        ) { learning, familiar, mastered, studied -> Mastery(learning, familiar, mastered, studied) }

        val activity = combine(
            dao.observeReviewsPerDay(weekStart),
            dao.observeReviewsSince(dayStart),
            dao.observeReviewCount(),
            dao.observeSessionCount(),
        ) { perDay, todayCount, totalReviews, sessions ->
            val byDay = perDay.associate { it.day to it.count }
            val week = (6 downTo 0).map { back ->
                val date = today.minusDays(back.toLong())
                DayActivity(date, byDay[date.toString()] ?: 0)
            }
            Activity(week, todayCount, totalReviews, sessions)
        }

        return combine(masteries, activity, dao.observeDueCount(now), dao.observeUserStreak()) { m, a, due, streak ->
            val state = streak?.let { StreakState(it.currentStreak, it.longestStreak, it.lastStudyDate) } ?: StreakState()
            LearningStats(
                dueNow = due,
                studied = m.studied,
                learning = m.learning,
                familiar = m.familiar,
                mastered = m.mastered,
                totalSessions = a.sessions,
                totalReviews = a.totalReviews,
                currentStreak = StreakCalculator.displayedCurrent(state, today, zone),
                longestStreak = state.longest,
                reviewsToday = a.today,
                lastSevenDays = a.week,
            )
        }
    }

    private data class Mastery(val learning: Int, val familiar: Int, val mastered: Int, val studied: Int)

    private data class Activity(val week: List<DayActivity>, val today: Int, val totalReviews: Int, val sessions: Int)

    /** Streak shown on Home, updated live as the user studies. */
    fun observeCurrentStreak(): Flow<Int> = dao.observeUserStreak().map { streak ->
        val state = streak?.let { StreakState(it.currentStreak, it.longestStreak, it.lastStudyDate) } ?: StreakState()
        StreakCalculator.displayedCurrent(state, LocalDate.now())
    }

    private suspend fun updateStreak(now: Long) {
        val zone = ZoneId.systemDefault()
        val today = Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
        val stored = dao.getUserStreak() ?: UserStreak()
        val before = StreakState(stored.currentStreak, stored.longestStreak, stored.lastStudyDate)
        val after = StreakCalculator.recordStudy(before, today, zone)
        if (after != before) {
            dao.upsertUserStreak(stored.copy(currentStreak = after.current, longestStreak = after.longest, lastStudyDate = after.lastStudyDayMillis))
        }
    }

    companion object {
        const val MAX_SESSION_CARDS = 50
    }
}
