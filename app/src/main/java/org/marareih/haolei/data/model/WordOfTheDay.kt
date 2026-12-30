package org.marareih.haolei.data.model

import kotlinx.serialization.Serializable

/**
 * The word the dictionary server chose for one UTC [date] - exactly what it returned, nothing the phone picked itself.
 * The server screens the word (no offensive or distressing word is ever returned); the app has no word lists of its own.
 *
 * Only what the Home card and the widget show is kept. [id] is the dictionary entry's id, so opening the word, favouriting it and
 * speaking it work like for any other word.
 */
@Serializable
data class WordOfTheDay(
    /** The UTC date this word is for, `YYYY-MM-DD`. */
    val date: String,
    val id: Int,
    val englishWord: String,
    val maraWord: String,
    val partOfSpeech: String? = null,
    /** The first sense's definition, or null. */
    val definition: String? = null,
    /** The first sense's first example, or null. */
    val example: String? = null,
    val updatedAt: String? = null,
)

/** A word of the day as the phone holds it: with the validator that revalidates it and when the server last confirmed it. */
@Serializable
data class CachedWordOfTheDay(
    val word: WordOfTheDay,
    /** The server's `ETag` for this date's answer, sent back as `If-None-Match`; null if the server sent none. */
    val etag: String? = null,
    /** When the server last said (200 or 304) that this is the word for [WordOfTheDay.date], in epoch milliseconds. */
    val confirmedAt: Long,
)
