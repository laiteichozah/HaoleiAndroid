package org.marareih.haolei.quicklookup

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.lifecycle.SavedStateHandle
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.marareih.haolei.ui.quicklookup.QuickLookupIntroStage.ASK
import org.marareih.haolei.ui.quicklookup.QuickLookupIntroStage.ENABLED
import org.marareih.haolei.ui.quicklookup.QuickLookupIntroStage.HIDDEN
import org.marareih.haolei.ui.quicklookup.QuickLookupIntroStage.UNDECIDED
import org.marareih.haolei.ui.quicklookup.QuickLookupIntroViewModel
import java.io.File

/**
 * "Turn on Quick Lookup?" is asked once per launch of Haolei, every launch, until Quick Lookup is on. A launch is one
 * [QuickLookupIntroViewModel] (a new one each time the activity is opened); the settings repository is the real one, on a real
 * DataStore file, so "turned on" means exactly what the switch in Settings means.
 */
class IntroViewModelTest {
    @get:Rule val folder = TemporaryFolder()

    private lateinit var scope: CoroutineScope
    private lateinit var repo: QuickLookupSettingsRepository

    @Before fun setUp() {
        scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val file = File(folder.newFolder(), "ql.preferences_pb")
        repo = QuickLookupSettingsRepository(PreferenceDataStoreFactory.create(scope = scope, produceFile = { file }))
    }

    @After fun tearDown() = scope.cancel()

    /** One launch of Haolei. */
    private fun launch(handle: SavedStateHandle = SavedStateHandle()) = QuickLookupIntroViewModel(repo, handle)

    private fun enabled() = runBlocking { repo.current().enabled }

    @Test fun `nothing is shown until the setting has been read`() {
        assertEquals(UNDECIDED, launch().stage.value)
    }

    @Test fun `a fresh install is asked`() = runBlocking {
        val launch = launch()
        launch.decideNow(launchedByLink = false)
        assertEquals(ASK, launch.stage.value)
        assertFalse("asking does not turn anything on", enabled())
    }

    @Test fun `someone who already turned Quick Lookup on is never asked`() = runBlocking {
        repo.setEnabled(true)
        val launch = launch()
        launch.decideNow(launchedByLink = false)
        assertEquals(HIDDEN, launch.stage.value)
    }

    @Test fun `opened by a link, nobody is interrupted - and nothing is turned on`() = runBlocking {
        val launch = launch()
        launch.decideNow(launchedByLink = true)
        assertEquals(HIDDEN, launch.stage.value)
        assertFalse(enabled())
    }

    @Test fun `Not now hides it for this launch and the next launch asks again`() = runBlocking {
        val first = launch()
        first.decideNow(false)
        first.notNow()
        assertEquals(HIDDEN, first.stage.value)
        assertFalse("Not now must not change any setting", enabled())

        first.decideNow(false) // the same launch, asked to decide again (a recomposition, a rotation): still no
        assertEquals(HIDDEN, first.stage.value)

        val second = launch() // Haolei opened again
        second.decideNow(false)
        assertEquals(ASK, second.stage.value)
    }

    @Test fun `Turn on does what the switch in Settings does, then shows how to use it`() = runBlocking {
        val launch = launch()
        launch.decideNow(false)
        launch.turnOnNow()
        assertTrue(enabled())
        assertEquals(ENABLED, launch.stage.value)

        launch.finish()
        assertEquals(HIDDEN, launch.stage.value)
        assertTrue("finishing the how-to must keep Quick Lookup on", enabled())
    }

    @Test fun `once it is on, later launches never ask`() = runBlocking {
        val first = launch()
        first.decideNow(false)
        first.turnOnNow()
        first.finish()

        val next = launch()
        next.decideNow(false)
        assertEquals(HIDDEN, next.stage.value)
    }

    @Test fun `turning it off again in Settings brings the question back`() = runBlocking {
        repo.setEnabled(true)
        repo.setEnabled(false)
        val launch = launch()
        launch.decideNow(false)
        assertEquals(ASK, launch.stage.value)
    }

    @Test fun `Turn on only works from the question`() = runBlocking {
        val launch = launch()
        launch.turnOnNow() // not asked yet
        assertFalse(enabled())
        assertEquals(UNDECIDED, launch.stage.value)

        launch.decideNow(true) // opened by a link: hidden
        launch.turnOnNow()
        assertFalse(enabled())
    }

    @Test fun `the answer survives the activity being recreated`() = runBlocking {
        val handle = SavedStateHandle()
        val before = launch(handle)
        before.decideNow(false)
        before.notNow()

        val after = launch(handle) // same launch, new view model (the process was killed and restored)
        assertEquals(HIDDEN, after.stage.value)
        after.decideNow(false)
        assertEquals("not asked a second time in the same launch", HIDDEN, after.stage.value)
    }

    @Test fun `a question on screen is still on screen after the activity is recreated`() = runBlocking {
        val handle = SavedStateHandle()
        launch(handle).decideNow(false)
        assertEquals(ASK, launch(handle).stage.value)
    }
}
