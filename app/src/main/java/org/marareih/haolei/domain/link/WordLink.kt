package org.marareih.haolei.domain.link

import org.marareih.haolei.domain.text.DictLang
import org.marareih.haolei.domain.text.TextNormalizer
import java.io.ByteArrayOutputStream
import java.net.URI
import java.net.URISyntaxException
import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.CodingErrorAction

/**
 * A link to one word of the dictionary website: `https://dic.marareih.org/word/en/<term>` (an English word, shown English -> Mara) or
 * `https://dic.marareih.org/word/mrh/<term>` (a Mara word, shown Mara -> English). `<term>` is percent-encoded UTF-8.
 *
 * A link is **untrusted input** from any web page or app, so [parse] only ever extracts a language and a short piece of text from
 * it. Nothing in a link is executed, shown as it came, or put into a query by concatenation; the word it names is looked up with
 * the same parameterised lookups as a typed search.
 *
 * Pure Kotlin (no Android) so the rules are one small, fully tested function.
 */
data class WordLink(val lang: DictLang, val term: String) {

    companion object {
        const val HOST = "dic.marareih.org"

        /** A longer term is not a word of the dictionary; the link is ignored. */
        const val MAX_TERM_LENGTH = 120

        /** Even a 120-letter word of 4-byte characters is about 1.5 KB once percent-encoded; anything past this is not a word link. */
        private const val MAX_URL_LENGTH = 2048

        /**
         * The word [url] names, or null when it is not a link to a word. Null means "open the app's normal home screen" - never
         * an error, never the raw address on screen. All of these are required:
         *
         *  * scheme `https` (not `http`), host exactly `dic.marareih.org` (no user info, no other port);
         *  * path `/word/<lang>/<term>` with `<lang>` exactly `en` or `mrh`, and nothing after the term except an optional `/`;
         *  * a term that decodes (percent-escapes as UTF-8, so `%20` is a space and `%2F` a slash *inside* the term) to 1-120
         *    characters after trimming, with no control characters.
         *
         * A query string (`?utm_source=...`) and a fragment are ignored.
         */
        fun parse(url: String?): WordLink? {
            if (url.isNullOrEmpty() || url.length > MAX_URL_LENGTH) return null
            val uri = try {
                URI(url)
            } catch (_: URISyntaxException) {
                return null
            }
            if (!"https".equals(uri.scheme, ignoreCase = true)) return null
            if (!HOST.equals(uri.host, ignoreCase = true) || uri.rawUserInfo != null || (uri.port != -1 && uri.port != 443)) return null

            // Split the *encoded* path, then decode each segment: an encoded slash (%2F) stays inside its segment.
            val raw = uri.rawPath ?: return null
            if (!raw.startsWith("/")) return null
            val segments = raw.substring(1).split('/').let { if (it.size > 1 && it.last().isEmpty()) it.dropLast(1) else it }
            if (segments.size != 3 || segments[0] != "word") return null
            val lang = when (segments[1]) {
                DictLang.EN.code -> DictLang.EN
                DictLang.MRH.code -> DictLang.MRH
                else -> return null
            }
            val decoded = decodeSegment(segments[2]) ?: return null
            if (decoded.any { it.isISOControl() }) return null // checked before tidying: a %0A must not quietly become a space
            val term = TextNormalizer.clean(decoded)
            if (term.isEmpty() || term.length > MAX_TERM_LENGTH) return null
            return WordLink(lang, term)
        }

        /**
         * The link the website's share button produces for [headword]: `https://dic.marareih.org/word/<lang>/<percent-encoded headword>`.
         * [lang] is the language of [headword] (`en` for an English word, `mrh` for a Mara one). Spaces become `%20`, a slash `%2F`,
         * letters with accents their UTF-8 bytes (`kâsâw` -> `k%C3%A2s%C3%A2w`). The characters left as they are
         * (`A-Z a-z 0-9 - _ . ! ~ * ' ( )`) are exactly those `encodeURIComponent` and `android.net.Uri.encode` leave.
         */
        fun urlFor(headword: String, lang: DictLang): String = "https://$HOST/word/${lang.code}/${encodeSegment(headword.trim())}"

        /**
         * The share link for an entry that is shown in direction [shownAs]: the headword the page shows, in its own language. If that
         * language has no word for this entry the other one is used, so the link always matches the word it carries. A Mara entry can
         * hold several words ("samaw, chibai"); the website has one page per word, so the first one is linked.
         */
        fun shareUrl(englishWord: String, maraWord: String, shownAs: DictLang): String {
            val english = englishWord.trim()
            val mara = TextNormalizer.splitTerms(maraWord).firstOrNull().orEmpty()
            val (word, language) = when (shownAs) {
                DictLang.EN -> if (english.isNotEmpty()) english to DictLang.EN else mara to DictLang.MRH
                DictLang.MRH -> if (mara.isNotEmpty()) mara to DictLang.MRH else english to DictLang.EN
            }
            return urlFor(word, language)
        }

        private const val UNRESERVED = "-_.!~*'()"

        private fun encodeSegment(text: String): String {
            val out = StringBuilder(text.length + 8)
            for (byte in text.toByteArray(Charsets.UTF_8)) {
                val c = byte.toInt().toChar()
                if (byte >= 0 && (c in 'a'..'z' || c in 'A'..'Z' || c in '0'..'9' || c in UNRESERVED)) {
                    out.append(c)
                } else {
                    out.append('%').append("0123456789ABCDEF"[(byte.toInt() shr 4) and 0xF]).append("0123456789ABCDEF"[byte.toInt() and 0xF])
                }
            }
            return out.toString()
        }

        /** Percent-decodes one path segment as strict UTF-8; a broken escape or invalid UTF-8 makes the whole link unusable (null). */
        private fun decodeSegment(segment: String): String? {
            val bytes = ByteArrayOutputStream(segment.length)
            var i = 0
            while (i < segment.length) {
                val c = segment[i]
                if (c == '%') {
                    if (i + 2 >= segment.length) return null // "%" or "%4" at the end: not an escape
                    val hi = Character.digit(segment[i + 1], 16)
                    val lo = Character.digit(segment[i + 2], 16)
                    if (hi < 0 || lo < 0) return null
                    bytes.write((hi shl 4) or lo)
                    i += 3
                } else {
                    // A '+' stays a plus: in a path it is not a space.
                    val end = segment.indexOf('%', i).let { if (it < 0) segment.length else it }
                    bytes.write(segment.substring(i, end).toByteArray(Charsets.UTF_8))
                    i = end
                }
            }
            return try {
                Charsets.UTF_8.newDecoder()
                    .onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT)
                    .decode(ByteBuffer.wrap(bytes.toByteArray()))
                    .toString()
            } catch (_: CharacterCodingException) {
                null
            }
        }
    }
}
