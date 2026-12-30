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
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import org.marareih.haolei.MainActivity
import org.marareih.haolei.R
import org.marareih.haolei.data.local.LearningDao
import org.marareih.haolei.data.repository.UserPreferencesRepository
import org.marareih.haolei.di.ApplicationScope
import java.time.Duration
import java.time.LocalDateTime
import java.time.LocalTime
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

/** Daily "words are waiting" reminder: opt-in, at the hour the user picks, and only if something is actually due. */
@Singleton
class ReviewReminderScheduler @Inject constructor(
    @ApplicationContext private val context: Context,
    private val preferences: UserPreferencesRepository,
    @ApplicationScope private val scope: CoroutineScope,
) {
    fun initialize() {
        scope.launch {
            combine(preferences.reviewReminderFlow, preferences.reviewReminderHourFlow) { on, hour -> on to hour }
                .distinctUntilChanged()
                .collect { (on, hour) -> if (on) schedule(hour) else cancel() }
        }
    }

    private fun schedule(hour: Int) {
        val now = LocalDateTime.now()
        var next = now.toLocalDate().atTime(LocalTime.of(hour, 0))
        if (!next.isAfter(now)) next = next.plusDays(1)
        val request = PeriodicWorkRequestBuilder<ReviewReminderWorker>(24, TimeUnit.HOURS)
            .setInitialDelay(Duration.between(now, next).toMinutes().coerceAtLeast(1), TimeUnit.MINUTES)
            .build()
        WorkManager.getInstance(context).enqueueUniquePeriodicWork(WORK, ExistingPeriodicWorkPolicy.UPDATE, request)
    }

    private fun cancel() {
        WorkManager.getInstance(context).cancelUniqueWork(WORK)
    }

    private companion object {
        const val WORK = "review_reminder"
    }
}

@HiltWorker
class ReviewReminderWorker @AssistedInject constructor(
    @Assisted private val appContext: Context,
    @Assisted params: WorkerParameters,
    private val learning: LearningDao,
    private val clock: Clock,
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val now = clock.nowMillis()
        val due = learning.dueCount(now)
        val startOfDay = java.time.LocalDate.now().atStartOfDay(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli()
        // Nothing due, or the user already studied today: stay quiet.
        if (due == 0 || learning.reviewsSinceCount(startOfDay) > 0) return Result.success()
        if (!canNotify()) return Result.success()

        val manager = appContext.getSystemService(NotificationManager::class.java)
        if (manager.getNotificationChannel(CHANNEL_ID) == null) {
            manager.createNotificationChannel(
                NotificationChannel(CHANNEL_ID, "Study reminders", NotificationManager.IMPORTANCE_DEFAULT).apply {
                    description = "A daily reminder when words are due for review"
                }
            )
        }
        val open = PendingIntent.getActivity(
            appContext, 1,
            Intent(appContext, MainActivity::class.java).setData(android.net.Uri.parse("haolei-oss://learn")),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val notification = NotificationCompat.Builder(appContext, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setContentTitle("Time to practise")
            .setContentText(if (due == 1) "1 word is due for review." else "$due words are due for review.")
            .setContentIntent(open)
            .setAutoCancel(true)
            .build()
        try {
            NotificationManagerCompat.from(appContext).notify(NOTIFICATION_ID, notification)
        } catch (_: SecurityException) {
            // Permission revoked after the check above; the reminder is optional, so just skip it.
        }
        return Result.success()
    }

    private fun canNotify(): Boolean {
        val granted = Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
            ContextCompat.checkSelfPermission(appContext, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
        return granted && NotificationManagerCompat.from(appContext).areNotificationsEnabled()
    }

    private companion object {
        const val CHANNEL_ID = "study_reminders"
        const val NOTIFICATION_ID = 1002
    }
}
