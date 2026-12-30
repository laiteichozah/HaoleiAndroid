package org.marareih.haolei.quicklookup

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.marareih.haolei.data.local.DictionaryDao
import org.marareih.haolei.data.local.EntryWithMeanings
import org.marareih.haolei.data.repository.SearchRepository
import org.marareih.haolei.domain.search.SearchQuery
import org.marareih.haolei.domain.text.DictLang
import org.marareih.haolei.domain.text.TextNormalizer
import javax.inject.Inject
import javax.inject.Singleton

sealed interface LookupOutcome {
    /**
     * @param lang the language of what was looked up: [DictLang.EN] when an English headword matched (the usual case),
     *   [DictLang.MRH] when the copied text turned out to be a Mara word.
     * @param matchedForm the dictionary form that was actually found when it differs from the copied text
     *   ("walk" for "walked"); null for a direct hit.
     */
    data class Found(
        val query: String,
        val entries: List<EntryWithMeanings>,
        val lang: DictLang,
        val headword: String,
        val matchedForm: String?,
    ) : LookupOutcome

    /** @param suggestions close headwords; @param words the single words of a phrase, so the user can look one up. */
    data class NotFound(val query: String, val suggestions: List<String>, val words: List<String>) : LookupOutcome
}

/**
 * Looks copied text up in the local dictionary. Offline, no network, nothing stored. Order:
 *  1. the text as an English headword (case, accents and apostrophe/hyphen/space variants ignored)
 *  2. likely base forms of an inflected English word (see [EnglishForms]), reported as such
 *  3. the text as a Mara word
 * and, when nothing matches, near headwords and the phrase's separate words to offer instead. Every step is an index
 * equality lookup; the dictionary is never loaded into memory.
 */
@Singleton
class QuickLookupRepository @Inject constructor(
    private val dictionaryDao: DictionaryDao,
    private val search: SearchRepository,
) {
    suspend fun lookup(text: String): LookupOutcome = withContext(Dispatchers.IO) {
        val folded = TextNormalizer.fold(text)
        val spellings = spellings(folded)

        for (spelling in spellings) {
            val hit = dictionaryDao.findByTerm(DictLang.EN.code, spelling)
            if (hit.isNotEmpty()) return@withContext found(text, hit, DictLang.EN, spelling, matchedForm = null)
        }
        for (form in spellings.flatMap(EnglishForms::candidates).distinct()) {
            val hit = dictionaryDao.findByTerm(DictLang.EN.code, form)
            if (hit.isNotEmpty()) return@withContext found(text, hit, DictLang.EN, form, matchedForm = form)
        }
        for (spelling in spellings) {
            val hit = dictionaryDao.findByTerm(DictLang.MRH.code, spelling)
            if (hit.isNotEmpty()) return@withContext found(text, hit, DictLang.MRH, spelling, matchedForm = null)
        }
        notFound(text, folded)
    }

    /** "well-known" and "well known" are the same word to a reader; try both. */
    private fun spellings(folded: String): List<String> =
        listOf(folded, folded.replace('-', ' '), folded.replace(' ', '-')).map { it.trim() }.filter { it.isNotEmpty() }.distinct()

    private fun found(query: String, entries: List<EntryWithMeanings>, lang: DictLang, foldedMatch: String, matchedForm: String?): LookupOutcome.Found {
        // Show the headword as the dictionary writes it ("Ice cream"), not as it was typed or folded.
        val headword = entries.firstNotNullOfOrNull { entry ->
            val field = if (lang == DictLang.EN) entry.entry.englishWord else entry.entry.maraWord
            TextNormalizer.splitTerms(field).firstOrNull { TextNormalizer.fold(it) == foldedMatch }
        } ?: query
        val shownForm = matchedForm?.let { headword }
        return LookupOutcome.Found(query, entries, lang, headword, shownForm)
    }

    private suspend fun notFound(text: String, folded: String): LookupOutcome.NotFound {
        val words = folded.split(' ').filter { it.length >= 2 }.distinct().takeIf { it.size in 2..MAX_WORD_CHIPS } ?: emptyList()
        val near = runCatching {
            val outcome = search.search(SearchQuery(text = folded), DictLang.EN, limit = SUGGESTION_SEARCH_LIMIT)
            (outcome.suggestions + outcome.hits.filter { it.kind.isHeadwordMatch }.map { it.headword })
        }.getOrDefault(emptyList())
        val suggestions = near.distinctBy { TextNormalizer.fold(it) }.filter { TextNormalizer.fold(it) != folded }.take(MAX_SUGGESTIONS)
        return LookupOutcome.NotFound(text, suggestions, words)
    }

    private companion object {
        const val MAX_SUGGESTIONS = 5
        const val MAX_WORD_CHIPS = 6
        const val SUGGESTION_SEARCH_LIMIT = 12
    }
}
