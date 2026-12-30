package org.marareih.haolei.quicklookup

import android.content.Context
import android.graphics.PixelFormat
import android.os.Build
import android.util.DisplayMetrics
import android.view.Gravity
import android.view.View
import android.view.WindowInsets
import android.view.WindowManager
import androidx.compose.runtime.Composable
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.compose.ui.unit.Dp
import androidx.core.view.ViewCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.lifecycle.setViewTreeViewModelStoreOwner
import androidx.savedstate.SavedStateRegistry
import androidx.savedstate.SavedStateRegistryController
import androidx.savedstate.SavedStateRegistryOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner

/**
 * What Compose needs from a "host" to run outside an Activity: a lifecycle, saved-state and view-model store. The
 * overlay window is not part of any activity, so this stands in for one for exactly as long as the popup is on screen.
 */
internal class OverlayOwner : LifecycleOwner, SavedStateRegistryOwner, ViewModelStoreOwner {
    private val registry = LifecycleRegistry(this)
    private val savedState = SavedStateRegistryController.create(this)
    override val viewModelStore = ViewModelStore()
    override val lifecycle: Lifecycle get() = registry
    override val savedStateRegistry: SavedStateRegistry get() = savedState.savedStateRegistry

    fun start() {
        savedState.performAttach()
        savedState.performRestore(null)
        registry.currentState = Lifecycle.State.RESUMED
    }

    fun stop() {
        registry.currentState = Lifecycle.State.DESTROYED
        viewModelStore.clear()
    }
}

/** The usable screen area (bars and cutouts excluded) of the window's display, right for the current orientation. */
internal fun WindowManager.usableArea(context: Context): ScreenArea =
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
        val metrics = currentWindowMetrics
        val insets = metrics.windowInsets.getInsetsIgnoringVisibility(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
        ScreenArea(metrics.bounds.width(), metrics.bounds.height(), insets.left, insets.top, insets.right, insets.bottom)
    } else {
        val dm = DisplayMetrics()
        @Suppress("DEPRECATION")
        defaultDisplay.getRealMetrics(dm)
        fun dimension(name: String): Int {
            val id = context.resources.getIdentifier(name, "dimen", "android")
            return if (id > 0) context.resources.getDimensionPixelSize(id) else 0
        }
        val landscape = dm.widthPixels > dm.heightPixels
        ScreenArea(
            width = dm.widthPixels, height = dm.heightPixels,
            insetTop = dimension("status_bar_height"),
            insetBottom = if (landscape) 0 else dimension("navigation_bar_height"),
            insetRight = if (landscape) dimension("navigation_bar_height_landscape").takeIf { it > 0 } ?: dimension("navigation_bar_height") else 0,
        )
    }

/**
 * One Quick Lookup popup in a system overlay window (`TYPE_APPLICATION_OVERLAY`, which needs "Display over other apps").
 * The window is not focusable and does not capture outside touches, so the app underneath stays fully usable; the card
 * is moved by changing the window's position.
 *
 * Everything that can go wrong - the permission being revoked mid-flight, the system refusing the window - ends in
 * [show] returning false, never in an exception.
 */
internal class QuickLookupOverlayWindow(
    private val windowContext: Context,
    position: PopupPosition,
    private val content: @Composable (maxBodyHeight: Dp, onDragBy: (Offset) -> Unit) -> Unit,
) {
    private val windowManager: WindowManager = windowContext.getSystemService(WindowManager::class.java)
    private val density = windowContext.resources.displayMetrics.density
    private val margin = (MARGIN_DP * density).toInt()
    private val placer = PopupPlacer(position, margin)
    private val owner = OverlayOwner()
    private var view: ComposeView? = null
    private var cardWidth = 0
    private var cardHeight = 0
    private lateinit var params: WindowManager.LayoutParams

    val isShowing: Boolean get() = view != null

    fun show(): Boolean {
        if (view != null) return true
        val area = windowManager.usableArea(windowContext)
        cardWidth = PopupPlacer.widthFor(area, margin, (MAX_WIDTH_DP * density).toInt())
        params = WindowManager.LayoutParams(
            cardWidth, WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            // Not focusable (never takes the keyboard or back key from the app below) and not touch-modal (touches outside
            // the card go to the app below), so the user keeps reading and scrolling while the popup is up.
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            title = "Haolei Quick Lookup"
            x = 0
            y = area.height // parked off-screen until the first layout tells us how tall the card is
        }

        owner.start()
        val composeView = ComposeView(windowContext).apply {
            setViewTreeLifecycleOwner(owner)
            setViewTreeSavedStateRegistryOwner(owner)
            setViewTreeViewModelStoreOwner(owner)
            setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnDetachedFromWindow)
            ViewCompat.setAccessibilityPaneTitle(this, "Haolei Quick Lookup") // API 28+ natively; ViewCompat covers Android 8
            alpha = 0f
            setContent { content(((area.usableHeight * MAX_BODY_FRACTION) / density).let { Dp(it) }, ::dragBy) }
            addOnLayoutChangeListener { _, left, top, right, bottom, _, _, _, _ ->
                val measured = bottom - top
                if (measured > 0 && measured != cardHeight) {
                    cardHeight = measured
                    reposition()
                    alpha = 1f
                }
                cardWidth = right - left
            }
        }
        return try {
            windowManager.addView(composeView, params)
            view = composeView
            true
        } catch (_: RuntimeException) {
            // BadTokenException / SecurityException: the permission went away, or the system said no. Nothing is shown.
            owner.stop()
            false
        }
    }

    /** Re-reads the screen (rotation, fold, split screen) and puts the card back inside it. */
    fun refresh() {
        val current = view ?: return
        val area = windowManager.usableArea(windowContext)
        params.width = PopupPlacer.widthFor(area, margin, (MAX_WIDTH_DP * density).toInt())
        cardWidth = params.width
        placer.update(area, cardWidth, cardHeight)
        params.x = placer.x
        params.y = placer.y
        updateLayout(current)
    }

    private fun dragBy(drag: Offset) {
        val current = view ?: return
        placer.dragBy(drag.x, drag.y, windowManager.usableArea(windowContext), cardWidth, cardHeight)
        params.x = placer.x
        params.y = placer.y
        updateLayout(current)
    }

    private fun reposition() {
        val current = view ?: return
        placer.update(windowManager.usableArea(windowContext), cardWidth, cardHeight)
        params.x = placer.x
        params.y = placer.y
        updateLayout(current)
    }

    private fun updateLayout(current: View) {
        try {
            windowManager.updateViewLayout(current, params)
        } catch (_: RuntimeException) {
            // The view is already gone (the window was removed in the same frame): nothing to move.
        }
    }

    fun remove() {
        val current = view ?: return
        view = null
        try {
            current.disposeIfCompose()
            windowManager.removeViewImmediate(current)
        } catch (_: RuntimeException) {
            // Already detached by the system (the service was stopped, or the permission was revoked).
        }
        owner.stop()
    }

    private fun View.disposeIfCompose() {
        (this as? ComposeView)?.disposeComposition()
    }

    private companion object {
        const val MARGIN_DP = 12
        const val MAX_WIDTH_DP = 440
        const val MAX_BODY_FRACTION = 0.5f
    }
}
