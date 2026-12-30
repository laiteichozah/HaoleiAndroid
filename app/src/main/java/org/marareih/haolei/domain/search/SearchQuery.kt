package org.marareih.haolei.domain.search

import org.marareih.haolei.domain.text.TextNormalizer

/**
 * A search box entry after operator extraction.
 *
 * Supported syntax (every operator below is implemented end-to-end, nothing is parsed and ignored):
 *
 *  | Syntax          | Meaning                                                              |
 *  |-----------------|----------------------------------------------------------------------|
 *  | `pos:noun`      | only entries whose part of speech contains "noun"                    |
 *  | `starts:ch`     | only results whose matched headword starts with "ch"                 |
 *  | `has:example`   | only entries with at least one example sentence                      |
 *  | `has:meaning`   | only entries with at least one definition                            |
 *  | `"water"`       | exact headword match only (no prefix / meaning / fuzzy matching)     |
 *
 * Unknown operators (for example `has:audio`, for which Haolei has no data) are reported in
 * [unsupported] so the UI can tell the user instead of silently dropping them.
 */
data class SearchQuery(
    val text: String,
    val exact: Boolean = false,
    val partOfSpeech: String? = null,
    val startsWith: String? = null,
    val requireExample: Boolean = false,
    val requireMeaning: Boolean = false,
    val unsupported: List<String> = emptyList(),
) {
    /** What the user is actually looking for, folded for matching. */
    val folded: String get() = TextNormalizer.fold(text)

    val isBlank: Boolean get() = text.isBlank() && startsWith.isNullOrBlank()

    val hasFilters: Boolean
        get() = partOfSpeech != null || startsWith != null || requireExample || requireMeaning
}

object SearchQueryParser {
    private val OPERATOR = Regex("""(?<![\w])(pos|has|starts):(\S*)""", RegexOption.IGNORE_CASE)
    private val QUOTED = Regex(""""([^"]+)"""")
    private val SUPPORTED_HAS = setOf("example", "meaning")

    fun parse(raw: String): SearchQuery {
        var rest = raw
        var pos: String? = null
        var starts: String? = null
        var example = false
        var meaning = false
        val unsupported = ArrayList<String>()

        OPERATOR.findAll(raw).forEach { match ->
            val name = match.groupValues[1].lowercase()
            val value = TextNormalizer.fold(match.groupValues[2])
            when {
                value.isEmpty() -> unsupported += match.value // "pos:" with nothing after it
                name == "pos" -> pos = value
                name == "starts" -> starts = value
                name == "has" && value in SUPPORTED_HAS -> if (value == "example") example = true else meaning = true
                else -> unsupported += match.value
            }
            rest = rest.replace(match.value, " ")
        }

        var exact = false
        QUOTED.find(rest)?.let { quoted ->
            exact = true
            rest = rest.replace(quoted.value, " " + quoted.groupValues[1] + " ")
        }

        return SearchQuery(
            text = TextNormalizer.clean(rest),
            exact = exact,
            partOfSpeech = pos,
            startsWith = starts,
            requireExample = example,
            requireMeaning = meaning,
            unsupported = unsupported,
        )
    }
}
