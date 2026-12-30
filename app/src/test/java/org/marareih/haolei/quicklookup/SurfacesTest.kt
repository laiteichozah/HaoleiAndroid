package org.marareih.haolei.quicklookup

import android.app.NotificationManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.marareih.haolei.sync.UpdateNotifier
import org.marareih.haolei.testing.TestData
import org.robolectric.Shadows.shadowOf
import java.io.File

/** What the Quick Lookup settings do to Android: menu entries, tile, shortcut, notification, and the intents they carry. */
@RunWith(AndroidJUnit4::class)
class SurfacesTest {
    @get:Rule val folder = TemporaryFolder()

    private lateinit var context: Context
    private lateinit var scope: CoroutineScope
    private lateinit var settings: QuickLookupSettingsRepository
    private lateinit var permission: UpdateNotifier
    private lateinit var coordinator: QuickLookupCoordinator

    @Before fun setUp() {
        context = TestData.context()
        scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        settings = QuickLookupSettingsRepository(PreferenceDataStoreFactory.create(scope = scope, produceFile = { File(folder.newFolder(), "s.preferences_pb") }))
        permission = mockk()
        every { permission.canPostNotifications() } returns true
        coordinator = QuickLookupCoordinator(context, settings, QuickLookupNotifier(context, permission), scope)
        coordinator.initialize()
    }

    @After fun tearDown() = runBlocking { (scope.coroutineContext[kotlinx.coroutines.Job] as kotlinx.coroutines.Job).cancelAndJoin() }

    private fun state(name: String) = context.packageManager.getComponentEnabledSetting(ComponentName(context, name))

    private fun waitFor(what: String, check: () -> Boolean) {
        val deadline = System.currentTimeMillis() + 5_000
        while (!check()) {
            check(System.currentTimeMillis() < deadline) { "timed out waiting for $what" }
            runBlocking { delay(25) }
        }
    }

    private val notifications get() = shadowOf(context.getSystemService(NotificationManager::class.java)).allNotifications

    @Test fun `Haolei is absent from other apps' menus until the feature is turned on`() {
        waitFor("disabled entries") { QuickLookupComponents.ALL.all { state(it) == PackageManager.COMPONENT_ENABLED_STATE_DISABLED } }
        runBlocking { settings.setEnabled(true) }
        waitFor("enabled entries") { QuickLookupComponents.ALL.all { state(it) == PackageManager.COMPONENT_ENABLED_STATE_ENABLED } }
        runBlocking { settings.setEnabled(false) }
        waitFor("disabled again") { QuickLookupComponents.ALL.all { state(it) == PackageManager.COMPONENT_ENABLED_STATE_DISABLED } }
    }

    @Test fun `the selection menu share sheet and tile are declared in the manifest and start out disabled`() {
        val pm = context.packageManager
        val menu = pm.queryIntentActivities(
            Intent(Intent.ACTION_PROCESS_TEXT).setType("text/plain").setPackage(context.packageName), PackageManager.MATCH_DISABLED_COMPONENTS,
        )
        assertTrue("PROCESS_TEXT alias missing", menu.any { it.activityInfo.name == QuickLookupComponents.SELECTION_MENU })
        val share = pm.queryIntentActivities(
            Intent(Intent.ACTION_SEND).setType("text/plain").setPackage(context.packageName), PackageManager.MATCH_DISABLED_COMPONENTS,
        )
        assertTrue("SEND alias missing", share.any { it.activityInfo.name == QuickLookupComponents.SHARE_SHEET })
        val tiles = pm.queryIntentServices(
            Intent("android.service.quicksettings.action.QS_TILE").setPackage(context.packageName), PackageManager.MATCH_DISABLED_COMPONENTS,
        )
        assertTrue("tile service missing", tiles.any { it.serviceInfo.name == QuickLookupComponents.TILE })
        assertEquals("android.permission.BIND_QUICK_SETTINGS_TILE", tiles.first { it.serviceInfo.name == QuickLookupComponents.TILE }.serviceInfo.permission)
    }

    @Test fun `no notification until the user asks for the shortcut`() {
        runBlocking { settings.setEnabled(true) }
        runBlocking { delay(300) }
        assertTrue(notifications.isEmpty())
    }

    @Test fun `the notification shortcut is silent, carries no text and opens the lookup`() {
        runBlocking { settings.setEnabled(true); settings.setNotificationShortcut(true) }
        waitFor("notification") { notifications.isNotEmpty() }
        val n = notifications.single()
        assertEquals("Haolei Quick Lookup", n.extras.getString("android.title"))
        assertEquals("Look up copied text", n.actions.single().title.toString())
        assertTrue(n.flags and android.app.Notification.FLAG_ONGOING_EVENT != 0)
        val channel = context.getSystemService(NotificationManager::class.java).getNotificationChannel("quick_lookup_shortcut")
        assertEquals(NotificationManager.IMPORTANCE_MIN, channel.importance)
        val target = shadowOf(n.actions.single().actionIntent).savedIntent
        assertEquals(QuickLookupActivity.ACTION_LOOKUP_CLIPBOARD, target.action)
        assertEquals(QuickLookupActivity::class.java.name, target.component!!.className)
    }

    @Test fun `turning the feature or the shortcut off removes the notification`() {
        runBlocking { settings.setEnabled(true); settings.setNotificationShortcut(true) }
        waitFor("notification") { notifications.isNotEmpty() }
        runBlocking { settings.setNotificationShortcut(false) }
        waitFor("notification removed") { notifications.isEmpty() }
        runBlocking { settings.setNotificationShortcut(true) }
        waitFor("notification again") { notifications.isNotEmpty() }
        runBlocking { settings.setEnabled(false) }
        waitFor("notification removed by master switch") { notifications.isEmpty() }
    }

    @Test fun `without notification permission nothing is posted`() {
        every { permission.canPostNotifications() } returns false
        runBlocking { settings.setEnabled(true); settings.setNotificationShortcut(true) }
        runBlocking { delay(400) }
        assertTrue(notifications.isEmpty())
    }

    @Test fun `the launcher shortcut exists only while the feature is on`() {
        val manager = androidx.core.content.pm.ShortcutManagerCompat.getDynamicShortcuts(context)
        assertTrue(manager.none { it.id == "quick_lookup_clipboard" })
        runBlocking { settings.setEnabled(true) }
        waitFor("shortcut") { androidx.core.content.pm.ShortcutManagerCompat.getDynamicShortcuts(context).any { it.id == "quick_lookup_clipboard" } }
        val shortcut = androidx.core.content.pm.ShortcutManagerCompat.getDynamicShortcuts(context).single { it.id == "quick_lookup_clipboard" }
        assertEquals(QuickLookupActivity.ACTION_LOOKUP_CLIPBOARD, shortcut.intent.action)
        runBlocking { settings.setEnabled(false) }
        waitFor("shortcut removed") { androidx.core.content.pm.ShortcutManagerCompat.getDynamicShortcuts(context).none { it.id == "quick_lookup_clipboard" } }
    }

    // ---- intents ----

    @Test fun `the clipboard intent opens the lookup screen in its own task`() {
        val intent = QuickLookupActivity.clipboardIntent(context)
        assertEquals(QuickLookupActivity.ACTION_LOOKUP_CLIPBOARD, intent.action)
        assertTrue(intent.flags and Intent.FLAG_ACTIVITY_NEW_TASK != 0)
        assertEquals(context.packageName, intent.component!!.packageName)
    }

    @Test fun `a text intent carries the text to the activity and nothing else`() {
        val intent = QuickLookupActivity.textIntent(context, "hello")
        assertEquals(QuickLookupActivity.ACTION_LOOKUP_TEXT, intent.action)
        assertEquals("hello", intent.getStringExtra(QuickLookupActivity.EXTRA_TEXT))
        assertEquals(setOf(QuickLookupActivity.EXTRA_TEXT), intent.extras!!.keySet())
    }

    @Test fun `overlay service requests survive the intent round trip`() {
        listOf(
            LookupRequest.Text("hello world"),
            LookupRequest.Problem(LookupProblem.SENSITIVE),
            LookupRequest.Problem(LookupProblem.URL_OR_EMAIL),
        ).forEach { request ->
            val intent = QuickLookupOverlayService.intent(context, request)
            assertEquals(request, QuickLookupOverlayService.requestFrom(intent))
        }
    }

    @Test fun `malformed overlay intents are ignored`() {
        assertNull(QuickLookupOverlayService.requestFrom(null))
        assertNull(QuickLookupOverlayService.requestFrom(Intent()))
        assertNull(QuickLookupOverlayService.requestFrom(Intent().putExtra("org.marareih.haolei.extra.OVERLAY_TEXT", "  ")))
        assertNull(QuickLookupOverlayService.requestFrom(Intent().putExtra("org.marareih.haolei.extra.OVERLAY_PROBLEM", "NO_SUCH_PROBLEM")))
    }

    @Test fun `the overlay permission page is for Haolei's own package`() {
        val intent = OverlayPermission.settingsIntent(context)
        assertEquals(android.provider.Settings.ACTION_MANAGE_OVERLAY_PERMISSION, intent.action)
        assertEquals("package:${context.packageName}", intent.dataString)
        assertNotNull(intent)
        assertFalse(OverlayPermission.isGranted(context).also { org.robolectric.shadows.ShadowSettings.setCanDrawOverlays(false) })
    }
}
