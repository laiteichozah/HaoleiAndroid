package org.marareih.haolei.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

data class DayCount(val day: String, val count: Int)

@Dao
interface LearningDao {

    // ---- SRS ----

    @Query("SELECT * FROM srs_entries WHERE entry_id = :entryId")
    suspend fun getSrsEntry(entryId: Int): SrsEntry?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertSrsEntry(entry: SrsEntry)

    /** Ids of cards due at [now]; cards whose entry was removed from the dictionary are skipped. */
    @Query(
        """
        SELECT s.entry_id FROM srs_entries s JOIN entries e ON e.id = s.entry_id
        WHERE s.next_review_at <= :now ORDER BY s.next_review_at, s.entry_id LIMIT :limit
        """
    )
    suspend fun dueEntryIds(now: Long, limit: Int): List<Int>

    /** Words never studied (no SRS record). RANDOM() is fine here: it is evaluated once, when a session starts. */
    @Query(
        """
        SELECT e.id FROM entries e LEFT JOIN srs_entries s ON s.entry_id = e.id
        WHERE s.entry_id IS NULL ORDER BY RANDOM() LIMIT :limit
        """
    )
    suspend fun newEntryIds(limit: Int): List<Int>

    @Query(
        """
        SELECT e.id FROM entries e JOIN favorites f ON f.entry_id = e.id
        ORDER BY RANDOM() LIMIT :limit
        """
    )
    suspend fun favoriteEntryIds(limit: Int): List<Int>

    /** Cards the user missed most recently (last review was a lapse), for the "missed words" session. */
    @Query(
        """
        SELECT s.entry_id FROM srs_entries s JOIN entries e ON e.id = s.entry_id
        WHERE s.repetition = 0 AND s.last_reviewed_at IS NOT NULL
        ORDER BY s.last_reviewed_at DESC LIMIT :limit
        """
    )
    suspend fun missedEntryIds(limit: Int): List<Int>

    @Query("SELECT COUNT(*) FROM srs_entries s JOIN entries e ON e.id = s.entry_id WHERE s.next_review_at <= :now")
    fun observeDueCount(now: Long): Flow<Int>

    @Query("SELECT COUNT(*) FROM srs_entries s JOIN entries e ON e.id = s.entry_id WHERE s.next_review_at <= :now")
    suspend fun dueCount(now: Long): Int

    @Query("SELECT COUNT(*) FROM review_log WHERE reviewed_at >= :sinceMillis")
    suspend fun reviewsSinceCount(sinceMillis: Long): Int

    @Query("SELECT COUNT(*) FROM srs_entries s JOIN entries e ON e.id = s.entry_id WHERE s.mastery_level = :level")
    fun observeMasteryCount(level: String): Flow<Int>

    @Query("SELECT COUNT(*) FROM srs_entries")
    fun observeStudiedCount(): Flow<Int>

    // ---- review log ----

    /** Returns the new row id, or -1 if this card was already answered in this session (nothing is written). */
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertReview(log: ReviewLog): Long

    @Query("SELECT COUNT(*) FROM review_log")
    fun observeReviewCount(): Flow<Int>

    /** Cards answered per local calendar day since [sinceMillis]. */
    @Query(
        """
        SELECT date(reviewed_at / 1000, 'unixepoch', 'localtime') AS day, COUNT(*) AS count
        FROM review_log WHERE reviewed_at >= :sinceMillis GROUP BY day ORDER BY day
        """
    )
    fun observeReviewsPerDay(sinceMillis: Long): Flow<List<DayCount>>

    @Query("SELECT COUNT(*) FROM review_log WHERE reviewed_at >= :sinceMillis")
    fun observeReviewsSince(sinceMillis: Long): Flow<Int>

    // ---- sessions ----

    /** Idempotent: a second insert with the same session_key is ignored and returns -1. */
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertSession(session: StudySession): Long

    @Query("SELECT COUNT(*) FROM study_sessions")
    fun observeSessionCount(): Flow<Int>

    @Query("SELECT * FROM study_sessions ORDER BY ended_at DESC LIMIT :limit")
    fun observeRecentSessions(limit: Int): Flow<List<StudySession>>

    @Query("SELECT * FROM study_sessions ORDER BY ended_at")
    suspend fun allSessions(): List<StudySession>

    @Query("SELECT * FROM srs_entries")
    suspend fun allSrsEntries(): List<SrsEntry>

    // ---- backup / restore ----

    @Query("SELECT * FROM review_log ORDER BY id")
    suspend fun allReviews(): List<ReviewLog>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertReviews(logs: List<ReviewLog>): List<Long>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertSessions(sessions: List<StudySession>): List<Long>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertSrsEntries(entries: List<SrsEntry>)

    @Query("DELETE FROM srs_entries")
    suspend fun clearSrs()

    @Query("DELETE FROM study_sessions")
    suspend fun clearSessions()

    @Query("DELETE FROM review_log")
    suspend fun clearReviews()

    @Query("DELETE FROM user_streaks")
    suspend fun clearStreak()

    // ---- streaks ----

    @Query("SELECT * FROM user_streaks WHERE id = 1")
    suspend fun getUserStreak(): UserStreak?

    @Query("SELECT * FROM user_streaks WHERE id = 1")
    fun observeUserStreak(): Flow<UserStreak?>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertUserStreak(streak: UserStreak)
}
