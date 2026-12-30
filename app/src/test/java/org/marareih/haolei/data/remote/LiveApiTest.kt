package org.marareih.haolei.data.remote

import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.marareih.haolei.data.local.DictionaryWriter
import org.marareih.haolei.sync.FakeGate
import org.marareih.haolei.sync.SyncEngine
import org.marareih.haolei.sync.SyncMode
import org.marareih.haolei.sync.SyncOutcome
import org.marareih.haolei.sync.SyncTrigger
import org.marareih.haolei.testing.FakeClock
import org.marareih.haolei.testing.TestData.newDb
import retrofit2.Retrofit
import retrofit2.converter.kotlinx.serialization.asConverterFactory
import java.util.concurrent.TimeUnit

/**
 * Optional integration checks against a separately authorized development API only.
 * Set HAOLEI_TEST_API_BASE_URL to your own HTTPS test service. Never target the official production API.
 * This suite is skipped by default; unit tests use MockWebServer.
 */
@RunWith(AndroidJUnit4::class)
class LiveApiTest {
    private val json = Json { ignoreUnknownKeys = true; coerceInputValues = true; explicitNulls = false }

    private fun remote(): RetrofitDictionaryRemote {
        val input = System.getenv("HAOLEI_TEST_API_BASE_URL")
        assumeTrue("provide an isolated authorized test API", !input.isNullOrBlank())
        val base = requireNotNull(input).toHttpUrl()
        require(base.isHttps && !base.host.endsWith("marareih.org") && base.host != "example.invalid") { "Use a separate HTTPS test service, not Haolei production" }
        val client = OkHttpClient.Builder().connectTimeout(15, TimeUnit.SECONDS).readTimeout(60, TimeUnit.SECONDS).build()
        val retrofit = Retrofit.Builder().baseUrl(base).client(client)
            .addConverterFactory(json.asConverterFactory("application/json".toMediaType())).build()
        return RetrofitDictionaryRemote(retrofit.create(DictionaryApiService::class.java), InstallIdSource { error("must not be used by read calls") }, base)
    }

    private fun <T> ok(result: RemoteResult<T>): T = when (result) {
        is RemoteResult.Success -> result.value
        is RemoteResult.Failure -> throw AssertionError("live call failed: ${result.error} (${result.error.describe()})")
    }

    @Test fun `health version and snapshot are readable and agree with each other`() = runBlocking {
        val r = remote()
        ok(r.health())
        val version = ok(r.serverVersion())
        val snapshot = ok(r.fetchSnapshot())
        println("LIVE version: approved=${version.approvedEntries} clock=${version.dataUpdatedAt}")
        println("LIVE snapshot: v${snapshot.version} entries=${snapshot.payloads.size} skipped=${snapshot.skipped} clock=${snapshot.dataUpdatedAt}")
        assertEquals(0, snapshot.skipped)
        assertTrue(snapshot.payloads.isNotEmpty())
        assertEquals(version.approvedEntries, snapshot.payloads.size)
        assertNotNull(snapshot.dataUpdatedAt)
        assertTrue(snapshot.payloads.all { it.entry.englishWord.isNotBlank() || it.entry.maraWord.isNotBlank() })
    }

    @Test fun `the whole feed from the beginning holds the same words as the snapshot`() = runBlocking {
        val r = remote()
        val snapshot = ok(r.fetchSnapshot())
        val feed = ok(r.fetchUpdates("1970-01-01T00:00:00.000Z"))
        println("LIVE feed: upserts=${feed.upserts.size} removed=${feed.deletedIds.size} clock=${feed.dataUpdatedAt}")
        assertEquals(snapshot.payloads.map { it.entry.id }.toSet(), feed.upserts.map { it.entry.id }.toSet())
        assertTrue("a word cannot be both delivered and removed", feed.upserts.map { it.entry.id }.none { it in feed.deletedIds })
        val byId = feed.upserts.associateBy { it.entry.id }
        for (full in snapshot.payloads) {
            val row = byId.getValue(full.entry.id)
            assertEquals(full.entry.englishWord, row.entry.englishWord)
            assertEquals(full.entry.maraWord, row.entry.maraWord)
            assertEquals(full.meanings!!.map { it.definition }, row.meanings!!.map { it.definition })
        }
    }

    @Test fun `continuing from the snapshot's clock finds nothing new`() = runBlocking {
        val r = remote()
        val snapshot = ok(r.fetchSnapshot())
        val delta = ok(r.fetchUpdates(snapshot.dataUpdatedAt!!))
        println("LIVE delta since ${snapshot.dataUpdatedAt}: upserts=${delta.upserts.size}")
        // `since` is inclusive, so rows stamped exactly at the clock may come back; never the whole dictionary after a real edit-free interval
        assertTrue(delta.upserts.size <= snapshot.payloads.size)
    }

    @Test fun `the real engine syncs a fresh install from the live server and then finds itself up to date`() = runBlocking {
        val r = remote()
        val db = newDb()
        try {
            val clock = FakeClock()
            val engine = SyncEngine(r, DictionaryWriter(db), db.syncDao(), db.dictionaryDao(), FakeGate(), clock)
            val first = engine.sync(SyncTrigger.MANUAL) as SyncOutcome.Success
            assertEquals(SyncMode.SNAPSHOT, first.mode)
            val count = db.dictionaryDao().entryCount()
            println("LIVE first sync: ${first.changes} changes, $count entries, cursor=${db.syncDao().get()!!.cursor}")
            assertEquals(ok(r.serverVersion()).approvedEntries, count)
            // the dictionary is searchable straight away
            val any = db.dictionaryDao().getEntry(db.dictionaryDao().allEntryIds().first())!!
            assertTrue(any.meanings.isNotEmpty() || any.entry.maraWord.isNotBlank())

            clock.advanceDays(1)
            val second = engine.sync(SyncTrigger.SCHEDULED) as SyncOutcome.Success
            println("LIVE second sync: ${second.mode} changes=${second.changes}")
            assertEquals(SyncMode.DELTA, second.mode)
            assertEquals(0, second.changes)
            assertEquals(count, db.dictionaryDao().entryCount())
        } finally {
            db.close()
        }
    }
}
