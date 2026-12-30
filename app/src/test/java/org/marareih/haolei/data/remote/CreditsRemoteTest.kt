package org.marareih.haolei.data.remote

import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.marareih.haolei.data.model.CreditLink
import org.marareih.haolei.data.model.CreditPerson
import org.marareih.haolei.data.model.CreditsList
import org.marareih.haolei.data.remote.dto.CreditDto
import org.marareih.haolei.data.remote.dto.CreditLinkDto
import org.marareih.haolei.data.remote.dto.CreditsDto
import retrofit2.Retrofit
import retrofit2.converter.kotlinx.serialization.asConverterFactory
import java.util.concurrent.TimeUnit

/** `GET /api/credits` becomes the About screen's list: tidied, https only, and nothing that is not the list at all. */
class CreditsMappingTest {
    private val api = "https://api.marareih.org/".toHttpUrl()
    private fun person(name: String? = "Pu Lal", role: String? = null, links: List<CreditLinkDto> = emptyList(), image: String? = null) = CreditDto(name, role, links, image)
    private fun map(dto: CreditsDto) = ApiMapping.credits(dto, api)

    @Test fun `the three groups are kept apart and in the server's order`() {
        val list = map(CreditsDto("2026-11-19T10:00:00.000Z", listOf(person("A"), person("B")), listOf(person("C")), listOf(person("D"))))!!
        assertEquals(listOf("A", "B"), list.credits.map { it.name })
        assertEquals(listOf("C"), list.contributors.map { it.name })
        assertEquals(listOf("D"), list.partners.map { it.name })
        assertEquals("2026-11-19T10:00:00.000Z", list.updatedAt)
    }

    @Test fun `an empty answer is an empty list, but an answer without any of the three groups is not a list at all`() {
        val empty = map(CreditsDto("t", emptyList(), emptyList(), emptyList()))!!
        assertTrue(empty.isEmpty)
        assertNull(map(CreditsDto(updatedAt = "t")))
        assertNull(map(CreditsDto()))
        assertTrue(map(CreditsDto("t", credits = listOf(person("A"))))!!.contributors.isEmpty())
    }

    @Test fun `names and roles are trimmed, composed, and a blank role is no role`() {
        val p = map(CreditsDto("t", listOf(person("  Pu  Laĺ  ", role = "   "), person("B", role = "  Reviewer ")), null, null))!!.credits
        assertEquals("Pu Laĺ".normalizeNfc(), p[0].name.normalizeNfc())
        assertNull(p[0].role)
        assertEquals("Reviewer", p[1].role)
    }

    @Test fun `someone without a name is left out`() {
        val list = map(CreditsDto("t", listOf(person(null), person(""), person("   "), person("Ok")), null, null))!!
        assertEquals(listOf("Ok"), list.credits.map { it.name })
    }

    @Test fun `only https links without a login are kept, and a link with no label is named by its site`() {
        val links = listOf(
            CreditLinkDto("Facebook", "https://facebook.com/pu"),
            CreditLinkDto(null, "https://laitei.dev/x"),
            CreditLinkDto("Plain", "http://plain.org"),
            CreditLinkDto("Script", "javascript:alert(1)"),
            CreditLinkDto("Login", "https://user:pw@x.org"),
            CreditLinkDto("Nothing", null),
            CreditLinkDto("Junk", "not a url"),
        )
        val kept = map(CreditsDto("t", listOf(person(links = links)), null, null))!!.credits[0].links
        assertEquals(listOf(CreditLink("Facebook", "https://facebook.com/pu"), CreditLink("laitei.dev", "https://laitei.dev/x")), kept)
    }

    @Test fun `at most six links per person`() {
        val many = (1..10).map { CreditLinkDto("L$it", "https://x$it.org/") }
        assertEquals(6, map(CreditsDto("t", listOf(person(links = many)), null, null))!!.credits[0].links.size)
    }

    @Test fun `a picture is accepted only from the API's own host and picture path over https`() {
        fun pic(url: String?) = map(CreditsDto("t", listOf(person(image = url)), null, null))!!.credits[0].imageUrl
        assertEquals("https://api.marareih.org/api/credits/images/7?v=3", pic("https://api.marareih.org/api/credits/images/7?v=3"))
        assertNull(pic("https://evil.example/api/credits/images/7?v=3"))
        assertNull(pic("http://api.marareih.org/api/credits/images/7?v=3"))
        assertNull(pic("https://api.marareih.org/other/7.png"))
        assertNull(pic("https://api.marareih.org:8443/api/credits/images/7?v=3"))
        assertNull(pic("javascript:alert(1)"))
        assertNull(pic("not a url"))
        assertNull(pic(null))
    }

    @Test fun `a runaway list is cut at 200 people per group`() {
        val many = (1..500).map { person("P$it") }
        assertEquals(200, map(CreditsDto("t", many, null, null))!!.credits.size)
    }

    private fun String.normalizeNfc() = java.text.Normalizer.normalize(this, java.text.Normalizer.Form.NFC).replace(Regex("\\s+"), " ")
}

@RunWith(AndroidJUnit4::class)
class CreditsRemoteTest {
    private lateinit var server: MockWebServer
    private lateinit var remote: RetrofitDictionaryRemote
    private val json = Json { ignoreUnknownKeys = true; coerceInputValues = true; explicitNulls = false }

    @Before fun setUp() {
        server = MockWebServer().also { it.start() }
        val client = OkHttpClient.Builder().connectTimeout(2, TimeUnit.SECONDS).readTimeout(2, TimeUnit.SECONDS).build()
        val base = server.url("/")
        val retrofit = Retrofit.Builder().baseUrl(base).client(client).addConverterFactory(json.asConverterFactory("application/json".toMediaType())).build()
        remote = RetrofitDictionaryRemote(retrofit.create(DictionaryApiService::class.java), InstallIdSource { "token-never-sent-here" }, base)
    }

    @After fun tearDown() { runCatching { server.shutdown() } }

    private fun body(text: String, code: Int = 200) = MockResponse().setResponseCode(code).setHeader("Content-Type", "application/json; charset=utf-8").setBody(text)
    private fun fetch() = runBlocking { remote.fetchCredits() }
    private fun ok(result: RemoteResult<CreditsList>) = (result as RemoteResult.Success).value
    private fun failure(result: RemoteResult<*>) = (result as RemoteResult.Failure).error

    @Test fun `the list the API publishes is read`() {
        server.enqueue(body("""{"updated_at":"2026-11-19T10:00:00.000Z","credits":[{"id":1,"name":"Laitei","role":"Developer","links":[{"label":"Website","url":"https://laitei.dev"}],"image_url":null}],"contributors":[],"partners":[{"id":2,"name":"MLP","role":null,"links":[],"image_url":null}],"ignored_future_field":1}"""))
        val list = ok(fetch())
        assertEquals("2026-11-19T10:00:00.000Z", list.updatedAt)
        assertEquals(listOf(CreditPerson("Laitei", "Developer", listOf(CreditLink("Website", "https://laitei.dev/")), null)), list.credits)
        assertTrue(list.contributors.isEmpty())
        assertEquals("MLP", list.partners.single().name)
    }

    @Test fun `a picture that is not on the API's own host over https is dropped (this mock server is plain http)`() {
        val image = server.url("/api/credits/images/2?v=4")
        server.enqueue(body("""{"updated_at":"t","credits":[{"name":"MLP","image_url":"$image"},{"name":"Other","image_url":"https://elsewhere.example/api/credits/images/2?v=4"}],"contributors":[],"partners":[]}"""))
        assertEquals(listOf(null, null), ok(fetch()).credits.map { it.imageUrl })
    }

    @Test fun `it is one plain GET with no install code, no cookies and nothing that identifies the phone`() {
        server.enqueue(body("""{"updated_at":"t","credits":[],"contributors":[],"partners":[]}"""))
        fetch()
        val request = server.takeRequest()
        assertEquals("GET", request.method)
        assertEquals("/api/credits", request.path)
        assertNull(request.getHeader("X-Install-Id"))
        assertNull(request.getHeader("Cookie"))
        assertNull(request.getHeader("Authorization"))
    }

    @Test fun `a server that is down, a missing route and an unreadable answer are failures, never a crash`() {
        server.enqueue(body("{}", 503)); assertTrue(failure(fetch()) is RemoteError.Server)
        server.enqueue(body("""{"error":"Not found"}""", 404)); assertTrue(failure(fetch()) is RemoteError.Rejected)
        server.enqueue(body("<html>proxy error</html>")); assertTrue(failure(fetch()) is RemoteError.InvalidResponse)
    }

    @Test fun `an answer that is not the list (an error object or an empty object) is invalid, so it can never replace the list the phone has`() {
        server.enqueue(body("""{"error":"nope"}""")); assertTrue(failure(fetch()) is RemoteError.InvalidResponse)
        server.enqueue(body("{}")); assertTrue(failure(fetch()) is RemoteError.InvalidResponse)
    }

    @Test fun `no connection is Offline`() {
        server.shutdown()
        assertEquals(RemoteError.Offline, failure(fetch()))
    }
}
