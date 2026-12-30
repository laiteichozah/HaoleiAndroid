package org.marareih.haolei

import android.app.Activity
import android.app.Application
import android.os.Bundle
import androidx.hilt.work.HiltWorkerFactory
import androidx.work.Configuration
import dagger.hilt.android.HiltAndroidApp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import org.marareih.haolei.data.local.DictionaryInitializer
import org.marareih.haolei.data.repository.CreditsRepository
import org.marareih.haolei.data.repository.SuggestionRepository
import org.marareih.haolei.data.repository.WordOfTheDayRefresh
import org.marareih.haolei.data.repository.WordOfTheDayRepository
import org.marareih.haolei.di.ApplicationScope
import org.marareih.haolei.quicklookup.QuickLookupCoordinator
import org.marareih.haolei.sync.ReviewReminderScheduler
import org.marareih.haolei.sync.SyncManager
import org.marareih.haolei.widget.updateWordOfTheDayWidgets
import javax.inject.Inject

@HiltAndroidApp
class HaoleiApp : Application(), Configuration.Provider {

    @Inject lateinit var workerFactory: HiltWorkerFactory
    @Inject lateinit var initializer: DictionaryInitializer
    @Inject lateinit var syncManager: SyncManager
    @Inject lateinit var suggestions: SuggestionRepository
    @Inject lateinit var reminders: ReviewReminderScheduler
    @Inject lateinit var quickLookup: QuickLookupCoordinator
    @Inject lateinit var credits: CreditsRepository
    @Inject lateinit var wordOfTheDay: WordOfTheDayRepository
    @Inject @field:ApplicationScope lateinit var appScope: CoroutineScope

    override val workManagerConfiguration: Configuration
        get() = Configuration.Builder().setWorkerFactory(workerFactory).build()

    override fun onCreate() {
        super.onCreate()
        // Order matters: the local dictionary is made usable first (offline, no network), then background work is
        // scheduled. Sync workers wait on the initializer, so they can never race the bundled-data merge.
        initializer.start()
        syncManager.initialize()
        reminders.initialize()
        quickLookup.initialize()
        appScope.launch { suggestions.scheduleFlushIfPending() }
        // The About screen's credits are shown from the copy on the device at once; this brings in what changed on the server
        // (rate-limited, and a failure changes nothing).
        appScope.launch { credits.load(); credits.refresh() }
        // The Word of the Day comes from the server only. What the phone used to pick for itself is dropped, and the server is asked
        // (a conditional request: a 304 costs almost nothing) when the app starts and every time it comes back to the foreground.
        appScope.launch { wordOfTheDay.forgetLocalPicks() }
        registerActivityLifecycleCallbacks(OnForeground { refreshWordOfTheDay() })
    }

    private fun refreshWordOfTheDay() {
        appScope.launch {
            // Repaint the widget only when the word it shows is now a different one. Never throws; a failure changes nothing.
            if (wordOfTheDay.refresh() == WordOfTheDayRefresh.Changed) updateWordOfTheDayWidgets(this@HaoleiApp)
        }
    }
}

/**
 * Calls [onForeground] when the first of the app's activities starts: a cold start, or a return from the background. (A rotation
 * counts too; the repository sends at most one request a minute, so that costs nothing.)
 */
private class OnForeground(private val onForeground: () -> Unit) : Application.ActivityLifecycleCallbacks {
    private var started = 0

    override fun onActivityStarted(activity: Activity) {
        if (started++ == 0) onForeground()
    }

    override fun onActivityStopped(activity: Activity) {
        started = (started - 1).coerceAtLeast(0)
    }

    override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) = Unit
    override fun onActivityResumed(activity: Activity) = Unit
    override fun onActivityPaused(activity: Activity) = Unit
    override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) = Unit
    override fun onActivityDestroyed(activity: Activity) = Unit
}
