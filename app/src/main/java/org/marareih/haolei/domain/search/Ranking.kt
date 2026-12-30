package org.marareih.haolei.domain.search

/**
 * How a result matched the query, best first. The base score encodes the product requirement
 * "exact word > exact translation > prefix > meaning > example > approximate spelling".
 */
enum class MatchKind(val base: Int) {
    EXACT(1000),
    PREFIX(800),
    /** The query starts a later word of a multi-word headword, e.g. "water" in "fresh water". */
    WORD_PREFIX(600),
    DEFINITION(400),
    EXAMPLE(300),
    FUZZY(200);

    /** True when the query matched a headword/translation itself rather than text inside a definition or example. */
    val isHeadwordMatch: Boolean get() = this == EXACT || this == PREFIX || this == WORD_PREFIX
}

object SearchRanker {
    /** Results found only in the opposite language direction rank below every same-direction match of the same kind. */
    private const val CROSS_LANGUAGE_PENALTY = 150

    /**
     * @param termFolded folded headword that matched (empty for definition/example matches)
     * @param queryFolded folded query text
     */
    fun score(kind: MatchKind, termFolded: String, queryFolded: String, crossLanguage: Boolean): Int {
        var score = kind.base
        if (kind == MatchKind.PREFIX || kind == MatchKind.WORD_PREFIX) {
            // Among prefix matches the shortest completion is the most likely intent ("ab" -> "abacus" before "abandonment").
            score -= (termFolded.length - queryFolded.length).coerceIn(0, 99)
        }
        if (crossLanguage) score -= CROSS_LANGUAGE_PENALTY
        return score
    }
}

/** Builds SQLite FTS4 MATCH expressions from raw user text, safely. */
object FtsQuery {
    private val TOKEN = Regex("""[\p{L}\p{N}]+""")

    /**
     * Every word becomes a prefix term (`wat*`), all of which must match. Only letters and digits survive, so user
     * input can never inject FTS syntax (quotes, parentheses, `-`, `*`). Tokens are lower-cased so a user typing
     * "OR" or "NOT" gets the word, not the operator. Accent folding is done by the `unicode61` tokenizer itself.
     *
     * @param column restrict to one FTS column, e.g. "definition"; null searches all columns.
     * @return the expression, or null when the text contains nothing searchable.
     */
    fun build(text: String, column: String? = null): String? {
        val tokens = TOKEN.findAll(text).map { it.value.lowercase() }.toList()
        if (tokens.isEmpty()) return null
        return tokens.joinToString(" ") { token -> (if (column != null) "$column:" else "") + "$token*" }
    }
}

/** Escapes the three LIKE metacharacters for use with `ESCAPE '\'`. */
fun escapeLike(text: String): String =
    text.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_")
