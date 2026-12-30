package org.marareih.haolei.quicklookup

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.os.PersistableBundle
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.marareih.haolei.data.local.DictionaryChanges
import org.marareih.haolei.data.local.DictionaryDatabase
import org.marareih.haolei.data.local.DictionaryWriter
import org.marareih.haolei.data.repository.SearchRepository
import org.marareih.haolei.data.repository.UserDataRepository
import org.marareih.haolei.testing.TestData
import org.marareih.haolei.testing.TestData.entry
import org.marareih.haolei.testing.TestData.meaning
import org.marareih.haolei.testing.TestData.newDb
import org.marareih.haolei.testing.TestData.payload
import org.marareih.haolei.ui.detail.SpeakResult
import org.marareih.haolei.ui.detail.TtsManager
import org.robolectric.shadows.ShadowSettings
import java.io.File

/**
 * The activity's brain ([QuickLookupViewModel]) and the "when I open Haolei" check ([ClipboardLookupManager]) against a real
 * database, the real settings store and Robolectric's clipboard.
 */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(AndroidJUnit4::class)
class HostFlowTest {
    @get:Rule val folder = TemporaryFolder()

    private lateinit var context: Context
    private lateinit var db: DictionaryDatabase
    private lateinit var scope: CoroutineScope
    private lateinit var settings: QuickLookupSettingsRepository
    private lateinit var reader: ClipboardReader
    private lateinit var clipboard: ClipboardManager
    private lateinit var vm: QuickLookupViewModel
    private val store = ViewModelStore() // so tearDown can clear the view model, as Android would, and stop its coroutines

    @Before fun setUp() {
        Dispatchers.setMain(Dispatchers.Unconfined) // real time: the retry delay must actually elapse
        context = TestData.context()
        db = newDb()
        scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        settings = QuickLookupSettingsRepository(PreferenceDataStoreFactory.create(scope = scope, produceFile = { File(folder.newFolder(), "s.preferences_pb") }))
        reader = ClipboardReader(context)
        clipboard = context.getSystemService(ClipboardManager::class.java)
        clipboard.clearPrimaryClip()
        ShadowSettings.setCanDrawOverlays(false)

        val repo = QuickLookupRepository(db.dictionaryDao(), SearchRepository(db.searchDao(), db.dictionaryDao()))
        val tts = mockk<TtsManager>(relaxed = true)
        coEvery { tts.canSpeak(any()) } returns true
        coEvery { tts.speak(any(), any()) } returns SpeakResult.Spoken
        val made = QuickLookupViewModel(QuickLookupSessionFactory(repo, UserDataRepository(db.userDataDao()), tts, context), settings, reader, context)
        vm = ViewModelProvider(store, object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T = made as T
        })[QuickLookupViewModel::class.java]
        runBlocking {
            DictionaryWriter(db).apply(
                DictionaryChanges(
                    listOf(
                        payload(entry(1, "hello", "samaw", "interjection"), meaning(10, 1, "A common greeting.")),
                        payload(entry(2, "walk", "lêng", "verb"), meaning(20, 2, "Move on foot.")),
                    )
                )
            )
        }
    }

    @After fun tearDown() {
        store.clear() // cancels viewModelScope before the database it reads goes away
        Dispatchers.resetMain()
        scope.cancel()
        db.close()
    }

    private fun copy(text: String, label: String = "copied", sensitive: Boolean = false) {
        val clip = ClipData.newPlainText(label, text)
        if (sensitive) clip.description.extras = PersistableBundle().apply { putBoolean(ClipboardReader.EXTRA_IS_SENSITIVE, true) }
        clipboard.setPrimaryClip(clip)
    }

    private fun turnOn(block: suspend QuickLookupSettingsRepository.() -> Unit = {}) = runBlocking {
        settings.setEnabled(true)
        settings.block()
    }

    private fun phase(p: QuickLookupPhase) = runBlocking { withTimeout(5_000) { vm.session.state.first { it.phase == p } } }

    // ---- the activity's view model ----

    @Test fun `while Quick Lookup is off nothing is looked up and the user is told`() {
        copy("hello")
        vm.open(LookupInput.Clipboard)
        assertEquals(LookupProblem.DISABLED, phase(QuickLookupPhase.PROBLEM).problem)
        vm.open(LookupInput.Text("hello"))
        assertEquals(LookupProblem.DISABLED, vm.session.state.value.problem)
    }

    @Test fun `selected text is cleaned and looked up`() {
        turnOn()
        vm.open(LookupInput.Text("  “Hello,”  "))
        val state = phase(QuickLookupPhase.FOUND)
        assertEquals("Hello", state.query)
        assertEquals("hello", state.primary!!.headword)
    }

    @Test fun `the clipboard is read once and looked up`() {
        turnOn()
        copy("walked")
        vm.open(LookupInput.Clipboard)
        val state = phase(QuickLookupPhase.FOUND)
        assertEquals("walk", state.matchedForm)
    }

    @Test fun `an empty clipboard ends as nothing to look up, after a single short retry`() {
        turnOn()
        val start = System.nanoTime()
        vm.open(LookupInput.Clipboard)
        assertEquals(LookupProblem.EMPTY, phase(QuickLookupPhase.PROBLEM).problem)
        assertTrue((System.nanoTime() - start) / 1_000_000 < 3_000)
    }

    @Test fun `things that must not be looked up are refused with the right reason`() {
        turnOn()
        data class Case(val setup: () -> Unit, val expected: LookupProblem)
        listOf(
            Case({ copy("https://example.com/a?b=c") }, LookupProblem.URL_OR_EMAIL),
            Case({ copy("me@example.com") }, LookupProblem.URL_OR_EMAIL),
            Case({ copy("hunter22") }, LookupProblem.SENSITIVE),
            Case({ copy("anything", sensitive = true) }, LookupProblem.SENSITIVE),
            Case({ copy("hello — samaw", label = ClipboardReader.OWN_LABEL) }, LookupProblem.OWN_COPY),
            Case({ copy("word ".repeat(40)) }, LookupProblem.TOO_LONG),
            Case({ copy("3 + 4 = 7") }, LookupProblem.NOT_A_WORD),
        ).forEach { case ->
            case.setup()
            vm.open(LookupInput.Clipboard)
            assertEquals(case.expected, runBlocking {
                withTimeout(5_000) { vm.session.state.first { it.phase == QuickLookupPhase.PROBLEM && it.problem == case.expected } }
            }.problem)
        }
    }

    @Test fun `the text limit setting applies`() {
        turnOn { setMaxChars(10) }
        vm.open(LookupInput.Text("extraordinary"))
        assertEquals(LookupProblem.TOO_LONG, phase(QuickLookupPhase.PROBLEM).problem)
    }

    @Test fun `without the floating popup the activity shows the result itself`() {
        turnOn { setFloating(true) } // wanted, but the permission is not granted
        vm.open(LookupInput.Text("hello"))
        phase(QuickLookupPhase.FOUND)
        assertNull(runBlocking { withTimeoutOrNull(300) { vm.handOff.first() } })
    }

    @Test fun `with the floating popup and its permission the activity hands the request to the overlay`() {
        ShadowSettings.setCanDrawOverlays(true)
        turnOn { setFloating(true) }
        vm.open(LookupInput.Text("hello"))
        val handed = runBlocking { withTimeout(5_000) { vm.handOff.first() } }
        assertEquals(LookupRequest.Text("hello"), handed)
        assertEquals(QuickLookupPhase.IDLE, vm.session.state.value.phase) // it did not also show it
    }

    @Test fun `problems are handed over too, so the floating popup can explain them`() {
        ShadowSettings.setCanDrawOverlays(true)
        turnOn { setFloating(true) }
        copy("https://example.com")
        vm.open(LookupInput.Clipboard)
        assertEquals(LookupRequest.Problem(LookupProblem.URL_OR_EMAIL), runBlocking { withTimeout(5_000) { vm.handOff.first() } })
    }

    @Test fun `a request sent before anyone listens is not lost`() {
        ShadowSettings.setCanDrawOverlays(true)
        turnOn { setFloating(true) }
        vm.open(LookupInput.Text("hello"))
        runBlocking { delay(300) } // nobody collecting yet, like the activity's onCreate
        assertEquals(LookupRequest.Text("hello"), runBlocking { withTimeout(5_000) { vm.handOff.first() } })
    }

    // ---- "when I open Haolei" ----

    private fun manager(reader: ClipboardReader = this.reader) = ClipboardLookupManager(settings, reader)

    @Test fun `nothing happens and nothing is read unless the user chose it`() {
        turnOn() // Quick Lookup on, but "when I open Haolei" left at Do nothing
        val spy = mockk<ClipboardReader>()
        every { spy.describe() } throws AssertionError("must not look at the clipboard")
        copy("hello")
        assertNull(runBlocking { manager(spy).onHaoleiFocused() })
    }

    @Test fun `automatic mode returns the copied word once per copy`() {
        turnOn { setOnOpen(ClipboardOnOpen.AUTO) }
        val m = manager(fakeReader(timestamp = 100, text = "walked"))
        assertEquals("walked", runBlocking { m.onHaoleiFocused() })
        assertNull(runBlocking { m.onHaoleiFocused() }) // same copy, focus came back: no repeat
        assertNull(m.offer.value)
    }

    @Test fun `a new copy is picked up and the same words copied again count as new`() {
        turnOn { setOnOpen(ClipboardOnOpen.AUTO) }
        var time = 100L
        val r = mockk<ClipboardReader>()
        every { r.describe() } answers { ClipMeta(time, isText = true, isOwn = false, isSensitive = false) }
        every { r.read() } returns ClipRead.Text("hello")
        val m = manager(r)
        assertEquals("hello", runBlocking { m.onHaoleiFocused() })
        time = 200
        assertEquals("hello", runBlocking { m.onHaoleiFocused() })
    }

    @Test fun `without copy times the same words are not offered twice`() {
        turnOn { setOnOpen(ClipboardOnOpen.AUTO) }
        val m = manager(fakeReader(timestamp = 0, text = "hello"))
        assertEquals("hello", runBlocking { m.onHaoleiFocused() })
        assertNull(runBlocking { m.onHaoleiFocused() })
    }

    @Test fun `suggest mode publishes an offer instead of looking up`() {
        turnOn { setOnOpen(ClipboardOnOpen.SUGGEST) }
        val m = manager(fakeReader(timestamp = 5, text = "hello"))
        assertNull(runBlocking { m.onHaoleiFocused() })
        assertEquals(ClipboardOffer("hello"), m.offer.value)
        m.clearOffer()
        assertNull(m.offer.value)
    }

    @Test fun `own copies sensitive copies non text and unsuitable text are never offered or even read`() {
        turnOn { setOnOpen(ClipboardOnOpen.SUGGEST) }
        val metas = listOf(
            ClipMeta(1, isText = true, isOwn = true, isSensitive = false),
            ClipMeta(2, isText = true, isOwn = false, isSensitive = true),
            ClipMeta(3, isText = false, isOwn = false, isSensitive = false),
        )
        val r = mockk<ClipboardReader>()
        var next = 0
        every { r.describe() } answers { metas[next++] }
        every { r.read() } throws AssertionError("content must not be read for these")
        val m = manager(r)
        repeat(3) { assertNull(runBlocking { m.onHaoleiFocused() }) }
        assertNull(m.offer.value)

        val unsuitable = fakeReader(timestamp = 9, text = "https://example.com")
        assertNull(runBlocking { manager(unsuitable).onHaoleiFocused() })
    }

    @Test fun `turning the setting off removes a pending offer`() {
        turnOn { setOnOpen(ClipboardOnOpen.SUGGEST) }
        val m = manager(fakeReader(timestamp = 7, text = "hello"))
        runBlocking { m.onHaoleiFocused() }
        assertEquals(ClipboardOffer("hello"), m.offer.value)
        runBlocking { settings.setOnOpen(ClipboardOnOpen.OFF) }
        runBlocking { m.onHaoleiFocused() }
        assertNull(m.offer.value)
    }

    @Test fun `Quick Lookup switched off overrides everything`() {
        runBlocking { settings.setOnOpen(ClipboardOnOpen.AUTO) } // enabled stays false
        assertNull(runBlocking { manager(fakeReader(1, "hello")).onHaoleiFocused() })
    }

    private fun fakeReader(timestamp: Long, text: String): ClipboardReader {
        val r = mockk<ClipboardReader>()
        every { r.describe() } returns ClipMeta(timestamp, isText = true, isOwn = false, isSensitive = false)
        every { r.read() } returns ClipRead.Text(text)
        return r
    }
}
