package org.marareih.haolei.sync

import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.marareih.haolei.data.local.DictionaryDatabase
import org.marareih.haolei.data.local.DictionaryGate
import org.marareih.haolei.data.local.DictionaryInitState
import org.marareih.haolei.data.local.DictionaryWriter
import org.marareih.haolei.data.local.EntryPayload
import org.marareih.haolei.data.local.SyncState
import org.marareih.haolei.data.model.CreditsList
import org.marareih.haolei.data.remote.DictionaryDelta
import org.marareih.haolei.data.remote.DictionaryRemote
import org.marareih.haolei.data.remote.DictionarySnapshot
import org.marareih.haolei.data.remote.RemoteError
import org.marareih.haolei.data.remote.ServerVersion
import org.marareih.haolei.data.remote.RemoteResult
import org.marareih.haolei.data.remote.SuggestionSubmission
import org.marareih.haolei.data.remote.WordOfTheDayFetch
import java.time.LocalDate
import org.marareih.haolei.testing.FakeClock
import org.marareih.haolei.testing.TestData.entry
import org.marareih.haolei.testing.TestData.meaning
import org.marareih.haolei.testing.TestData.newDb
import org.marareih.haolei.testing.TestData.payload
import org.marareih.haolei.testing.TestData.payloadWithoutMeanings
import kotlin.coroutines.cancellation.CancellationException

class FakeGate(var ready: Boolean = true) : DictionaryGate {
    override val state: StateFlow<DictionaryInitState> = MutableStateFlow(DictionaryInitState.Ready())
    override suspend fun awaitReady() = ready
}

class FakeRemote : DictionaryRemote {
    var snapshot: () -> RemoteResult<DictionarySnapshot> = { RemoteResult.Failure(RemoteError.Offline) }
    var delta: (String) -> RemoteResult<DictionaryDelta> = { RemoteResult.Failure(RemoteError.Offline) }
    /** The cheap "did anything change?" probe. By default the server cannot answer it, so every sync goes on to fetch. */
    var version: () -> RemoteResult<ServerVersion> = { RemoteResult.Failure(RemoteError.Rejected(404, null)) }
    var versionCalls = 0
    var suggestion: () -> RemoteResult<Unit> = { RemoteResult.Success(Unit) }
    /** The About screen's list. By default the server cannot be reached. */
    var credits: () -> RemoteResult<CreditsList> = { RemoteResult.Failure(RemoteError.Offline) }
    var creditCalls = 0
    /** The word of the day. By default the server cannot be reached. */
    var wordOfTheDay: (LocalDate, String?) -> RemoteResult<WordOfTheDayFetch> = { _, _ -> RemoteResult.Failure(RemoteError.Offline) }
    /** Every request for the word of the day: the UTC date asked for and the `If-None-Match` sent (null = none). */
    val wordOfTheDayCalls = mutableListOf<Pair<LocalDate, String?>>()
    val snapshotCalls = mutableListOf<Unit>()
    val deltaCursors = mutableListOf<String>()
    val suggestions = mutableListOf<SuggestionSubmission>()
    var onFetch: (suspend () -> Unit)? = null

    override suspend fun health() = RemoteResult.Success(Unit)
    override suspend fun serverVersion(): RemoteResult<ServerVersion> {
        versionCalls++
        return version()
    }
    override suspend fun fetchSnapshot(): RemoteResult<DictionarySnapshot> {
        snapshotCalls += Unit
        onFetch?.invoke()
        return snapshot()
    }
    override suspend fun fetchUpdates(sinceCursor: String): RemoteResult<DictionaryDelta> {
        deltaCursors += sinceCursor
        onFetch?.invoke()
        return delta(sinceCursor)
    }
    override suspend fun fetchCredits(): RemoteResult<CreditsList> {
        creditCalls++
        return credits()
    }
    override suspend fun fetchWordOfTheDay(date: LocalDate, knownEtag: String?): RemoteResult<WordOfTheDayFetch> {
        wordOfTheDayCalls += date to knownEtag
        return wordOfTheDay(date, knownEtag)
    }
    override suspend fun submitSuggestion(suggestion: SuggestionSubmission): RemoteResult<Unit> {
        suggestions += suggestion
        return this.suggestion()
    }
}

@RunWith(AndroidJUnit4::class)
class SyncEngineTest {
    private lateinit var db: DictionaryDatabase
    private lateinit var remote: FakeRemote
    private lateinit var gate: FakeGate
    private lateinit var clock: FakeClock
    private lateinit var engine: SyncEngine
    private val dao get() = db.dictionaryDao()

    @Before fun setUp() {
        db = newDb(); remote = FakeRemote(); gate = FakeGate(); clock = FakeClock()
        engine = SyncEngine(remote, DictionaryWriter(db), db.syncDao(), db.dictionaryDao(), gate, clock)
    }

    @After fun tearDown() { db.close() }

    private fun snapshotOf(version: Int, vararg payloads: EntryPayload, skipped: Int = 0) = RemoteResult.Success(DictionarySnapshot(version, payloads.toList(), skipped))
    private fun deltaOf(vararg payloads: EntryPayload, deleted: Set<Int> = emptySet(), skipped: Int = 0) = RemoteResult.Success(DictionaryDelta(payloads.toList(), deleted, skipped))
    private fun sync(trigger: SyncTrigger = SyncTrigger.SCHEDULED, force: Boolean = false) = runBlocking { engine.sync(trigger, force) }
    private fun state() = runBlocking { db.syncDao().get() }
    private fun definitions(id: Int) = runBlocking { dao.getEntry(id)?.meanings.orEmpty().map { it.definition } }

    private fun seed(vararg payloads: EntryPayload, cursor: String? = "2026-01-01T00:00:00.000Z") = runBlocking {
        DictionaryWriter(db).apply(org.marareih.haolei.data.local.DictionaryChanges(payloads.toList())) { current, _ -> current.copy(cursor = cursor) }
    }

    // ---- scenario 1/2: fresh install without / with internet ----

    @Test fun `fresh install offline - nothing breaks, the local dictionary stays usable`() {
        seed(payload(entry(1, "hello", "samaw"), meaning(10, 1, "A greeting")), cursor = null)
        val outcome = sync()
        assertEquals(SyncOutcome.Failure("No internet connection.", retryable = true), outcome)
        assertEquals(1, runBlocking { dao.entryCount() })
        assertEquals(listOf("A greeting"), definitions(1))
        assertEquals("No internet connection.", state()!!.lastError)
        assertEquals(0L, state()!!.lastSuccessAt)
    }

    @Test fun `fresh install online - the first sync downloads a full snapshot`() {
        remote.snapshot = { snapshotOf(5, payload(entry(1, "hello", "samaw", updated = "2026-02-01T00:00:00.000Z"), meaning(10, 1, "A greeting")), payload(entry(2, "water", "ti", updated = "2026-03-01T00:00:00.000Z"))) }
        val outcome = sync(SyncTrigger.MANUAL) as SyncOutcome.Success
        assertEquals(SyncMode.SNAPSHOT, outcome.mode)
        assertEquals(2, outcome.changes)
        val s = state()!!
        assertEquals("2026-03-01T00:00:00.000Z", s.cursor)         // the SERVER's newest timestamp, not the phone's clock
        assertEquals(5, s.dictionaryVersion)
        assertEquals(clock.now, s.lastFullSyncAt)
        assertEquals(clock.now, s.lastSuccessAt)
        assertNull(s.lastError)
    }

    @Test fun `a bundled partial dataset has no cursor, so the first sync is a snapshot not a delta`() {
        seed(payload(entry(1, "hello", "samaw")), cursor = null)
        remote.snapshot = { snapshotOf(1, payload(entry(1, "hello", "samaw")), payload(entry(2, "water", "ti"))) }
        sync()
        assertEquals(1, remote.snapshotCalls.size)
        assertTrue(remote.deltaCursors.isEmpty())
        assertEquals(2, runBlocking { dao.entryCount() })
    }

    // ---- scenario 3/4: first update after bundled data, normal incremental ----

    @Test fun `after a snapshot the next sync is a delta from the stored cursor`() {
        remote.snapshot = { snapshotOf(1, payload(entry(1, "hello", "samaw", updated = "2026-02-01T00:00:00.000Z"))) }
        sync()
        remote.delta = { deltaOf(payload(entry(2, "water", "ti", updated = "2026-02-05T00:00:00.000Z"), meaning(20, 2, "Liquid"))) }
        val outcome = sync() as SyncOutcome.Success
        assertEquals(SyncMode.DELTA, outcome.mode)
        assertEquals(listOf("2026-02-01T00:00:00.000Z"), remote.deltaCursors)
        assertEquals(1, remote.snapshotCalls.size)
        assertEquals("2026-02-05T00:00:00.000Z", state()!!.cursor)
        assertEquals(listOf("Liquid"), definitions(2))
    }

    // ---- scenario 5: updated entry with updated meanings; deleted entry ----

    @Test fun `a delta that updates an entry and its meanings applies both`() {
        seed(payload(entry(1, "hello", "samaw"), meaning(10, 1, "old")))
        remote.delta = { deltaOf(payload(entry(1, "hello", "samaw, chibai", updated = "2026-02-01T00:00:00.000Z"), meaning(10, 1, "new"), meaning(11, 1, "second"))) }
        sync()
        assertEquals(listOf("new", "second"), definitions(1))
        assertEquals("samaw, chibai", runBlocking { dao.getEntry(1)!!.entry.maraWord })
    }

    @Test fun `a headword-only delta keeps definitions and is remembered as stale`() {
        seed(payload(entry(1, "hello", "samaw"), meaning(10, 1, "A greeting")))
        remote.delta = { deltaOf(payloadWithoutMeanings(entry(1, "hello", "samaw, chibai", updated = "2026-02-01T00:00:00.000Z"))) }
        sync()
        assertEquals(listOf("A greeting"), definitions(1)) // the original bug wiped these
        assertEquals(1, state()!!.staleMeaningEntries)
    }

    @Test fun `stale details trigger a full refresh once a week has passed`() {
        seed(payload(entry(1, "hello", "samaw"), meaning(10, 1, "A greeting")))
        remote.delta = { deltaOf(payloadWithoutMeanings(entry(1, "hello", "samaw", updated = "2026-02-01T00:00:00.000Z"))) }
        sync()
        clock.advanceDays(8)
        remote.snapshot = { snapshotOf(2, payload(entry(1, "hello", "samaw", updated = "2026-02-01T00:00:00.000Z"), meaning(10, 1, "A common greeting"))) }
        val outcome = sync() as SyncOutcome.Success
        assertEquals(SyncMode.SNAPSHOT, outcome.mode)
        assertEquals(listOf("A common greeting"), definitions(1))
        assertEquals(0, state()!!.staleMeaningEntries)
    }

    @Test fun `a deleted entry is removed with everything attached to it`() {
        seed(payload(entry(1, "hello", "samaw"), meaning(10, 1, "A greeting")), payload(entry(2, "water", "ti")))
        remote.delta = { deltaOf(deleted = setOf(1)) }
        val outcome = sync() as SyncOutcome.Success
        assertEquals(1, outcome.changes)
        assertNull(runBlocking { dao.getEntry(1) })
        assertEquals(0, runBlocking { dao.orphanMeanings() })
    }

    // ---- scenario 6/7/8: interrupted, invalid, unavailable ----

    @Test fun `an inconsistent payload changes nothing and is not retried`() {
        seed(payload(entry(1, "hello", "samaw", updated = "2026-01-01T00:00:00.000Z"), meaning(10, 1, "A greeting")))
        remote.delta = {
            deltaOf(
                payload(entry(2, "water", "ti", updated = "2026-02-01T00:00:00.000Z")),
                EntryPayload(entry(3, "fire", "mei", updated = "2026-02-02T00:00:00.000Z"), listOf(meaning(30, entryId = 99, definition = "belongs elsewhere"))),
            )
        }
        val outcome = sync() as SyncOutcome.Failure
        assertFalse(outcome.retryable)
        assertEquals(1, runBlocking { dao.entryCount() })                 // entry 2 was valid but rolled back with the batch
        assertEquals("2026-01-01T00:00:00.000Z", state()!!.cursor)        // cursor did not move
        assertNotNull(state()!!.lastError)
        assertEquals(listOf("A greeting"), definitions(1))
    }

    @Test fun `the live API's 500 is a retryable failure that leaves the dictionary alone`() {
        seed(payload(entry(1, "hello", "samaw")))
        remote.delta = { RemoteResult.Failure(RemoteError.Server(500)) }
        val outcome = sync() as SyncOutcome.Failure
        assertTrue(outcome.retryable)
        assertTrue(outcome.message.contains("500"))
        assertEquals(1, runBlocking { dao.entryCount() })
    }

    @Test fun `a permanent rejection is not retryable`() {
        seed(payload(entry(1, "hello", "samaw")))
        remote.delta = { RemoteResult.Failure(RemoteError.Rejected(404, null)) }
        assertFalse((sync() as SyncOutcome.Failure).retryable)
    }

    @Test fun `cancellation mid-sync (process death, worker stopped) leaves no trace and the next sync works`() {
        seed(payload(entry(1, "hello", "samaw", updated = "2026-01-01T00:00:00.000Z")))
        remote.onFetch = { throw CancellationException("worker stopped") }
        runCatching { sync() }.also { assertTrue(it.exceptionOrNull() is CancellationException) }
        assertFalse(engine.isRunning.value)                                   // the lock was released
        assertEquals("2026-01-01T00:00:00.000Z", state()!!.cursor)

        remote.onFetch = null
        remote.delta = { deltaOf(payload(entry(2, "water", "ti", updated = "2026-02-01T00:00:00.000Z"))) }
        assertTrue(sync() is SyncOutcome.Success)
        assertEquals(2, runBlocking { dao.entryCount() })
    }

    @Test fun `an empty snapshot is treated as a server fault, not as an empty dictionary`() {
        seed(payload(entry(1, "hello", "samaw")), cursor = null)
        remote.snapshot = { snapshotOf(9) }
        assertTrue(sync() is SyncOutcome.Failure)
        assertEquals(1, runBlocking { dao.entryCount() })
    }

    @Test fun `a snapshot with unreadable records does not delete entries it merely failed to parse`() {
        seed(*(1..30).map { payload(entry(it, "w$it", "m$it")) }.toTypedArray(), cursor = null)
        remote.snapshot = { snapshotOf(1, *(1..25).map { payload(entry(it, "w$it", "m$it")) }.toTypedArray(), skipped = 5) }
        sync()
        assertEquals(30, runBlocking { dao.entryCount() })
    }

    // ---- scenario 10/11: duplicate attempt, repeated request ----

    @Test fun `a second sync while one is running is skipped, not queued or merged`() = runBlocking {
        seed(payload(entry(1, "hello", "samaw")))
        val release = CompletableDeferred<Unit>()
        val entered = CompletableDeferred<Unit>()
        remote.onFetch = { entered.complete(Unit); release.await() }
        remote.delta = { deltaOf() }

        val first = async(start = CoroutineStart.UNDISPATCHED) { engine.sync(SyncTrigger.SCHEDULED) }
        entered.await()
        assertTrue(engine.isRunning.value)
        val second = engine.sync(SyncTrigger.MANUAL)
        assertTrue(second is SyncOutcome.Skipped)
        release.complete(Unit)
        assertTrue(first.await() is SyncOutcome.Success)
        assertFalse(engine.isRunning.value)
        assertEquals(1, remote.deltaCursors.size)
    }

    @Test fun `receiving the same update twice is harmless`() {
        seed(payload(entry(1, "hello", "samaw", updated = "2026-01-01T00:00:00.000Z")))
        val batch = deltaOf(payload(entry(2, "water", "ti", updated = "2026-02-01T00:00:00.000Z"), meaning(20, 2, "Liquid")))
        remote.delta = { batch }
        sync(); sync()
        assertEquals(2, runBlocking { dao.entryCount() })
        assertEquals(1, runBlocking { dao.meaningCount() })
        assertEquals("2026-02-01T00:00:00.000Z", state()!!.cursor)
    }

    @Test fun `the cursor never moves backwards`() {
        seed(payload(entry(1, "hello", "samaw", updated = "2026-05-01T00:00:00.000Z")), cursor = "2026-05-01T00:00:00.000Z")
        remote.delta = { deltaOf(payload(entry(2, "water", "ti", updated = "2026-02-01T00:00:00.000Z"))) } // overlapping page with older rows
        sync()
        assertEquals("2026-05-01T00:00:00.000Z", state()!!.cursor)
    }

    // ---- misc ----

    @Test fun `nothing runs until the local dictionary is ready`() {
        gate.ready = false
        assertTrue(sync() is SyncOutcome.Skipped)
        assertTrue(remote.snapshotCalls.isEmpty() && remote.deltaCursors.isEmpty())
    }

    @Test fun `a full refresh can be forced even when a delta would do`() {
        seed(payload(entry(1, "hello", "samaw", updated = "2026-01-01T00:00:00.000Z")))
        remote.snapshot = { snapshotOf(3, payload(entry(1, "hello", "samaw", updated = "2026-01-01T00:00:00.000Z"))) }
        val outcome = sync(SyncTrigger.MANUAL, force = true) as SyncOutcome.Success
        assertEquals(SyncMode.SNAPSHOT, outcome.mode)
    }

    @Test fun `success clears the previous error`() {
        seed(payload(entry(1, "hello", "samaw", updated = "2026-01-01T00:00:00.000Z")))
        remote.delta = { RemoteResult.Failure(RemoteError.Timeout) }
        sync()
        assertNotNull(state()!!.lastError)
        remote.delta = { deltaOf() }
        sync()
        assertNull(state()!!.lastError)
    }

    @Test fun `personal data is never touched by a sync`() = runBlocking {
        seed(payload(entry(1, "hello", "samaw")))
        db.userDataDao().addFavorite(org.marareih.haolei.data.local.FavoriteEntry(1))
        db.learningDao().upsertSrsEntry(org.marareih.haolei.data.local.SrsEntry(entryId = 1, repetition = 4, nextReviewAt = 9L))
        remote.snapshot = { snapshotOf(2, payload(entry(2, "water", "ti"))) } // entry 1 vanished server-side
        remote.delta = { deltaOf(deleted = setOf(1)) }
        sync()
        assertEquals(1, db.userDataDao().allFavorites().size)
        assertEquals(4, db.learningDao().getSrsEntry(1)!!.repetition)
    }
}
