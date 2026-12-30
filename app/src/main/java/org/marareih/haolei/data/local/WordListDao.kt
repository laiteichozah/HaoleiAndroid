package org.marareih.haolei.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import kotlinx.coroutines.flow.Flow

/** Vocabulary lists and their words. All personal data - never written by sync. */
@Dao
interface WordListDao {

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertList(list: WordList): Long

    @Query("UPDATE word_lists SET name = :name, name_folded = :folded, updated_at = :now WHERE id = :id")
    suspend fun rename(id: Long, name: String, folded: String, now: Long): Int

    @Query("UPDATE word_lists SET updated_at = :now WHERE id = :id")
    suspend fun touch(id: Long, now: Long)

    /** Cascades to the list's items. */
    @Query("DELETE FROM word_lists WHERE id = :id")
    suspend fun deleteList(id: Long)

    @Query("DELETE FROM word_lists")
    suspend fun clearLists()

    @Query("SELECT COUNT(*) FROM word_lists")
    suspend fun listCount(): Int

    @Query("SELECT id FROM word_lists WHERE name_folded = :folded")
    suspend fun findIdByFoldedName(folded: String): Long?

    @Query("SELECT * FROM word_lists WHERE id = :id")
    fun observeList(id: Long): Flow<WordList?>

    @Query(
        """
        SELECT l.id AS id, l.name AS name, l.updated_at AS updated_at,
               (SELECT COUNT(*) FROM word_list_items i JOIN entries e ON e.id = i.entry_id WHERE i.list_id = l.id) AS item_count
        FROM word_lists l ORDER BY l.updated_at DESC, l.id DESC
        """
    )
    fun observeSummaries(): Flow<List<WordListSummary>>

    // ---- items ----

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun addItems(items: List<WordListItem>): List<Long>

    @Query("DELETE FROM word_list_items WHERE list_id = :listId AND entry_id IN (:entryIds)")
    suspend fun removeItems(listId: Long, entryIds: List<Int>)

    /** Which lists contain this word, for the "add to list" sheet. */
    @Query("SELECT list_id FROM word_list_items WHERE entry_id = :entryId")
    fun observeListIdsContaining(entryId: Int): Flow<List<Long>>

    /** Only words that currently exist in the dictionary; the rest stay stored and return with their entry. */
    @Transaction
    @Query(
        """
        SELECT e.* FROM entries e JOIN word_list_items i ON i.entry_id = e.id
        WHERE i.list_id = :listId ORDER BY i.added_at DESC, e.id
        """
    )
    fun observeEntries(listId: Long): Flow<List<EntryWithMeanings>>

    /** A study deck is a one-off snapshot, so RANDOM() is evaluated exactly once per session. */
    @Query(
        """
        SELECT e.id FROM entries e JOIN word_list_items i ON i.entry_id = e.id
        WHERE i.list_id = :listId ORDER BY RANDOM() LIMIT :limit
        """
    )
    suspend fun studyEntryIds(listId: Long, limit: Int): List<Int>

    // ---- backup ----

    @Query("SELECT * FROM word_lists ORDER BY id")
    suspend fun allLists(): List<WordList>

    @Query("SELECT * FROM word_list_items ORDER BY list_id, added_at")
    suspend fun allItems(): List<WordListItem>
}
