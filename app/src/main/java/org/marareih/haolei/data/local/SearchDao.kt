package org.marareih.haolei.data.local

import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Query

/** A matching headword/translation row (not yet a full entry). */
data class TermHit(
    @ColumnInfo(name = "entry_id") val entryId: Int,
    val term: String,
    val folded: String,
)

/**
 * Candidate retrieval for the search engine. All term queries hit `(lang, folded)`:
 *  * exact / prefix use an index range scan (`folded >= lo AND folded < hi`) - no LIKE, so '%' and '_' typed by the
 *    user are literal characters;
 *  * word-prefix ("water" inside "fresh water") is the only LIKE and gets an explicitly escaped pattern;
 *  * meaning search goes through the FTS4 index instead of scanning definitions.
 * Ranking is done in Kotlin (`SearchRanker`) so it can be unit-tested.
 */
@Dao
interface SearchDao {

    @Query("SELECT entry_id, term, folded FROM search_terms WHERE lang = :lang AND folded = :folded LIMIT :limit")
    suspend fun exact(lang: String, folded: String, limit: Int): List<TermHit>

    @Query(
        """
        SELECT entry_id, term, folded FROM search_terms
        WHERE lang = :lang AND folded >= :lo AND folded < :hi
        ORDER BY sort_key LIMIT :limit
        """
    )
    suspend fun prefix(lang: String, lo: String, hi: String, limit: Int): List<TermHit>

    /** [pattern] must already be LIKE-escaped with backslash, e.g. "% water%". */
    @Query(
        """
        SELECT entry_id, term, folded FROM search_terms
        WHERE lang = :lang AND folded LIKE :pattern ESCAPE '\'
        ORDER BY sort_key LIMIT :limit
        """
    )
    suspend fun wordPrefix(lang: String, pattern: String, limit: Int): List<TermHit>

    /** [match] is an FTS4 MATCH expression built by `FtsQuery`. */
    @Query(
        """
        SELECT DISTINCT entry_id FROM meanings
        WHERE id IN (SELECT docid FROM meanings_fts WHERE meanings_fts MATCH :match)
        LIMIT :limit
        """
    )
    suspend fun meaningEntryIds(match: String, limit: Int): List<Int>

    /** Cheap pre-filter for typo correction: same first letters, similar length. Edit distance is computed in Kotlin. */
    @Query(
        """
        SELECT entry_id, term, folded FROM search_terms
        WHERE lang = :lang AND folded >= :lo AND folded < :hi
          AND LENGTH(folded) BETWEEN :minLength AND :maxLength
        LIMIT :limit
        """
    )
    suspend fun fuzzyCandidates(lang: String, lo: String, hi: String, minLength: Int, maxLength: Int, limit: Int): List<TermHit>
}
