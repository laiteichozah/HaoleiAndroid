package org.marareih.haolei.data.local

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/** Entries the user opened, newest first. Deliberately has no foreign key: personal data must survive dictionary updates. */
@Entity(tableName = "recently_viewed", indices = [Index(value = ["viewed_at"])])
data class RecentlyViewed(
    @PrimaryKey
    @ColumnInfo(name = "entry_id")
    val entryId: Int,
    @ColumnInfo(name = "viewed_at")
    val viewedAt: Long = System.currentTimeMillis(),
)

enum class SuggestionStatus { PENDING, SENDING, FAILED }

/**
 * A "suggest an improvement" the user wrote that has not been confirmed by the server yet. Kept locally so that
 * typing a correction while offline never loses the text; [SuggestionStatus.PENDING] rows are retried by
 * `SuggestionSyncWorker` once the network is back.
 */
@Entity(tableName = "pending_suggestions", indices = [Index(value = ["status", "created_at"])])
data class PendingSuggestion(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0,
    @ColumnInfo(name = "entry_id")
    val entryId: Int?,
    @ColumnInfo(name = "english_word")
    val englishWord: String,
    @ColumnInfo(name = "mara_word")
    val maraWord: String,
    val definition: String,
    @ColumnInfo(name = "example_sentence")
    val exampleSentence: String?,
    @ColumnInfo(name = "created_at")
    val createdAt: Long = System.currentTimeMillis(),
    val status: String = SuggestionStatus.PENDING.name,
    val attempts: Int = 0,
    @ColumnInfo(name = "last_error")
    val lastError: String? = null,
)
