package org.marareih.haolei.quicklookup

import android.content.ClipboardManager
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import io.mockk.spyk
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.marareih.haolei.data.local.DictionaryChanges
import org.marareih.haolei.data.local.DictionaryDatabase
import org.marareih.haolei.data.local.DictionaryWriter
import org.marareih.haolei.data.repository.SearchRepository
import org.marareih.haolei.data.repository.UserDataRepository
import org.marareih.haolei.domain.text.DictLang
import org.marareih.haolei.testing.TestData
import org.marareih.haolei.testing.TestData.entry
import org.marareih.haolei.testing.TestData.meaning
import org.marareih.haolei.testing.TestData.newDb
import org.marareih.haolei.testing.TestData.payload
import org.marareih.haolei.ui.detail.SpeakResult
import org.marareih.haolei.ui.detail.TtsManager

@RunWith(AndroidJUnit4::class)
class SessionTest {
    private lateinit var db: DictionaryDatabase
    private lateinit var repo: QuickLookupRepository
    private lateinit var userData: UserDataRepository
    private lateinit var tts: TtsManager
    private lateinit var scope: CoroutineScope
    private lateinit var session: QuickLookupSession

    @Before fun setUp() {
        db = newDb()
        repo = spyk(QuickLookupRepository(db.dictionaryDao(), SearchRepository(db.searchDao(), db.dictionaryDao())))
        userData = UserDataRepository(db.userDataDao())
        tts = mockk(relaxed = true)
        coEvery { tts.canSpeak(any()) } returns true
        coEvery { tts.speak(any(), any()) } returns SpeakResult.Spoken
        scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        session = QuickLookupSession(scope, repo, userData, tts, TestData.context())
        runBlocking {
            DictionaryWriter(db).apply(
                DictionaryChanges(
                    listOf(
                        payload(
                            entry(1, "hello", "samaw, chibai", "interjection").copy(pronunciation = "/həˈloʊ/"),
                            meaning(10, 1, "A common greeting.", example = """["Hello, how are you?","Say hello to her."]"""),
                            meaning(11, 1, "Used to answer the phone."),
                        ),
                        payload(entry(2, "walk", "lêng", "verb"), meaning(20, 2, "Move on foot.")),
                        payload(entry(3, "bank", "ngûl", "noun"), meaning(30, 3, "Edge of a river.")),
                        payload(entry(4, "bank", "sumdawh", "noun"), meaning(40, 4, "Where money is kept.")),
                    )
                )
            )
        }
    }

    @After fun tearDown() {
        // Wait until every coroutine of the session has really stopped before the database it reads is closed.
        runBlocking { (scope.coroutineContext[kotlinx.coroutines.Job] as kotlinx.coroutines.Job).cancelAndJoin() }
        db.close()
    }

    private fun await(phase: QuickLookupPhase): QuickLookupUiState =
        runBlocking { withTimeout(5_000) { session.state.first { it.phase == phase } } }

    @Test fun `a found word becomes a card with everything the popup shows`() {
        session.lookup("Hello")
        val state = await(QuickLookupPhase.FOUND)
        val card = state.primary!!
        assertEquals("hello", card.headword)
        assertEquals("samaw, chibai", card.translation)
        assertEquals("interjection", card.partOfSpeech)
        assertEquals("/həˈloʊ/", card.pronunciation)
        assertEquals(DictLang.EN, card.lang)
        assertEquals(listOf("A common greeting.", "Used to answer the phone."), card.meanings.map { it.definition })
        assertEquals(listOf("Hello, how are you?", "Say hello to her."), card.meanings[0].examples)
        assertEquals("Hello", state.query)
        assertNull(state.matchedForm)
    }

    @Test fun `a form of a word says which dictionary word it showed`() {
        session.lookup("walked")
        val state = await(QuickLookupPhase.FOUND)
        assertEquals("walk", state.matchedForm)
        assertEquals("walked", state.query)
    }

    @Test fun `several entries with the same headword all arrive, the first is primary`() {
        session.lookup("bank")
        val state = await(QuickLookupPhase.FOUND)
        assertEquals(listOf(3, 4), state.cards.map { it.entryId })
        assertEquals(3, state.primary!!.entryId)
    }

    @Test fun `an unknown word ends as not found with its suggestions`() {
        session.lookup("helo")
        val state = await(QuickLookupPhase.NOT_FOUND)
        assertEquals("helo", state.query)
        assertTrue("hello" in state.suggestions)
        assertNull(state.primary)
    }

    @Test fun `looking the same text up again does nothing`() {
        session.lookup("hello")
        await(QuickLookupPhase.FOUND)
        session.lookup("hello")
        session.lookup("hello")
        coVerify(exactly = 1) { repo.lookup("hello") }
    }

    @Test fun `forcing a lookup repeats it`() {
        session.lookup("hello")
        await(QuickLookupPhase.FOUND)
        session.lookup("hello", force = true)
        runBlocking { delay(300) }
        coVerify(exactly = 2) { repo.lookup("hello") }
    }

    @Test fun `a newer lookup replaces an older one even if the older is slower`() {
        coEvery { repo.lookup("slow") } coAnswers { delay(400); callOriginal() }
        session.lookup("slow")
        session.lookup("walk")
        val state = await(QuickLookupPhase.FOUND)
        assertEquals("walk", state.primary!!.headword)
        runBlocking { delay(700) }
        assertEquals("walk", session.state.value.query) // the cancelled lookup never overwrote it
    }

    @Test fun `a problem request shows the problem without touching the dictionary`() {
        session.show(LookupRequest.Problem(LookupProblem.URL_OR_EMAIL))
        val state = session.state.value
        assertEquals(QuickLookupPhase.PROBLEM, state.phase)
        assertEquals(LookupProblem.URL_OR_EMAIL, state.problem)
        coVerify(exactly = 0) { repo.lookup(any()) }
    }

    @Test fun `a database failure ends in an error state and retry recovers`() {
        val flaky = mockk<QuickLookupRepository>()
        val hello = runBlocking { db.dictionaryDao().getEntry(1)!! }
        coEvery { flaky.lookup("hello") } throws IllegalStateException("db closed") andThen
            LookupOutcome.Found("hello", listOf(hello), DictLang.EN, "hello", null)
        val s = QuickLookupSession(scope, flaky, userData, tts, TestData.context())
        s.lookup("hello")
        runBlocking { withTimeout(5_000) { s.state.first { it.phase == QuickLookupPhase.ERROR } } }
        s.retry()
        val state = runBlocking { withTimeout(5_000) { s.state.first { it.phase == QuickLookupPhase.FOUND } } }
        assertEquals("hello", state.primary!!.headword)
    }

    @Test fun `expanding and collapsing, and a new word starts collapsed`() {
        session.lookup("hello")
        await(QuickLookupPhase.FOUND)
        session.toggleExpanded()
        assertTrue(session.state.value.expanded)
        session.toggleExpanded()
        assertFalse(session.state.value.expanded)
        session.toggleExpanded()
        session.lookup("walk")
        assertFalse(await(QuickLookupPhase.FOUND).expanded)
    }

    @Test fun `the favourite heart reflects and changes the database`() {
        session.lookup("hello")
        await(QuickLookupPhase.FOUND)
        assertFalse(session.state.value.favorite)
        session.toggleFavorite()
        runBlocking { withTimeout(5_000) { session.state.first { it.favorite } } }
        assertTrue(runBlocking { userData.observeIsFavorite(1).first() })
        session.toggleFavorite()
        runBlocking { withTimeout(5_000) { session.state.first { !it.favorite } } }
        assertFalse(runBlocking { userData.observeIsFavorite(1).first() })
    }

    @Test fun `copy puts the word and its meaning on the clipboard as haolei's own`() {
        session.lookup("hello")
        await(QuickLookupPhase.FOUND)
        session.copyMeaning()
        assertEquals("Copied", session.state.value.notice)
        val clip = TestData.context().getSystemService(ClipboardManager::class.java).primaryClip!!
        assertEquals("hello — samaw, chibai", clip.getItemAt(0).text.toString())
        assertEquals(ClipboardReader.OWN_LABEL, clip.description.label.toString())
        session.clearNotice()
        assertNull(session.state.value.notice)
    }

    @Test fun `speaking uses the matched headword and its language`() {
        session.lookup("hello")
        await(QuickLookupPhase.FOUND)
        session.speak()
        runBlocking { delay(200) }
        coVerify { tts.speak("hello", DictLang.EN) }
    }

    @Test fun `a missing voice or engine is explained and hides the speak button`() {
        session.lookup("hello")
        await(QuickLookupPhase.FOUND)
        coEvery { tts.speak(any(), any()) } returns SpeakResult.VoiceMissing(DictLang.EN)
        session.speak()
        runBlocking { withTimeout(5_000) { session.state.first { it.notice != null } } }
        assertEquals("No English voice installed", session.state.value.notice)
        assertEquals(false, session.state.value.canSpeak)

        coEvery { tts.speak(any(), any()) } returns SpeakResult.NoEngine
        session.clearNotice()
        session.speak()
        runBlocking { withTimeout(5_000) { session.state.first { it.notice != null } } }
        assertEquals("No text-to-speech engine", session.state.value.notice)
    }

    @Test fun `speech is only probed after a word was found`() {
        session.show(LookupRequest.Problem(LookupProblem.EMPTY))
        runBlocking { delay(100) }
        coVerify(exactly = 0) { tts.canSpeak(any()) }
        assertNull(session.state.value.canSpeak)
    }

    @Test fun `a Mara word has no speaker and nothing tries to speak it`() {
        session.lookup("lêng")
        val state = await(QuickLookupPhase.FOUND)
        assertEquals(DictLang.MRH, state.primary!!.lang)
        assertEquals(false, state.canSpeak) // known immediately, so no speaker ever flashes up
        session.speak()
        assertEquals("Mara voice is still in development", session.state.value.notice)
        runBlocking { delay(200) }
        coVerify(exactly = 0) { tts.speak(any(), DictLang.MRH) }
        coVerify(exactly = 0) { tts.canSpeak(DictLang.MRH) }
    }

    @Test fun `closing releases the speech engine only if it was used`() {
        session.lookup("hello")
        await(QuickLookupPhase.FOUND)
        session.close()
        coVerify(exactly = 0) { tts.release() }

        session.speak()
        runBlocking { delay(200) }
        session.close()
        coVerify(exactly = 1) { tts.release() }
    }
}
