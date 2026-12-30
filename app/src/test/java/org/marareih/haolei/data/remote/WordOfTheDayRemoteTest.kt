package org.marareih.haolei.data.remote

import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.SocketPolicy
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.marareih.haolei.data.model.WordOfTheDay
import org.marareih.haolei.data.remote.dto.ApiMeaningDto
import org.marareih.haolei.data.remote.dto.WordOfTheDayDto
import retrofit2.Retrofit
import retrofit2.converter.kotlinx.serialization.asConverterFactory
import java.time.LocalDate
import java.util.concurrent.TimeUnit

/** `GET /api/word-of-the-day` becomes the card's word - or nothing: an answer is only used if it is for the date that was asked. */
class WordOfTheDayMappingTest {
    private val day = "2026-11-23"
    private fun dto(
        date: String? = day, id: Int = 7, english: String? = "tomorrow", mara: String? = "zân", pos: String? = "noun",
        definition: String? = "The day after today.", example: String? = "See you tomorrow.", meanings: List<ApiMeaningDto>? = null,
    ) = WordOfTheDayDto(date, id, english, mara, pos, definition, example, "2026-11-20T08:00:00.000Z", meanings)

    @Test fun `a usable answer becomes the word`() {
        assertEquals(
            WordOfTheDay(day, 7, "tomorrow", "zân", "noun", "The day after today.", "See you tomorrow.", "2026-11-20T08:00:00.000Z"),
            ApiMapping.wordOfTheDay(dto(), day),
        )
    }

    @Test fun `the first sense wins over the entry-level fields`() {
        val first = ApiMeaningDto(1, "noun", " The  next day. ", listOf("", "Tomorrow is Sunday."))
        val word = ApiMapping.wordOfTheDay(dto(meanings = listOf(first, ApiMeaningDto(2, "adverb", "Later."))), day)!!
        assertEquals("The next day.", word.definition)
        assertEquals("Tomorrow is Sunday.", word.example)
    }

    @Test fun `an answer for another date is never used as this date's word`() {
        assertNull(ApiMapping.wordOfTheDay(dto(date = "2026-11-22"), day)) // a cache or proxy replaying yesterday
        assertNull(ApiMapping.wordOfTheDay(dto(date = null), day))
        assertNull(ApiMapping.wordOfTheDay(dto(date = ""), day))
    }

    @Test fun `no id, or no word at all, is not a word of the day`() {
        assertNull(ApiMapping.wordOfTheDay(dto(id = 0), day))
        assertNull(ApiMapping.wordOfTheDay(dto(id = -3), day))
        assertNull(ApiMapping.wordOfTheDay(dto(english = null, mara = "  "), day))
    }

    @Test fun `one language is enough, and blank optional fields are nothing`() {
        val word = ApiMapping.wordOfTheDay(dto(english = "", mara = "zân", pos = " ", definition = "  ", example = null), day)!!
        assertEquals("", word.englishWord)
        assertNull(word.partOfSpeech); assertNull(word.definition); assertNull(word.example)
    }
}

@RunWith(AndroidJUnit4::class)
class WordOfTheDayRemoteTest {
    private lateinit var server: MockWebServer
    private lateinit var remote: RetrofitDictionaryRemote
    private val json = Json { ignoreUnknownKeys = true; coerceInputValues = true; explicitNulls = false }
    private val date = LocalDate.of(2026, 11, 23)

    @Before fun setUp() {
        server = MockWebServer().also { it.start() }
        val client = OkHttpClient.Builder().connectTimeout(2, TimeUnit.SECONDS).readTimeout(2, TimeUnit.SECONDS).build()
        val base = server.url("/")
        val retrofit = Retrofit.Builder().baseUrl(base).client(client).addConverterFactory(json.asConverterFactory("application/json".toMediaType())).build()
        remote = RetrofitDictionaryRemote(retrofit.create(DictionaryApiService::class.java), InstallIdSource { "token-never-sent-here" }, base)
    }

    @After fun tearDown() { runCatching { server.shutdown() } }

    private val word = """{"date":"2026-11-23","id":7,"english_word":"tomorrow","mara_word":"zân","part_of_speech":"noun","definition":"The day after today.","example_sentence":"See you tomorrow.","updated_at":"2026-11-20T08:00:00.000Z","meanings":[{"id":70,"part_of_speech":"noun","definition":"The day after today.","examples":["See you tomorrow."],"synonyms":[],"antonyms":[],"translations":["zân"]}],"future_field":true}"""
    private fun body(text: String, code: Int = 200) = MockResponse().setResponseCode(code).setHeader("Content-Type", "application/json; charset=utf-8").setBody(text)
    private fun fetch(etag: String? = null) = runBlocking { remote.fetchWordOfTheDay(date, etag) }
    private fun failure(result: RemoteResult<*>) = (result as RemoteResult.Failure).error

    @Test fun `the word and its ETag are read`() {
        server.enqueue(body(word).setHeader("ETag", "W/\"abc\""))
        val fresh = (fetch() as RemoteResult.Success).value as WordOfTheDayFetch.Fresh
        assertEquals(7, fresh.word.id)
        assertEquals("tomorrow", fresh.word.englishWord)
        assertEquals("zân", fresh.word.maraWord)
        assertEquals("W/\"abc\"", fresh.etag)
    }

    @Test fun `a word without an ETag is still a word`() {
        server.enqueue(body(word))
        assertNull(((fetch() as RemoteResult.Success).value as WordOfTheDayFetch.Fresh).etag)
    }

    @Test fun `the request names the UTC date, sends the validator it has, and nothing that identifies the phone`() {
        server.enqueue(body(word)); fetch("W/\"old\"")
        val withTag = server.takeRequest()
        assertEquals("GET", withTag.method)
        assertEquals("/api/word-of-the-day?date=2026-11-23", withTag.path)
        assertEquals("W/\"old\"", withTag.getHeader("If-None-Match"))
        assertNull(withTag.getHeader("X-Install-Id"))
        assertNull(withTag.getHeader("Cookie"))
        assertNull(withTag.getHeader("Authorization"))

        server.enqueue(body(word)); fetch(null)
        assertNull(server.takeRequest().getHeader("If-None-Match"))
    }

    @Test fun `304 means the copy the phone has is still the word`() {
        server.enqueue(MockResponse().setResponseCode(304).setHeader("ETag", "W/\"abc\""))
        assertEquals(WordOfTheDayFetch.NotModified, (fetch("W/\"abc\"") as RemoteResult.Success).value)
    }

    @Test fun `a 304 to a request that sent no validator is not an answer`() {
        server.enqueue(MockResponse().setResponseCode(304))
        assertTrue(failure(fetch(null)) is RemoteError.InvalidResponse)
    }

    @Test fun `404 no_entries (nothing suitable) is a rejection, not a crash`() {
        server.enqueue(body("""{"error":"No entries","code":"no_entries"}""", 404))
        val error = failure(fetch())
        assertTrue(error is RemoteError.Rejected && error.code == 404)
    }

    @Test fun `503 migration_required is a server error, not a crash`() {
        server.enqueue(body("""{"error":"Migration required","code":"migration_required"}""", 503))
        assertEquals(RemoteError.Server(503), failure(fetch()))
    }

    @Test fun `400 date_out_of_range is a rejection`() {
        server.enqueue(body("""{"error":"bad date","code":"date_out_of_range","fields":{"date":"too far"}}""", 400))
        assertTrue(failure(fetch()) is RemoteError.Rejected)
    }

    @Test fun `malformed JSON, an HTML page, an empty object, a missing id or a wrong shape are invalid responses`() {
        for (text in listOf("{not json", "<html>captive portal</html>", "{}", """{"date":"2026-11-23","english_word":"x"}""", "[]", "null")) {
            server.enqueue(body(text))
            val error = failure(fetch())
            assertTrue("'$text' gave $error", error is RemoteError.InvalidResponse)
        }
    }

    @Test fun `an empty body with 200 is invalid`() {
        server.enqueue(MockResponse().setResponseCode(200))
        assertTrue(failure(fetch()) is RemoteError.InvalidResponse)
    }

    @Test fun `an answer for another date is invalid even though it is well formed`() {
        server.enqueue(body(word.replace("2026-11-23", "2026-11-22")))
        assertTrue(failure(fetch()) is RemoteError.InvalidResponse)
    }

    @Test fun `a server that never answers is a Timeout`() {
        server.enqueue(MockResponse().setSocketPolicy(SocketPolicy.NO_RESPONSE))
        assertEquals(RemoteError.Timeout, failure(fetch()))
    }

    @Test fun `no connection is Offline`() {
        server.shutdown()
        assertEquals(RemoteError.Offline, failure(fetch()))
    }
}
