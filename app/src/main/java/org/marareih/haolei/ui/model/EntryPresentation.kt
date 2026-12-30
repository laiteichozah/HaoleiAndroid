package org.marareih.haolei.ui.model

import org.marareih.haolei.data.local.BrowseRow
import org.marareih.haolei.data.local.EntryWithMeanings
import org.marareih.haolei.data.model.DictionaryEntry
import org.marareih.haolei.data.model.MeaningEntity
import org.marareih.haolei.data.model.WordOfTheDay
import org.marareih.haolei.domain.text.DictLang
import org.marareih.haolei.domain.text.ListField
import org.marareih.haolei.domain.text.TextNormalizer

/**
 * What a row/card shows for an entry in a given direction: the headword the user looks things up by, its
 * translation, and the first definition as a teaser. Screens use this instead of re-deriving it (and getting the
 * English/Mara swap subtly different in each place).
 */
data class EntryRowModel(
    val entryId: Int,
    val headword: String,
    val translation: String,
    val partOfSpeech: String?,
    val teaser: String?,
    /** Language of [headword]; used to speak it and to open the detail screen in the right direction. */
    val lang: DictLang,
)

fun DictionaryEntry.headwordFor(lang: DictLang): String =
    (if (lang == DictLang.EN) englishWord else maraWord).ifBlank { englishWord.ifBlank { maraWord } }

fun DictionaryEntry.translationFor(lang: DictLang): String =
    (if (lang == DictLang.EN) maraWord else englishWord).ifBlank { "—" }

/**
 * The Mara words to print under ONE sense of [entry]. A word can have several senses with a different Mara word each ("past":
 * pai haw / hlâno / eikha nota / hnôhlâ), while the headline of the page only holds the first, so every sense shows its own.
 *
 * A word with a single sense shows them only when they add something: if they are exactly the words the headline already
 * prints (same words, any order, any capital letters, accents DO count) a second copy under the definition would only repeat it.
 * With several senses they are always shown, so the numbered list is complete.
 */
fun senseMaraWords(meaning: MeaningEntity, entry: DictionaryEntry, senseCount: Int): List<String> {
    val words = ListField.parseWords(meaning.maraWords)
    if (words.isEmpty()) return emptyList()
    if (senseCount <= 1) {
        val headline = TextNormalizer.splitTerms(entry.maraWord).map { it.lowercase() }.toSet()
        if (words.map { it.lowercase() }.toSet() == headline) return emptyList()
    }
    return words
}

fun EntryWithMeanings.toRow(lang: DictLang, matchedTerm: String? = null): EntryRowModel =
    EntryRowModel(
        entryId = entry.id,
        headword = matchedTerm ?: entry.headwordFor(lang),
        translation = entry.translationFor(lang),
        partOfSpeech = entry.displayPartOfSpeech,
        teaser = meanings.firstOrNull()?.definition?.let(TextNormalizer::clean),
        lang = lang,
    )

/** The card / "Previous words" row of a word the server chose, built exactly like the row of a dictionary entry. */
fun WordOfTheDay.toRow(lang: DictLang): EntryRowModel {
    val entry = DictionaryEntry(id = id, englishWord = englishWord, maraWord = maraWord, partOfSpeech = partOfSpeech, updatedAt = updatedAt.orEmpty())
    return EntryRowModel(
        entryId = id,
        headword = entry.headwordFor(lang),
        translation = entry.translationFor(lang),
        partOfSpeech = entry.displayPartOfSpeech,
        teaser = definition?.let(TextNormalizer::clean),
        lang = lang,
    )
}

fun BrowseRow.toRow(lang: DictLang): EntryRowModel =
    EntryRowModel(
        entryId = entry.id,
        headword = matchedTerm,
        translation = entry.translationFor(lang),
        partOfSpeech = entry.displayPartOfSpeech,
        teaser = meanings.firstOrNull()?.definition?.let(TextNormalizer::clean),
        lang = lang,
    )
