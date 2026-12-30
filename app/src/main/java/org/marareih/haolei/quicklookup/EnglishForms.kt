package org.marareih.haolei.quicklookup

/**
 * Likely dictionary forms of an inflected English word: "walked" -> "walk", "boxes" -> "box", "making" -> "make",
 * "stopped" -> "stop", "children" -> "child". Used only when the copied text is not itself a headword; the popup then
 * says which form it showed ("Showing “walk” for “walked”"), so nothing is passed off as something it is not.
 *
 * Rule-based and conservative: every candidate is only a guess to try against the dictionary index, in the order most
 * likely first. A wrong guess costs one index lookup and finds nothing.
 */
object EnglishForms {
    private val IRREGULAR = mapOf(
        "am" to "be", "is" to "be", "are" to "be", "was" to "be", "were" to "be", "been" to "be", "being" to "be",
        "has" to "have", "had" to "have", "having" to "have",
        "does" to "do", "did" to "do", "done" to "do", "doing" to "do",
        "went" to "go", "gone" to "go", "goes" to "go",
        "said" to "say", "made" to "make", "got" to "get", "gotten" to "get",
        "saw" to "see", "seen" to "see", "took" to "take", "taken" to "take",
        "came" to "come", "gave" to "give", "given" to "give",
        "knew" to "know", "known" to "know", "thought" to "think", "found" to "find",
        "told" to "tell", "left" to "leave", "felt" to "feel", "kept" to "keep",
        "brought" to "bring", "bought" to "buy", "ran" to "run", "wrote" to "write", "written" to "write",
        "ate" to "eat", "eaten" to "eat", "drank" to "drink", "drunk" to "drink",
        "sang" to "sing", "sung" to "sing", "spoke" to "speak", "spoken" to "speak",
        "began" to "begin", "begun" to "begin", "broke" to "break", "broken" to "break",
        "children" to "child", "men" to "man", "women" to "woman", "people" to "person",
        "mice" to "mouse", "feet" to "foot", "teeth" to "tooth", "geese" to "goose",
        "better" to "good", "best" to "good", "worse" to "bad", "worst" to "bad",
    )

    private const val MAX_CANDIDATES = 10

    /**
     * Candidate base forms of [folded] (lower-case, no accents; a phrase is allowed - only its last word is inflected,
     * as in "ice creams"). Never contains [folded] itself.
     */
    fun candidates(folded: String): List<String> {
        val text = folded.trim()
        if (text.length < 3) return emptyList()
        val cut = text.lastIndexOf(' ') + 1
        val head = text.substring(0, cut)
        val word = text.substring(cut)
        if (word.length < 3) return emptyList()

        val forms = LinkedHashSet<String>()
        IRREGULAR[word]?.let { forms += it }
        forms += possessive(word)
        forms += plural(word)
        forms += pastTense(word)
        forms += progressive(word)
        forms += comparative(word)
        forms += adverb(word)

        return forms.asSequence()
            .filter { it.length >= 2 && it != word }
            .map { head + it }
            .filter { it != text }
            .take(MAX_CANDIDATES)
            .toList()
    }

    private fun possessive(w: String): List<String> = when {
        w.endsWith("'s") -> listOf(w.dropLast(2))
        w.endsWith("s'") -> listOf(w.dropLast(1), w.dropLast(2))
        else -> emptyList()
    }

    private fun plural(w: String): List<String> = when {
        w.endsWith("ies") && w.length > 4 -> listOf(w.dropLast(3) + "y")
        w.endsWith("ves") && w.length > 4 -> listOf(w.dropLast(3) + "f", w.dropLast(3) + "fe", w.dropLast(1))
        w.endsWith("ses") || w.endsWith("xes") || w.endsWith("zes") || w.endsWith("ches") || w.endsWith("shes") ->
            listOf(w.dropLast(2), w.dropLast(1))
        w.endsWith("oes") -> listOf(w.dropLast(2), w.dropLast(1))
        w.endsWith("s") && !w.endsWith("ss") && !w.endsWith("us") && !w.endsWith("is") -> listOf(w.dropLast(1))
        else -> emptyList()
    }

    private fun pastTense(w: String): List<String> = when {
        w.endsWith("ied") && w.length > 4 -> listOf(w.dropLast(3) + "y")
        w.endsWith("ed") && w.length > 3 -> {
            val stem = w.dropLast(2)
            listOfNotNull(stem, w.dropLast(1), undouble(stem))
        }
        else -> emptyList()
    }

    private fun progressive(w: String): List<String> {
        if (!w.endsWith("ing") || w.length < 5) return emptyList()
        val stem = w.dropLast(3)
        return listOfNotNull(stem, stem + "e", undouble(stem))
    }

    private fun comparative(w: String): List<String> = when {
        w.endsWith("ier") && w.length > 4 -> listOf(w.dropLast(3) + "y")
        w.endsWith("iest") && w.length > 5 -> listOf(w.dropLast(4) + "y")
        w.endsWith("est") && w.length > 4 -> listOfNotNull(w.dropLast(3), w.dropLast(2), undouble(w.dropLast(3)))
        w.endsWith("er") && w.length > 3 -> listOfNotNull(w.dropLast(2), w.dropLast(1), undouble(w.dropLast(2)))
        else -> emptyList()
    }

    private fun adverb(w: String): List<String> = when {
        w.endsWith("ily") && w.length > 4 -> listOf(w.dropLast(3) + "y")
        w.endsWith("ly") && w.length > 3 -> listOf(w.dropLast(2), w.dropLast(2) + "le")
        else -> emptyList()
    }

    /** "stopp" -> "stop", "runn" -> "run": a consonant doubled before the suffix. Null when there is nothing to undo. */
    private fun undouble(stem: String): String? {
        if (stem.length < 3) return null
        val last = stem[stem.length - 1]
        return if (last == stem[stem.length - 2] && last !in "aeiou" && last !in "lsz") stem.dropLast(1) else null
    }
}
