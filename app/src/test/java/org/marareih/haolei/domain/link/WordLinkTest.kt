package org.marareih.haolei.domain.link

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.marareih.haolei.domain.text.DictLang

/**
 * The only place a link from the outside world is read. A link is untrusted: everything that is not exactly a link to one word is
 * `null`, which the app answers by opening its normal home screen.
 */
class WordLinkTest {
    private val site = "https://dic.marareih.org"

    private fun accepts(url: String, lang: DictLang, term: String) = assertEquals(url, WordLink(lang, term), WordLink.parse(url))
    private fun rejects(url: String?) = assertNull("should be ignored: $url", WordLink.parse(url))

    // ---- links that name a word ----

    @Test fun `a plain English word`() = accepts("$site/word/en/tomorrow", DictLang.EN, "tomorrow")

    @Test fun `a plain Mara word`() = accepts("$site/word/mrh/zan", DictLang.MRH, "zan")

    @Test fun `%20 is a space`() = accepts("$site/word/en/go%20out%20with%20sb", DictLang.EN, "go out with sb")

    @Test fun `%2F is a slash inside the term, not a path separator`() =
        accepts("$site/word/en/be%2Fgo%20bananas", DictLang.EN, "be/go bananas")

    @Test fun `an upper case term is kept as it came (the lookup ignores case, the link does not need to)`() =
        accepts("$site/word/en/TOMORROW", DictLang.EN, "TOMORROW")

    @Test fun `an accented Mara word`() = accepts("$site/word/mrh/k%C3%A2s%C3%A2w", DictLang.MRH, "kâsâw")

    @Test fun `accents typed as letter plus combining mark come out composed`() =
        accepts("$site/word/mrh/ka%CC%82sa%CC%82w", DictLang.MRH, "kâsâw")

    @Test fun `a trailing slash is ignored`() {
        accepts("$site/word/en/tomorrow/", DictLang.EN, "tomorrow")
        accepts("$site/word/mrh/k%C3%A2s%C3%A2w/", DictLang.MRH, "kâsâw")
    }

    @Test fun `a query string and a fragment are ignored`() {
        accepts("$site/word/en/tomorrow?utm_source=google&utm_medium=organic", DictLang.EN, "tomorrow")
        accepts("$site/word/en/tomorrow/?utm_source=google", DictLang.EN, "tomorrow")
        accepts("$site/word/en/tomorrow#top", DictLang.EN, "tomorrow")
        accepts("$site/word/en/tomorrow?lang=mrh&word=other", DictLang.EN, "tomorrow") // the path decides, never the query
    }

    @Test fun `the term is trimmed and a plus sign stays a plus`() {
        accepts("$site/word/en/%20tomorrow%20", DictLang.EN, "tomorrow")
        accepts("$site/word/en/go%20%20out", DictLang.EN, "go out")
        accepts("$site/word/en/c%2B%2B", DictLang.EN, "c++")
        accepts("$site/word/en/a+b", DictLang.EN, "a+b")
    }

    @Test fun `scheme and host ignore case, and the default https port is fine`() {
        accepts("HTTPS://DIC.Marareih.ORG/word/en/tomorrow", DictLang.EN, "tomorrow")
        accepts("https://dic.marareih.org:443/word/en/tomorrow", DictLang.EN, "tomorrow")
    }

    @Test fun `characters that need no escaping, and some that look dangerous but are only text`() {
        accepts("$site/word/en/don't", DictLang.EN, "don't")
        accepts("$site/word/en/%3Cscript%3Ealert(1)%3C%2Fscript%3E", DictLang.EN, "<script>alert(1)</script>")
        accepts("$site/word/en/x%27%3B%20DROP%20TABLE%20entries%3B--", DictLang.EN, "x'; DROP TABLE entries;--")
        accepts("$site/word/en/%25%25", DictLang.EN, "%%")
        accepts("$site/word/en/%F0%9F%99%82", DictLang.EN, "🙂")
    }

    @Test fun `a term of exactly 120 characters is fine`() = accepts("$site/word/en/${"a".repeat(120)}", DictLang.EN, "a".repeat(120))

    // ---- everything else: open the home screen ----

    @Test fun `an empty string, nothing and blank text`() {
        rejects("")
        rejects(null)
        rejects("   ")
        rejects("not a url")
    }

    @Test fun `a missing term`() {
        rejects("$site/word/en/")
        rejects("$site/word/en")
        rejects("$site/word/mrh/")
        rejects("$site/word//")
        rejects("$site/word/en/%20")      // only a space
        rejects("$site/word/en/%20%20/")
    }

    @Test fun `an unknown or differently written language`() {
        rejects("$site/word/fr/tomorrow")
        rejects("$site/word/EN/tomorrow")
        rejects("$site/word/Mrh/tomorrow")
        rejects("$site/word/english/tomorrow")
        rejects("$site/word//tomorrow")
        rejects("$site/word/en%2Fmrh/tomorrow")
    }

    @Test fun `another host, however it is dressed up`() {
        rejects("https://example.com/word/en/tomorrow")
        rejects("https://marareih.org/word/en/tomorrow")
        rejects("https://www.dic.marareih.org/word/en/tomorrow")
        rejects("https://dic.marareih.org.evil.example/word/en/tomorrow")
        rejects("https://evildic.marareih.org/word/en/tomorrow")
        rejects("https://dic.marareih.org@evil.example/word/en/tomorrow")
        rejects("https://evil.example/@dic.marareih.org/word/en/tomorrow")
        rejects("https://dic.marareih.org:8443/word/en/tomorrow")
        rejects("https://dic.marareih.org./word/en/tomorrow")
        rejects("https://user:pw@dic.marareih.org/word/en/tomorrow")
    }

    @Test fun `http, and every other scheme`() {
        rejects("http://dic.marareih.org/word/en/tomorrow")
        rejects("ftp://dic.marareih.org/word/en/tomorrow")
        rejects("javascript:alert(1)")
        rejects("haolei-oss://word/en/tomorrow")
        rejects("content://dic.marareih.org/word/en/tomorrow")
        rejects("//dic.marareih.org/word/en/tomorrow")
    }

    @Test fun `a path that is not a word page`() {
        rejects("$site/")
        rejects(site)
        rejects("$site/?word=tomorrow&lang=en")
        rejects("$site/word")
        rejects("$site/word/")
        rejects("$site/words/en/tomorrow")
        rejects("$site/Word/en/tomorrow")
        rejects("$site/en/word/tomorrow")
        rejects("$site/search/en/tomorrow")
        rejects("$site/about")
        rejects("$site/word/en/tomorrow/extra")
        rejects("$site/word/en/a/b")
        rejects("$site/x/word/en/tomorrow")
    }

    @Test fun `a very long term`() {
        rejects("$site/word/en/${"a".repeat(121)}")
        rejects("$site/word/en/${"a".repeat(5000)}")
        rejects("$site/word/en/${"%C3%A2".repeat(500)}")
    }

    @Test fun `broken escapes and text that is not UTF-8`() {
        rejects("$site/word/en/%")
        rejects("$site/word/en/100%")
        rejects("$site/word/en/%4")
        rejects("$site/word/en/%zz")
        rejects("$site/word/en/%G1")
        rejects("$site/word/en/%C3")     // half of a two-byte letter
        rejects("$site/word/en/%FF%FE")
        rejects("$site/word/en/%C0%80")  // an over-long encoding
    }

    @Test fun `control characters`() {
        rejects("$site/word/en/%00")
        rejects("$site/word/en/a%00b")
        rejects("$site/word/en/a%0Ab")
        rejects("$site/word/en/%7F")
        rejects("$site/word/en/a%1Bb") // ESC
    }

    @Test fun `raw spaces and other characters a URL cannot hold`() {
        rejects("$site/word/en/go out")
        rejects("$site/word/en/a\tb")
        rejects("$site/word/en/a\nb")
        rejects("$site/word/en/a\\b")
    }

    // ---- the link the Share button makes (the website's own form) ----

    @Test fun `an English word`() = assertEquals("$site/word/en/tomorrow", WordLink.shareUrl("tomorrow", "zan", DictLang.EN))

    @Test fun `a Mara word, with its accents as UTF-8`() =
        assertEquals("$site/word/mrh/k%C3%A2s%C3%A2w", WordLink.shareUrl("hello", "kâsâw", DictLang.MRH))

    @Test fun `a word with spaces`() = assertEquals("$site/word/en/go%20out%20with%20sb", WordLink.shareUrl("go out with sb", "x", DictLang.EN))

    @Test fun `a slash in the word is %2F`() = assertEquals("$site/word/en/be%2Fgo%20bananas", WordLink.shareUrl("be/go bananas", "x", DictLang.EN))

    @Test fun `the language is the headword's, not the screen's`() {
        // Shown Mara -> English but the entry has no Mara word: the English headword is shared, as an English link.
        assertEquals("$site/word/en/tomorrow", WordLink.shareUrl("tomorrow", "", DictLang.MRH))
        assertEquals("$site/word/mrh/zan", WordLink.shareUrl("", "zan", DictLang.EN))
    }

    @Test fun `an entry with several Mara words links the first`() =
        assertEquals("$site/word/mrh/samaw", WordLink.shareUrl("hello", "samaw, chibai", DictLang.MRH))

    @Test fun `punctuation is encoded like encodeURIComponent`() {
        assertEquals("$site/word/en/don't", WordLink.urlFor("don't", DictLang.EN))
        assertEquals("$site/word/en/c%2B%2B", WordLink.urlFor("c++", DictLang.EN))
        assertEquals("$site/word/en/a%26b%3Dc%3Fd%23e", WordLink.urlFor("a&b=c?d#e", DictLang.EN))
        assertEquals("$site/word/en/100%25", WordLink.urlFor("100%", DictLang.EN))
        assertEquals("$site/word/en/a(b)!~*_-.", WordLink.urlFor("a(b)!~*_-.", DictLang.EN))
    }

    @Test fun `what Share makes, the app itself understands`() {
        val words = listOf(
            "tomorrow" to DictLang.EN, "go out with sb" to DictLang.EN, "be/go bananas" to DictLang.EN, "don't" to DictLang.EN,
            "c++" to DictLang.EN, "100%" to DictLang.EN, "a&b=c?d#e" to DictLang.EN, "kâsâw" to DictLang.MRH, "ô" to DictLang.MRH,
            "🙂" to DictLang.EN,
        )
        for ((word, lang) in words) assertEquals(word, WordLink(lang, word), WordLink.parse(WordLink.urlFor(word, lang)))
    }
}
