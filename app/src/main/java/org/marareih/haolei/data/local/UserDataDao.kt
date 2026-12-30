package org.marareih.haolei.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

/** Everything the user owns that is not a learning record: favorites, search history, recently viewed, queued suggestions. */
@Dao
interface UserDataDao {

    // ---- favorites ----

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun addFavorite(favorite: FavoriteEntry): Long

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun addFavorites(favorites: List<FavoriteEntry>): List<Long>

    @Query("DELETE FROM favorites WHERE entry_id = :entryId")
    suspend fun removeFavorite(entryId: Int)

    @Query("DELETE FROM favorites WHERE entry_id IN (:entryIds)")
    suspend fun removeFavorites(entryIds: List<Int>)

    @Query("DELETE FROM favorites")
    suspend fun clearFavorites()

    @Query("SELECT EXISTS(SELECT 1 FROM favorites WHERE entry_id = :entryId)")
    fun observeIsFavorite(entryId: Int): Flow<Boolean>

    @Query("SELECT entry_id FROM favorites")
    fun observeFavoriteIds(): Flow<List<Int>>

    /** Only favorites whose entry currently exists; a favorite of a removed entry stays stored and reappears with it. */
    @Transaction
    @Query(
        """
        SELECT e.* FROM entries e JOIN favorites f ON f.entry_id = e.id
        ORDER BY f.added_at DESC
        """
    )
    fun observeFavorites(): Flow<List<EntryWithMeanings>>

    @Query("SELECT * FROM favorites ORDER BY added_at")
    suspend fun allFavorites(): List<FavoriteEntry>

    // ---- search history ----

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertSearchHistory(history: SearchHistory)

    @Query("SELECT * FROM search_history ORDER BY searched_at DESC LIMIT :limit")
    fun observeSearchHistory(limit: Int): Flow<List<SearchHistory>>

    @Query("SELECT * FROM search_history ORDER BY searched_at DESC")
    suspend fun allSearchHistory(): List<SearchHistory>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun addSearchHistory(history: List<SearchHistory>)

    @Query("DELETE FROM search_history WHERE `query` = :query")
    suspend fun deleteSearchHistory(query: String)

    @Query("DELETE FROM search_history")
    suspend fun clearSearchHistory()

    // ---- recently viewed ----

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertRecentlyViewed(item: RecentlyViewed)

    @Query(
        """
        DELETE FROM recently_viewed WHERE entry_id NOT IN
        (SELECT entry_id FROM recently_viewed ORDER BY viewed_at DESC LIMIT :keep)
        """
    )
    suspend fun pruneRecentlyViewed(keep: Int)

    @Transaction
    @Query(
        """
        SELECT e.* FROM entries e JOIN recently_viewed r ON r.entry_id = e.id
        ORDER BY r.viewed_at DESC LIMIT :limit
        """
    )
    fun observeRecentlyViewed(limit: Int): Flow<List<EntryWithMeanings>>

    @Query("DELETE FROM recently_viewed")
    suspend fun clearRecentlyViewed()

    // ---- legacy word-of-the-day picks ----

    /** Empties the table the old local pick wrote to ([WordOfTheDayRecord]); nothing reads it any more. */
    @Query("DELETE FROM wotd_history")
    suspend fun deleteAllWordOfTheDay()

    // ---- pending suggestions ----

    @Insert
    suspend fun insertSuggestion(suggestion: PendingSuggestion): Long

    @Update
    suspend fun updateSuggestion(suggestion: PendingSuggestion)

    @Query("DELETE FROM pending_suggestions WHERE id = :id")
    suspend fun deleteSuggestion(id: Long)

    @Query("SELECT * FROM pending_suggestions WHERE id = :id")
    suspend fun getSuggestion(id: Long): PendingSuggestion?

    /** Only PENDING rows: SENDING is in flight, FAILED has used up its attempts (or was refused) and is never retried. */
    @Query("SELECT * FROM pending_suggestions WHERE status = 'PENDING' ORDER BY created_at LIMIT :limit")
    suspend fun suggestionsToSend(limit: Int): List<PendingSuggestion>

    @Query("DELETE FROM pending_suggestions WHERE status = 'FAILED' AND created_at < :olderThan")
    suspend fun deleteOldFailedSuggestions(olderThan: Long)

    @Query("SELECT COUNT(*) FROM pending_suggestions")
    fun observePendingSuggestionCount(): Flow<Int>

    @Query(
        """
        SELECT COUNT(*) FROM pending_suggestions
        WHERE english_word = :englishWord AND mara_word = :maraWord AND definition = :definition AND status != 'FAILED'
        """
    )
    suspend fun countIdenticalSuggestions(englishWord: String, maraWord: String, definition: String): Int

    /** Rows left in SENDING by a killed process are retried on the next run. */
    @Query("UPDATE pending_suggestions SET status = 'PENDING' WHERE status = 'SENDING'")
    suspend fun resetInterruptedSuggestions()
}

@Dao
interface SyncDao {
    @Query("SELECT * FROM sync_state WHERE id = 1")
    suspend fun get(): SyncState?

    @Query("SELECT * FROM sync_state WHERE id = 1")
    fun observe(): Flow<SyncState?>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun put(state: SyncState)

    /** Records what the last sync attempt downloaded and adds it to the running total. */
    @Query("UPDATE sync_state SET last_download_bytes = :bytes, total_download_bytes = total_download_bytes + :bytes WHERE id = 1")
    suspend fun recordDownload(bytes: Long)
}
