package org.marareih.haolei.domain.learning

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.ChronoUnit

data class StreakState(
    val current: Int = 0,
    val longest: Int = 0,
    /** Epoch millis of the start of the last day on which the user studied, or null if never. */
    val lastStudyDayMillis: Long? = null,
)

/**
 * Daily streak maths on calendar days (not 24h blocks - those break across daylight-saving changes
 * and make a streak fail if you study at 23:50 one day and 00:10 two days later).
 */
object StreakCalculator {

    /** Registers that the user studied on [today]. Idempotent within a day. */
    fun recordStudy(state: StreakState, today: LocalDate, zone: ZoneId = ZoneId.systemDefault()): StreakState {
        val last = state.lastStudyDayMillis?.let { dayOf(it, zone) }
        val newCurrent = when {
            last == null -> 1
            last == today -> return state
            ChronoUnit.DAYS.between(last, today) == 1L -> state.current + 1
            else -> 1 // missed at least one full day (or the device clock moved backwards): start over
        }
        return StreakState(
            current = newCurrent,
            longest = maxOf(state.longest, newCurrent),
            lastStudyDayMillis = today.atStartOfDay(zone).toInstant().toEpochMilli(),
        )
    }

    /**
     * The streak to *display*. A streak is only alive if the user studied today or yesterday; the stored value
     * stays at its old number until the next review, so showing it verbatim would claim a broken streak.
     */
    fun displayedCurrent(state: StreakState, today: LocalDate, zone: ZoneId = ZoneId.systemDefault()): Int {
        val last = state.lastStudyDayMillis?.let { dayOf(it, zone) } ?: return 0
        return if (ChronoUnit.DAYS.between(last, today) <= 1L) state.current else 0
    }

    private fun dayOf(millis: Long, zone: ZoneId): LocalDate = Instant.ofEpochMilli(millis).atZone(zone).toLocalDate()
}
