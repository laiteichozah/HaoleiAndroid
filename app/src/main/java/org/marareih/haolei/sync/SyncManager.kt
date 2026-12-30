package org.marareih.haolei.sync

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import org.marareih.haolei.data.repository.UserPreferencesRepository
import org.marareih.haolei.di.ApplicationScope
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Schedules background dictionary updates from the user's settings.
 *
 *  * One *unique* periodic job (12 h, 3 h flex) - `UPDATE` policy, so a changed Wi-Fi-only setting re-schedules
 *    it instead of creating a second job.
 *  * One *unique* catch-up job that fires as soon as the network constraint is met, so a fresh install or a long
 *    offline spell is brought up to date without waiting half a day.
 *  * Both require the battery not to be low and never run when automatic sync is off.
 *  * Retries use exponential back-off and are capped in [SyncWorker]; permanent errors are not retried.
 *
 * Manual "Sync now" does not go through WorkManager - it calls [SyncEngine] directly so the result is immediate.
 */
@Singleton
class SyncManager @Inject constructor(
    @ApplicationContext private val context: Context,
    private val preferences: UserPreferencesRepository,
    @ApplicationScope private val scope: CoroutineScope,
) {
    fun initialize() {
        scope.launch {
            var first = true
            combine(preferences.autoSyncFlow, preferences.wifiOnlyFlow) { auto, wifiOnly -> auto to wifiOnly }
                .distinctUntilChanged()
                .collect { (auto, wifiOnly) ->
                    if (auto) schedule(wifiOnly, replaceCatchUp = !first) else cancel()
                    first = false
                }
        }
    }

    private fun schedule(wifiOnly: Boolean, replaceCatchUp: Boolean) {
        val constraints = Constraints.Builder()
            .setRequiredNetworkType(if (wifiOnly) NetworkType.UNMETERED else NetworkType.CONNECTED)
            .setRequiresBatteryNotLow(true)
            .build()
        val workManager = WorkManager.getInstance(context)

        workManager.enqueueUniquePeriodicWork(
            PERIODIC_WORK,
            ExistingPeriodicWorkPolicy.UPDATE,
            PeriodicWorkRequestBuilder<SyncWorker>(12, TimeUnit.HOURS, 3, TimeUnit.HOURS)
                .setConstraints(constraints)
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.MINUTES)
                .build(),
        )

        workManager.enqueueUniqueWork(
            CATCH_UP_WORK,
            // KEEP on app start so we never restart a job that is already running; REPLACE when the user changed the
            // network setting, because the old job still carries the old constraint.
            if (replaceCatchUp) ExistingWorkPolicy.REPLACE else ExistingWorkPolicy.KEEP,
            OneTimeWorkRequestBuilder<SyncWorker>()
                .setConstraints(constraints)
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 5, TimeUnit.MINUTES)
                .build(),
        )
    }

    private fun cancel() {
        val workManager = WorkManager.getInstance(context)
        workManager.cancelUniqueWork(PERIODIC_WORK)
        workManager.cancelUniqueWork(CATCH_UP_WORK)
    }

    companion object {
        const val PERIODIC_WORK = "dictionary_sync_periodic"
        const val CATCH_UP_WORK = "dictionary_sync_catch_up"
    }
}
