package org.marareih.haolei.data.local

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * Scheduling state of one studied word. Intentionally has no foreign key to `entries`: learning progress is
 * personal data and must survive dictionary updates, even if an entry is temporarily removed and re-added.
 */
@Entity(tableName = "srs_entries")
data class SrsEntry(
    @PrimaryKey
    @ColumnInfo(name = "entry_id")
    val entryId: Int,

    @ColumnInfo(name = "ease_factor")
    val easeFactor: Double = 2.5,

    @ColumnInfo(name = "interval")
    val interval: Int = 0,

    @ColumnInfo(name = "repetition")
    val repetition: Int = 0,

    @ColumnInfo(name = "next_review_at")
    val nextReviewAt: Long,

    @ColumnInfo(name = "last_reviewed_at")
    val lastReviewedAt: Long? = null,

    @ColumnInfo(name = "mastery_level")
    val masteryLevel: String = "NEW", // NEW, LEARNING, FAMILIAR, MASTERED
)

@Entity(
    tableName = "study_sessions",
    indices = [Index(value = ["session_key"], unique = true)],
)
data class StudySession(
    @PrimaryKey(autoGenerate = true)
    val id: Int = 0,

    @ColumnInfo(name = "started_at")
    val startedAt: Long,

    @ColumnInfo(name = "ended_at")
    val endedAt: Long,

    @ColumnInfo(name = "total_cards")
    val totalCards: Int,

    @ColumnInfo(name = "correct_count")
    val correctCount: Int,

    @ColumnInfo(name = "session_type")
    val sessionType: String, // FLASHCARD, QUIZ

    /**
     * Client-generated id of the session. The unique index makes saving a session idempotent: completing the
     * same session twice (recomposition, double tap, process restart) can only ever produce one row.
     * Null for rows created before this column existed (SQLite permits many NULLs in a unique index).
     */
    @ColumnInfo(name = "session_key")
    val sessionKey: String? = null,
)

/** One answered card. (session_key, entry_id) is unique, so an answer can only be recorded once per session. */
@Entity(
    tableName = "review_log",
    indices = [
        Index(value = ["session_key", "entry_id"], unique = true),
        Index(value = ["reviewed_at"]),
    ],
)
data class ReviewLog(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0,
    @ColumnInfo(name = "session_key")
    val sessionKey: String,
    @ColumnInfo(name = "entry_id")
    val entryId: Int,
    val quality: Int,
    @ColumnInfo(name = "reviewed_at")
    val reviewedAt: Long,
)

@Entity(tableName = "user_streaks")
data class UserStreak(
    @PrimaryKey
    val id: Int = 1,

    @ColumnInfo(name = "current_streak")
    val currentStreak: Int = 0,

    @ColumnInfo(name = "longest_streak")
    val longestStreak: Int = 0,

    @ColumnInfo(name = "last_study_date")
    val lastStudyDate: Long? = null,
)

@Entity(tableName = "search_history")
data class SearchHistory(
    @PrimaryKey
    val query: String,

    @ColumnInfo(name = "searched_at")
    val searchedAt: Long = System.currentTimeMillis(),
)

@Entity(tableName = "favorites")
data class FavoriteEntry(
    @PrimaryKey
    @ColumnInfo(name = "entry_id")
    val entryId: Int,

    @ColumnInfo(name = "added_at")
    val addedAt: Long = System.currentTimeMillis(),
)
