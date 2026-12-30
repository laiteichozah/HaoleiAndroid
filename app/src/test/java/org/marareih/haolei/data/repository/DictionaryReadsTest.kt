package org.marareih.haolei.data.repository

import androidx.paging.PagingSource
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.marareih.haolei.core.network.NetworkMonitor
import org.marareih.haolei.core.network.NetworkStatus
import org.marareih.haolei.data.local.BrowseRow
import org.marareih.haolei.data.local.DictionaryChanges
import org.marareih.haolei.data.local.DictionaryDatabase
import org.marareih.haolei.data.local.DictionaryInitState
import org.marareih.haolei.data.local.DictionaryWriter
import org.marareih.haolei.data.local.SyncState
import org.marareih.haolei.domain.text.DictLang
import org.marareih.haolei.sync.FakeGate
import org.marareih.haolei.sync.FakeRemote
import org.marareih.haolei.sync.SyncEngine
import org.marareih.haolei.sync.SyncPhase
import org.marareih.haolei.sync.SyncStatusRepository
import org.marareih.haolei.testing.FakeClock
import org.marareih.haolei.testing.TestData.entry
import org.marareih.haolei.testing.TestData.meaning
import org.marareih.haolei.testing.TestData.newDb
import org.marareih.haolei.testing.TestData.payload
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

@RunWith(AndroidJUnit4::class)
class DictionaryReadsTest {
    private lateinit var db: DictionaryDatabase
    private lateinit var repo: DictionaryRepository

    @Before fun setUp() {
        db = newDb(); repo = DictionaryRepository(db.dictionaryDao())
        runBlocking {
            DictionaryWriter(db).apply(
                DictionaryChanges(
                    listOf(
                        payload(entry(1, "hello", "samaw, chibai"), meaning(10, 1, "A greeting")),
                        payload(entry(2, "water", "ti")),
                        payload(entry(3, "bank", "ngaw"), meaning(30, 3, "Side of a river")),
                        payload(entry(4, "bank", "sâng"), meaning(40, 4, "Place for money")),   // homograph: same English word, different entry
                        payload(entry(5, "away", "awlai")),
                        payload(entry(6, "arm", "âh")),
                        payload(entry(7, "ant", "ana")),
                        payload(entry(8, "angry", "angu")),
                        payload(entry(9, "ocean", "ôh")),
                        payload(entry(10, "oven", "oh")),
                        payload(entry(11, "chair", "chyh")),
                        payload(entry(12, "9 lives", "9 hnô")),
                    )
                )
            )
        }
    }

    @After fun tearDown() { db.close() }

    private fun page(lang: String, letter: String): List<BrowseRow> = runBlocking {
        val source = db.dictionaryDao().browse(lang, letter)
        (source.load(PagingSource.LoadParams.Refresh(null, 50, false)) as PagingSource.LoadResult.Page).data
    }

    // ---- Browse ----

    @Test fun `Mara browse separates the digraph AW from A and NG from N`() {
        assertEquals(listOf("âh", "ana", "angu"), page("mrh", "A").map { it.matchedTerm })
        assertEquals(listOf("awlai"), page("mrh", "AW").map { it.matchedTerm })
        assertEquals(listOf("ngaw"), page("mrh", "NG").map { it.matchedTerm })
    }

    @Test fun `Mara browse lists CH separately and keeps O and O-circumflex apart`() {
        // Y sorts before I in the Mara alphabet (A AW Y B CH D E F H I ...), so "chyh" precedes "chibai".
        assertEquals(listOf("chyh", "chibai"), page("mrh", "CH").map { it.matchedTerm })
        assertEquals(listOf("ôh"), page("mrh", "Ô").map { it.matchedTerm })
        assertEquals(listOf("oh"), page("mrh", "O").map { it.matchedTerm })
    }

    @Test fun `an entry with several Mara translations is listed under each of their letters`() {
        assertEquals(listOf(1), page("mrh", "S").map { it.entry.id }.filter { it == 1 })
        assertEquals(listOf(1), page("mrh", "CH").map { it.entry.id }.filter { it == 1 })
    }

    @Test fun `browse rows carry the entry, the matched term and its meanings`() {
        val row = page("mrh", "S").first { it.entry.id == 1 }
        assertEquals("samaw", row.matchedTerm)
        assertEquals("hello", row.entry.englishWord)
        assertEquals(listOf("A greeting"), row.meanings.map { it.definition })
    }

    @Test fun `English browse uses the plain alphabet and puts digits under hash`() {
        assertEquals(listOf("angry", "ant", "arm", "away"), page("en", "A").map { it.matchedTerm })
        assertEquals(listOf("9 lives"), page("en", "#").map { it.matchedTerm })
    }

    @Test fun `letter counts drive the index`() = runBlocking {
        val counts = repo.observeLetterCounts(DictLang.MRH).first()
        assertEquals(3, counts["A"]); assertEquals(1, counts["AW"]); assertEquals(1, counts["NG"]); assertNull(counts["Z"])
        assertEquals(1, counts["#"])
    }

    // ---- lookup ----

    @Test fun `homographs resolve to every entry, and an id resolves to exactly one`() = runBlocking {
        assertEquals(listOf(3, 4), repo.resolveWord("bank", DictLang.EN).map { it.entry.id })
        assertEquals(4, repo.getEntry(4)!!.entry.id)
        assertEquals("sâng", repo.getEntry(4)!!.entry.maraWord)
    }

    @Test fun `related-word lookup is accent and case insensitive and tries the other language`() = runBlocking {
        assertEquals(listOf(4), repo.resolveWord("SANG", DictLang.MRH).map { it.entry.id })
        assertEquals(listOf(1), repo.resolveWord("Chibai", DictLang.EN).map { it.entry.id }) // a Mara word asked in English mode
        assertTrue(repo.resolveWord("nonexistent", DictLang.EN).isEmpty())
        assertTrue(repo.resolveWord("   ", DictLang.EN).isEmpty())
    }

    @Test fun `getEntries keeps the callers order and skips missing ids`() = runBlocking {
        assertEquals(listOf(3, 1), repo.getEntries(listOf(3, 999, 1)).map { it.entry.id })
    }
}

@RunWith(AndroidJUnit4::class)
class SyncStatusRepositoryTest {
    private lateinit var db: DictionaryDatabase
    private val clock = FakeClock()
    private val network = object : NetworkMonitor { val flow = MutableStateFlow(NetworkStatus(isOnline = true, isMetered = false)); override val status: StateFlow<NetworkStatus> = flow }
    private val prefs = mockk<UserPreferencesRepository>()
    private lateinit var gate: StubGate
    private lateinit var statusRepo: SyncStatusRepository

    private class StubGate(initial: DictionaryInitState) : org.marareih.haolei.data.local.DictionaryGate {
        val flow = MutableStateFlow(initial)
        override val state: StateFlow<DictionaryInitState> = flow
        override suspend fun awaitReady() = true
    }

    @Before fun setUp() {
        db = newDb(); gate = StubGate(DictionaryInitState.Ready())
        every { prefs.autoSyncFlow } returns flowOf(true)
        every { prefs.wifiOnlyFlow } returns flowOf(true)
        val engine = SyncEngine(FakeRemote(), DictionaryWriter(db), db.syncDao(), db.dictionaryDao(), FakeGate(), clock)
        statusRepo = SyncStatusRepository(db.syncDao(), db.dictionaryDao(), engine, network, gate, prefs, clock)
    }

    @After fun tearDown() { db.close() }

    private fun phase(state: SyncState? = null): SyncPhase = runBlocking {
        if (state != null) db.syncDao().put(state)
        statusRepo.status.first().phase
    }

    @Test fun `still opening the database`() { gate.flow.value = DictionaryInitState.Working(DictionaryInitState.Step.OPENING); assertEquals(SyncPhase.INITIALIZING, phase()) }
    @Test fun `initialisation failed`() { gate.flow.value = DictionaryInitState.Failed("boom"); assertEquals(SyncPhase.FAILED, phase()) }
    @Test fun `offline is reported without any error`() { network.flow.value = NetworkStatus.OFFLINE; assertEquals(SyncPhase.OFFLINE, phase(SyncState(lastSuccessAt = 1))) }
    @Test fun `bundled dictionary that was never synced says so`() = assertEquals(SyncPhase.NOT_YET_SYNCED, phase(SyncState()))
    @Test fun `mobile data with wifi-only waits`() { network.flow.value = NetworkStatus(isOnline = true, isMetered = true); assertEquals(SyncPhase.WAITING_FOR_WIFI, phase(SyncState())) }
    @Test fun `a recent update with changes is announced`() = assertEquals(SyncPhase.UPDATED, phase(SyncState(lastSuccessAt = clock.now - 60_000, lastChanges = 12)))
    @Test fun `an old success is simply up to date`() = assertEquals(SyncPhase.UP_TO_DATE, phase(SyncState(lastSuccessAt = clock.now - 3_600_000, lastChanges = 12)))
    @Test fun `a failed attempt after the last success is a failure`() = assertEquals(SyncPhase.FAILED, phase(SyncState(lastSuccessAt = 5, lastAttemptAt = 10, lastError = "boom")))
    @Test fun `an old error followed by a success is not a failure`() = assertEquals(SyncPhase.UP_TO_DATE, phase(SyncState(lastSuccessAt = 20, lastAttemptAt = 10, lastError = "old", lastChanges = 0)))
}
