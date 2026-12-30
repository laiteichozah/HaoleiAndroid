package org.marareih.haolei.data.model

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * One dictionary headword as stored locally. This is a persistence model only - network payloads are
 * `data.remote.dto.*` and are mapped into this type by `data.remote.DtoMappers`.
 *
 * [englishWord] and [maraWord] are the raw display strings from the server. [maraWord] may hold several
 * comma-separated translations ("samaw, chibai"); the individually searchable forms live in
 * `search_terms` (see `SearchTerm`) so lookups never depend on string-splitting at query time.
 */
@Entity(tableName = "entries", indices = [Index(value = ["updated_at"])])
data class DictionaryEntry(
    @PrimaryKey
    val id: Int,

    @ColumnInfo(name = "english_word")
    val englishWord: String,

    @ColumnInfo(name = "mara_word")
    val maraWord: String,

    @ColumnInfo(name = "word_type")
    val wordType: String? = null,

    @ColumnInfo(name = "part_of_speech")
    val partOfSpeech: String? = null,

    @ColumnInfo(name = "pronunciation")
    val pronunciation: String? = null,

    @ColumnInfo(name = "synonyms")
    val synonyms: String? = null,

    @ColumnInfo(name = "antonyms")
    val antonyms: String? = null,

    @ColumnInfo(name = "notes")
    val notes: String? = null,

    @ColumnInfo(name = "related_words")
    val relatedWords: String? = null,

    @ColumnInfo(name = "alternative_spellings")
    val alternativeSpellings: String? = null,

    @ColumnInfo(name = "etymology")
    val etymology: String? = null,

    @ColumnInfo(name = "grammar")
    val grammar: String? = null,

    @ColumnInfo(name = "status")
    val status: String? = "approved",

    /** ISO-8601 UTC timestamp assigned by the server. Also drives the delta-sync cursor. */
    @ColumnInfo(name = "updated_at")
    val updatedAt: String,
) {
    /** Part of speech to show: the newer `part_of_speech` field wins over the legacy `word_type`. */
    val displayPartOfSpeech: String? get() = (partOfSpeech ?: wordType)?.takeIf { it.isNotBlank() }
}

/** One definition of an entry. Deleting or replacing an entry's meanings must always go through the dictionary writer. */
@Entity(
    tableName = "meanings",
    foreignKeys = [
        ForeignKey(
            entity = DictionaryEntry::class,
            parentColumns = ["id"],
            childColumns = ["entry_id"],
            onDelete = ForeignKey.CASCADE,
        )
    ],
    indices = [Index(value = ["entry_id"])],
)
data class MeaningEntity(
    @PrimaryKey
    val id: Int,
    @ColumnInfo(name = "entry_id")
    val entryId: Int,
    val definition: String,
    val category: String? = null,
    /** A JSON array of strings, or plain text for entries that carry a single example. */
    @ColumnInfo(name = "example_sentence")
    val exampleSentence: String? = null,
    val synonyms: String? = null,
    val antonyms: String? = null,
    /**
     * The Mara words of THIS sense, as a JSON array of strings in the server's order (null: the source gave none). A word can
     * have several senses with a different Mara word each ("past": pai haw / hlâno / eikha nota / hnôhlâ), while
     * [DictionaryEntry.maraWord] only holds the headline. Added in schema 12.
     */
    @ColumnInfo(name = "mara_words")
    val maraWords: String? = null,
)
