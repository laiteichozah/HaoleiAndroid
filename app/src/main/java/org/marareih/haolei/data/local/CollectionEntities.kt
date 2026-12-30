package org.marareih.haolei.data.local

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * A vocabulary list the user created ("Church words", "Exam week 3"...). Personal data: sync never touches it.
 *
 * [nameFolded] is the accent- and case-insensitive form of [name] and carries a unique index, so "Food" and "food"
 * cannot both exist; the displayed [name] keeps what the user typed.
 */
@Entity(tableName = "word_lists", indices = [Index(value = ["name_folded"], unique = true)])
data class WordList(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0,
    val name: String,
    @ColumnInfo(name = "name_folded")
    val nameFolded: String,
    @ColumnInfo(name = "created_at")
    val createdAt: Long,
    @ColumnInfo(name = "updated_at")
    val updatedAt: Long,
)

/**
 * Membership of one dictionary entry in one list. The foreign key points at the *list* (deleting a list deletes its
 * rows) but deliberately not at `entries`: like favorites, a list keeps its words when the dictionary is refreshed
 * or an entry is removed and later comes back.
 */
@Entity(
    tableName = "word_list_items",
    primaryKeys = ["list_id", "entry_id"],
    foreignKeys = [ForeignKey(entity = WordList::class, parentColumns = ["id"], childColumns = ["list_id"], onDelete = ForeignKey.CASCADE)],
    indices = [Index(value = ["entry_id"])],
)
data class WordListItem(
    @ColumnInfo(name = "list_id")
    val listId: Long,
    @ColumnInfo(name = "entry_id")
    val entryId: Int,
    @ColumnInfo(name = "added_at")
    val addedAt: Long,
)

/** A list with the number of its words that currently exist in the dictionary (what the user can actually open). */
data class WordListSummary(
    val id: Long,
    val name: String,
    @ColumnInfo(name = "item_count")
    val itemCount: Int,
    @ColumnInfo(name = "updated_at")
    val updatedAt: Long,
)

/**
 * LEGACY - no code reads or writes this table any more. It held the word the *phone* picked as "Word of the Day" on [epochDay],
 * before the server became the only source of that word (picks the phone made were never screened). The table stays only so the
 * database schema (version 12, exported, and the bundled seed database) does not change; `WordOfTheDayRepository.forgetLocalPicks`
 * empties it once at start. Do not use it.
 */
@Entity(tableName = "wotd_history")
data class WordOfTheDayRecord(
    @PrimaryKey
    @ColumnInfo(name = "epoch_day")
    val epochDay: Long,
    @ColumnInfo(name = "entry_id")
    val entryId: Int,
    @ColumnInfo(name = "picked_at")
    val pickedAt: Long,
)
