package org.marareih.haolei.widget

import android.content.Context
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.updateAll
import androidx.hilt.work.HiltWorker
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import org.marareih.haolei.data.repository.WordOfTheDayRefresh
import org.marareih.haolei.data.repository.WordOfTheDayRepository
import java.util.concurrent.CancellationException
import java.util.concurrent.TimeUnit

class WotdWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = WotdWidget()

    /** First widget placed: start refreshing it, so the word changes at midnight (UTC) without the app being opened. */
    override fun onEnabled(context: Context) {
        super.onEnabled(context)
        WorkManager.getInstance(context).enqueueUniquePeriodicWork(
            REFRESH_WORK,
            ExistingPeriodicWorkPolicy.KEEP,
            PeriodicWorkRequestBuilder<WidgetRefreshWorker>(3, TimeUnit.HOURS)
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()) // nothing to ask offline
                .build(),
        )
    }

    /** Last widget removed: stop the background work. */
    override fun onDisabled(context: Context) {
        super.onDisabled(context)
        WorkManager.getInstance(context).cancelUniqueWork(REFRESH_WORK)
    }

    private companion object {
        const val REFRESH_WORK = "wotd_widget_refresh"
    }
}

/**
 * Asks the server for today's word, then repaints the widgets - but only if the word they should show is now a different one (or none).
 * A failed request leaves the widgets exactly as they are; there is no fallback to a word the phone chooses.
 */
@HiltWorker
class WidgetRefreshWorker @AssistedInject constructor(
    @Assisted appContext: Context,
    @Assisted params: WorkerParameters,
    private val wordOfTheDay: WordOfTheDayRepository,
) : CoroutineWorker(appContext, params) {
    override suspend fun doWork(): Result {
        if (wordOfTheDay.refresh(force = true) == WordOfTheDayRefresh.Changed) updateWordOfTheDayWidgets(applicationContext)
        return Result.success()
    }
}

/** Repaints every placed Word-of-the-Day widget from what the phone now holds. Never throws (except cancellation). */
suspend fun updateWordOfTheDayWidgets(context: Context) {
    try {
        WotdWidget().updateAll(context)
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        // A widget that cannot be repainted right now is repainted by the next refresh.
    }
}
