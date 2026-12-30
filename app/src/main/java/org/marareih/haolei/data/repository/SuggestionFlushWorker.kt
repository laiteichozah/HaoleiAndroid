package org.marareih.haolei.data.repository

import android.content.Context
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject

/** Sends suggestions that were written offline. Runs only with a network; bounded retries, then gives up until next time. */
@HiltWorker
class SuggestionFlushWorker @AssistedInject constructor(
    @Assisted context: Context,
    @Assisted params: WorkerParameters,
    private val suggestions: SuggestionRepository,
) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        if (runAttemptCount >= MAX_RUNS) return Result.failure()
        return if (suggestions.flushQueue()) Result.success() else Result.retry()
    }

    private companion object {
        const val MAX_RUNS = 6
    }
}
