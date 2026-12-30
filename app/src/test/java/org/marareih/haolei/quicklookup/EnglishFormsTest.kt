package org.marareih.haolei.quicklookup

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class EnglishFormsTest {
    private fun c(word: String) = EnglishForms.candidates(word)

    @Test fun `regular plurals`() {
        assertTrue("cat" in c("cats"))
        assertTrue("box" in c("boxes"))
        assertTrue("church" in c("churches"))
        assertTrue("city" in c("cities"))
        assertTrue("knife" in c("knives"))
        assertTrue("hero" in c("heroes"))
    }

    @Test fun `past tense and participles`() {
        assertTrue("walk" in c("walked"))
        assertTrue("like" in c("liked"))
        assertTrue("stop" in c("stopped"))
        assertTrue("study" in c("studied"))
        assertTrue("cry" in c("cried"))
    }

    @Test fun `progressive forms`() {
        assertTrue("walk" in c("walking"))
        assertTrue("make" in c("making"))
        assertTrue("run" in c("running"))
        assertTrue("sit" in c("sitting"))
    }

    @Test fun `comparatives superlatives and adverbs`() {
        assertTrue("fast" in c("faster"))
        assertTrue("big" in c("biggest"))
        assertTrue("happy" in c("happier"))
        assertTrue("quick" in c("quickly"))
        assertTrue("happy" in c("happily"))
    }

    @Test fun `possessives`() {
        assertTrue("dog" in c("dog's"))
        assertTrue("dogs" in c("dogs'"))
    }

    @Test fun `irregular forms come first`() {
        assertEquals("go", c("went").first())
        assertEquals("be", c("was").first())
        assertEquals("child", c("children").first())
        assertEquals("good", c("better").first())
        assertEquals("write", c("written").first())
    }

    @Test fun `only the last word of a phrase is inflected`() {
        assertEquals("ice cream", c("ice creams").first())
        assertTrue("kick the bucket" in c("kick the buckets"))
        // A known limit: a verb phrase's first word is not undone ("running away" will not become "run away").
        assertEquals(emptyList<String>(), c("running away"))
    }

    @Test fun `the input itself is never a candidate`() {
        listOf("cats", "went", "running", "dog's").forEach { assertFalse(it in c(it)) }
    }

    @Test fun `very short or non-inflected words give nothing useful`() {
        assertEquals(emptyList<String>(), c(""))
        assertEquals(emptyList<String>(), c("a"))
        assertEquals(emptyList<String>(), c("at"))
        assertFalse(c("bus").contains("bu")) // "us" endings are not plurals
        assertFalse(c("glass").contains("glas"))
        assertFalse(c("this").contains("thi"))
    }

    @Test fun `at most ten candidates`() {
        assertTrue(c("stoppedly").size <= 10)
    }
}
