package org.marareih.haolei.quicklookup

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.launch
import org.marareih.haolei.MainActivity
import org.marareih.haolei.data.repository.UserPreferencesRepository
import org.marareih.haolei.ui.quicklookup.QuickLookupPopup
import org.marareih.haolei.ui.quicklookup.QuickLookupTheme
import org.marareih.haolei.ui.quicklookup.rememberPopupLifecycle
import javax.inject.Inject

/**
 * The Quick Lookup screen: a see-through activity that shows the popup card over whatever app was in front.
 *
 * It is how every non-floating lookup starts, and it is also what makes the clipboard readable at all: Android 10+ lets
 * only the window that has input focus read the clipboard, so a lookup of copied text begins here, with the read done in
 * [onWindowFocusChanged]. Opened by:
 *  - the text-selection menu ("Haolei") and the share sheet - the text arrives in the intent, no clipboard involved;
 *  - the Quick Settings tile, the notification shortcut and the launcher shortcut - these read the clipboard once.
 *
 * With "Floating popup" on and the overlay permission granted, this activity only gathers the text and hands it to
 * [QuickLookupOverlayService], then closes, leaving the other app usable underneath the popup.
 */
@AndroidEntryPoint
class QuickLookupActivity : ComponentActivity() {
    private val viewModel: QuickLookupViewModel by viewModels()

    @Inject lateinit var preferences: UserPreferencesRepository

    private var waitingForFocus = false

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        setContent { Content() }
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.CREATED) { viewModel.handOff.collect(::handOff) }
        }
        // After a rotation the ViewModel still holds the result; routing the intent again would look it up a second time.
        if (savedInstanceState == null) route(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        route(intent)
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus && waitingForFocus) {
            waitingForFocus = false
            viewModel.open(LookupInput.Clipboard)
        }
    }

    private fun route(intent: Intent) {
        when (intent.action) {
            Intent.ACTION_PROCESS_TEXT -> viewModel.open(LookupInput.Text(intent.getCharSequenceExtra(Intent.EXTRA_PROCESS_TEXT)))
            Intent.ACTION_SEND -> viewModel.open(LookupInput.Text(intent.getCharSequenceExtra(Intent.EXTRA_TEXT)))
            ACTION_LOOKUP_TEXT -> viewModel.open(LookupInput.Text(intent.getStringExtra(EXTRA_TEXT)))
            else -> { // ACTION_LOOKUP_CLIPBOARD, and anything unrecognised: read the clipboard once this window has focus
                waitingForFocus = true
                if (hasWindowFocus()) onWindowFocusChanged(true)
            }
        }
    }

    private fun handOff(request: LookupRequest) {
        try {
            startService(QuickLookupOverlayService.intent(this, request))
            finishQuietly()
        } catch (_: RuntimeException) {
            // The system refused to start the service (background limits, revoked permission): show the card here instead.
            viewModel.session.show(request)
        }
    }

    private fun finishQuietly() {
        finish()
        @Suppress("DEPRECATION") // overrideActivityTransition needs API 34; the plain call works on every version
        overridePendingTransition(0, 0)
    }

    private fun openInHaolei(query: String, entryId: Int?, langCode: String?) {
        val intent = if (entryId != null) {
            Intent(Intent.ACTION_VIEW, Uri.parse("haolei-oss://word/$entryId?lang=${langCode ?: "en"}"))
        } else {
            Intent(Intent.ACTION_VIEW, Uri.parse("haolei-oss://search")).putExtra(MainActivity.EXTRA_SEARCH_QUERY, query)
        }
        launch(intent.setPackage(packageName).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    private fun openSettings() = launch(
        Intent(Intent.ACTION_VIEW, Uri.parse("haolei-oss://quicklookup")).setPackage(packageName).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
    )

    private fun launch(intent: Intent) {
        try {
            startActivity(intent)
        } catch (_: ActivityNotFoundException) {
            // Haolei's own deep link is always handled; this only guards against an odd launcher state.
        }
        finishQuietly()
    }

    @Composable
    private fun Content() {
        val settings by viewModel.settings.collectAsStateWithLifecycle()
        QuickLookupTheme(preferences, settings) {
            val popup = rememberPopupLifecycle(onFinished = ::finishQuietly)
            BackHandler { popup.close() }
            val scrim by animateFloatAsState(if (popup.visible) SCRIM_ALPHA else 0f, tween(180), label = "scrim")

            BoxWithConstraints(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = scrim))
                    // A tap anywhere outside the card closes it. (The floating overlay deliberately does not do this.)
                    .pointerInput(Unit) { detectTapGestures { popup.close() } },
            ) {
                val density = LocalDensity.current
                val insets = WindowInsets.safeDrawing
                val area = ScreenArea(
                    width = constraints.maxWidth,
                    height = constraints.maxHeight,
                    insetLeft = insets.getLeft(density, LayoutDirection.Ltr),
                    insetTop = insets.getTop(density),
                    insetRight = insets.getRight(density, LayoutDirection.Ltr),
                    insetBottom = insets.getBottom(density),
                )
                val margin = with(density) { MARGIN.roundToPx() }
                val width = PopupPlacer.widthFor(area, margin, with(density) { MAX_WIDTH.roundToPx() })
                val placer = remember(settings.position, margin) { PopupPlacer(settings.position, margin) }
                var size by remember { mutableStateOf(IntSize.Zero) }
                var offset by remember { mutableStateOf(IntOffset.Zero) }
                LaunchedEffect(area, width, size, placer) {
                    placer.update(area, width, size.height)
                    offset = IntOffset(placer.x, placer.y)
                }

                QuickLookupPopup(
                    session = viewModel.session,
                    settings = settings,
                    lifecycle = popup,
                    maxBodyHeight = with(density) { (area.usableHeight * 0.55f).toDp() },
                    onOpenInApp = ::openInHaolei,
                    onOpenSettings = ::openSettings,
                    onDragBy = { drag ->
                        placer.dragBy(drag.x, drag.y, area, width, size.height)
                        offset = IntOffset(placer.x, placer.y)
                    },
                    modifier = Modifier
                        .offset { offset }
                        .width(with(density) { width.toDp() })
                        .onSizeChanged { size = it }
                        // Invisible until placed, so it never flashes in the corner for a frame.
                        .alpha(if (size == IntSize.Zero) 0f else 1f)
                        // Swallow taps on the card itself so they do not reach the close-on-tap scrim.
                        .pointerInput(Unit) { detectTapGestures { } },
                )
            }
        }
    }

    companion object {
        const val ACTION_LOOKUP_CLIPBOARD = "org.marareih.haolei.action.LOOKUP_CLIPBOARD"
        const val ACTION_LOOKUP_TEXT = "org.marareih.haolei.action.LOOKUP_TEXT"
        const val EXTRA_TEXT = "org.marareih.haolei.extra.TEXT"

        private const val SCRIM_ALPHA = 0.38f
        private val MARGIN = 16.dp
        private val MAX_WIDTH = 440.dp

        /** Intent that reads the clipboard once and shows the result. Used by the tile, the notification and the shortcut. */
        fun clipboardIntent(context: Context): Intent =
            Intent(context, QuickLookupActivity::class.java).setAction(ACTION_LOOKUP_CLIPBOARD)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)

        /** Intent that looks up [text] Haolei already has (read when Haolei itself was opened). */
        fun textIntent(context: Context, text: String): Intent =
            Intent(context, QuickLookupActivity::class.java).setAction(ACTION_LOOKUP_TEXT).putExtra(EXTRA_TEXT, text)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
    }
}
