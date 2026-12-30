package org.marareih.haolei.sync

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.first
import org.marareih.haolei.MainActivity
import org.marareih.haolei.R
import org.marareih.haolei.data.repository.UserPreferencesRepository
import javax.inject.Inject
import javax.inject.Singleton

/**
 * One quiet notification after a *significant* background update - never one per word. It is opt-in
 * (Settings > Notify about dictionary updates), respects the system notification permission and channel settings,
 * and is silent in the sense that it uses a low-importance channel.
 */
@Singleton
class UpdateNotifier @Inject constructor(
    @ApplicationContext private val context: Context,
    private val preferences: UserPreferencesRepository,
) {
    suspend fun onSyncCompleted(outcome: SyncOutcome.Success) {
        if (outcome.changes < MIN_CHANGES_TO_NOTIFY) return
        if (!preferences.notifyOnUpdatesFlow.first()) return
        if (!canPostNotifications()) return

        ensureChannel()
        val open = PendingIntent.getActivity(
            context, 0, Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val text = if (outcome.mode == SyncMode.SNAPSHOT) {
            "The latest dictionary is ready to use offline."
        } else {
            "${outcome.changes} words were added or improved."
        }
        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setContentTitle("Haolei dictionary updated")
            .setContentText(text)
            .setContentIntent(open)
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .build()
        try {
            NotificationManagerCompat.from(context).notify(NOTIFICATION_ID, notification)
        } catch (_: SecurityException) {
            // The user revoked the notification permission between the check above and this call: nothing to show.
        }
    }

    fun canPostNotifications(): Boolean {
        val granted = Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
        return granted && NotificationManagerCompat.from(context).areNotificationsEnabled()
    }

    private fun ensureChannel() {
        val manager = context.getSystemService(NotificationManager::class.java)
        if (manager.getNotificationChannel(CHANNEL_ID) == null) {
            manager.createNotificationChannel(
                NotificationChannel(CHANNEL_ID, "Dictionary updates", NotificationManager.IMPORTANCE_LOW).apply {
                    description = "A quiet note when a significant dictionary update has been installed"
                }
            )
        }
    }

    private companion object {
        const val CHANNEL_ID = "dictionary_updates"
        const val NOTIFICATION_ID = 1001
        const val MIN_CHANGES_TO_NOTIFY = 10
    }
}
