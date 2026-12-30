package org.marareih.haolei.quicklookup

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ClipboardTextProcessorTest {

    private fun accepted(raw: CharSequence?, max: Int = ClipboardTextProcessor.DEFAULT_MAX_CHARS): String =
        (ClipboardTextProcessor.check(raw, max) as TextCheck.Accepted).text

    private fun rejected(raw: CharSequence?, max: Int = ClipboardTextProcessor.DEFAULT_MAX_CHARS): LookupProblem =
        (ClipboardTextProcessor.check(raw, max) as TextCheck.Rejected).problem

    // ---- accepted: words and phrases ----

    @Test fun `a plain word is accepted unchanged`() = assertEquals("hello", accepted("hello"))

    @Test fun `capitalisation is kept for display`() = assertEquals("Hello", accepted("Hello"))

    @Test fun `surrounding whitespace and line breaks are removed`() = assertEquals("hello", accepted("  \n\t hello \r\n "))

    @Test fun `inner whitespace is collapsed to single spaces`() = assertEquals("ice cream", accepted("ice \n  cream"))

    @Test fun `surrounding punctuation and quotes are stripped`() {
        assertEquals("hello", accepted("\"hello,\""))
        assertEquals("hello", accepted("“hello”"))
        assertEquals("hello", accepted("(hello)"))
        assertEquals("hello", accepted("hello..."))
        assertEquals("hello", accepted("…hello!?"))
        assertEquals("word", accepted("«word»"))
    }

    @Test fun `curly apostrophes become straight ones and stay inside a word`() {
        assertEquals("don't", accepted("don’t"))
        assertEquals("dog's", accepted("‘dog’s’"))
    }

    @Test fun `hyphenated words and short phrases are accepted`() {
        assertEquals("well-known", accepted("well-known"))
        assertEquals("in spite of", accepted("in spite of"))
        assertEquals("kick the bucket", accepted("kick the bucket."))
    }

    @Test fun `Mara letters with accents survive`() {
        assertEquals("tlâh", accepted("tlâh"))
        assertEquals("Ôhmah", accepted("Ôhmah"))
        assertEquals("hihsâna phokha", accepted("hihsâna phokha"))
    }

    @Test fun `decomposed accents are composed`() {
        val decomposed = "tlâh" // a + combining circumflex
        assertEquals("tlâh", accepted(decomposed))
    }

    @Test fun `invisible characters are removed`() = assertEquals("hello", accepted("he​l­lo﻿"))

    @Test fun `non Latin letters are not rejected as symbols`() = assertEquals("café", accepted("café"))

    @Test fun `styled text is taken as plain text`() {
        assertEquals("hello", accepted(StringBuilder("hello"))) // any CharSequence, as a Spanned clip would be
    }

    // ---- rejected: nothing to look up ----

    @Test fun `null blank and punctuation-only input is empty or not a word`() {
        assertEquals(LookupProblem.EMPTY, rejected(null))
        assertEquals(LookupProblem.EMPTY, rejected(""))
        assertEquals(LookupProblem.EMPTY, rejected("   \n\t"))
        assertEquals(LookupProblem.NOT_A_WORD, rejected("..."))
        assertEquals(LookupProblem.NOT_A_WORD, rejected("—"))
    }

    @Test fun `urls and email addresses are ignored`() {
        listOf(
            "https://example.com/path?x=1", "http://a.b", "www.example.org", "example.com", "foo.bar.io/xyz",
            "me@example.com", "first.last+tag@mail.example.org", "ftp://server/file", "mailto:me@x.org",
            "see https://example.com now",
        ).forEach { assertEquals(it, LookupProblem.URL_OR_EMAIL, rejected(it)) }
    }

    @Test fun `abbreviations with dots are not mistaken for web addresses`() {
        assertEquals(LookupProblem.NOT_A_WORD, rejected("e.g.")) // not a link; has dots, which words do not
        assertEquals(LookupProblem.NOT_A_WORD, rejected("a.m. to p.m."))
    }

    @Test fun `numbers and codes are treated as sensitive`() {
        listOf("123456", "4111111111111111", "+95 123 456 789".replace(" ", ""), "A1B2C3D4E5", "ghp_1234567890abcdef").forEach {
            assertEquals(it, LookupProblem.SENSITIVE, rejected(it))
        }
    }

    @Test fun `short mixes of letters and digits are not words but not private either`() {
        assertEquals(LookupProblem.SENSITIVE, rejected("p4ss"))
        assertEquals(LookupProblem.NOT_A_WORD, rejected("COVID 19"))
        assertEquals(LookupProblem.NOT_A_WORD, rejected("3 apples"))
    }

    @Test fun `password-looking strings are sensitive`() {
        listOf("Pa\$\$word", "P@ssw0rd!", "hunter2!", "myS3cretKey", "aB3\$xY9#zQ", "correct_horse").forEach {
            assertEquals(it, LookupProblem.SENSITIVE, rejected(it))
        }
    }

    @Test fun `long camel case looks like an identifier or secret, short camel case is just looked up`() {
        assertEquals(LookupProblem.SENSITIVE, rejected("firstNameLastName"))
        assertEquals("iPad", accepted("iPad"))
    }

    @Test fun `a very long single real word is still a word`() = assertEquals("antidisestablishmentarianism", accepted("antidisestablishmentarianism"))

    @Test fun `symbols inside a phrase make it not a word`() {
        assertEquals(LookupProblem.NOT_A_WORD, rejected("rock & roll"))
        assertEquals(LookupProblem.NOT_A_WORD, rejected("a+b equals c"))
        assertEquals(LookupProblem.NOT_A_WORD, rejected("hello, world"))
        assertEquals(LookupProblem.NOT_A_WORD, rejected("cats/dogs rain"))
    }

    @Test fun `punctuation noise is not a word`() {
        assertEquals(LookupProblem.NOT_A_WORD, rejected("well--known"))
        assertEquals(LookupProblem.NOT_A_WORD, rejected("it''s"))
        assertEquals(LookupProblem.NOT_A_WORD, rejected("well - known"))
    }

    // ---- length ----

    @Test fun `text longer than the limit is too long`() {
        assertEquals(LookupProblem.TOO_LONG, rejected("a".repeat(61)))
        assertEquals("a".repeat(60), accepted("a".repeat(60)))
    }

    @Test fun `the limit is configurable and clamped to a sane range`() {
        assertEquals(LookupProblem.TOO_LONG, rejected("extraordinarily", max = 10))
        assertEquals("extraordinarily", accepted("extraordinarily", max = 15))
        // 5 is below the minimum of 10, so it behaves as 10
        assertEquals("welcome", accepted("welcome", max = 5))
        // 10_000 is above the maximum of 200, so a 300 character word is still too long
        assertEquals(LookupProblem.TOO_LONG, rejected("a".repeat(300), max = 10_000))
    }

    @Test fun `more than eight words is a sentence not a phrase`() {
        assertEquals("one two three four five six seven eight", accepted("one two three four five six seven eight"))
        assertEquals(LookupProblem.TOO_LONG, rejected("one two three four five six seven eight nine"))
    }

    @Test fun `a pasted paragraph is rejected quickly and without scanning it all`() {
        val paragraph = "Lorem ipsum dolor sit amet, consectetur adipiscing elit. ".repeat(100)
        assertEquals(LookupProblem.TOO_LONG, rejected(paragraph))
        assertEquals(LookupProblem.TOO_LONG, rejected("x".repeat(1_000_000)))
    }

    // ---- keys ----

    @Test fun `copies of the same word are the same key whatever their case accents or spacing`() {
        assertEquals(ClipboardTextProcessor.key("Tlâh"), ClipboardTextProcessor.key("tlah"))
        assertEquals(ClipboardTextProcessor.key("Ice  Cream"), ClipboardTextProcessor.key("ice cream"))
        assertTrue(ClipboardTextProcessor.key("water") != ClipboardTextProcessor.key("waters"))
    }
}
