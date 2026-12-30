package org.marareih.haolei.data.repository

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.marareih.haolei.data.local.DictionaryDao
import org.marareih.haolei.data.local.EntryWithMeanings
import org.marareih.haolei.data.local.SearchDao
import org.marareih.haolei.data.local.TermHit
import org.marareih.haolei.domain.search.FtsQuery
import org.marareih.haolei.domain.search.MatchKind
import org.marareih.haolei.domain.search.SearchQuery
import org.marareih.haolei.domain.search.SearchRanker
import org.marareih.haolei.domain.search.SpellingSuggester
import org.marareih.haolei.domain.search.escapeLike
import org.marareih.haolei.domain.text.Alphabet
import org.marareih.haolei.domain.text.DictLang
import org.marareih.haolei.domain.text.TextNormalizer
import javax.inject.Inject
import javax.inject.Singleton

enum class SearchSort { RELEVANCE, ALPHABETICAL, RECENT }

data class SearchHit(
    val entry: EntryWithMeanings,
    /** The headword to show for this hit: the term that matched, or the entry's main headword for meaning matches. */
    val headword: String,
    /** The translation to show next to it. */
    val translation: String,
    val kind: MatchKind,
    val score: Int,
    /** Found only by looking in the opposite language direction. */
    val crossLanguage: Boolean,
)

data class SearchOutcome(
    val hits: List<SearchHit>,
    val suggestions: List<String> = emptyList(),
    val unsupportedOperators: List<String> = emptyList(),
) {
    companion object {
        val EMPTY = SearchOutcome(emptyList())
    }
}

/**
 * The search engine. Retrieval is SQL (indexed range scans + FTS4), ranking is Kotlin ([SearchRanker]):
 *
 *  1. exact headword / translation        (index equality)
 *  2. prefix                              (index range scan)
 *  3. later-word prefix ("water" in "fresh water") - only when the above are sparse
 *  4. meanings: definitions, then examples (FTS4 prefix match)
 *  5. other language direction            - only when the chosen direction found nothing
 *  6. typo suggestions                    - only when still nothing, pre-filtered in SQL, never per keystroke
 *
 * Everything is accent- and case-insensitive ("tlah" finds "tlâh", "o" finds "ô").
 */
@Singleton
class SearchRepository @Inject constructor(
    private val searchDao: SearchDao,
    private val dictionaryDao: DictionaryDao,
) {
    suspend fun search(
        query: SearchQuery,
        lang: DictLang,
        sort: SearchSort = SearchSort.RELEVANCE,
        limit: Int = DEFAULT_LIMIT,
    ): SearchOutcome = withContext(Dispatchers.Default) {
        if (query.isBlank) return@withContext SearchOutcome(emptyList(), unsupportedOperators = query.unsupported)

        val folded = query.folded.ifEmpty { TextNormalizer.fold(query.startsWith.orEmpty()) }
        val candidates = LinkedHashMap<Int, Candidate>()

        collectTerms(candidates, lang, folded, query.exact, crossLanguage = false)
        if (!query.exact) collectMeanings(candidates, folded)
        // Fall back to the other direction when nothing matched as a headword. A meaning-only hit (a Mara word that merely
        // appears inside an English example, say) must not hide the direct translation the user is looking for.
        if (candidates.values.none { it.kind.isHeadwordMatch }) collectTerms(candidates, lang.other, folded, query.exact, crossLanguage = true)

        val entries = loadEntries(candidates.keys.toList()).associateBy { it.entry.id }
        var hits = candidates.values.mapNotNull { toHit(it, entries[it.entryId], lang) }
        hits = hits.filter { matchesFilters(it, query) }

        val sorted = when (sort) {
            SearchSort.RELEVANCE -> hits.sortedWith(compareByDescending<SearchHit> { it.score }.thenBy { sortKey(it, lang) })
            SearchSort.ALPHABETICAL -> hits.sortedBy { sortKey(it, lang) }
            SearchSort.RECENT -> hits.sortedByDescending { it.entry.entry.updatedAt }
        }.take(limit)

        val suggestions = if (sorted.isEmpty() && !query.exact && folded.length >= 3) suggest(lang, folded) else emptyList()
        SearchOutcome(sorted, suggestions, query.unsupported)
    }

    /** Headword completions for the search box, shortest first. Cheap: one index range scan. */
    suspend fun autocomplete(text: String, lang: DictLang, limit: Int = 8): List<String> {
        val folded = TextNormalizer.fold(text)
        if (folded.isEmpty()) return emptyList()
        return searchDao.prefix(lang.code, folded, TextNormalizer.prefixUpperBound(folded), limit * 4)
            .sortedBy { it.folded.length }
            .map { it.term }
            .distinct()
            .take(limit)
    }

    private class Candidate(
        val entryId: Int,
        val term: String,
        val termFolded: String,
        val kind: MatchKind,
        val score: Int,
        val crossLanguage: Boolean,
        val lang: DictLang,
    )

    private suspend fun collectTerms(
        into: MutableMap<Int, Candidate>,
        lang: DictLang,
        folded: String,
        exactOnly: Boolean,
        crossLanguage: Boolean,
    ) {
        fun add(hits: List<TermHit>, kind: MatchKind) {
            for (hit in hits) {
                val score = SearchRanker.score(kind, hit.folded, folded, crossLanguage)
                val existing = into[hit.entryId]
                if (existing == null || score > existing.score) {
                    into[hit.entryId] = Candidate(hit.entryId, hit.term, hit.folded, kind, score, crossLanguage, lang)
                }
            }
        }
        add(searchDao.exact(lang.code, folded, TERM_LIMIT), MatchKind.EXACT)
        if (exactOnly) return
        add(searchDao.prefix(lang.code, folded, TextNormalizer.prefixUpperBound(folded), TERM_LIMIT), MatchKind.PREFIX)
        if (into.size < SPARSE_THRESHOLD && folded.length >= 2) {
            add(searchDao.wordPrefix(lang.code, "% ${escapeLike(folded)}%", TERM_LIMIT), MatchKind.WORD_PREFIX)
        }
    }

    private suspend fun collectMeanings(into: MutableMap<Int, Candidate>, folded: String) {
        if (folded.length < 2) return
        val definitionMatch = FtsQuery.build(folded, "definition")
        val anyMatch = FtsQuery.build(folded) ?: return
        val definitionIds = definitionMatch?.let { searchDao.meaningEntryIds(it, MEANING_LIMIT) }.orEmpty().toSet()
        val anyIds = searchDao.meaningEntryIds(anyMatch, MEANING_LIMIT)
        for (id in anyIds) {
            if (id in into) continue // a headword match always outranks a meaning match
            val kind = if (id in definitionIds) MatchKind.DEFINITION else MatchKind.EXAMPLE
            into[id] = Candidate(id, "", "", kind, SearchRanker.score(kind, "", folded, false), false, DictLang.EN)
        }
    }

    private suspend fun loadEntries(ids: List<Int>): List<EntryWithMeanings> =
        ids.chunked(500).flatMap { dictionaryDao.getEntries(it) }

    private fun toHit(candidate: Candidate, entry: EntryWithMeanings?, requestedLang: DictLang): SearchHit? {
        entry ?: return null
        // The direction the result is *presented* in: the matched term's language (which differs from the requested
        // one for cross-language hits) - for meaning hits, the requested direction.
        val presentedLang = if (candidate.kind == MatchKind.DEFINITION || candidate.kind == MatchKind.EXAMPLE) requestedLang else candidate.lang
        val (headwordField, translationField) =
            if (presentedLang == DictLang.EN) entry.entry.englishWord to entry.entry.maraWord
            else entry.entry.maraWord to entry.entry.englishWord
        val headword = candidate.term.ifEmpty { TextNormalizer.splitTerms(headwordField).firstOrNull() ?: headwordField }
        return SearchHit(entry, headword, translationField, candidate.kind, candidate.score, candidate.crossLanguage)
    }

    private fun matchesFilters(hit: SearchHit, query: SearchQuery): Boolean {
        val e = hit.entry
        query.partOfSpeech?.let { wanted ->
            if (TextNormalizer.fold(e.entry.displayPartOfSpeech.orEmpty()).contains(wanted).not()) return false
        }
        if (query.requireExample && e.meanings.none { !it.exampleSentence.isNullOrBlank() }) return false
        if (query.requireMeaning && e.meanings.none { it.definition.isNotBlank() }) return false
        query.startsWith?.let { prefix ->
            val headword = TextNormalizer.fold(hit.headword)
            if (!headword.startsWith(prefix)) return false
        }
        return true
    }

    private fun sortKey(hit: SearchHit, lang: DictLang): String {
        val presented = if (hit.crossLanguage) lang.other else lang
        return Alphabet.of(presented).sortKey(hit.headword)
    }

    private suspend fun suggest(lang: DictLang, folded: String): List<String> {
        val length = folded.length
        val maxDistance = SpellingSuggester.maxDistanceFor(length)
        // Typos are rarely in the first letters; restricting to the first two (one for short words) keeps this cheap.
        val keep = if (length >= 4) 2 else 1
        val prefix = folded.take(keep)
        val candidates = searchDao.fuzzyCandidates(
            lang.code, prefix, TextNormalizer.prefixUpperBound(prefix),
            minLength = (length - maxDistance).coerceAtLeast(1), maxLength = length + maxDistance, limit = FUZZY_LIMIT,
        )
        return SpellingSuggester.suggest(folded, candidates)
    }

    private companion object {
        const val DEFAULT_LIMIT = 100
        const val TERM_LIMIT = 200
        const val MEANING_LIMIT = 100
        const val SPARSE_THRESHOLD = 20
        const val FUZZY_LIMIT = 4000
    }
}
