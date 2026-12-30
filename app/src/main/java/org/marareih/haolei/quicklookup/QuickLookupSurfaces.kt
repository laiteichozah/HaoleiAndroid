package org.marareih.haolei.quicklookup

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.pm.ShortcutInfoCompat
import androidx.core.content.pm.ShortcutManagerCompat
import androidx.core.graphics.drawable.IconCompat
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import org.marareih.haolei.R
import org.marareih.haolei.di.ApplicationScope
import org.marareih.haolei.sync.UpdateNotifier
import javax.inject.Inject
import javax.inject.Singleton

/** Names of the manifest components that make Quick Lookup appear in Android. Disabled until the feature is turned on. */
object QuickLookupComponents {
    private const val PACKAGE = "org.marareih.haolei.quicklookup"
    const val SELECTION_MENU = "$PACKAGE.SelectionMenuEntry"
    const val SHARE_SHEET = "$PACKAGE.ShareSheetEntry"
    const val TILE = "$PACKAGE.QuickLookupTileService"
    val ALL = listOf(SELECTION_MENU, SHARE_SHEET, TILE)
}

/**
 * The quiet notification shortcut: one low-priority, silent entry in the notification shade with a "Look up copied text"
 * action. It never shows the clipboard (it cannot read it) and carries no personal data.
 */
@Singleton
class QuickLookupNotifier @Inject constructor(
    @ApplicationContext private val context: Context,
    private val permission: UpdateNotifier,
) {
    fun canPost(): Boolean = permission.canPostNotifications()

    /** Posts the shortcut when [show] and Android allows it; removes it otherwise. */
    fun sync(show: Boolean) {
        val manager = NotificationManagerCompat.from(context)
        if (!show || !canPost()) {
            manager.cancel(NOTIFICATION_ID)
            return
        }
        ensureChannel()
        val open = PendingIntent.getActivity(
            context, REQUEST_CODE, QuickLookupActivity.clipboardIntent(context),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_quick_lookup)
            .setContentTitle("Haolei Quick Lookup")
            .setContentText("Copy a word, then tap here to look it up")
            .setContentIntent(open)
            .addAction(R.drawable.ic_quick_lookup, "Look up copied text", open)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setShowWhen(false)
            .setPriority(NotificationCompat.PRIORITY_MIN)
            .setCategory(NotificationCompat.CATEGORY_RECOMMENDATION)
            .build()
        try {
            manager.notify(NOTIFICATION_ID, notification)
        } catch (_: SecurityException) {
            // Permission revoked between the check and the call: the shortcut is optional, so show nothing.
        }
    }

    private fun ensureChannel() {
        val manager = context.getSystemService(NotificationManager::class.java)
        if (manager.getNotificationChannel(CHANNEL_ID) == null) {
            manager.createNotificationChannel(
                NotificationChannel(CHANNEL_ID, "Quick Lookup shortcut", NotificationManager.IMPORTANCE_MIN).apply {
                    description = "A silent shortcut in the notification shade to look up a word you copied"
                    setShowBadge(false)
                }
            )
        }
    }

    private companion object {
        const val CHANNEL_ID = "quick_lookup_shortcut"
        const val NOTIFICATION_ID = 1003
        const val REQUEST_CODE = 3
    }
}

/**
 * Keeps Android's view of Quick Lookup in step with the setting. While the feature is off, Haolei does not appear in the
 * text-selection menu or the Share sheet, has no Quick Settings tile and no launcher shortcut, and posts no notification:
 * the manifest declares those entries disabled and this turns them on only when the user does.
 */
@Singleton
class QuickLookupCoordinator @Inject constructor(
    @ApplicationContext private val context: Context,
    private val settingsRepository: QuickLookupSettingsRepository,
    private val notifier: QuickLookupNotifier,
    @ApplicationScope private val scope: CoroutineScope,
) {
    fun initialize() {
        scope.launch {
            settingsRepository.settings
                .map { it.enabled to (it.enabled && it.notificationShortcut) }
                .distinctUntilChanged()
                .collect { (enabled, notification) ->
                    // Android-side bookkeeping (component states, notification, shortcut) is a convenience: if the system
                    // refuses any of it, the app must keep running and the next change gets a fresh attempt.
                    try {
                        setEntryPoints(enabled)
                        notifier.sync(notification)
                        setShortcut(enabled)
                    } catch (e: kotlinx.coroutines.CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        org.marareih.haolei.util.CrashReporter.reportError(e, "Quick lookup entry points")
                    }
                }
        }
    }

    private fun setEntryPoints(enabled: Boolean) {
        val packageManager = context.packageManager
        val wanted = if (enabled) PackageManager.COMPONENT_ENABLED_STATE_ENABLED else PackageManager.COMPONENT_ENABLED_STATE_DISABLED
        for (name in QuickLookupComponents.ALL) {
            val component = ComponentName(context, name)
            if (packageManager.getComponentEnabledSetting(component) != wanted) {
                packageManager.setComponentEnabledSetting(component, wanted, PackageManager.DONT_KILL_APP)
            }
        }
    }

    private fun setShortcut(enabled: Boolean) {
        try {
            if (enabled) {
                val shortcut = ShortcutInfoCompat.Builder(context, SHORTCUT_ID)
                    .setShortLabel("Look up copied text")
                    .setLongLabel("Look up the copied word in the dictionary")
                    .setIcon(IconCompat.createWithResource(context, R.drawable.ic_quick_lookup))
                    .setIntent(QuickLookupActivity.clipboardIntent(context))
                    .build()
                ShortcutManagerCompat.pushDynamicShortcut(context, shortcut)
            } else {
                ShortcutManagerCompat.removeDynamicShortcuts(context, listOf(SHORTCUT_ID))
            }
        } catch (_: RuntimeException) {
            // Shortcuts are a convenience; a launcher that refuses them must not affect anything else.
        }
    }

    private companion object {
        const val SHORTCUT_ID = "quick_lookup_clipboard"
    }
}
