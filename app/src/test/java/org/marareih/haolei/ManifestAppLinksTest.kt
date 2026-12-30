package org.marareih.haolei

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.w3c.dom.Element
import org.w3c.dom.NodeList
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory

/** Regression checks for the independent open-source build's deliberately isolated link registration. */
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

    private val customFilters get() = allFilters.filter { f ->
        f.children("data").any { it.attr("scheme") == "haolei-oss" }
    }

    @Test fun `the OSS build never claims a verified website link`() {
        assertTrue("no App Links filter may request verification", verified.isEmpty())
    }

    @Test fun `only MainActivity receives the independent link scheme`() {
        assertEquals(1, customFilters.size)
        assertTrue("custom links belong on MainActivity", mainActivity.children("intent-filter").contains(customFilters.single()))
    }

    @Test fun `the custom filter is a view link with DEFAULT and BROWSABLE`() {
        val filter = customFilters.single()
        assertEquals(setOf("android.intent.action.VIEW"), filter.children("action").map { it.attr("name") }.toSet())
        assertEquals(setOf("android.intent.category.DEFAULT", "android.intent.category.BROWSABLE"),
            filter.children("category").map { it.attr("name") }.toSet())
    }

    @Test fun `the filter uses only haolei-oss and has no production host or path claim`() {
        val data = customFilters.single().children("data")
        assertEquals(1, data.size)
        assertEquals("haolei-oss", data.single().attr("scheme"))
        for (attribute in listOf("host", "port", "path", "pathPrefix", "pathPattern", "pathAdvancedPattern", "pathSuffix", "mimeType")) {
            assertTrue("unexpected link data constraint: $attribute", data.none { it.attr(attribute) != null })
        }
    }

    @Test fun `no filter anywhere claims http https or the official app scheme`() {
        assertTrue("no filter may claim web addresses", webFilters.isEmpty())
        assertTrue("the official app scheme must be unclaimed", allFilters.none { f ->
            f.children("data").any { it.attr("scheme") == "haolei" }
        })
        assertEquals(customFilters, allFilters.filter { f ->
            f.children("action").any { it.attr("name") == "android.intent.action.VIEW" }
        })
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
