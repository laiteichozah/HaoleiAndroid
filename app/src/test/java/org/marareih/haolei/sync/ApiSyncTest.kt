package org.marareih.haolei.sync

import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.marareih.haolei.data.local.DictionaryChanges
import org.marareih.haolei.data.local.DictionaryDatabase
import org.marareih.haolei.data.local.DictionaryWriter
import org.marareih.haolei.data.local.EntryPayload
import org.marareih.haolei.data.remote.DictionaryDelta
import org.marareih.haolei.data.remote.DictionarySnapshot
import org.marareih.haolei.data.remote.RemoteError
import org.marareih.haolei.data.remote.RemoteResult
import org.marareih.haolei.data.remote.ServerVersion
import org.marareih.haolei.testing.FakeClock
import org.marareih.haolei.testing.TestData.entry
import org.marareih.haolei.testing.TestData.meaning
import org.marareih.haolei.testing.TestData.newDb
import org.marareih.haolei.testing.TestData.payload

/**
 * How the sync engine uses the real API's features: the cheap version probe, the server's own change clock as the cursor,
 * `410 resync_required`, and rows that do not carry every detail of an entry.
 */
@RunWith(AndroidJUnit4::class)
class ApiSyncTest {
    private lateinit var db: DictionaryDatabase
    private lateinit var remote: FakeRemote
    private lateinit var clock: FakeClock
    private lateinit var engine: SyncEngine
    private val dao get() = db.dictionaryDao()

    @Before fun setUp() {
        db = newDb(); remote = FakeRemote(); clock = FakeClock()
        engine = SyncEngine(remote, DictionaryWriter(db), db.syncDao(), db.dictionaryDao(), FakeGate(), clock)
    }

    @After fun tearDown() { db.close() }

    private fun sync(force: Boolean = false) = runBlocking { engine.sync(SyncTrigger.SCHEDULED, force) }
    private fun state() = runBlocking { db.syncDao().get() }

    private fun seed(vararg payloads: EntryPayload, cursor: String? = "2026-03-01T00:00:00.000Z") = runBlocking {
        DictionaryWriter(db).apply(DictionaryChanges(payloads.toList())) { current, _ -> current.copy(cursor = cursor) }
    }

    private fun delta(vararg payloads: EntryPayload, removed: Set<Int> = emptySet(), clock: String? = null) =
        RemoteResult.Success(DictionaryDelta(payloads.toList(), removed, skipped = 0, dataUpdatedAt = clock))

    private fun snapshot(clock: String?, vararg payloads: EntryPayload) =
        RemoteResult.Success(DictionarySnapshot(version = 3, payloads = payloads.toList(), skipped = 0, dataUpdatedAt = clock))

    private val hello = payload(entry(1, "hello", "samaw", updated = "2026-03-01T00:00:00.000Z"), meaning(10, 1, "A greeting"))

    // ---- the version probe ----

    @Test fun `when the server's clock has not moved nothing is downloaded`() {
        seed(hello)
        remote.version = { RemoteResult.Success(ServerVersion("2026-03-01T00:00:00.000Z", 1)) }
        val outcome = sync() as SyncOutcome.Success
        assertEquals(SyncMode.DELTA, outcome.mode)
        assertEquals(0, outcome.changes)
        assertTrue(remote.deltaCursors.isEmpty())
        assertEquals(clock.now, state()!!.lastSuccessAt)
        assertNull(state()!!.lastError)
    }

    @Test fun `an older server clock is also up to date`() {
        seed(hello)
        remote.version = { RemoteResult.Success(ServerVersion("2026-02-01T00:00:00.000Z", 1)) }
        sync()
        assertTrue(remote.deltaCursors.isEmpty())
    }

    @Test fun `a newer server clock fetches the updates from our cursor`() {
        seed(hello)
        remote.version = { RemoteResult.Success(ServerVersion("2026-04-01T00:00:00.000Z", 2)) }
        remote.delta = { delta(payload(entry(2, "water", "ti", updated = "2026-04-01T00:00:00.000Z"))) }
        sync()
        assertEquals(listOf("2026-03-01T00:00:00.000Z"), remote.deltaCursors)
        assertEquals(2, runBlocking { dao.entryCount() })
    }

    @Test fun `a server that cannot answer the probe still gets asked for updates`() {
        seed(hello)
        remote.version = { RemoteResult.Failure(RemoteError.Rejected(404, null)) }
        remote.delta = { delta() }
        sync()
        assertEquals(1, remote.deltaCursors.size)
    }

    @Test fun `no connection fails once - the updates are not asked for as well`() {
        seed(hello)
        remote.version = { RemoteResult.Failure(RemoteError.Offline) }
        val outcome = sync()
        assertEquals(SyncOutcome.Failure("No internet connection.", retryable = true), outcome)
        assertTrue(remote.deltaCursors.isEmpty())
    }

    @Test fun `a server error on the probe is reported and retried later`() {
        seed(hello)
        remote.version = { RemoteResult.Failure(RemoteError.Server(500)) }
        val outcome = sync() as SyncOutcome.Failure
        assertTrue(outcome.retryable)
        assertTrue(outcome.message.contains("500"))
    }

    @Test fun `a forced full refresh does not stop at the probe`() {
        seed(hello)
        remote.version = { RemoteResult.Success(ServerVersion("2026-03-01T00:00:00.000Z", 1)) }
        remote.snapshot = { snapshot("2026-03-01T00:00:00.000Z", hello) }
        val outcome = sync(force = true) as SyncOutcome.Success
        assertEquals(SyncMode.SNAPSHOT, outcome.mode)
        assertEquals(0, remote.versionCalls)
    }

    // ---- 410 resync_required ----

    @Test fun `when the server says too much changed the dictionary is downloaded again`() {
        seed(hello)
        remote.version = { RemoteResult.Success(ServerVersion("2026-09-01T00:00:00.000Z", 2)) }
        remote.delta = { RemoteResult.Failure(RemoteError.ResyncRequired) }
        remote.snapshot = {
            snapshot(
                "2026-09-01T00:00:00.000Z",
                payload(entry(1, "hello", "samaw, chibai", updated = "2026-09-01T00:00:00.000Z"), meaning(10, 1, "A common greeting.")),
                payload(entry(2, "water", "ti", updated = "2026-08-01T00:00:00.000Z")),
            )
        }
        val outcome = sync() as SyncOutcome.Success
        assertEquals(SyncMode.SNAPSHOT, outcome.mode)
        assertEquals(1, remote.snapshotCalls.size)
        assertEquals(2, runBlocking { dao.entryCount() })
        assertEquals("samaw, chibai", runBlocking { dao.getEntry(1)!!.entry.maraWord })
    }

    // ---- the cursor is the server's clock ----

    @Test fun `after a delta the cursor is the server's clock when that is newer than the rows`() {
        seed(hello)
        remote.delta = { delta(payload(entry(2, "water", "ti", updated = "2026-04-01T00:00:00.000Z")), clock = "2026-05-01T00:00:00.000Z") }
        sync()
        assertEquals("2026-05-01T00:00:00.000Z", state()!!.cursor)
    }

    @Test fun `a delta with no changes still moves the cursor to the server's clock`() {
        seed(hello)
        remote.delta = { delta(clock = "2026-05-01T00:00:00.000Z") }
        sync()
        assertEquals("2026-05-01T00:00:00.000Z", state()!!.cursor)
    }

    @Test fun `the cursor never moves backwards on a delta`() {
        seed(hello, cursor = "2026-06-01T00:00:00.000Z")
        remote.delta = { delta(clock = "2026-05-01T00:00:00.000Z") }
        sync()
        assertEquals("2026-06-01T00:00:00.000Z", state()!!.cursor)
    }

    @Test fun `after a snapshot the cursor is the snapshot's clock - a rebuilt server may be behind the old cursor`() {
        seed(hello, cursor = "2030-01-01T00:00:00.000Z")
        remote.snapshot = { snapshot("2026-05-01T00:00:00.000Z", hello) }
        sync(force = true)
        assertEquals("2026-05-01T00:00:00.000Z", state()!!.cursor)
    }

    // ---- rows that do not carry every detail ----

    private val richHello = payload(
        entry(1, "hello", "samaw", updated = "2026-03-01T00:00:00.000Z").copy(
            pronunciation = "/həˈloʊ/", etymology = "Old English: hēl", grammar = "interjection", notes = "informal",
            alternativeSpellings = """["hallo"]""", relatedWords = """["hi"]""", wordType = "greeting",
        ),
        meaning(10, 1, "A greeting"),
    )

    @Test fun `an update row keeps the pronunciation and other details it cannot carry`() {
        seed(richHello)
        val row = EntryPayload(
            entry(1, "hello", "samaw, chibai", updated = "2026-04-01T00:00:00.000Z"),
            listOf(meaning(10, 1, "A common greeting.")),
            partial = true,
        )
        remote.delta = { delta(row) }
        sync()
        val e = runBlocking { dao.getEntry(1)!! }
        assertEquals("samaw, chibai", e.entry.maraWord) // what the row carries is replaced...
        assertEquals(listOf("A common greeting."), e.meanings.map { it.definition })
        assertEquals("/həˈloʊ/", e.entry.pronunciation) // ...what it cannot carry is kept
        assertEquals("Old English: hēl", e.entry.etymology)
        assertEquals("interjection", e.entry.grammar)
        assertEquals("informal", e.entry.notes)
        assertEquals("""["hallo"]""", e.entry.alternativeSpellings)
        assertEquals("""["hi"]""", e.entry.relatedWords)
        assertEquals("greeting", e.entry.wordType)
    }

    @Test fun `those entries are remembered so the next full download refreshes their details`() {
        seed(richHello)
        remote.delta = { delta(EntryPayload(entry(1, "hello", "samaw", updated = "2026-04-01T00:00:00.000Z"), emptyList(), partial = true)) }
        sync()
        assertEquals(1, state()!!.staleMeaningEntries)
        clock.advanceDays(8)
        remote.snapshot = { snapshot("2026-04-01T00:00:00.000Z", richHello) }
        val outcome = sync() as SyncOutcome.Success
        assertEquals(SyncMode.SNAPSHOT, outcome.mode)
        assertEquals(0, state()!!.staleMeaningEntries)
    }

    @Test fun `a new entry from an update row is simply added`() {
        seed(hello)
        remote.delta = { delta(EntryPayload(entry(2, "water", "ti", updated = "2026-04-01T00:00:00.000Z"), emptyList(), partial = true)) }
        sync()
        assertEquals(2, runBlocking { dao.entryCount() })
        assertEquals(0, state()!!.staleMeaningEntries) // nothing was kept or lost
    }

    @Test fun `a full download replaces the details too`() {
        seed(richHello)
        remote.snapshot = {
            snapshot(
                "2026-05-01T00:00:00.000Z",
                payload(entry(1, "hello", "samaw", updated = "2026-05-01T00:00:00.000Z").copy(pronunciation = "/hɛˈloʊ/"), meaning(10, 1, "A greeting")),
            )
        }
        sync(force = true)
        val e = runBlocking { dao.getEntry(1)!!.entry }
        assertEquals("/hɛˈloʊ/", e.pronunciation)
        assertNull(e.etymology) // the snapshot is complete, so what it does not say is gone on the server too
    }

    // ---- removals ----

    @Test fun `words that stopped being public are removed, and ids we never had are harmless`() {
        seed(hello, payload(entry(2, "water", "ti", updated = "2026-03-01T00:00:00.000Z")))
        remote.delta = { delta(removed = setOf(2, 999, 1000)) }
        sync()
        assertEquals(listOf(1), runBlocking { dao.allEntryIds() })
    }
}
