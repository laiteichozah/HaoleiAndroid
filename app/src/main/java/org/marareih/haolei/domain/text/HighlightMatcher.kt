package org.marareih.haolei.domain.text

/**
 * Finds where [query] occurs in [text] ignoring case and accents, returning ranges in the ORIGINAL text.
 *
 * Folding a whole string can change its length (decomposition drops combining marks), so offsets from the folded
 * string would not line up with what is on screen. Folding char-by-char keeps a 1:1 mapping for precomposed
 * characters such as "â" and "ô", which is how Mara text is normally stored (NFC).
 */
object HighlightMatcher {

    fun ranges(text: String, query: String): List<IntRange> {
        val needle = foldPerChar(TextNormalizer.clean(query))
        if (needle.isEmpty()) return emptyList()
        val haystack = foldPerChar(text)
        val result = ArrayList<IntRange>()
        var from = 0
        while (from <= haystack.length - needle.length) {
            val at = haystack.indexOf(needle, from)
            if (at < 0) break
            result += at until at + needle.length
            from = at + needle.length
        }
        return result
    }

    /** Same length as the input: each char becomes its folded base letter (or itself if folding would change the length). */
    private fun foldPerChar(input: String): String {
        val out = StringBuilder(input.length)
        for (ch in input) {
            val folded = TextNormalizer.fold(ch.toString())
            out.append(if (folded.length == 1) folded[0] else ch.lowercaseChar())
        }
        return out.toString()
    }
}
