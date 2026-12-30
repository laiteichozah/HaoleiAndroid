package org.marareih.haolei.data.local

import androidx.paging.PagingSource
import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Embedded
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Relation
import androidx.room.Transaction
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow
import org.marareih.haolei.data.model.DictionaryEntry
import org.marareih.haolei.data.model.MeaningEntity

/**
 * Dictionary content. Writes that touch several tables must go through `DictionaryWriter`, which wraps them in a
 * single transaction - these methods are the primitives it composes.
 *
 * Two rules the primitives rely on:
 *  * entries are written with [upsertEntries] (UPDATE in place), never `INSERT OR REPLACE`: a REPLACE deletes the
 *    old row first and the foreign-key cascade then silently wipes the entry's meanings and search terms;
 *  * meanings are inserted with a plain INSERT after the old ones were explicitly deleted, so the FTS triggers fire.
 */
@Dao
interface DictionaryDao {

    // ---- writes (composed by DictionaryWriter inside one transaction) ----

    @Upsert
    suspend fun upsertEntries(entries: List<DictionaryEntry>)

    @Insert
    suspend fun insertMeanings(meanings: List<MeaningEntity>)

    @Insert
    suspend fun insertTerms(terms: List<SearchTerm>)

    @Query("DELETE FROM meanings WHERE entry_id IN (:entryIds)")
    suspend fun deleteMeaningsOfEntries(entryIds: List<Int>)

    @Query("DELETE FROM meanings WHERE id IN (:meaningIds)")
    suspend fun deleteMeaningsByIds(meaningIds: List<Int>)

    @Query("DELETE FROM search_terms WHERE entry_id IN (:entryIds)")
    suspend fun deleteTermsOfEntries(entryIds: List<Int>)

    @Query("DELETE FROM entries WHERE id IN (:ids)")
    suspend fun deleteEntries(ids: List<Int>)

    // ---- reads ----

    @Query("SELECT id FROM entries")
    suspend fun allEntryIds(): List<Int>

    @Query("SELECT id FROM entries WHERE id IN (:ids)")
    suspend fun existingEntryIds(ids: List<Int>): List<Int>

    /** The stored rows themselves (no meanings). Used to keep details a partial update does not carry. */
    @Query("SELECT * FROM entries WHERE id IN (:ids)")
    suspend fun entriesByIds(ids: List<Int>): List<DictionaryEntry>

    @Query("SELECT id, updated_at FROM entries WHERE id IN (:ids)")
    suspend fun entryVersions(ids: List<Int>): List<EntryVersion>

    @Query("SELECT * FROM entries WHERE id > :afterId ORDER BY id LIMIT :limit")
    suspend fun entriesAfter(afterId: Int, limit: Int): List<DictionaryEntry>

    @Query("SELECT COUNT(*) FROM entries")
    fun observeEntryCount(): Flow<Int>

    @Query("SELECT COUNT(*) FROM entries")
    suspend fun entryCount(): Int

    @Query("SELECT COUNT(*) FROM meanings")
    suspend fun meaningCount(): Int

    @Query("SELECT MAX(updated_at) FROM entries")
    suspend fun maxUpdatedAt(): String?

    @Transaction
    @Query("SELECT * FROM entries WHERE id = :id")
    suspend fun getEntry(id: Int): EntryWithMeanings?

    @Transaction
    @Query("SELECT * FROM entries WHERE id = :id")
    fun observeEntry(id: Int): Flow<EntryWithMeanings?>

    @Transaction
    @Query("SELECT * FROM entries WHERE id IN (:ids)")
    suspend fun getEntries(ids: List<Int>): List<EntryWithMeanings>

    /** Entries having a headword/translation whose folded form equals [folded] in direction [lang]. */
    @Transaction
    @Query(
        """
        SELECT DISTINCT e.* FROM entries e
        JOIN search_terms t ON t.entry_id = e.id
        WHERE t.lang = :lang AND t.folded = :folded
        ORDER BY e.id
        """
    )
    suspend fun findByTerm(lang: String, folded: String): List<EntryWithMeanings>

    @Transaction
    @Query("SELECT * FROM entries ORDER BY updated_at DESC, id DESC LIMIT :limit")
    fun observeRecentlyUpdated(limit: Int): Flow<List<EntryWithMeanings>>

    // ---- browse ----

    /** One row per headword under [letter]: an entry with several translations appears once per matching term. */
    @Transaction
    @Query(
        """
        SELECT e.*, t.term AS matched_term FROM search_terms t
        JOIN entries e ON e.id = t.entry_id
        WHERE t.lang = :lang AND t.letter = :letter
        ORDER BY t.sort_key, e.id
        """
    )
    fun browse(lang: String, letter: String): PagingSource<Int, BrowseRow>

    @Query("SELECT letter, COUNT(*) AS count FROM search_terms WHERE lang = :lang GROUP BY letter")
    fun observeLetterCounts(lang: String): Flow<List<LetterCount>>

    // ---- integrity ----

    @Query("SELECT COUNT(*) FROM entries e WHERE NOT EXISTS (SELECT 1 FROM search_terms t WHERE t.entry_id = e.id)")
    suspend fun entriesWithoutTerms(): Int

    @Query("SELECT COUNT(*) FROM meanings m WHERE NOT EXISTS (SELECT 1 FROM entries e WHERE e.id = m.entry_id)")
    suspend fun orphanMeanings(): Int
}

data class EntryWithMeanings(
    @Embedded val entry: DictionaryEntry,
    @Relation(parentColumn = "id", entityColumn = "entry_id")
    val meanings: List<MeaningEntity>,
)

data class BrowseRow(
    @Embedded val entry: DictionaryEntry,
    @ColumnInfo(name = "matched_term") val matchedTerm: String,
    @Relation(parentColumn = "id", entityColumn = "entry_id")
    val meanings: List<MeaningEntity>,
)

data class LetterCount(val letter: String, val count: Int)

data class EntryVersion(
    val id: Int,
    @ColumnInfo(name = "updated_at") val updatedAt: String,
)
