package org.marareih.haolei.sync

import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.SocketPolicy
import okio.Buffer
import okio.GzipSink
import okio.buffer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.marareih.haolei.core.network.DownloadCounter
import org.marareih.haolei.core.network.DownloadCountingInterceptor
import org.marareih.haolei.data.local.DictionaryDatabase
import org.marareih.haolei.data.local.DictionaryWriter
import org.marareih.haolei.data.remote.DictionarySnapshot
import org.marareih.haolei.data.remote.RemoteError
import org.marareih.haolei.data.remote.RemoteResult
import org.marareih.haolei.testing.FakeClock
import org.marareih.haolei.testing.TestData.entry
import org.marareih.haolei.testing.TestData.newDb
import org.marareih.haolei.testing.TestData.payload

/** What a sync costs in mobile data: counted on the wire, recorded per attempt, summed over time. */
@RunWith(AndroidJUnit4::class)
class SyncDataUsageTest {
    private lateinit var db: DictionaryDatabase
    private lateinit var remote: FakeRemote
    private lateinit var counter: DownloadCounter
    private lateinit var engine: SyncEngine

    @Before fun setUp() {
        db = newDb(); remote = FakeRemote(); counter = DownloadCounter()
        engine = SyncEngine(remote, DictionaryWriter(db), db.syncDao(), db.dictionaryDao(), FakeGate(), FakeClock(), counter)
    }

    @After fun tearDown() { db.close() }

    private fun sync() = runBlocking { engine.sync(SyncTrigger.MANUAL) }
    private fun state() = runBlocking { db.syncDao().get()!! }

    @Test fun `a sync records the bytes it downloaded`() {
        remote.snapshot = { counter.add(1_500); RemoteResult.Success(DictionarySnapshot(1, listOf(payload(entry(1, "a", "b"))), 0)) }
        sync()
        assertEquals(1_500L, state().lastDownloadBytes)
        assertEquals(1_500L, state().totalDownloadBytes)
    }

    @Test fun `totals add up across attempts and last shows the latest`() {
        remote.snapshot = { counter.add(1_000); RemoteResult.Success(DictionarySnapshot(1, listOf(payload(entry(1, "a", "b"))), 0)) }
        sync()
        remote.delta = { counter.add(200); RemoteResult.Success(org.marareih.haolei.data.remote.DictionaryDelta(emptyList(), emptySet(), 0)) }
        sync()
        assertEquals(200L, state().lastDownloadBytes)
        assertEquals(1_200L, state().totalDownloadBytes)
    }

    @Test fun `a failed attempt still counts what it received`() {
        remote.snapshot = { counter.add(700); RemoteResult.Failure(RemoteError.Offline) }
        sync()
        assertEquals(700L, state().lastDownloadBytes)
    }

    @Test fun `an attempt that downloads nothing keeps the previous figure`() {
        remote.snapshot = { counter.add(900); RemoteResult.Success(DictionarySnapshot(1, listOf(payload(entry(1, "a", "b"))), 0)) }
        sync()
        remote.delta = { RemoteResult.Failure(RemoteError.Offline) }
        sync()
        assertEquals(900L, state().lastDownloadBytes)
        assertEquals(900L, state().totalDownloadBytes)
    }
}

/** The counter that feeds the figures above, tested against a real HTTP server. */
class DownloadCountingInterceptorTest {
    private val server = MockWebServer()
    private val counter = DownloadCounter()
    private val client = OkHttpClient.Builder().addNetworkInterceptor(DownloadCountingInterceptor(counter)).build()

    @Before fun start() { server.start() }
    @After fun stop() { server.shutdown() }

    private fun get(path: String): String = client.newCall(Request.Builder().url(server.url(path)).build()).execute().use { it.body!!.string() }

    @Test fun `dictionary downloads are counted byte for byte`() {
        server.enqueue(MockResponse().setBody("x".repeat(5_000)))
        get("/api/updates?since=2026")
        assertEquals(5_000L, counter.total())
    }

    @Test fun `the snapshot file counts too, the small status calls do not`() {
        server.enqueue(MockResponse().setBody("y".repeat(300)))
        server.enqueue(MockResponse().setBody("v".repeat(120)))
        server.enqueue(MockResponse().setBody("i".repeat(200)))
        server.enqueue(MockResponse().setBody("z".repeat(800)))
        get("/api/health")
        get("/api/version")
        get("/api/snapshot")
        assertEquals(0L, counter.total())
        get("/api/snapshot/snapshot-v3.json.gz")
        assertEquals(800L, counter.total())
    }

    @Test fun `uploads are not counted as downloads`() {
        server.enqueue(MockResponse().setBody("{\"success\":true}"))
        client.newCall(Request.Builder().url(server.url("/api/updates")).post("data".toRequestBody()).build()).execute().close()
        assertEquals(0L, counter.total())
    }

    @Test fun `compressed responses are counted as sent over the wire`() {
        val original = "dictionary ".repeat(2_000)
        val gz = Buffer().also { sink -> GzipSink(sink).buffer().use { it.writeUtf8(original) } }
        val wireBytes = gz.size
        server.enqueue(MockResponse().addHeader("Content-Encoding", "gzip").setBody(gz))
        assertEquals(original, get("/api/snapshot/snapshot-v1.json.gz")) // the app still receives the full text
        assertEquals(wireBytes, counter.total())          // ...but the data plan was charged for the small one
        assertTrue(wireBytes < original.length)
    }

    @Test fun `an interrupted download counts only what arrived`() {
        server.enqueue(
            MockResponse().setBody("q".repeat(50_000)).setSocketPolicy(SocketPolicy.DISCONNECT_DURING_RESPONSE_BODY)
        )
        runCatching { get("/api/snapshot/snapshot-v1.json.gz") }
        assertTrue("counted ${counter.total()}", counter.total() in 1 until 50_000)
    }
}
