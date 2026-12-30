package org.marareih.haolei.quicklookup

import android.app.PendingIntent
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService

/**
 * The Quick Settings tile: copy a word, pull down the shade, tap "Look up". It is a button, not a switch - tapping opens
 * the Quick Lookup screen (which then has focus, so it may read the clipboard once). The tile itself never touches the
 * clipboard. It only exists in Android's tile list while Quick Lookup is switched on (see [QuickLookupCoordinator]).
 */
class QuickLookupTileService : TileService() {

    override fun onStartListening() {
        qsTile?.apply {
            state = Tile.STATE_INACTIVE
            label = "Look up"
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) subtitle = "Copied word"
            updateTile()
        }
    }

    override fun onClick() {
        val intent = QuickLookupActivity.clipboardIntent(this)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startActivityAndCollapse(
                PendingIntent.getActivity(this, 0, intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT),
            )
        } else {
            // Only reached below Android 14, where the PendingIntent overload does not exist and this one is the supported call.
            @Suppress("DEPRECATION")
            @android.annotation.SuppressLint("StartActivityAndCollapseDeprecated")
            startActivityAndCollapse(intent)
        }
    }
}
