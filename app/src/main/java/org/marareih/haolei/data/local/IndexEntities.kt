package org.marareih.haolei.data.local

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Fts4
import androidx.room.FtsOptions
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import org.marareih.haolei.data.model.DictionaryEntry
import org.marareih.haolei.data.model.MeaningEntity

/**
 * One searchable/browsable headword of an entry in one direction.
 *
 * An entry yields one `en` term per English headword and one `mrh` term per Mara translation, so
 * "samaw, chibai" becomes two independently indexable terms. Rows are derived data: they are rebuilt from
 * `entries` by [EntryIndexer] whenever an entry changes and are removed with it (ON DELETE CASCADE).
 */
@Entity(
    tableName = "search_terms",
    foreignKeys = [
        ForeignKey(
            entity = DictionaryEntry::class,
            parentColumns = ["id"],
            childColumns = ["entry_id"],
            onDelete = ForeignKey.CASCADE,
        )
    ],
    indices = [
        Index(value = ["entry_id", "lang", "folded"], unique = true),
        Index(value = ["lang", "folded"]),
        Index(value = ["lang", "letter", "sort_key"]),
    ],
)
data class SearchTerm(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0,
    @ColumnInfo(name = "entry_id")
    val entryId: Int,
    /** `en` or `mrh` (see `DictLang.code`). */
    val lang: String,
    /** The term as it should be displayed (NFC, trimmed). */
    val term: String,
    /** Lower-cased, accent-free form used for matching. */
    val folded: String,
    /** Index letter this term is listed under in Browse (digraph aware for Mara). */
    val letter: String,
    /** Binary-comparable dictionary-order key. */
    @ColumnInfo(name = "sort_key")
    val sortKey: String,
)

/**
 * Full-text index over definitions and examples. It is an external-content FTS table: SQLite keeps it in sync
 * through triggers on `meanings`, so it must never be written to directly - and `meanings` must never be written
 * with `INSERT OR REPLACE` (a REPLACE does not fire the delete trigger and corrupts the index).
 */
@Fts4(contentEntity = MeaningEntity::class, tokenizer = FtsOptions.TOKENIZER_UNICODE61)
@Entity(tableName = "meanings_fts")
data class MeaningFts(
    val definition: String,
    @ColumnInfo(name = "example_sentence")
    val exampleSentence: String?,
)
