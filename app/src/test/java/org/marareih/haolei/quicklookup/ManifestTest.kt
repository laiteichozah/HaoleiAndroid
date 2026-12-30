package org.marareih.haolei.quicklookup

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import androidx.compose.material3.Text
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.marareih.haolei.testing.TestData

/** What Haolei asks Android for. These tests are the "no unnecessary permissions" rule, written down. */
@RunWith(AndroidJUnit4::class)
class ManifestTest {
    private lateinit var context: Context
    private lateinit var pm: PackageManager

    @Before fun setUp() {
        context = TestData.context()
        pm = context.packageManager
    }

    private val requested: Set<String>
        get() = pm.getPackageInfo(context.packageName, PackageManager.GET_PERMISSIONS).requestedPermissions.orEmpty().toSet()

    @Test fun `the only feature permission added is Display over other apps, and it is a request not a grant`() {
        assertTrue("android.permission.SYSTEM_ALERT_WINDOW" in requested)
        assertTrue("android.permission.POST_NOTIFICATIONS" in requested)
        // Nothing is granted automatically: the user grants it on an Android settings page.
        assertFalse(org.marareih.haolei.quicklookup.OverlayPermission.isGranted(context))
    }

    @Test fun `none of the permissions Quick Lookup could be tempted to use are requested`() {
        val forbidden = listOf(
            "android.permission.RECORD_AUDIO", "android.permission.READ_CONTACTS", "android.permission.WRITE_CONTACTS",
            "android.permission.ACCESS_FINE_LOCATION", "android.permission.ACCESS_COARSE_LOCATION", "android.permission.ACCESS_BACKGROUND_LOCATION",
            "android.permission.CAMERA", "android.permission.READ_CLIPBOARD_IN_BACKGROUND", "android.permission.BIND_ACCESSIBILITY_SERVICE",
            "android.permission.PACKAGE_USAGE_STATS", "android.permission.READ_LOGS", "android.permission.QUERY_ALL_PACKAGES",
            "android.permission.FOREGROUND_SERVICE_SPECIAL_USE", "android.permission.FOREGROUND_SERVICE_DATA_SYNC",
            "android.permission.READ_EXTERNAL_STORAGE", "android.permission.WRITE_EXTERNAL_STORAGE", "android.permission.READ_SMS",
        )
        assertEquals(emptyList<String>(), forbidden.filter { it in requested })
    }

    @Test fun `no accessibility service and no input method is declared`() {
        val services = pm.getPackageInfo(context.packageName, PackageManager.GET_SERVICES or PackageManager.GET_DISABLED_COMPONENTS).services.orEmpty()
        assertEquals(emptyList<String>(), services.filter { it.permission == "android.permission.BIND_ACCESSIBILITY_SERVICE" }.map { it.name })
        assertEquals(emptyList<String>(), services.filter { it.permission == "android.permission.BIND_INPUT_METHOD" }.map { it.name })
    }

    @Test fun `the overlay service is private and is not a foreground service`() {
        val service = pm.getServiceInfo(ComponentName(context, QuickLookupOverlayService::class.java), 0)
        assertFalse(service.exported)
        assertEquals(0, service.foregroundServiceType)
    }

    @Test fun `the lookup activity is private, short lived and kept out of recents`() {
        val info = pm.getActivityInfo(ComponentName(context, QuickLookupActivity::class.java), 0)
        assertFalse(info.exported)
        assertTrue(info.flags and android.content.pm.ActivityInfo.FLAG_EXCLUDE_FROM_RECENTS != 0)
        assertTrue(info.flags and android.content.pm.ActivityInfo.FLAG_NO_HISTORY != 0)
    }

    @Test fun `the public entry points are disabled until the feature is switched on`() {
        for (name in listOf(QuickLookupComponents.SELECTION_MENU, QuickLookupComponents.SHARE_SHEET)) {
            val info = pm.getActivityInfo(ComponentName(context, name), PackageManager.MATCH_DISABLED_COMPONENTS)
            assertTrue("$name is exported to receive the intent", info.exported)
            assertFalse("$name must start disabled", info.enabled)
        }
        val tile = pm.getServiceInfo(ComponentName(context, QuickLookupComponents.TILE), PackageManager.MATCH_DISABLED_COMPONENTS)
        assertFalse(tile.enabled)
    }
}

/**
 * The overlay window's own bookkeeping; what it looks like on screen is checked on a real device.
 *
 * It runs real Compose outside a Compose test rule, so it gets its own Robolectric SDK (and with it its own sandbox):
 * otherwise Compose state it leaves behind makes the *next* Compose UI test in the same sandbox fail to go idle.
 */
@RunWith(AndroidJUnit4::class)
@org.robolectric.annotation.Config(sdk = [33])
class OverlayWindowTest {
    private fun window() = QuickLookupOverlayWindow(TestData.context(), PopupPosition.BOTTOM) { _, _ -> Text("popup") }

    @Test fun `a window can be shown, shown again, moved and removed`() {
        val w = window()
        assertFalse(w.isShowing)
        assertTrue(w.show())
        assertTrue(w.isShowing)
        assertTrue(w.show()) // idempotent: never a second window
        w.refresh()
        w.remove()
        assertFalse(w.isShowing)
        w.remove() // removing twice is harmless
        w.refresh() // and so is refreshing a window that is gone
    }
}
