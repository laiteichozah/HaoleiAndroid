package org.marareih.haolei.ui.quicklookup

import android.Manifest
import android.content.ComponentName
import android.content.Context
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.HelpOutline
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.ContentPasteSearch
import androidx.compose.material.icons.filled.Layers
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.RestartAlt
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.TextFields
import androidx.compose.material.icons.filled.Timer
import androidx.compose.material.icons.filled.VerticalAlignBottom
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.launch
import org.marareih.haolei.quicklookup.ClipboardOnOpen
import org.marareih.haolei.quicklookup.ClipboardTextProcessor
import org.marareih.haolei.quicklookup.PopupPosition
import org.marareih.haolei.quicklookup.PopupTextSize
import org.marareih.haolei.quicklookup.PopupTheme
import org.marareih.haolei.quicklookup.QuickLookupComponents
import org.marareih.haolei.quicklookup.QuickLookupSettings
import org.marareih.haolei.ui.components.CardTone
import org.marareih.haolei.ui.components.HaoleiCard
import org.marareih.haolei.ui.components.HaoleiScaffold
import org.marareih.haolei.ui.components.HaoleiTopAppBar
import org.marareih.haolei.ui.components.IconBadge
import org.marareih.haolei.ui.components.InfoRow
import org.marareih.haolei.ui.components.SettingsActionItem
import org.marareih.haolei.ui.components.SettingsSliderItem
import org.marareih.haolei.ui.components.SettingsSwitchItem
import org.marareih.haolei.ui.components.haoleiFilterChipColors
import org.marareih.haolei.ui.settings.Group
import kotlin.math.roundToInt

/** Every change the settings page can ask for. Lets the page be shown (and tested) without a ViewModel. */
data class QuickLookupSettingsActions(
    val onEnabled: (Boolean) -> Unit = {},
    val onFloating: (Boolean) -> Unit = {},
    val onOnOpen: (ClipboardOnOpen) -> Unit = {},
    val onNotificationShortcut: (Boolean) -> Unit = {},
    val onShowPronunciation: (Boolean) -> Unit = {},
    val onShowExamples: (Boolean) -> Unit = {},
    val onDuration: (Int) -> Unit = {},
    val onPosition: (PopupPosition) -> Unit = {},
    val onTheme: (PopupTheme) -> Unit = {},
    val onTextSize: (PopupTextSize) -> Unit = {},
    val onMaxChars: (Int) -> Unit = {},
    val onReset: () -> Unit = {},
    val onOpenAccess: () -> Unit = {},
    val onAddTile: () -> Unit = {},
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun QuickLookupSettingsScreen(
    onBack: () -> Unit,
    onOpenAccess: () -> Unit,
    viewModel: QuickLookupSettingsViewModel = hiltViewModel(),
) {
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val access by viewModel.access.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    RefreshOnResume(viewModel::refreshAccess)

    // The notification shortcut is a notification, so Android 13+ asks first - and only when the user switches it on.
    val notificationPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        viewModel.setNotificationShortcut(granted)
        viewModel.refreshAccess()
        if (!granted) scope.launch { snackbar.showSnackbar("Notifications are off for Haolei, so the shortcut can't be shown.") }
    }

    val actions = QuickLookupSettingsActions(
        onEnabled = viewModel::setEnabled,
        onFloating = { on -> if (on && !access.overlay) onOpenAccess() else viewModel.setFloating(on) },
        onOnOpen = viewModel::setOnOpen,
        onNotificationShortcut = { on ->
            when {
                !on -> viewModel.setNotificationShortcut(false)
                Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU || viewModel.canPostNotifications() -> viewModel.setNotificationShortcut(true)
                else -> notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        },
        onShowPronunciation = viewModel::setShowPronunciation,
        onShowExamples = viewModel::setShowExamples,
        onDuration = viewModel::setDuration,
        onPosition = viewModel::setPosition,
        onTheme = viewModel::setTheme,
        onTextSize = viewModel::setTextSize,
        onMaxChars = viewModel::setMaxChars,
        onReset = viewModel::reset,
        onOpenAccess = onOpenAccess,
        onAddTile = {
            scope.launch { snackbar.showSnackbar(requestTile(context)) }
        },
    )

    HaoleiScaffold(
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = {
            HaoleiTopAppBar(
                title = { Text("Quick Lookup", style = MaterialTheme.typography.titleLarge) },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back") } },
            )
        },
    ) { padding ->
        Box(modifier = Modifier.padding(padding).fillMaxSize(), contentAlignment = Alignment.TopCenter) {
            QuickLookupSettingsContent(settings, access, actions, modifier = Modifier.widthIn(max = 600.dp).fillMaxSize())
        }
    }
}

/** The page itself: state in, actions out. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun QuickLookupSettingsContent(
    settings: QuickLookupSettings,
    access: AccessState,
    actions: QuickLookupSettingsActions,
    modifier: Modifier = Modifier,
) {
    var showWhy by remember { mutableStateOf(false) }
    var showReset by remember { mutableStateOf(false) }
    if (showWhy) WhyNotAutomaticDialog { showWhy = false }
    if (showReset) {
        AlertDialog(
            onDismissRequest = { showReset = false },
            title = { Text("Reset Quick Lookup?") },
            text = { Text("Every Quick Lookup setting goes back to its default, which includes turning Quick Lookup off. Your words, favorites and other Haolei settings are not touched.") },
            confirmButton = { TextButton(onClick = { actions.onReset(); showReset = false }, modifier = Modifier.testTag("ql-reset-confirm")) { Text("Reset") } },
            dismissButton = { TextButton(onClick = { showReset = false }) { Text("Cancel") } },
        )
    }

    Column(
        modifier = modifier.verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(24.dp),
    ) {
        HaoleiCard(tone = CardTone.Accent) {
            Text("Look up words without leaving your app", style = MaterialTheme.typography.titleLarge)
            Spacer(Modifier.height(6.dp))
            Text(
                "Select or copy an English word anywhere, and Haolei shows its Mara meaning in a small card — offline, and without keeping what you looked up.",
                style = MaterialTheme.typography.bodyMedium,
            )
        }

        Group("Quick Lookup") {
            SettingsSwitchItem(
                title = "Turn on Quick Lookup",
                subtitle = "Adds “Look up in Haolei” to the text menu and Share sheet, and a Quick Settings tile",
                checked = settings.enabled,
                onCheckedChange = actions.onEnabled,
                icon = Icons.Default.ContentPasteSearch,
            )
        }

        if (!settings.enabled) {
            Text(
                "Quick Lookup is off. Nothing is read from the clipboard, and Haolei doesn't appear in other apps' menus.",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.testTag("ql-off-note"),
            )
            return@Column
        }

        Group("How to look something up") {
            HowTo(Icons.Default.TextFields, "Select a word → “Look up in Haolei”", "Long-press a word in Chrome, a PDF reader, notes or messages, then pick Haolei from the menu. No clipboard and no permission needed. Not every app shows it — then use the next way.")
            HowTo(Icons.Default.ContentPasteSearch, "Copy a word → tap the Look up tile", "Copy the word, pull down Quick Settings and tap Look up. Haolei reads the clipboard once, at that moment.")
            HowTo(Icons.Default.Notifications, "Or use the notification shortcut", "Turn it on below for a silent “Look up copied text” button in your notification shade.")
            SettingsActionItem("Add the Quick Settings tile", if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) "Android will ask you to confirm" else "Swipe down twice, tap ✎ and drag “Look up” into your tiles", Icons.Default.Layers, actions.onAddTile)
            SettingsActionItem("Why isn't it automatic?", "What Android allows, and what Haolei will not do", Icons.AutoMirrored.Filled.HelpOutline, { showWhy = true })
        }

        Group("When I open Haolei") {
            ChipRow(
                title = "With something copied", icon = Icons.Default.Visibility,
                options = ClipboardOnOpen.entries, current = settings.onOpen,
                label = { when (it) { ClipboardOnOpen.OFF -> "Do nothing"; ClipboardOnOpen.SUGGEST -> "Offer to look it up"; ClipboardOnOpen.AUTO -> "Look it up" } },
                onSelect = actions.onOnOpen, tag = "ql-on-open",
            )
            Text(
                "Haolei checks only a newly copied word, only while you are opening Haolei, and Android may show its own “pasted from your clipboard” notice.",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
            )
        }

        Group("Floating popup") {
            val active = settings.floating && access.overlay
            SettingsSwitchItem(
                title = "Show over other apps",
                subtitle = if (active) "The card floats above the app you're reading" else "The card opens in front of the app, which you close to continue",
                checked = active,
                onCheckedChange = actions.onFloating,
                icon = Icons.Default.Layers,
            )
            InfoRow("Display over other apps", if (access.overlay) "Allowed" else "Not allowed")
            SettingsActionItem("Permission setup", "What it does, what it can't, and how to turn it off", Icons.Default.Visibility, actions.onOpenAccess)
        }

        Group("Notification shortcut") {
            SettingsSwitchItem(
                title = "Keep a shortcut in my notifications",
                subtitle = if (settings.notificationShortcut && !access.notifications) "Notifications are off for Haolei in Android settings"
                else "A silent “Look up copied text” button. Android clears it when the phone restarts; opening Haolei brings it back.",
                checked = settings.notificationShortcut && access.notifications,
                onCheckedChange = actions.onNotificationShortcut,
                icon = Icons.Default.Notifications,
            )
        }

        Group("The popup") {
            SettingsSwitchItem("Show pronunciation", "The pronunciation guide and a speak button, when the dictionary has one", settings.showPronunciation, actions.onShowPronunciation, Icons.Default.TextFields)
            SettingsSwitchItem("Show example sentences", "In the expanded card", settings.showExamples, actions.onShowExamples, Icons.Default.TextFields)
            ChipRow(
                title = "Close automatically", icon = Icons.Default.Timer,
                options = QuickLookupSettings.DURATION_CHOICES, current = settings.durationSeconds,
                label = { if (it == 0) "Never" else "${it}s" }, onSelect = actions.onDuration, tag = "ql-duration",
            )
            ChipRow(
                title = "Position", icon = Icons.Default.VerticalAlignBottom,
                options = PopupPosition.entries, current = settings.position,
                label = { it.name.lowercase().replaceFirstChar(Char::uppercase) }, onSelect = actions.onPosition, tag = "ql-position",
            )
            ChipRow(
                title = "Light or dark", icon = Icons.Default.Visibility,
                options = PopupTheme.entries, current = settings.theme,
                label = { when (it) { PopupTheme.APP -> "Like Haolei"; PopupTheme.SYSTEM -> "System"; PopupTheme.LIGHT -> "Light"; PopupTheme.DARK -> "Dark" } },
                onSelect = actions.onTheme, tag = "ql-theme",
            )
            ChipRow(
                title = "Text size", icon = Icons.Default.TextFields,
                options = PopupTextSize.entries, current = settings.textSize,
                label = { it.name.lowercase().replaceFirstChar(Char::uppercase) }, onSelect = actions.onTextSize, tag = "ql-text-size",
            )
            var local by remember(settings.maxChars) { mutableFloatStateOf(settings.maxChars.toFloat()) }
            SettingsSliderItem(
                title = "Longest text to look up", value = local,
                range = ClipboardTextProcessor.MIN_MAX_CHARS.toFloat()..ClipboardTextProcessor.MAX_MAX_CHARS.toFloat(),
                onValueChange = { local = it }, valueDisplay = "${local.roundToInt()} characters", steps = 18,
                onValueChangeFinished = { actions.onMaxChars(local.roundToInt()) },
            )
        }

        Group("Your privacy") {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("• Copied text is looked up on this phone only. It is never uploaded, logged, or sent to any service.", style = MaterialTheme.typography.bodySmall)
                Text("• Nothing is kept: no clipboard history, no list of what you looked up. Only words you add to Favorites or open in Haolei are saved.", style = MaterialTheme.typography.bodySmall)
                Text("• Links, e-mail addresses, numbers, passwords and anything a password manager marks as sensitive are skipped.", style = MaterialTheme.typography.bodySmall)
                Text("• Haolei uses no accessibility service, keyboard or hidden access to see your clipboard or screen.", style = MaterialTheme.typography.bodySmall)
            }
            SettingsActionItem("Reset Quick Lookup settings", "Back to the defaults, with Quick Lookup off", Icons.Default.RestartAlt, { showReset = true })
        }
        Spacer(Modifier.height(32.dp))
    }
}

@Composable
private fun HowTo(icon: androidx.compose.ui.graphics.vector.ImageVector, title: String, body: String) {
    Row(modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        IconBadge(icon, size = 36.dp)
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            Text(body, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun <T> ChipRow(
    title: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    options: List<T>,
    current: T,
    label: (T) -> String,
    onSelect: (T) -> Unit,
    tag: String,
) {
    Column(modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp).testTag(tag)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconBadge(icon, size = 36.dp)
            Spacer(Modifier.size(16.dp))
            Text(title, style = MaterialTheme.typography.bodyLarge)
        }
        Spacer(Modifier.height(10.dp))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            options.forEach { option ->
                FilterChip(
                    selected = option == current,
                    onClick = { onSelect(option) },
                    label = { Text(label(option)) },
                    shape = RoundedCornerShape(50),
                    colors = haoleiFilterChipColors(),
                    leadingIcon = if (option == current) { { Icon(Icons.Default.Check, null, Modifier.size(16.dp)) } } else null,
                )
            }
        }
    }
}

@Composable
private fun WhyNotAutomaticDialog(onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        confirmButton = { TextButton(onClick = onDismiss) { Text("Got it") } },
        title = { Text("Why isn't it automatic?") },
        text = {
            Column(modifier = Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Since Android 10, an app can read the clipboard only while you are using it — the keyboard is the one exception. An app that seems to notice every copy in the background is using special access, such as an accessibility service, that can see everything on your screen.")
                Text("Haolei deliberately does not do that. Instead it looks things up the moment you ask: by selecting text, or by copying and tapping the Look up tile or shortcut. That is what Android allows, and it keeps your clipboard private.")
                Text("Android 12 and newer also shows a short “Haolei pasted from your clipboard” notice whenever an app reads something another app copied. That notice comes from Android and is a feature, not a problem.")
            }
        },
    )
}

@Composable
private fun RefreshOnResume(refresh: () -> Unit) {
    val owner = LocalLifecycleOwner.current
    DisposableEffect(owner) {
        val observer = LifecycleEventObserver { _, event -> if (event == Lifecycle.Event.ON_RESUME) refresh() }
        owner.lifecycle.addObserver(observer)
        onDispose { owner.lifecycle.removeObserver(observer) }
    }
}

/** Asks Android (13+) to offer adding the tile, and says what happened. Android shows its own confirmation dialog. */
private fun requestTile(context: Context): String {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
        return "Swipe down twice, tap the pencil, and drag “Look up” into your tiles."
    }
    return try {
        val manager = context.getSystemService(android.app.StatusBarManager::class.java)
        manager.requestAddTileService(
            ComponentName(context, QuickLookupComponents.TILE),
            "Look up",
            android.graphics.drawable.Icon.createWithResource(context, org.marareih.haolei.R.drawable.ic_quick_lookup),
            context.mainExecutor,
        ) { }
        "Choose “Add” in the Android dialog."
    } catch (_: RuntimeException) {
        "Swipe down twice, tap the pencil, and drag “Look up” into your tiles."
    }
}
