package org.marareih.haolei.domain.learning

import java.time.Instant
import java.time.ZoneId
import kotlin.math.roundToInt

enum class MasteryLevel { NEW, LEARNING, FAMILIAR, MASTERED }

/** Review grade. Values are SM-2 qualities (0-5). Swipe/tap UI maps to [MISSED] and [GOT_IT]. */
enum class ReviewGrade(val quality: Int) {
    MISSED(1),
    GOT_IT(5),
}

/** The scheduling state of one card. */
data class SrsState(
    val easeFactor: Double = Sm2Scheduler.INITIAL_EASE,
    val intervalDays: Int = 0,
    val repetition: Int = 0,
)

/**
 * SM-2 (SuperMemo 2) spaced-repetition scheduling, kept as a pure function so it is trivial to test.
 *
 *  * quality >= 3 is a successful recall: repetition + 1, interval 1 -> 6 -> round(previous * EF).
 *  * quality < 3 is a lapse: repetition resets to 0 and the card returns tomorrow. Per the original
 *    algorithm the ease factor is NOT changed by a lapse.
 *  * EF' = EF + (0.1 - (5 - q) * (0.08 + (5 - q) * 0.02)), never below 1.3.
 */
object Sm2Scheduler {
    const val INITIAL_EASE = 2.5
    const val MIN_EASE = 1.3

    fun next(state: SrsState, quality: Int): SrsState {
        val q = quality.coerceIn(0, 5)
        if (q < 3) return state.copy(repetition = 0, intervalDays = 1)

        val ease = (state.easeFactor + (0.1 - (5 - q) * (0.08 + (5 - q) * 0.02))).coerceAtLeast(MIN_EASE)
        val repetition = state.repetition + 1
        val interval = when (repetition) {
            1 -> 1
            2 -> 6
            else -> (state.intervalDays * ease).roundToInt().coerceAtLeast(1)
        }
        return SrsState(easeFactor = ease, intervalDays = interval, repetition = repetition)
    }

    /**
     * Mastery shown to the user. A card that has been reviewed at least once is never "NEW" again, even after
     * a lapse - that would make the Progress dashboard claim the user had never seen the word.
     */
    fun masteryFor(state: SrsState, everReviewed: Boolean = true): MasteryLevel = when {
        state.repetition >= 8 -> MasteryLevel.MASTERED
        state.repetition >= 4 -> MasteryLevel.FAMILIAR
        state.repetition >= 1 || everReviewed -> MasteryLevel.LEARNING
        else -> MasteryLevel.NEW
    }

    /**
     * Cards become due at the *start of the local day* [intervalDays] from today, so "due today" means the
     * same thing at 08:00 and at 23:00 and a review done in the evening does not push tomorrow's card to the evening.
     */
    fun dueAtMillis(nowMillis: Long, intervalDays: Int, zone: ZoneId = ZoneId.systemDefault()): Long {
        val today = Instant.ofEpochMilli(nowMillis).atZone(zone).toLocalDate()
        return today.plusDays(intervalDays.toLong()).atStartOfDay(zone).toInstant().toEpochMilli()
    }
}
