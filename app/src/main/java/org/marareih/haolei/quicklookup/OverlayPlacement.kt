package org.marareih.haolei.quicklookup

import android.content.Context
import android.net.Uri
import android.provider.Settings
import android.content.Intent

/** Android's "Display over other apps" special permission (SYSTEM_ALERT_WINDOW). */
object OverlayPermission {
    fun isGranted(context: Context): Boolean = try {
        Settings.canDrawOverlays(context)
    } catch (_: RuntimeException) {
        false
    }

    /** The system page where the user grants or withdraws the permission for Haolei. Opened only when the user asks. */
    fun settingsIntent(context: Context): Intent =
        Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:${context.packageName}"))
}

/**
 * The part of the screen a popup may use: the full display minus system bars and display cutouts, all in pixels.
 * Taken from the window's own metrics, so it is right in either orientation, on foldables and in split screen.
 */
data class ScreenArea(
    val width: Int,
    val height: Int,
    val insetLeft: Int = 0,
    val insetTop: Int = 0,
    val insetRight: Int = 0,
    val insetBottom: Int = 0,
) {
    val usableWidth: Int get() = (width - insetLeft - insetRight).coerceAtLeast(0)
    val usableHeight: Int get() = (height - insetTop - insetBottom).coerceAtLeast(0)
}

/**
 * Where a popup of a given size goes. Until the user drags it, it sits where the "Popup position" setting says and
 * follows size changes (an expanding bottom popup grows upwards, so it never slides off-screen); once dragged, it stays
 * where it was put and is only pulled back inside the usable area when the screen or its own size changes.
 * Pure arithmetic: no views, so it is the same for the overlay window and the in-app card and is unit-tested.
 */
class PopupPlacer(private val preferred: PopupPosition, private val marginPx: Int) {
    var x: Int = 0
        private set
    var y: Int = 0
        private set
    private var userMoved = false

    /** Call whenever the screen area or the popup's measured size changes. */
    fun update(area: ScreenArea, width: Int, height: Int) {
        if (userMoved) {
            clampInto(area, width, height)
            return
        }
        x = area.insetLeft + (area.usableWidth - width) / 2
        y = when (preferred) {
            PopupPosition.TOP -> area.insetTop + marginPx
            PopupPosition.MIDDLE -> area.insetTop + (area.usableHeight - height) / 2
            PopupPosition.BOTTOM -> area.height - area.insetBottom - marginPx - height
        }
        clampInto(area, width, height)
    }

    fun dragBy(dx: Float, dy: Float, area: ScreenArea, width: Int, height: Int) {
        userMoved = true
        x += dx.toInt()
        y += dy.toInt()
        clampInto(area, width, height)
    }

    private fun clampInto(area: ScreenArea, width: Int, height: Int) {
        val minX = area.insetLeft + marginPx
        val maxX = area.width - area.insetRight - marginPx - width
        val minY = area.insetTop + marginPx
        val maxY = area.height - area.insetBottom - marginPx - height
        // If the popup is larger than the area (tiny window, huge font), pin it to the top-left corner of the area.
        x = if (maxX < minX) area.insetLeft else x.coerceIn(minX, maxX)
        y = if (maxY < minY) area.insetTop else y.coerceIn(minY, maxY)
    }

    companion object {
        /** The popup is as wide as the screen allows, up to [maxWidthPx]. */
        fun widthFor(area: ScreenArea, marginPx: Int, maxWidthPx: Int): Int =
            (area.usableWidth - 2 * marginPx).coerceIn(0, maxWidthPx)
    }
}
