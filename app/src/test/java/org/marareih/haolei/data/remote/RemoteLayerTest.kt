package org.marareih.haolei.data.remote

import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.SocketPolicy
import okio.Buffer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.marareih.haolei.data.remote.dto.ApiMeaningDto
import org.marareih.haolei.data.remote.dto.UpdateRowDto
import org.marareih.haolei.data.remote.dto.UpdatesDto
import retrofit2.Retrofit
import retrofit2.converter.kotlinx.serialization.asConverterFactory
import java.io.ByteArrayOutputStream
import java.security.MessageDigest
import java.util.concurrent.TimeUnit
import java.util.zip.GZIPOutputStream

private const val LIVE_SNAPSHOT_SHA = "21725938a6375e2abf94bbab75c574d435d3d58dc9ec106a79ba6e9916072806"

internal fun resourceBytes(name: String): ByteArray =
    checkNotNull(RemoteResourceAnchor::class.java.classLoader.getResourceAsStream(name)) { "missing test resource $name" }.readBytes()

private object RemoteResourceAnchor

internal fun gzip(text: String): ByteArray = ByteArrayOutputStream().also { out -> GZIPOutputStream(out).use { it.write(text.toByteArray(Charsets.UTF_8)) } }.toByteArray()

internal fun sha256(bytes: ByteArray): String = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }

class ApiMappingTest {
    private fun sense(id: Int, definition: String?, pos: String? = "noun", examples: List<String> = emptyList(), syn: List<String> = emptyList(), ant: List<String> = emptyList(), mara: List<String> = emptyList()) =
        ApiMeaningDto(id, pos, definition, examples, syn, ant, mara)

    private fun row(id: Int = 1, en: String? = "water", mara: String? = "ti", updated: String? = "2026-07-11T15:14:33.594Z", pos: String? = "noun", meanings: List<ApiMeaningDto>? = null) =
        UpdateRowDto(id = id, englishWord = en, maraWord = mara, partOfSpeech = pos, updatedAt = updated, meanings = meanings)

    private fun page(vararg rows: UpdateRowDto, removed: List<Int>? = null) = ApiMapping.page(UpdatesDto(results = rows.toList(), removed = removed))

    @Test fun `a row becomes an entry with its senses, examples as JSON text, and is marked partial`() {
        val mapped = page(row(meanings = listOf(sense(3, "A clear liquid.", examples = listOf("Ti a dei.", "Ti  a  hâ"))))).upserts.single()
        assertEquals("water", mapped.entry.englishWord)
        assertEquals("ti", mapped.entry.maraWord)
        assertEquals("noun", mapped.entry.partOfSpeech)
        assertEquals("approved", mapped.entry.status)
        assertEquals("2026-07-11T15:14:33.594Z", mapped.entry.updatedAt)
        assertTrue(mapped.partial)
        val m = mapped.meanings!!.single()
        assertEquals(3, m.id)
        assertEquals(1, m.entryId)
        assertEquals("A clear liquid.", m.definition)
        assertEquals("""["Ti a dei.","Ti a hâ"]""", m.exampleSentence) // cleaned, one per sentence
    }

    @Test fun `synonyms and antonyms are stored once on the entry, not repeated on every sense`() {
        val mapped = page(
            row(meanings = listOf(sense(3, "first", syn = listOf("liquid", "fluid"), ant = listOf("ice")), sense(4, "second", pos = "verb", syn = listOf("liquid", "fluid"), ant = listOf("ice"))))
        ).upserts.single()
        assertEquals("""["liquid","fluid"]""", mapped.entry.synonyms)
        assertEquals("""["ice"]""", mapped.entry.antonyms)
        assertTrue(mapped.meanings!!.all { it.synonyms == null && it.antonyms == null })
    }

    @Test fun `the Mara words of each sense are stored on that sense, as JSON text in the server's order`() {
        val senses = page(
            row(meanings = listOf(
                sense(3, "elapsed", pos = "adjective", mara = listOf("syntheticp1", "syntheticp2", "syntheticp3")),
                sense(4, "of earlier time", pos = "adjective", mara = listOf("syntheticp4")),
                sense(5, "a sense the source gave no Mara word for", pos = "adjective"),
            ))
        ).upserts.single().meanings!!
        assertEquals("""["syntheticp1","syntheticp2","syntheticp3"]""", senses[0].maraWords)
        assertEquals("""["syntheticp4"]""", senses[1].maraWords)
        assertNull(senses[2].maraWords)
    }

    @Test fun `Mara words are cleaned like every other list - blanks and repeats dropped, accents composed`() {
        val sense = page(row(meanings = listOf(sense(3, "x", mara = listOf(" kha ", "", "kha", "tlâh", "tlâh2"))))).upserts.single().meanings!!.single()
        assertEquals("""["kha","tlâh","tlâh2"]""", sense.maraWords)
    }

    @Test fun `a sense is labelled with its part of speech only when the entry has several`() {
        val one = page(row(meanings = listOf(sense(3, "only")))).upserts.single().meanings!!.single()
        assertNull(one.category)
        val two = page(row(meanings = listOf(sense(3, "a", pos = "noun"), sense(4, "b", pos = "adjective")))).upserts.single().meanings!!
        assertEquals(listOf("noun", "adjective"), two.map { it.category })
    }

    @Test fun `a row without senses leaves the stored ones alone, an empty list clears them`() {
        assertNull(page(row(meanings = null)).upserts.single().meanings)
        assertEquals(emptyList<Any>(), page(row(meanings = emptyList())).upserts.single().meanings)
    }

    @Test fun `senses without a definition are dropped`() {
        val m = page(row(meanings = listOf(sense(3, "  "), sense(4, null), sense(5, "real")))).upserts.single().meanings!!
        assertEquals(listOf(5), m.map { it.id })
    }

    @Test fun `unusable rows are counted as skipped and never abort the page`() {
        val result = page(row(id = 1), row(id = 2, updated = null), row(id = 3, en = null, mara = null), row(id = -4), row(id = 5, en = "  ", mara = ""))
        assertEquals(listOf(1), result.upserts.map { it.entry.id })
        assertEquals(4, result.skipped)
    }

    @Test fun `removed ids are collected and nonsense ids ignored`() {
        assertEquals(setOf(3, 5), page(removed = listOf(3, 5, 5, 0, -1)).removed)
        assertEquals(emptySet<Int>(), page().removed)
    }

    @Test fun `Mara accents survive and decomposed accents are composed`() {
        val mapped = page(row(en = "good", mara = "tlâh, tlahpi")).upserts.single()
        assertEquals("tlâh, tlahpi", mapped.entry.maraWord)
    }

    @Test fun `list text drops blanks and repeats, and is null when empty`() {
        assertEquals("""["a","b"]""", ApiMapping.listText(listOf(" a ", "", "b", "a")))
        assertNull(ApiMapping.listText(emptyList()))
        assertNull(ApiMapping.listText(listOf(" ", "")))
    }

    @Test fun `the etymology becomes one readable line`() {
        assertEquals("From the old word.", ApiMapping.etymologyText("Old English", "wæter", "From the old word."))
        assertEquals("Old English: wæter", ApiMapping.etymologyText("Old English", "wæter", null))
        assertEquals("Old English", ApiMapping.etymologyText("Old English", null, " "))
        assertEquals("wæter", ApiMapping.etymologyText(null, "wæter", null))
        assertNull(ApiMapping.etymologyText(null, null, null))
    }
}

@RunWith(AndroidJUnit4::class)
class SnapshotReaderTest {
    private val live get() = resourceBytes("api/synthetic_snapshot_v2.json.gz")

    private fun read(bytes: ByteArray, sha: String = sha256(bytes)) = SnapshotReader.read(bytes.inputStream(), sha)

    @Test fun `the synthetic snapshot is read exactly`() {
        val s = read(live, LIVE_SNAPSHOT_SHA)
        assertEquals(2, s.version)
        assertEquals("2020-01-01T00:00:00.000Z", s.dataUpdatedAt)
        assertEquals(0, s.skipped)
        assertEquals((1..10).toList(), s.payloads.map { it.entry.id })
        val hello = s.payloads.first { it.entry.id == 1 }
        assertEquals("fixtureword1", hello.entry.englishWord)
        assertEquals("demoâ1", hello.entry.maraWord)
        assertEquals("noun", hello.entry.partOfSpeech)
        assertEquals(false, hello.partial) // a snapshot describes the whole entry
        assertEquals("Synthetic example definition 1 0.", hello.meanings!!.single().definition)
        assertEquals("""["Synthetic example sentence 1."]""", hello.meanings!!.single().exampleSentence)
        assertEquals("fixtureword10", s.payloads.first { it.entry.id == 10 }.entry.englishWord)
    }

    @Test fun `the synthetic snapshot of format 3 carries the Mara words of every sense`() {
        val s = read(resourceBytes("api/synthetic_snapshot_v11.json.gz"))
        assertEquals(11, s.version)
        assertEquals(12, s.payloads.size)
        val past = s.payloads.first { it.entry.englishWord == "fixturepast" }
        assertEquals(
            listOf("""["syntheticp1","syntheticp2","syntheticp3"]""", """["syntheticp4"]""", """["syntheticp5"]""", """["syntheticp6"]"""),
            past.meanings!!.map { it.maraWords },
        )
        val go = s.payloads.first { it.entry.id == 51 }
        assertEquals("""["synthetica"]""", go.meanings!![0].maraWords)
        assertEquals("""["synthetica","syntheticb","syntheticc","syntheticd"]""", go.meanings!![1].maraWords)
        // the maintainers' own first words have none: nothing is invented for them
        assertNull(s.payloads.first { it.entry.id == 1 }.meanings!!.single().maraWords)
    }

    @Test fun `a snapshot from before the field existed still reads, with no Mara words`() {
        val s = read(live, LIVE_SNAPSHOT_SHA)
        assertTrue(s.payloads.flatMap { it.meanings.orEmpty() }.all { it.maraWords == null })
    }

    @Test fun `Mara words that are null or not a list do not cost the sense its definition`() {
        val json = """{"version":1,"data_updated_at":"2026-01-01T00:00:00.000Z","entries":[
          {"id":1,"english_word":"a","mara_word":"b","updated_at":"2026-01-01T00:00:00.000Z","meanings":[
            {"id":10,"definition":"one","translations":null},
            {"id":11,"definition":"two","translations":"oops"},
            {"id":12,"definition":"three","translations":["x",null,7,"y"]}]}]}"""
        val senses = read(gzip(json)).payloads.single().meanings!!
        assertEquals(listOf("one", "two", "three"), senses.map { it.definition })
        assertNull(senses[0].maraWords)
        assertNull(senses[1].maraWords)
        assertEquals("""["x","7","y"]""", senses[2].maraWords) // a number is read as text, a null is skipped
    }

    @Test fun `a wrong checksum rejects the whole file`() {
        val e = runCatching { read(live, "0".repeat(64)) }.exceptionOrNull()
        assertTrue(e is IllegalArgumentException && e.message!!.contains("checksum"))
    }

    @Test fun `the checksum comparison ignores case and spaces`() {
        read(live, "  " + LIVE_SNAPSHOT_SHA.uppercase() + " ")
    }

    @Test fun `a file made of several gzip members reads as one stream`() {
        val first = gzip("""{"version":7,"data_updated_at":"2026-01-01T00:00:00.000Z","entries":[""")
        val second = gzip("""{"id":1,"english_word":"a","mara_word":"b","updated_at":"2026-01-01T00:00:00.000Z"},""")
        val third = gzip("""{"id":2,"english_word":"c","mara_word":"d","updated_at":"2026-01-02T00:00:00.000Z"}]}""")
        val joined = first + second + third
        val s = read(joined)
        assertEquals(7, s.version)
        assertEquals(listOf(1, 2), s.payloads.map { it.entry.id })
    }

    @Test fun `a truncated download is an error and never a partial dictionary`() {
        val cut = live.copyOf(live.size / 2)
        assertTrue(runCatching { read(cut) }.isFailure)
    }

    @Test fun `bytes that are not gzip are rejected`() {
        val e = runCatching { read("definitely not a gzip file".toByteArray()) }.exceptionOrNull()
        assertTrue(e is IllegalArgumentException)
    }

    @Test fun `valid gzip holding invalid JSON is rejected`() {
        assertTrue(runCatching { read(gzip("{ not json")) }.exceptionOrNull() is IllegalArgumentException)
    }

    @Test fun `JSON that is not a snapshot is rejected`() {
        assertTrue(runCatching { read(gzip("""{"version":1}""")) }.exceptionOrNull() is IllegalArgumentException)
        assertTrue(runCatching { read(gzip("""[1,2,3]""")) }.exceptionOrNull() is IllegalArgumentException)
    }

    @Test fun `unknown fields, nulls and odd types do not abort the file`() {
        val json = """{"version":"4","future":{"a":[1,2]},"data_updated_at":null,"entries":[
            {"id":"5","english_word":"x","mara_word":"y","updated_at":"2026-01-01T00:00:00.000Z","alternative_spellings":null,
             "meanings":"oops","categories":[1,2],"extra":{"deep":[{"er":1}]}},
            {"id":6,"english_word":"p","mara_word":"q","updated_at":"2026-01-01T00:00:00.000Z",
             "meanings":[{"id":60,"definition":"d","examples":null,"synonyms":["s"],"unknown":true},"junk",{"id":0,"definition":"no id"}]},
            "not an object",
            {"id":7,"english_word":"no time","mara_word":"x"}
        ]}"""
        val s = read(gzip(json))
        assertEquals(4, s.version)
        assertEquals(listOf(5, 6), s.payloads.map { it.entry.id })
        assertNull(s.payloads[0].meanings) // "oops" is not a list: the stored senses would be kept
        assertEquals(listOf(60), s.payloads[1].meanings!!.map { it.id })
        assertEquals("""["s"]""", s.payloads[1].entry.synonyms)
        assertEquals(2, s.skipped) // the string and the entry without a time
    }

    @Test fun `pronunciation, etymology, grammar, notes and spellings are carried`() {
        val json = """{"version":1,"data_updated_at":"2026-01-01T00:00:00.000Z","entries":[
          {"id":1,"english_word":"water","mara_word":"ti","part_of_speech":"noun",
           "pronunciation":{"ipa":"/ˈwɔːtə/","audio_url":"https://x/y.ogg","accent":"UK"},
           "alternative_spellings":["watr"],"etymology":{"origin_language":"Old English","origin_word":"wæter","description":null},
           "grammar":"countable","notes":"also a verb","updated_at":"2026-01-01T00:00:00.000Z","meanings":[]}]}"""
        val e = read(gzip(json)).payloads.single().entry
        assertEquals("/ˈwɔːtə/", e.pronunciation)
        assertEquals("""["watr"]""", e.alternativeSpellings)
        assertEquals("Old English: wæter", e.etymology)
        assertEquals("countable", e.grammar)
        assertEquals("also a verb", e.notes)
    }

    @Test fun `a few thousand entries read quickly`() {
        val body = (1..5_000).joinToString(",") { """{"id":$it,"english_word":"w$it","mara_word":"m$it","updated_at":"2026-01-01T00:00:00.000Z","meanings":[{"id":${it + 100_000},"definition":"d$it","examples":["e"],"synonyms":[],"antonyms":[]}],"categories":[]}""" }
        val bytes = gzip("""{"version":1,"data_updated_at":"2026-01-01T00:00:00.000Z","entries":[$body]}""")
        val start = System.nanoTime()
        val s = read(bytes)
        assertEquals(5_000, s.payloads.size)
        assertTrue("took ${(System.nanoTime() - start) / 1_000_000} ms", (System.nanoTime() - start) / 1_000_000 < 10_000)
    }
}

@RunWith(AndroidJUnit4::class)
class RetrofitDictionaryRemoteTest {
    private lateinit var server: MockWebServer
    private lateinit var remote: RetrofitDictionaryRemote
    private val token = "AbCdEfGhIjKlMnOpQrStUv-_12345678"

    private val json = Json { ignoreUnknownKeys = true; coerceInputValues = true; explicitNulls = false }

    @Before
    fun setUp() {
        server = MockWebServer().also { it.start() }
        val client = OkHttpClient.Builder().connectTimeout(2, TimeUnit.SECONDS).readTimeout(2, TimeUnit.SECONDS).build()
        val base = server.url("/")
        val retrofit = Retrofit.Builder()
            .baseUrl(base)
            .client(client)
            .addConverterFactory(json.asConverterFactory("application/json".toMediaType()))
            .build()
        remote = RetrofitDictionaryRemote(retrofit.create(DictionaryApiService::class.java), InstallIdSource { token }, base)
    }

    @After
    fun tearDown() {
        runCatching { server.shutdown() }
    }

    private fun body(text: String) = MockResponse().setHeader("Content-Type", "application/json; charset=utf-8").setBody(text)
    private fun failure(result: RemoteResult<*>): RemoteError = (result as RemoteResult.Failure).error
    private fun <T> success(result: RemoteResult<T>): T = (result as RemoteResult.Success).value

    private fun snapshotInfo(sha: String = LIVE_SNAPSHOT_SHA, url: String = server.url("/api/snapshot/snapshot-v2.json.gz").toString(), entries: Int = 10) =
        """{"version":2,"data_updated_at":"2020-01-01T00:00:00.000Z","entries":$entries,"bytes":454,"sha256":"$sha","url":"$url"}"""

    private fun gzBody(bytes: ByteArray) = MockResponse().setHeader("Content-Type", "application/gzip").setBody(Buffer().write(bytes))

    // ---- version / health ----

    @Test fun `the version probe is read and sends no install id`() = runTest {
        server.enqueue(body("""{"api_version":1,"data_updated_at":"2020-01-01T00:00:00.000Z","approved_entries":10}"""))
        val v = success(remote.serverVersion())
        assertEquals("2020-01-01T00:00:00.000Z", v.dataUpdatedAt)
        assertEquals(10, v.approvedEntries)
        val req = server.takeRequest()
        assertEquals("/api/version", req.path)
        assertNull(req.getHeader("X-Install-Id"))
    }

    @Test fun `health reports success only for status ok`() = runTest {
        server.enqueue(body("""{"status":"ok","timestamp":"2026-11-13T08:33:23.202Z"}"""))
        assertTrue(remote.health() is RemoteResult.Success)
        server.enqueue(body("""{"status":"degraded"}"""))
        assertTrue(failure(remote.health()) is RemoteError.InvalidResponse)
        assertEquals("/api/health", server.takeRequest().path)
    }

    // ---- snapshot ----

    @Test fun `the snapshot is described, downloaded, checked and mapped`() = runTest {
        server.enqueue(body(snapshotInfo()))
        server.enqueue(gzBody(resourceBytes("api/synthetic_snapshot_v2.json.gz")))
        val s = success(remote.fetchSnapshot())
        assertEquals(2, s.version)
        assertEquals("2020-01-01T00:00:00.000Z", s.dataUpdatedAt)
        assertEquals(10, s.payloads.size)
        assertEquals(0, s.skipped)
        val info = server.takeRequest()
        val file = server.takeRequest()
        assertEquals("/api/snapshot", info.path)
        assertEquals("/api/snapshot/snapshot-v2.json.gz", file.path)
        assertNull(info.getHeader("X-Install-Id"))
        assertNull(file.getHeader("X-Install-Id")) // never sent to the endpoints that serve the dictionary
    }

    @Test fun `a file that fails its checksum is rejected and nothing is returned`() = runTest {
        server.enqueue(body(snapshotInfo(sha = "f".repeat(64))))
        server.enqueue(gzBody(resourceBytes("api/synthetic_snapshot_v2.json.gz")))
        val error = failure(remote.fetchSnapshot())
        assertTrue(error is RemoteError.InvalidResponse)
        assertFalse(error.retryable)
    }

    @Test fun `a snapshot address on another host is never followed`() = runTest {
        server.enqueue(body(snapshotInfo(url = "https://evil.example/api/snapshot/snapshot-v2.json.gz")))
        assertTrue(failure(remote.fetchSnapshot()) is RemoteError.InvalidResponse)
        assertEquals(1, server.requestCount) // only the description was fetched
    }

    @Test fun `a snapshot without a checksum is not trusted`() = runTest {
        server.enqueue(body(snapshotInfo(sha = "")))
        assertTrue(failure(remote.fetchSnapshot()) is RemoteError.InvalidResponse)
        assertEquals(1, server.requestCount)
    }

    @Test fun `a file holding a different number of entries than advertised is marked incomplete`() = runTest {
        server.enqueue(body(snapshotInfo(entries = 11)))
        server.enqueue(gzBody(resourceBytes("api/synthetic_snapshot_v2.json.gz")))
        assertEquals(1, success(remote.fetchSnapshot()).skipped) // so the engine will not delete anything because of it
    }

    @Test fun `when no snapshot is built yet everything is read from the updates feed instead`() = runTest {
        server.enqueue(body("""{"error":"No snapshot yet","code":"snapshot_not_ready"}""").setResponseCode(404))
        server.enqueue(
            body(
                """{"since":"1970-01-01T00:00:00.000Z","count":1,"results":[{"id":1,"english_word":"hello","mara_word":"samaw","part_of_speech":"interjection",
                "updated_at":"2020-01-01T00:00:00.000Z","meanings":[{"id":133,"definition":"A common greeting.","examples":[],"synonyms":[],"antonyms":[]}]}],
                "hasMore":false,"next_cursor":"abc","data_updated_at":"2020-01-01T00:00:00.000Z","removed":[2]}"""
            )
        )
        val s = success(remote.fetchSnapshot())
        assertEquals(listOf(1), s.payloads.map { it.entry.id })
        assertEquals("2020-01-01T00:00:00.000Z", s.dataUpdatedAt)
        server.takeRequest()
        val updates = server.takeRequest().requestUrl!!
        assertEquals("/api/updates", updates.encodedPath)
        assertEquals("1970-01-01T00:00:00.000Z", updates.queryParameter("since"))
    }

    @Test fun `a server that cannot serve snapshots (503) also falls back to the feed`() = runTest {
        server.enqueue(body("""{"error":"R2 not bound","code":"snapshot_unavailable"}""").setResponseCode(503))
        server.enqueue(body("""{"since":"x","count":0,"results":[],"hasMore":false,"next_cursor":null,"data_updated_at":"2026-01-01T00:00:00.000Z"}"""))
        assertTrue(remote.fetchSnapshot() is RemoteResult.Success)
    }

    @Test fun `a server error on the snapshot description is a retryable failure, not a reason to fall back`() = runTest {
        server.enqueue(body("""{"error":"boom"}""").setResponseCode(500))
        assertEquals(RemoteError.Server(500), failure(remote.fetchSnapshot()))
        assertEquals(1, server.requestCount)
    }

    // ---- updates ----

    private fun page(rows: String, hasMore: Boolean, next: String?, clock: String = "2020-01-01T00:00:00.000Z", removed: String = "") =
        """{"since":"s","count":1,"results":[$rows],"hasMore":$hasMore,"next_cursor":${next?.let { "\"$it\"" }},"data_updated_at":"$clock"$removed}"""

    private fun row(id: Int, updated: String = "2026-07-11T15:14:33.594Z") =
        """{"id":$id,"english_word":"w$id","mara_word":"m$id","updated_at":"$updated","meanings":[{"id":${id + 1000},"definition":"d$id","examples":[],"synonyms":[],"antonyms":[]}]}"""

    @Test fun `the first page asks for the senses and the removed words, later pages continue by cursor`() = runTest {
        server.enqueue(body(page(row(1), hasMore = true, next = "C1", clock = "2026-11-13T05:00:00.000Z", removed = ""","removed":[7,8]""")))
        server.enqueue(body(page(row(2), hasMore = true, next = "C2", clock = "2026-11-13T06:00:00.000Z")))
        server.enqueue(body(page(row(3), hasMore = false, next = "C3", clock = "2026-11-13T07:00:00.000Z")))
        val d = success(remote.fetchUpdates("2026-07-01T00:00:00.000Z"))

        assertEquals(listOf(1, 2, 3), d.upserts.map { it.entry.id })
        assertEquals(setOf(7, 8), d.deletedIds)
        assertEquals("2026-11-13T05:00:00.000Z", d.dataUpdatedAt) // the clock at the FIRST page: later edits are sent next time

        val first = server.takeRequest().requestUrl!!
        assertEquals("2026-07-01T00:00:00.000Z", first.queryParameter("since"))
        assertNull(first.queryParameter("cursor"))
        assertEquals("200", first.queryParameter("limit"))
        assertEquals("meanings", first.queryParameter("include"))
        assertEquals("1", first.queryParameter("include_removed"))

        val second = server.takeRequest().requestUrl!!
        assertEquals("C1", second.queryParameter("cursor"))
        assertNull(second.queryParameter("since"))
        assertNull(second.queryParameter("include_removed")) // removals come with the first page only
        assertEquals("meanings", second.queryParameter("include"))
        assertEquals("C2", server.takeRequest().requestUrl!!.queryParameter("cursor"))
    }

    @Test fun `no request in an update run carries the install id`() = runTest {
        server.enqueue(body(page(row(1), hasMore = true, next = "C1")))
        server.enqueue(body(page(row(2), hasMore = false, next = "C2")))
        remote.fetchUpdates("2026-07-01T00:00:00.000Z")
        repeat(2) { assertNull(server.takeRequest().getHeader("X-Install-Id")) }
    }

    @Test fun `an empty feed is a valid answer`() = runTest {
        server.enqueue(body(page("", hasMore = false, next = null)))
        val d = success(remote.fetchUpdates("2026-07-01T00:00:00.000Z"))
        assertTrue(d.upserts.isEmpty())
        assertTrue(d.deletedIds.isEmpty())
    }

    @Test fun `410 resync_required is its own kind of failure`() = runTest {
        server.enqueue(body("""{"error":"Too much changed","code":"resync_required"}""").setResponseCode(410))
        assertEquals(RemoteError.ResyncRequired, failure(remote.fetchUpdates("2020-01-01T00:00:00.000Z")))
    }

    @Test fun `a 410 without that code is just a rejection`() = runTest {
        server.enqueue(body("""{"error":"Gone","code":"gone"}""").setResponseCode(410))
        assertEquals(RemoteError.Rejected(410, "Gone"), failure(remote.fetchUpdates("x")))
    }

    @Test fun `a validation error carries the server's explanation`() = runTest {
        server.enqueue(body("""{"error":"Invalid since","code":"invalid_since","fields":{"since":"must be an ISO 8601 timestamp"}}""").setResponseCode(400))
        val e = failure(remote.fetchUpdates("nonsense")) as RemoteError.Rejected
        assertEquals(400, e.code)
        assertEquals("since must be an ISO 8601 timestamp", e.detail)
        assertFalse(e.retryable)
    }

    @Test fun `a server that repeats a cursor cannot trap the app in a loop`() = runTest {
        server.enqueue(body(page(row(1), hasMore = true, next = "SAME")))
        server.enqueue(body(page(row(2), hasMore = true, next = "SAME")))
        assertTrue(failure(remote.fetchUpdates("x")) is RemoteError.InvalidResponse)
    }

    @Test fun `http 500 is a retryable server error`() = runTest {
        server.enqueue(body("""{"error":"Internal server error"}""").setResponseCode(500))
        val error = failure(remote.fetchUpdates("x"))
        assertEquals(RemoteError.Server(500), error)
        assertTrue(error.retryable)
    }

    @Test fun `http 429 keeps the retry-after hint`() = runTest {
        server.enqueue(MockResponse().setResponseCode(429).setHeader("Retry-After", "120").setBody("""{"error":"slow down","code":"rate_limited"}"""))
        assertEquals(RemoteError.RateLimited(120), failure(remote.fetchUpdates("x")))
    }

    @Test fun `malformed json is an invalid response not a crash`() = runTest {
        server.enqueue(body("{ this is not json"))
        assertTrue(failure(remote.fetchUpdates("x")) is RemoteError.InvalidResponse)
    }

    @Test fun `an html error page from a proxy is handled`() = runTest {
        server.enqueue(MockResponse().setResponseCode(502).setHeader("Content-Type", "text/html").setBody("<html>Bad gateway</html>"))
        assertEquals(RemoteError.Server(502), failure(remote.fetchUpdates("x")))
        server.enqueue(MockResponse().setResponseCode(404).setHeader("Content-Type", "text/html").setBody("<html>nope</html>"))
        assertTrue(failure(remote.fetchUpdates("x")) is RemoteError.Rejected)
    }

    @Test fun `no connection is offline`() = runTest {
        server.shutdown()
        assertEquals(RemoteError.Offline, failure(remote.fetchUpdates("x")))
    }

    @Test fun `a stalled server is a timeout or offline, never an exception`() = runTest {
        server.enqueue(MockResponse().setSocketPolicy(SocketPolicy.NO_RESPONSE))
        val error = failure(remote.fetchUpdates("x"))
        assertTrue(error == RemoteError.Timeout || error == RemoteError.Offline)
        assertTrue(error.retryable)
    }

    // ---- suggestions ----

    @Test fun `a suggestion is posted with the install id in the header and the word being improved`() = runTest {
        server.enqueue(body("""{"success":true,"id":42,"status":"new"}""").setResponseCode(201))
        assertTrue(remote.submitSuggestion(SuggestionSubmission("water", "ti", "A clear liquid.", "Ti a dei.")) is RemoteResult.Success)
        val sent = server.takeRequest()
        assertEquals("POST", sent.method)
        assertEquals("/api/app/suggestions", sent.path)
        assertEquals(token, sent.getHeader("X-Install-Id"))
        val payload = json.parseToJsonElement(sent.body.readUtf8()).toString()
        assertTrue(payload, payload.contains(""""source_word":"water""""))
        assertTrue(payload, payload.contains(""""source_lang":"en""""))
        assertTrue(payload, payload.contains(""""suggested_definition":"A clear liquid.""""))
        assertTrue(payload, payload.contains(""""english_word":"water""""))
        assertTrue(payload, payload.contains(""""mara_word":"ti""""))
        assertTrue(payload, payload.contains(""""suggested_example":"Ti a dei.""""))
        assertFalse(payload.contains("install"))
    }

    @Test fun `with no English word the Mara word is the source`() = runTest {
        server.enqueue(body("""{"success":true,"id":1,"status":"new"}""").setResponseCode(201))
        remote.submitSuggestion(SuggestionSubmission("", "tlâh", "good", null))
        val payload = server.takeRequest().body.readUtf8()
        assertTrue(payload, payload.contains(""""source_word":"tlâh""""))
        assertTrue(payload, payload.contains(""""source_lang":"mrh""""))
        assertFalse(payload.contains("english_word"))
        assertFalse(payload.contains("suggested_example"))
    }

    @Test fun `a refused suggestion reports which fields were wrong`() = runTest {
        server.enqueue(body("""{"error":"Validation failed","code":"validation_failed","fields":{"mara_word":"is too long"}}""").setResponseCode(400))
        val e = failure(remote.submitSuggestion(SuggestionSubmission("a", "b", "c", null))) as RemoteError.Rejected
        assertEquals(400, e.code)
        assertEquals("mara_word is too long", e.detail)
        assertFalse(e.retryable)
    }

    @Test fun `too many suggestions is a retryable rate limit`() = runTest {
        server.enqueue(MockResponse().setResponseCode(429).setHeader("Retry-After", "600").setBody("""{"error":"x","code":"rate_limited"}"""))
        val e = failure(remote.submitSuggestion(SuggestionSubmission("a", "b", "c", null)))
        assertEquals(RemoteError.RateLimited(600), e)
        assertTrue(e.retryable)
    }

    @Test fun `a success flag of false is not a success`() = runTest {
        server.enqueue(body("""{"success":false}"""))
        assertTrue(remote.submitSuggestion(SuggestionSubmission("a", "b", "c", null)) is RemoteResult.Failure)
    }
}

@RunWith(AndroidJUnit4::class)
class InstallIdTest {
    private val context get() = org.marareih.haolei.testing.TestData.context()
    private val file get() = java.io.File(context.noBackupFilesDir, "install_id")

    @Before fun clean() { file.delete() }
    @After fun cleanUp() { file.delete() }

    @Test fun `a token has the format the API requires`() {
        val id = InstallId(context).get()
        assertTrue(id, InstallId.isValid(id))
        assertEquals(32, id.length)
    }

    @Test fun `it is made once and kept across restarts`() {
        val first = InstallId(context).get()
        assertEquals(first, InstallId(context).get()) // a new object after "a restart" reads it back
        assertEquals(first, file.readText().trim())
    }

    @Test fun `it lives in the no-backup area, so it is never copied to another phone`() {
        InstallId(context).get()
        assertTrue(file.absolutePath.contains(context.noBackupFilesDir.absolutePath))
        // ...and nowhere inside the preferences that backups do carry
        assertFalse(java.io.File(context.dataDir, "datastore").walkTopDown().any { it.isFile && it.readBytes().toString(Charsets.ISO_8859_1).contains(file.readText().trim()) })
    }

    @Test fun `a damaged file is replaced by a fresh valid token`() {
        file.writeText("not a valid token!!")
        val id = InstallId(context).get()
        assertTrue(InstallId.isValid(id))
        assertEquals(id, file.readText().trim())
    }

    @Test fun `every installation gets a different token`() {
        val ids = (1..50).map { InstallId.generate() }.toSet()
        assertEquals(50, ids.size)
        assertTrue(ids.all(InstallId::isValid))
    }

    @Test fun `the accepted format is exactly 22 to 64 url-safe characters`() {
        assertFalse(InstallId.isValid("a".repeat(21)))
        assertTrue(InstallId.isValid("a".repeat(22)))
        assertTrue(InstallId.isValid("A1-_".repeat(16)))
        assertFalse(InstallId.isValid("a".repeat(65)))
        assertFalse(InstallId.isValid("a".repeat(21) + "!"))
        assertFalse(InstallId.isValid("a".repeat(21) + " "))
        assertFalse(InstallId.isValid("é".repeat(30)))
    }
}
