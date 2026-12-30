package org.marareih.haolei.data.local

import org.marareih.haolei.data.model.DictionaryEntry
import org.marareih.haolei.domain.text.Alphabet
import org.marareih.haolei.domain.text.DictLang
import org.marareih.haolei.domain.text.TextNormalizer

/**
 * Derives the `search_terms` rows of an entry. Pure and deterministic: the same entry always yields the same
 * terms, which is what lets the bundled-database build tool, the 9 -> 10 migration and the sync writer agree.
 *
 * Bump [VERSION] whenever the extraction or the alphabet/normalisation rules change; on startup
 * `DictionaryMaintenance` rebuilds the index of any database built with an older version.
 */
object EntryIndexer {
    const val VERSION = 1

    fun termsFor(entry: DictionaryEntry): List<SearchTerm> = termsFor(entry.id, entry.englishWord, entry.maraWord)

    fun termsFor(entryId: Int, englishWord: String, maraWord: String): List<SearchTerm> =
        termsFor(entryId, DictLang.EN, englishWord) + termsFor(entryId, DictLang.MRH, maraWord)

    private fun termsFor(entryId: Int, lang: DictLang, field: String): List<SearchTerm> {
        val alphabet = Alphabet.of(lang)
        return TextNormalizer.splitTerms(field).mapNotNull { term ->
            val folded = TextNormalizer.fold(term)
            if (folded.isEmpty()) {
                null
            } else {
                SearchTerm(
                    entryId = entryId,
                    lang = lang.code,
                    term = term,
                    folded = folded,
                    letter = alphabet.bucketOf(term),
                    sortKey = alphabet.sortKey(term),
                )
            }
        }
    }
}
