package org.marareih.haolei.quicklookup

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class SettingsStoreTest {
    @get:Rule val folder = TemporaryFolder()

    private lateinit var scope: CoroutineScope
    private lateinit var file: File
    private lateinit var store: androidx.datastore.core.DataStore<androidx.datastore.preferences.core.Preferences>
    private lateinit var repo: QuickLookupSettingsRepository

    private fun open() {
        scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        store = PreferenceDataStoreFactory.create(scope = scope, produceFile = { file })
        repo = QuickLookupSettingsRepository(store)
    }

    @Before fun setUp() {
        file = File(folder.newFolder(), "ql.preferences_pb")
        open()
    }

    @After fun tearDown() = scope.cancel()

    private fun now() = runBlocking { repo.current() }

    @Test fun `everything is off or conservative by default`() {
        val s = now()
        assertFalse(s.enabled)
        assertFalse(s.floating)
        assertEquals(ClipboardOnOpen.OFF, s.onOpen)
        assertFalse(s.notificationShortcut)
        assertTrue(s.showPronunciation)
        assertTrue(s.showExamples)
        assertEquals(10, s.durationSeconds)
        assertEquals(PopupPosition.BOTTOM, s.position)
        assertEquals(PopupTheme.APP, s.theme)
        assertEquals(PopupTextSize.DEFAULT, s.textSize)
        assertEquals(60, s.maxChars)
    }

    @Test fun `every setting is saved and read back`() = runBlocking {
        repo.setEnabled(true); repo.setFloating(true); repo.setOnOpen(ClipboardOnOpen.AUTO)
        repo.setNotificationShortcut(true); repo.setShowPronunciation(false); repo.setShowExamples(false)
        repo.setDurationSeconds(30); repo.setPosition(PopupPosition.TOP); repo.setTheme(PopupTheme.DARK)
        repo.setTextSize(PopupTextSize.LARGE); repo.setMaxChars(120)
        val s = repo.current()
        assertEquals(
            QuickLookupSettings(
                enabled = true, floating = true, onOpen = ClipboardOnOpen.AUTO, notificationShortcut = true,
                showPronunciation = false, showExamples = false, durationSeconds = 30, position = PopupPosition.TOP,
                theme = PopupTheme.DARK, textSize = PopupTextSize.LARGE, maxChars = 120,
            ),
            s,
        )
    }

    @Test fun `settings survive a restart`() = runBlocking {
        repo.setEnabled(true); repo.setPosition(PopupPosition.MIDDLE); repo.setMaxChars(80)
        scope.cancel() // the process dies
        kotlinx.coroutines.delay(100)
        open()
        val after = repo.current()
        assertTrue(after.enabled)
        assertEquals(PopupPosition.MIDDLE, after.position)
        assertEquals(80, after.maxChars)
    }

    @Test fun `reset returns every setting to its default, including turning the feature off`() = runBlocking {
        repo.setEnabled(true); repo.setFloating(true); repo.setDurationSeconds(0); repo.setTheme(PopupTheme.LIGHT)
        repo.reset()
        assertEquals(QuickLookupSettings(), repo.current())
    }

    @Test fun `reset leaves other preferences alone`() = runBlocking {
        val theme = stringPreferencesKey("theme")
        store.edit { it[theme] = "FOREST" }
        repo.setEnabled(true)
        repo.reset()
        assertEquals("FOREST", store.data.first()[theme])
    }

    @Test fun `out of range values are clamped when written and when read`() = runBlocking {
        repo.setDurationSeconds(99_999)
        repo.setMaxChars(1)
        assertEquals(120, repo.current().durationSeconds)
        assertEquals(ClipboardTextProcessor.MIN_MAX_CHARS, repo.current().maxChars)
        repo.setMaxChars(10_000)
        assertEquals(ClipboardTextProcessor.MAX_MAX_CHARS, repo.current().maxChars)
        // a file written by something else can hold anything
        store.edit { it[intPreferencesKey("ql_duration")] = -7; it[intPreferencesKey("ql_max_chars")] = 5_000 }
        assertEquals(0, repo.current().durationSeconds)
        assertEquals(ClipboardTextProcessor.MAX_MAX_CHARS, repo.current().maxChars)
    }

    @Test fun `unknown enum names fall back to the default instead of crashing`() = runBlocking {
        store.edit {
            it[stringPreferencesKey("ql_position")] = "SIDEWAYS"
            it[stringPreferencesKey("ql_theme")] = ""
            it[stringPreferencesKey("ql_on_open")] = "maybe"
            it[stringPreferencesKey("ql_text_size")] = "HUGE"
        }
        val s = repo.current()
        assertEquals(PopupPosition.BOTTOM, s.position)
        assertEquals(PopupTheme.APP, s.theme)
        assertEquals(ClipboardOnOpen.OFF, s.onOpen)
        assertEquals(PopupTextSize.DEFAULT, s.textSize)
    }

    @Test fun `the settings flow emits only real changes`() = runBlocking {
        val seen = java.util.Collections.synchronizedList(mutableListOf<Boolean>())
        val job = scope.launch(Dispatchers.IO) { repo.settings.collect { seen += it.enabled } }
        kotlinx.coroutines.delay(150)
        repo.setEnabled(false) // same as the default: nothing new to say
        kotlinx.coroutines.delay(50)
        repo.setEnabled(true)
        kotlinx.coroutines.delay(50)
        repo.setEnabled(true)
        kotlinx.coroutines.delay(150)
        job.cancel()
        assertEquals(listOf(false, true), seen.toList())
    }
}
