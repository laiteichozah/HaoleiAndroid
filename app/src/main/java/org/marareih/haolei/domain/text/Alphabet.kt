package org.marareih.haolei.domain.text

import java.text.Normalizer
import java.util.Locale

/** The two directions of the dictionary. [code] is the value persisted in preferences, routes and the DB. */
enum class DictLang(val code: String) {
    EN("en"),
    MRH("mrh");

    val other: DictLang get() = if (this == EN) MRH else EN

    companion object {
        fun fromCode(code: String?): DictLang = if (code == MRH.code) MRH else EN
    }
}

/**
 * An alphabet knows how to bucket a headword under an index letter and how to build a sort key that
 * orders words correctly *for that language* (not by raw Unicode code point).
 */
interface Alphabet {
    val lang: DictLang

    /** Index letters in dictionary order. Does not include [OTHER]. */
    val letters: List<String>

    /** The index letter [term] belongs under, or [OTHER] if it starts with something outside the alphabet. */
    fun bucketOf(term: String): String

    /** Binary-comparable key: sorting by this string yields dictionary order. */
    fun sortKey(term: String): String

    companion object {
        /** Bucket for terms that start with a digit, symbol or a letter that is not part of the alphabet. */
        const val OTHER = "#"

        fun of(lang: DictLang): Alphabet = if (lang == DictLang.MRH) MaraAlphabet else EnglishAlphabet
    }
}

object EnglishAlphabet : Alphabet {
    override val lang = DictLang.EN
    override val letters: List<String> = ('A'..'Z').map { it.toString() }

    override fun bucketOf(term: String): String {
        val first = TextNormalizer.fold(term).firstOrNull { it.isLetterOrDigit() } ?: return Alphabet.OTHER
        return if (first in 'a'..'z') first.uppercaseChar().toString() else Alphabet.OTHER
    }

    override fun sortKey(term: String): String =
        TextNormalizer.fold(term).filter { it.isLetterOrDigit() }
}

/**
 * The Mara alphabet as used by Haolei:
 *
 *     A, AW, Y, B, CH, D, E, F, H, I, K, L, M, N, NG, Ô, O, P, R, S, T, U, V, Z
 *
 * Notes that matter for correctness:
 *  * AW, CH and NG are single letters (digraphs) and are matched greedily: "chyh" starts with CH, not C.
 *  * Ô and O are different letters (Ô sorts first). Every other accent is ignored for ordering, so
 *    Â is simply a variant of A and is *not* an alphabet entry of its own.
 *  * Letters that are not part of the alphabet (C, G, J, Q, W, X on their own, digits, ...) are bucketed
 *    under [Alphabet.OTHER] and sort after the real letters.
 */
object MaraAlphabet : Alphabet {
    override val lang = DictLang.MRH

    override val letters: List<String> = listOf(
        "A", "AW", "Y", "B", "CH", "D", "E", "F", "H", "I", "K", "L", "M",
        "N", "NG", "Ô", "O", "P", "R", "S", "T", "U", "V", "Z",
    )

    private const val CIRCUMFLEX = '̂'
    private val DIGRAPHS = setOf("aw", "ch", "ng")

    /** token (lower-case) -> rank. */
    private val rank: Map<String, Int> = letters.mapIndexed { index, letter ->
        letter.lowercase(Locale.ROOT) to index
    }.toMap()

    override fun bucketOf(term: String): String {
        val token = tokenize(term).firstOrNull() ?: return Alphabet.OTHER
        val index = rank[token] ?: return Alphabet.OTHER
        return letters[index]
    }

    override fun sortKey(term: String): String {
        val key = StringBuilder()
        for (token in tokenize(term)) {
            val index = rank[token]
            when {
                // Real alphabet letters map to 'A'..'X', which keeps them in alphabet order under BINARY compare.
                index != null -> key.append('A' + index)
                // Digits sort before every letter ('0'..'9' < 'A').
                token.length == 1 && token[0].isDigit() -> key.append(token[0])
                // Letters outside the alphabet sort after it ('a'.. > 'X').
                else -> key.append(token)
            }
        }
        return key.toString()
    }

    /**
     * Splits [term] into alphabet tokens: lower-cased, accents removed except Ô (kept as a letter of its own),
     * punctuation and whitespace dropped, digraphs matched greedily.
     */
    internal fun tokenize(term: String): List<String> {
        val letters = alphabetText(term)
        val tokens = ArrayList<String>(letters.length)
        var i = 0
        while (i < letters.length) {
            if (i + 1 < letters.length && letters.substring(i, i + 2) in DIGRAPHS) {
                tokens += letters.substring(i, i + 2)
                i += 2
            } else {
                tokens += letters[i].toString()
                i += 1
            }
        }
        return tokens
    }

    /** Lower-case letters and digits only, with accents stripped except the circumflex on o. */
    private fun alphabetText(term: String): String {
        val decomposed = Normalizer.normalize(term.lowercase(Locale.ROOT), Normalizer.Form.NFD)
        val out = StringBuilder(decomposed.length)
        var i = 0
        while (i < decomposed.length) {
            val base = decomposed[i]
            i++
            var circumflex = false
            while (i < decomposed.length && Character.getType(decomposed[i]) == Character.NON_SPACING_MARK.toInt()) {
                if (decomposed[i] == CIRCUMFLEX) circumflex = true
                i++
            }
            if (!base.isLetterOrDigit()) continue
            out.append(if (base == 'o' && circumflex) 'ô' else base)
        }
        return out.toString()
    }
}
