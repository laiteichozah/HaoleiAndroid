package org.marareih.haolei.sync

import android.content.Context
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import org.marareih.haolei.data.repository.CreditsRepository

@HiltWorker
class SyncWorker @AssistedInject constructor(
    @Assisted appContext: Context,
    @Assisted workerParams: WorkerParameters,
    private val engine: SyncEngine,
    private val notifier: UpdateNotifier,
    private val credits: CreditsRepository,
) : CoroutineWorker(appContext, workerParams) {

    override suspend fun doWork(): Result {
        // Bounded retries: back-off is exponential, and after MAX_ATTEMPTS this run is abandoned. The periodic job
        // (or the next connectivity-constrained run) tries again later - there is no endless retry loop.
        if (runAttemptCount >= MAX_ATTEMPTS) return Result.failure()

        // The About screen's credits ride along with the dictionary's background update. They are rate-limited, never throw, and a
        // failure here does not change the outcome of the dictionary sync below.
        credits.load()
        credits.refresh()

        // New words are downloaded and installed right here, in the background, without asking. The person is only told
        // afterwards (and only when the update was significant and notifications are on).
        return when (val outcome = engine.sync(SyncTrigger.SCHEDULED)) {
            is SyncOutcome.Success -> {
                notifier.onSyncCompleted(outcome)
                Result.success()
            }
            is SyncOutcome.Skipped -> Result.success()
            is SyncOutcome.Failure -> if (outcome.retryable) Result.retry() else Result.failure()
        }
    }

    private companion object {
        const val MAX_ATTEMPTS = 5
    }
}
