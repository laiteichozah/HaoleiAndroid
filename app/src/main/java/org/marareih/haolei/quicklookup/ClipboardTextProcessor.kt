package org.marareih.haolei.quicklookup

import org.marareih.haolei.domain.text.TextNormalizer

/**
 * Why Quick Lookup did not look something up. One enum for both "the text was not suitable" and "there was no text",
 * so the popup, the overlay service and the tests all speak the same vocabulary.
 */
enum class LookupProblem {
    /** Nothing was copied (or Android withheld it - see [ClipboardReader]). */
    EMPTY,

    /** The clipboard holds something that is not text (an image, a file). */
    NOT_TEXT,

    /** The source app marked the copied text as sensitive, or it looks like a password, code or number. */
    SENSITIVE,

    /** Longer than the configured limit, or more than a handful of words: a sentence, not a word. */
    TOO_LONG,

    URL_OR_EMAIL,

    /** Digits, symbols or other characters no dictionary headword contains. */
    NOT_A_WORD,

    /** Haolei's own "copy meaning" put this on the clipboard; looking it up again would be a loop. */
    OWN_COPY,

    /** Android did not give Haolei access to the clipboard (it only does so while a Haolei window has focus). */
    UNAVAILABLE,

    /** Quick Lookup is switched off in Settings. */
    DISABLED,
}

sealed interface TextCheck {
    /** [text] is cleaned (NFC, single-spaced, punctuation trimmed) but keeps its original capitalisation. */
    data class Accepted(val text: String) : TextCheck

    data class Rejected(val problem: LookupProblem) : TextCheck
}

/**
 * Decides whether copied or selected text is worth looking up, and cleans it. Pure Kotlin: no Android types, no
 * logging, nothing stored - the text passes through and is gone.
 *
 * Accepted: one word or a short phrase made of letters (any script, so Mara's Ô and Â are fine), with internal
 * apostrophes and hyphens. Ignored: URLs, e-mail addresses, anything with digits, passwords and tokens, symbols, and
 * anything long enough to be a sentence.
 */
object ClipboardTextProcessor {
    const val DEFAULT_MAX_CHARS = 60
    const val MIN_MAX_CHARS = 10
    const val MAX_MAX_CHARS = 200
    const val MAX_WORDS = 8

    /** Clips larger than this are not even scanned: nobody copies a megabyte to look up a word. */
    private const val SCAN_LIMIT = 2_000

    private val INVISIBLE = Regex("[\\u200B-\\u200D\\u2060\\uFEFF\\u00AD]")
    private val URL = Regex("""(?i)(?:\b[a-z][a-z0-9+.-]{1,15}://|\bwww\.|\bmailto:)""")
    private val EMAIL = Regex("""[\w.+-]+@[\w-]+(?:\.[\w-]+)+""")
    private val DOMAIN = Regex("""(?i)\b[a-z0-9-]+(?:\.[a-z0-9-]+)*\.[a-z]{2,}(?:/\S*)?""")
    private val SYMBOL = Regex("""[!@#$%^&*()_+=\[\]{}|\\;:"<>?~`]""")

    fun check(raw: CharSequence?, maxChars: Int = DEFAULT_MAX_CHARS): TextCheck {
        if (raw == null || raw.isBlank()) return TextCheck.Rejected(LookupProblem.EMPTY)
        if (raw.length > SCAN_LIMIT) return TextCheck.Rejected(LookupProblem.TOO_LONG)
        val limit = maxChars.coerceIn(MIN_MAX_CHARS, MAX_MAX_CHARS)

        val spaced = tidy(raw.toString())
        if (spaced.isEmpty()) return TextCheck.Rejected(LookupProblem.EMPTY)

        // Addresses first: they must never be treated as words, and a long link is a link, not "too long".
        if (URL.containsMatchIn(spaced) || EMAIL.containsMatchIn(spaced) || DOMAIN.containsMatchIn(spaced)) {
            return TextCheck.Rejected(LookupProblem.URL_OR_EMAIL)
        }

        val text = trimEdges(spaced)
        if (text.isEmpty()) return TextCheck.Rejected(LookupProblem.NOT_A_WORD)

        val singleToken = ' ' !in text
        if (looksSensitive(text, singleToken)) return TextCheck.Rejected(LookupProblem.SENSITIVE)
        if (text.length > limit || text.count { it == ' ' } + 1 > MAX_WORDS) return TextCheck.Rejected(LookupProblem.TOO_LONG)
        if (text.any { it.isDigit() } || !isWordLike(text)) return TextCheck.Rejected(LookupProblem.NOT_A_WORD)
        return TextCheck.Accepted(text)
    }

    /** The comparison key two copies are "the same" by: case, accents and spacing ignored. */
    fun key(text: String): String = TextNormalizer.fold(text)

    // ---- steps ----

    /** NFC, single spaces, curly quotes straightened, invisible characters removed. */
    private fun tidy(raw: String): String =
        TextNormalizer.clean(INVISIBLE.replace(raw, ""))
            .replace('’', '\'').replace('‘', '\'').replace('ʼ', '\'')

    /** Quotes, brackets, full stops and the like around a word are not part of it; letters, digits and accents are. */
    private fun trimEdges(text: String): String = text.trim { !isWordChar(it) }

    private fun isWordChar(c: Char): Boolean =
        c.isLetterOrDigit() || Character.getType(c) == Character.NON_SPACING_MARK.toInt()

    private fun isWordLike(text: String): Boolean {
        var previous = ' '
        for (c in text) {
            val ok = isWordChar(c) || c == ' ' || c == '\'' || c == '-'
            if (!ok) return false
            // "--", "''", "- ", " '" and similar are punctuation noise, not part of a headword.
            if ((c == '\'' || c == '-' || c == ' ') && (previous == '\'' || previous == '-' || previous == ' ')) return false
            previous = c
        }
        return text.any { it.isLetter() }
    }

    /**
     * Passwords, API keys, one-time codes and card numbers must never be echoed into a popup or a database query.
     * Deliberately over-cautious: a false positive only means a word is not looked up.
     */
    private fun looksSensitive(text: String, singleToken: Boolean): Boolean {
        if (!singleToken) return false
        val hasDigit = text.any { it.isDigit() }
        val hasLetter = text.any { it.isLetter() }
        if (hasDigit && text.length >= 6) return true // OTPs, card and phone numbers, tokens, "Passw0rd123"
        if (hasDigit && hasLetter) return true // "p4ss" - letters glued to digits is not a word
        if (SYMBOL.containsMatchIn(text)) return true // "Pa$$word", "a#b"
        val upperAfterLower = text.zipWithNext().any { (a, b) -> a.isLowerCase() && b.isUpperCase() }
        return upperAfterLower && text.length >= 8 // "firstNameLastName"-style identifiers; short ones ("iPad") are looked up and simply not found
    }
}
