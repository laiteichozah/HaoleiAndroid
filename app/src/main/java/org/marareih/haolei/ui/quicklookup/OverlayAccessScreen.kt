package org.marareih.haolei.ui.quicklookup

import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Layers
import androidx.compose.material.icons.filled.RadioButtonUnchecked
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import org.marareih.haolei.quicklookup.OverlayPermission
import org.marareih.haolei.ui.components.CardTone
import org.marareih.haolei.ui.components.HaoleiCard
import org.marareih.haolei.ui.components.HaoleiScaffold
import org.marareih.haolei.ui.components.HaoleiTopAppBar
import org.marareih.haolei.ui.components.SettingsSwitchItem
import org.marareih.haolei.ui.settings.Group

/**
 * The page that explains "Display over other apps" before sending the user to Android's own settings page for it. The
 * permission is only ever requested from the button on this page - never automatically, and never twice in a row.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun OverlayAccessScreen(
    onBack: () -> Unit,
    viewModel: QuickLookupSettingsViewModel = hiltViewModel(),
) {
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val access by viewModel.access.collectAsStateWithLifecycle()
    val context = LocalContext.current

    // Coming back from Android's settings page: re-read what the user decided.
    val owner = LocalLifecycleOwner.current
    DisposableEffect(owner) {
        val observer = LifecycleEventObserver { _, event -> if (event == Lifecycle.Event.ON_RESUME) viewModel.refreshAccess() }
        owner.lifecycle.addObserver(observer)
        onDispose { owner.lifecycle.removeObserver(observer) }
    }

    HaoleiScaffold(
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        topBar = {
            HaoleiTopAppBar(
                title = { Text("Floating popup", style = MaterialTheme.typography.titleLarge) },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back") } },
            )
        },
    ) { padding ->
        Box(modifier = Modifier.padding(padding).fillMaxSize(), contentAlignment = Alignment.TopCenter) {
            OverlayAccessContent(
                granted = access.overlay,
                floatingOn = settings.floating && access.overlay,
                onOpenAndroidSettings = {
                    // Opened only because the user pressed the button. Without the dedicated page, fall back to Haolei's app info.
                    try {
                        context.startActivity(OverlayPermission.settingsIntent(context).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                    } catch (_: ActivityNotFoundException) {
                        context.startActivity(
                            Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${context.packageName}"))
                                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                        )
                    }
                },
                onFloatingChange = viewModel::setFloating,
                modifier = Modifier.widthIn(max = 600.dp).fillMaxSize(),
            )
        }
    }
}

@Composable
fun OverlayAccessContent(
    granted: Boolean,
    floatingOn: Boolean,
    onOpenAndroidSettings: () -> Unit,
    onFloatingChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier.verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(24.dp),
    ) {
        StatusCard(granted)

        Group("What it does") {
            Bullets(
                "The Haolei card appears on top of the article, chat or page you are reading.",
                "The app underneath stays usable — keep scrolling while the card is open.",
                "You can drag the card out of the way, and it closes itself after a few seconds.",
            )
        }
        Group("What it can't do") {
            Bullets(
                "It does not let Haolei see, read or record what is on your screen or in other apps.",
                "It does not let Haolei tap or type for you.",
                "It is used for one thing: drawing the lookup card. Copied text never leaves your phone.",
            )
        }
        if (granted) {
            Group("Use it") {
                SettingsSwitchItem(
                    title = "Show the popup over other apps",
                    subtitle = if (floatingOn) "On — lookups float above the app you're in" else "Off — lookups open in front of the app instead",
                    checked = floatingOn,
                    onCheckedChange = onFloatingChange,
                    icon = Icons.Default.Layers,
                )
            }
        }
        Group("Turning it on or off") {
            Bullets(
                if (granted) "Haolei has the permission. You can take it away at any time."
                else "Press the button below. Android opens its own page: find Haolei, switch on “Allow display over other apps”, then come back here.",
                "To turn it off later: Android Settings → Apps → Haolei → Display over other apps (the wording differs a little between phones). The popup then opens as a normal card.",
            )
            Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
                if (granted) {
                    OutlinedButton(onClick = onOpenAndroidSettings, modifier = Modifier.fillMaxWidth().testTag("ql-access-button")) { Text("Manage in Android settings") }
                } else {
                    Button(onClick = onOpenAndroidSettings, modifier = Modifier.fillMaxWidth().testTag("ql-access-button")) { Text("Allow in Android settings") }
                }
            }
        }
        Spacer(Modifier.height(32.dp))
    }
}

@Composable
private fun StatusCard(granted: Boolean) {
    val tint by animateColorAsState(if (granted) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline, label = "status")
    val label = if (granted) "Allowed" else "Not allowed"
    HaoleiCard(tone = if (granted) CardTone.Accent else CardTone.Glass) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp),
            modifier = Modifier.semantics(mergeDescendants = true) {
                liveRegion = LiveRegionMode.Polite
                contentDescription = "Display over other apps: $label"
            },
        ) {
            Icon(if (granted) Icons.Default.CheckCircle else Icons.Default.RadioButtonUnchecked, contentDescription = null, tint = tint, modifier = Modifier.size(32.dp))
            Column {
                Text("Display over other apps", style = MaterialTheme.typography.titleMedium)
                Text(label, style = MaterialTheme.typography.bodyLarge, color = tint, modifier = Modifier.testTag("ql-access-status"))
            }
        }
    }
}

@Composable
private fun Bullets(vararg lines: String) {
    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        lines.forEach { Text("• $it", style = MaterialTheme.typography.bodyMedium) }
    }
}
