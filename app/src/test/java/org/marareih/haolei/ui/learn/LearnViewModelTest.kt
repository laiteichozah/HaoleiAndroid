package org.marareih.haolei.ui.learn

import androidx.lifecycle.SavedStateHandle
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.marareih.haolei.data.local.DictionaryChanges
import org.marareih.haolei.data.local.DictionaryDatabase
import org.marareih.haolei.data.local.DictionaryWriter
import org.marareih.haolei.data.repository.DictionaryRepository
import org.marareih.haolei.data.repository.LearningRepository
import org.marareih.haolei.data.repository.SearchDirection
import org.marareih.haolei.data.repository.StudyMode
import org.marareih.haolei.data.repository.UserDataRepository
import org.marareih.haolei.data.repository.UserPreferencesRepository
import org.marareih.haolei.data.repository.WordListRepository
import org.marareih.haolei.domain.learning.ReviewGrade
import org.marareih.haolei.testing.FakeClock
import org.marareih.haolei.testing.TestData.entry
import org.marareih.haolei.testing.TestData.newDb
import org.marareih.haolei.testing.TestData.payload

/**
 * The two critical flashcard bugs, as tests:
 *  1. the deck reshuffled mid-session because it was a live Room Flow over `ORDER BY RANDOM()` re-run after every swipe;
 *  2. the completion callback ran inside composition and saved duplicate sessions.
 */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(AndroidJUnit4::class)
class LearnViewModelTest {
    private lateinit var db: DictionaryDatabase
    private lateinit var clock: FakeClock
    private val prefs = mockk<UserPreferencesRepository>()

    @Before fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        db = newDb(); clock = FakeClock()
        runBlocking { DictionaryWriter(db).apply(DictionaryChanges((1..8).map { payload(entry(it, "word$it", "mara$it")) })) }
        every { prefs.dailyGoalFlow } returns flowOf(10)
        every { prefs.newWordsPerSessionFlow } returns flowOf(5)
        every { prefs.searchDirectionFlow } returns flowOf(SearchDirection.EN_MRH)
    }

    @After fun tearDown() { db.close(); Dispatchers.resetMain() }

    private fun viewModel(handle: SavedStateHandle = SavedStateHandle()) = LearnViewModel(
        learning = LearningRepository(db, clock),
        dictionary = DictionaryRepository(db.dictionaryDao()),
        userData = UserDataRepository(db.userDataDao()),
        wordLists = WordListRepository(db, clock),
        preferences = prefs,
        clock = clock,
        handle = handle,
    )

    private fun LearnViewModel.await(what: String = "state", condition: (LearnUiState) -> Boolean): LearnUiState = runBlocking {
        withTimeout(10_000) { state.first(condition) }
    }

    private fun LearnViewModel.startAndWait(mode: StudyMode = StudyMode.DAILY): LearnUiState {
        await { it.phase == LearnPhase.OVERVIEW }
        startSession(mode)
        return await { it.phase == LearnPhase.STUDYING }
    }

    private fun sessions() = runBlocking { db.learningDao().allSessions() }
    private fun reviewCount() = runBlocking { db.learningDao().observeReviewCount().first() }

    /** Answers are written in the background; wait until [n] reviews exist, then prove no extra one trickles in. */
    private fun awaitReviews(n: Int) = runBlocking {
        withTimeout(10_000) { while (reviewCount() < n) delay(20) }
        delay(200)
        assertEquals("review rows", n, reviewCount())
    }

    @Test fun `the deck is a stable snapshot - it does not change while the user answers, even if the database does`() {
        val vm = viewModel()
        val started = vm.startAndWait()
        val deck = started.session!!.deck
        assertEquals(5, deck.size)

        vm.answer(deck[0], ReviewGrade.GOT_IT)
        // Everything a live query would have reacted to: new entries, new SRS rows for other cards.
        runBlocking {
            DictionaryWriter(db).apply(DictionaryChanges(listOf(payload(entry(100, "late", "late")))))
            db.learningDao().upsertSrsEntry(org.marareih.haolei.data.local.SrsEntry(entryId = deck[3], nextReviewAt = 1L))
        }
        vm.answer(deck[1], ReviewGrade.MISSED)

        val now = vm.state.value
        assertEquals(deck, now.session!!.deck)           // same cards, same order
        assertEquals(5, now.session!!.total)             // total unchanged
        assertEquals(2, now.session!!.index)
        assertEquals(deck[2], now.session!!.currentCardId) // the next card is exactly the next card of the original deck
    }

    @Test fun `answering never skips a card`() {
        val vm = viewModel()
        val deck = vm.startAndWait().session!!.deck
        deck.forEachIndexed { i, id ->
            assertEquals(id, vm.state.value.session!!.currentCardId)
            assertEquals(i, vm.state.value.session!!.index)
            vm.answer(id, if (i % 2 == 0) ReviewGrade.GOT_IT else ReviewGrade.MISSED)
        }
        vm.await { it.phase == LearnPhase.FINISHED }
        assertEquals(deck.size, vm.state.value.session!!.index)
    }

    @Test fun `a double tap or a stale callback does not count`() {
        val vm = viewModel()
        val deck = vm.startAndWait().session!!.deck
        vm.answer(deck[0], ReviewGrade.GOT_IT)
        vm.answer(deck[0], ReviewGrade.GOT_IT)   // double tap on the same card
        vm.answer(deck[4], ReviewGrade.GOT_IT)   // a card that is not the current one
        assertEquals(1, vm.state.value.session!!.index)
        assertEquals(1, vm.state.value.session!!.correct)
        awaitReviews(1)
    }

    @Test fun `completion saves the session exactly once with the original total`() {
        val vm = viewModel()
        val deck = vm.startAndWait().session!!.deck
        deck.forEach { vm.answer(it, ReviewGrade.GOT_IT) }
        val finished = vm.await { it.phase == LearnPhase.FINISHED }

        // Anything that used to retrigger completion: late callbacks, repeated answers, state re-collection.
        vm.answer(deck.last(), ReviewGrade.GOT_IT)
        vm.answer(deck.first(), ReviewGrade.MISSED)

        val stored = sessions()
        assertEquals(1, stored.size)
        assertEquals(5, stored.single().totalCards)
        assertEquals(5, stored.single().correctCount)
        assertEquals(finished.session!!.sessionKey, stored.single().sessionKey)
        awaitReviews(5)                                 // every answer recorded exactly once
        assertEquals(1, sessions().size)                // ...and still one session after everything settled
    }

    @Test fun `every answered card has exactly one review and one schedule`() {
        val vm = viewModel()
        val deck = vm.startAndWait().session!!.deck
        deck.forEach { vm.answer(it, ReviewGrade.GOT_IT) }
        vm.await { it.phase == LearnPhase.FINISHED }
        deck.forEach { id -> assertNotNull("card $id has an SRS row", runBlocking { db.learningDao().getSrsEntry(id) }) }
        assertEquals(deck.size, runBlocking { db.learningDao().observeStudiedCount().first() })
    }

    @Test fun `progress survives the process being killed mid-session`() {
        val handle = SavedStateHandle()
        val first = viewModel(handle)
        val deck = first.startAndWait().session!!.deck
        first.answer(deck[0], ReviewGrade.GOT_IT)
        first.answer(deck[1], ReviewGrade.MISSED)
        first.await { it.session?.index == 2 }

        // A new ViewModel (new process) restored from the saved state resumes at the same card of the same deck.
        val restored = viewModel(handle)
        val state = restored.await { it.phase == LearnPhase.STUDYING }
        assertEquals(deck, state.session!!.deck)
        assertEquals(2, state.session!!.index)
        assertEquals(1, state.session!!.correct)
        assertEquals(deck[2], state.currentCard!!.entry.id)

        deck.drop(2).forEach { restored.answer(it, ReviewGrade.GOT_IT) }
        restored.await { it.phase == LearnPhase.FINISHED }
        assertEquals(1, sessions().size)
        awaitReviews(deck.size)
    }

    @Test fun `after completion the saved state is cleared so a restart cannot complete the session again`() {
        val handle = SavedStateHandle()
        val first = viewModel(handle)
        val deck = first.startAndWait().session!!.deck
        deck.forEach { first.answer(it, ReviewGrade.GOT_IT) }
        first.await { it.phase == LearnPhase.FINISHED }
        val again = viewModel(handle) // nothing is left to resume or to re-complete
        again.await { it.phase == LearnPhase.OVERVIEW }
        assertEquals(1, sessions().size)
    }

    @Test fun `missed words can be practised straight away as a new session`() {
        val vm = viewModel()
        val deck = vm.startAndWait().session!!.deck
        vm.answer(deck[0], ReviewGrade.MISSED)
        vm.answer(deck[1], ReviewGrade.GOT_IT)
        deck.drop(2).forEach { vm.answer(it, ReviewGrade.MISSED) }
        val finished = vm.await { it.phase == LearnPhase.FINISHED }
        val missed = finished.session!!.missed
        assertEquals(4, missed.size)

        vm.practiseMissed()
        val next = vm.await { it.phase == LearnPhase.STUDYING && it.session!!.sessionKey != finished.session!!.sessionKey }
        assertEquals(missed, next.session!!.deck)
    }

    @Test fun `leaving a session returns to the overview and forgets it`() {
        val handle = SavedStateHandle()
        val vm = viewModel(handle)
        vm.startAndWait()
        vm.leaveSession()
        assertEquals(LearnPhase.OVERVIEW, vm.state.value.phase)
        assertNull(vm.state.value.session)
        assertNull(handle.get<String>("session_key"))
    }

    @Test fun `asking for a deck that is empty gives a notice instead of an empty session`() {
        val vm = viewModel()
        vm.await { it.phase == LearnPhase.OVERVIEW }
        vm.startSession(StudyMode.FAVORITES)
        val state = vm.await { it.notice != null }
        assertEquals(LearnPhase.OVERVIEW, state.phase)
        assertTrue(state.notice!!.contains("favorites", ignoreCase = true))
    }

    // ---- studying one of the user's lists ----

    @Test fun `studying a list uses only its words`() {
        val id = runBlocking { WordListRepository(db, clock).let { r -> r.create("Mine").also { r.addEntries(it, listOf(2, 4, 6)) } } }
        val vm = viewModel()
        vm.await { it.phase == LearnPhase.OVERVIEW }
        vm.startListSession(id)
        val studying = vm.await { it.phase == LearnPhase.STUDYING }
        assertEquals(setOf(2, 4, 6), studying.session!!.deck.toSet())
        assertEquals(3, studying.session!!.total)
    }

    @Test fun `an empty list gives a notice, not a session`() {
        val id = runBlocking { WordListRepository(db, clock).create("Empty") }
        val vm = viewModel()
        vm.await { it.phase == LearnPhase.OVERVIEW }
        vm.startListSession(id)
        val state = vm.await { it.notice != null }
        assertEquals(LearnPhase.OVERVIEW, state.phase)
        assertNull(state.session)
    }

    @Test fun `the overview offers the users lists`() {
        runBlocking { WordListRepository(db, clock).let { r -> r.create("Mine").also { r.addEntries(it, listOf(1)) }; r.create("Second") } }
        val vm = viewModel()
        val state = vm.await { it.lists.size == 2 }
        assertEquals(setOf("Mine", "Second"), state.lists.map { it.name }.toSet())
    }
}
