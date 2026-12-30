package org.marareih.haolei

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.w3c.dom.Element
import org.w3c.dom.NodeList
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory

/**
 * The Android App Links claim, read straight from `AndroidManifest.xml`. It must claim the two word-page prefixes of the dictionary
 * website and nothing more: the rest of the website keeps opening in the browser. (This is the check the brief asks for in place of
 * a lint rule.)
 */
class ManifestAppLinksTest {
    private val android = "http://schemas.android.com/apk/res/android"

    private val manifest: Element by lazy {
        val file = listOf(File("src/main/AndroidManifest.xml"), File("app/src/main/AndroidManifest.xml")).first { it.isFile }
        DocumentBuilderFactory.newInstance().apply { isNamespaceAware = true }.newDocumentBuilder().parse(file).documentElement
    }

    private fun NodeList.elements(): List<Element> = (0 until length).map { item(it) as Element }
    private fun Element.attr(name: String): String? = getAttributeNS(android, name).takeIf { it.isNotEmpty() }
    private fun Element.children(tag: String) = getElementsByTagName(tag).elements()

    private val activities get() = manifest.children("activity")
    private val mainActivity get() = activities.single { it.attr("name") == ".MainActivity" }
    private val allFilters get() = manifest.children("intent-filter")

    /** Every filter that handles web (http/https) addresses, wherever it is declared. */
    private val webFilters get() = allFilters.filter { f -> f.children("data").any { it.attr("scheme") in setOf("http", "https") } }

    private val verified get() = allFilters.filter { it.attr("autoVerify") == "true" }

    @Test fun `exactly one filter asks for verification, and it is on the activity that shows words`() {
        assertEquals(1, verified.size)
        assertTrue("the verified filter is not on MainActivity", mainActivity.children("intent-filter").contains(verified.single()))
    }

    @Test fun `it is a view link for browsers - VIEW, DEFAULT and BROWSABLE`() {
        val filter = verified.single()
        assertEquals(setOf("android.intent.action.VIEW"), filter.children("action").map { it.attr("name") }.toSet())
        assertEquals(
            setOf("android.intent.category.DEFAULT", "android.intent.category.BROWSABLE"),
            filter.children("category").map { it.attr("name") }.toSet(),
        )
    }

    @Test fun `it claims https and the dictionary host, and nothing else`() {
        val data = verified.single().children("data")
        assertEquals(setOf("https"), data.mapNotNull { it.attr("scheme") }.toSet())
        assertEquals(setOf("dic.marareih.org"), data.mapNotNull { it.attr("host") }.toSet())
        assertTrue("a port or a mime type narrows or widens the claim", data.none { it.attr("port") != null || it.attr("mimeType") != null })
    }

    @Test fun `exactly the two word prefixes are claimed - not the home page, not any other path`() {
        val data = verified.single().children("data")
        assertEquals(setOf("/word/en/", "/word/mrh/"), data.mapNotNull { it.attr("pathPrefix") }.toSet())
        assertEquals(2, data.count { it.attr("pathPrefix") != null })
        for (other in listOf("path", "pathPattern", "pathAdvancedPattern", "pathSuffix")) {
            assertTrue("the filter must not use $other", data.none { it.attr(other) != null })
        }
    }

    @Test fun `no http claim anywhere, and no other filter claims any web address`() {
        assertTrue("http must not be claimed", allFilters.none { f -> f.children("data").any { it.attr("scheme") == "http" } })
        assertEquals("only the verified filter handles web addresses", listOf(verified.single()), webFilters)
    }

    @Test fun `the activity that receives links is the one that existed, and a link starts it on top, not in a second copy`() {
        assertEquals("true", mainActivity.attr("exported"))
        assertEquals("singleTop", mainActivity.attr("launchMode"))
    }

    @Test fun `no new permission was added for this`() {
        val permissions = manifest.children("uses-permission").map { it.attr("name") }.toSet()
        assertEquals(
            setOf(
                "android.permission.INTERNET", "android.permission.ACCESS_NETWORK_STATE",
                "android.permission.POST_NOTIFICATIONS", "android.permission.SYSTEM_ALERT_WINDOW",
            ),
            permissions,
        )
    }
}
