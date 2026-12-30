package org.marareih.haolei.quicklookup

import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.hardware.display.DisplayManager
import android.net.Uri
import android.os.Build
import android.os.IBinder
import android.view.Display
import android.view.WindowManager
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.key
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import org.marareih.haolei.MainActivity
import org.marareih.haolei.data.repository.UserPreferencesRepository
import org.marareih.haolei.ui.quicklookup.QuickLookupPopup
import org.marareih.haolei.ui.quicklookup.QuickLookupTheme
import org.marareih.haolei.ui.quicklookup.rememberPopupLifecycle
import javax.inject.Inject

/**
 * Shows the Quick Lookup popup in an overlay window above other apps. A plain started service - not a foreground
 * service, there is nothing to run in the background: it is started by [QuickLookupActivity] while Haolei is in front,
 * shows one popup, and stops itself when the popup closes. It only works while Android's "Display over other apps"
 * permission is granted, and checks that every time.
 *
 * It never reads the clipboard (it could not - it has no focus); the activity does that and passes the text along.
 */
@AndroidEntryPoint
class QuickLookupOverlayService : Service() {
    @Inject lateinit var sessions: QuickLookupSessionFactory
    @Inject lateinit var settingsRepository: QuickLookupSettingsRepository
    @Inject lateinit var preferences: UserPreferencesRepository

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var session: QuickLookupSession? = null
    private var window: QuickLookupOverlayWindow? = null

    /** Bumped for every new request, so a popup that is already closing is replaced instead of swallowing the lookup. */
    private var generation by mutableIntStateOf(0)

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val request = requestFrom(intent)
        if (request == null || !OverlayPermission.isGranted(this)) {
            stopSelf(startId)
            return START_NOT_STICKY
        }
        scope.launch {
            val settings = settingsRepository.current()
            if (!settings.enabled) {
                stopSelf()
                return@launch
            }
            val active = session ?: sessions.create(scope).also { session = it }
            active.show(request)
            generation++
            if (window == null && !showWindow(settings, active)) stopSelf()
        }
        return START_NOT_STICKY
    }

    private fun showWindow(settings: QuickLookupSettings, session: QuickLookupSession): Boolean {
        val overlay = QuickLookupOverlayWindow(windowContext(), settings.position) { maxBodyHeight, onDragBy ->
            val live by settingsRepository.settings.collectAsState(settings)
            QuickLookupTheme(preferences, live) {
                key(generation) {
                    val popup = rememberPopupLifecycle(onFinished = ::dismiss)
                    QuickLookupPopup(
                        session = session,
                        settings = live,
                        lifecycle = popup,
                        maxBodyHeight = maxBodyHeight,
                        onOpenInApp = ::openInHaolei,
                        onOpenSettings = ::openSettings,
                        onDragBy = onDragBy,
                    )
                }
            }
        }
        window = overlay
        return overlay.show().also { if (!it) window = null }
    }

    private fun dismiss() {
        window?.remove()
        window = null
        stopSelf()
    }

    private fun openInHaolei(query: String, entryId: Int?, langCode: String?) {
        val intent = if (entryId != null) {
            Intent(Intent.ACTION_VIEW, Uri.parse("haolei-oss://word/$entryId?lang=${langCode ?: "en"}"))
        } else {
            Intent(Intent.ACTION_VIEW, Uri.parse("haolei-oss://search")).putExtra(MainActivity.EXTRA_SEARCH_QUERY, query)
        }
        launch(intent)
    }

    private fun openSettings() = launch(Intent(Intent.ACTION_VIEW, Uri.parse("haolei-oss://quicklookup")))

    /**
     * Starting an activity from a service is normally blocked on Android 10+; it is allowed here because Haolei holds the
     * overlay permission and has a visible overlay window. If the system refuses anyway, nothing is lost: the popup stays.
     */
    private fun launch(intent: Intent) {
        try {
            startActivity(intent.setPackage(packageName).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            dismiss()
        } catch (_: RuntimeException) {
            // Refused by the system: keep the popup open rather than closing it on top of a button that did nothing.
        }
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        window?.refresh()
    }

    override fun onDestroy() {
        window?.remove()
        window = null
        session?.close()
        session = null
        scope.cancel()
        super.onDestroy()
    }

    /** A context that is allowed to own an overlay window; on Android 11+ that is a window context, not the service itself. */
    private fun windowContext(): Context =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val display = getSystemService(DisplayManager::class.java).getDisplay(Display.DEFAULT_DISPLAY)
            createDisplayContext(display).createWindowContext(WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY, null)
        } else {
            this
        }

    companion object {
        private const val EXTRA_TEXT = "org.marareih.haolei.extra.OVERLAY_TEXT"
        private const val EXTRA_PROBLEM = "org.marareih.haolei.extra.OVERLAY_PROBLEM"

        fun intent(context: Context, request: LookupRequest): Intent =
            Intent(context, QuickLookupOverlayService::class.java).apply {
                when (request) {
                    is LookupRequest.Text -> putExtra(EXTRA_TEXT, request.text)
                    is LookupRequest.Problem -> putExtra(EXTRA_PROBLEM, request.problem.name)
                }
            }

        internal fun requestFrom(intent: Intent?): LookupRequest? {
            intent ?: return null
            intent.getStringExtra(EXTRA_TEXT)?.takeIf { it.isNotBlank() }?.let { return LookupRequest.Text(it) }
            val problem = intent.getStringExtra(EXTRA_PROBLEM)?.let { name -> LookupProblem.entries.firstOrNull { it.name == name } }
            return problem?.let { LookupRequest.Problem(it) }
        }
    }
}
