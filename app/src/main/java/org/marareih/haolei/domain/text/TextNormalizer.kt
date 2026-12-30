package org.marareih.haolei.domain.text

import java.text.Normalizer
import java.util.Locale

/**
 * Unicode-safe text helpers shared by the indexer, the search engine and the UI.
 *
 * Mara text uses combining accents (â, ô, ...). Keyboards, pasted text and server data may use either
 * the composed (NFC) or decomposed (NFD) form, so nothing may compare raw strings directly.
 */
object TextNormalizer {
    private val WHITESPACE = Regex("\\s+")

    /** NFC-composed, trimmed, single-spaced text. Use for anything that is stored or displayed. */
    fun clean(input: String): String =
        WHITESPACE.replace(Normalizer.normalize(input, Normalizer.Form.NFC).trim(), " ")

    /**
     * Lower-cased text with all diacritics removed, e.g. "Tlâh" -> "tlah", "Ô" -> "o".
     * Used for forgiving search matching; never for display or for alphabet ordering.
     */
    fun fold(input: String): String {
        val decomposed = Normalizer.normalize(input, Normalizer.Form.NFD)
        val out = StringBuilder(decomposed.length)
        for (ch in decomposed) {
            if (Character.getType(ch) == Character.NON_SPACING_MARK.toInt()) continue
            out.append(ch)
        }
        return WHITESPACE.replace(out.toString().lowercase(Locale.ROOT).trim(), " ")
    }

    /**
     * Splits a multi-value dictionary field ("samaw, chibai") into trimmed, de-duplicated parts.
     * De-duplication is on the folded form so "A, a" yields a single "A".
     */
    fun splitTerms(field: String?): List<String> {
        if (field.isNullOrBlank()) return emptyList()
        val seen = HashSet<String>()
        val result = ArrayList<String>()
        for (raw in field.split(',', ';')) {
            val term = clean(raw)
            if (term.isEmpty()) continue
            if (seen.add(fold(term))) result += term
        }
        return result
    }

    /**
     * Upper bound for a prefix range scan: `folded >= prefix AND folded < prefixUpperBound(prefix)`.
     * Range scans use the (lang, folded) index and, unlike LIKE, treat '%' and '_' typed by the user literally.
     */
    fun prefixUpperBound(prefix: String): String = prefix + '￿'
}
