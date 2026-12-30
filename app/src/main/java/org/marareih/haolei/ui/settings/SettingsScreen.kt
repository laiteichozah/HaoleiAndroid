package org.marareih.haolei.ui.settings

import org.marareih.haolei.ui.components.IconBadge
import org.marareih.haolei.ui.theme.LocalIsDark
import org.marareih.haolei.ui.theme.HaoleiPalettes
import org.marareih.haolei.ui.components.haoleiFilterChipColors
import org.marareih.haolei.ui.components.TagPill
import org.marareih.haolei.ui.components.CardTone
import org.marareih.haolei.ui.components.BrandMark
import org.marareih.haolei.ui.components.HaoleiCenterTopAppBar
import org.marareih.haolei.ui.components.HaoleiScaffold
import androidx.compose.material3.IconButton
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.RecordVoiceOver
import androidx.compose.material.icons.filled.PlayArrow
import android.Manifest
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.text.format.Formatter
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Backup
import androidx.compose.material.icons.filled.Cached
import androidx.compose.material.icons.filled.ContentPasteSearch
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Colorize
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.DensityMedium
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Email
import androidx.compose.material.icons.filled.Feedback
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.PrivacyTip
import androidx.compose.material.icons.filled.Replay
import androidx.compose.material.icons.filled.Restore
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Slideshow
import androidx.compose.material.icons.filled.Storage
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material.icons.filled.VerifiedUser
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withLink
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import org.marareih.haolei.BuildConfig
import org.marareih.haolei.data.repository.AppTheme
import org.marareih.haolei.data.repository.BackupScope
import org.marareih.haolei.data.repository.CreditsState
import org.marareih.haolei.data.repository.LayoutDensity
import org.marareih.haolei.data.repository.RestoreMode
import org.marareih.haolei.data.repository.SearchDirection
import org.marareih.haolei.data.repository.ThemeMode
import org.marareih.haolei.sync.SyncPhase
import org.marareih.haolei.ui.common.CollectMessages
import org.marareih.haolei.ui.components.HaoleiCard
import org.marareih.haolei.ui.components.InfoRow
import org.marareih.haolei.ui.components.SectionHeader
import org.marareih.haolei.ui.detail.SpeechFeatures
import org.marareih.haolei.ui.components.SettingsActionItem
import org.marareih.haolei.ui.components.SettingsSliderItem
import org.marareih.haolei.ui.components.SettingsSwitchItem
import org.marareih.haolei.ui.components.SyncStatusChip
import java.io.File
import java.text.DateFormat
import java.time.LocalDate
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    onOpenHistory: () -> Unit,
    onOpenQuickLookup: () -> Unit = {},
    viewModel: SettingsViewModel = hiltViewModel(),
) {
    val prefs by viewModel.prefs.collectAsStateWithLifecycle()
    val sync by viewModel.syncStatus.collectAsStateWithLifecycle()
    val syncing by viewModel.syncing.collectAsStateWithLifecycle()
    val storage by viewModel.storage.collectAsStateWithLifecycle()
    val backup by viewModel.backup.collectAsStateWithLifecycle()
    val integrity by viewModel.integrity.collectAsStateWithLifecycle()
    val speech by viewModel.speech.collectAsStateWithLifecycle()
    val credits by viewModel.creditsState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val snackbar = remember { SnackbarHostState() }
    CollectMessages(viewModel.events, snackbar)

    var showAbout by remember { mutableStateOf(false) }
    var showLicenses by remember { mutableStateOf(false) }
    var showPrivacy by remember { mutableStateOf(false) }
    var showVoices by remember { mutableStateOf(false) }
    var showBackupScope by remember { mutableStateOf(false) }
    var showClearHistory by remember { mutableStateOf(false) }
    var pendingScope by remember { mutableStateOf(BackupScope()) }

    val createBackup = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        uri?.let { viewModel.exportBackup(it, pendingScope) }
    }
    val openBackup = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri?.let(viewModel::readBackup)
    }
    // Notifications are opt-in: the permission is requested only when the user switches one of them on.
    var pendingNotification by remember { mutableStateOf<(() -> Unit)?>(null) }
    val notificationPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) pendingNotification?.invoke()
        pendingNotification = null
    }
    fun enableWithNotificationPermission(enable: () -> Unit) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU || viewModel.canPostNotifications()) {
            enable()
        } else {
            pendingNotification = enable
            notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    if (showAbout) {
        // Opening About asks the server whether the credits changed (rate-limited); what is on the device is shown at once.
        LaunchedEffect(Unit) { viewModel.refreshCredits() }
        AboutDialog(credits = credits, imageFile = viewModel::creditImage, onDismiss = { showAbout = false })
    }
    if (showLicenses) LicensesDialog(onDismiss = { showLicenses = false })
    if (showPrivacy) PrivacyDialog(onDismiss = { showPrivacy = false })
    if (showVoices) {
        VoiceDialog(
            info = speech, selected = prefs.englishVoice,
            onSelect = viewModel::chooseEnglishVoice, onPreview = viewModel::previewEnglishVoice,
            onDismiss = { showVoices = false },
        )
    }
    if (showBackupScope) {
        BackupScopeDialog(
            onDismiss = { showBackupScope = false },
            onConfirm = { scope ->
                pendingScope = scope
                showBackupScope = false
                createBackup.launch("haolei-backup-${LocalDate.now()}.json")
            },
        )
    }
    if (showClearHistory) {
        AlertDialog(
            onDismissRequest = { showClearHistory = false },
            title = { Text("Clear search history?") },
            text = { Text("This removes ${storage.searchHistory} saved searches from this device.") },
            confirmButton = { TextButton(onClick = { viewModel.clearSearchHistory(); showClearHistory = false }) { Text("Clear") } },
            dismissButton = { TextButton(onClick = { showClearHistory = false }) { Text("Cancel") } },
        )
    }
    BackupDialogs(backup, viewModel)
    integrity?.let { IntegrityDialog(it, onRepair = viewModel::repairIntegrity, onDismiss = viewModel::dismissIntegrity) }

    HaoleiScaffold(
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = { HaoleiCenterTopAppBar(title = { Text("Settings", style = MaterialTheme.typography.titleLarge) }) },
    ) { padding ->
        Box(modifier = Modifier.padding(padding).fillMaxSize(), contentAlignment = Alignment.TopCenter) {
            Column(
                modifier = Modifier.widthIn(max = 600.dp).fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(24.dp),
            ) {
                Header(sync.phase)

                Group("Appearance") {
                    ChoiceRow("Theme mode", Icons.Default.Visibility, ThemeMode.entries, prefs.themeMode, { it.name.lowercase().replaceFirstChar(Char::uppercase) }, viewModel::setThemeMode)
                    val dynamicSupported = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
                    SettingsSwitchItem(
                        title = "Dynamic color",
                        subtitle = if (dynamicSupported) "Use your wallpaper's colors" else "Requires Android 12 or newer",
                        checked = prefs.dynamicColor && dynamicSupported,
                        onCheckedChange = { if (dynamicSupported) viewModel.setDynamicColor(it) },
                        icon = Icons.Default.Palette,
                    )
                    ThemeSwatches(current = prefs.theme, enabled = !(prefs.dynamicColor && dynamicSupported), onSelect = viewModel::setTheme)
                    ChoiceRow(
                        "List density", Icons.Default.DensityMedium, LayoutDensity.entries, prefs.density,
                        { it.label },
                        viewModel::setDensity,
                    )
                    CommittedSlider("Font size", prefs.fontSize, 12f..24f, 11, { it.toInt().toString() }, viewModel::setFontSize)
                    CommittedSlider("Line spacing", prefs.lineSpacing, 1.0f..2.0f, 0, { String.format(Locale.getDefault(), "%.1f", it) }, viewModel::setLineSpacing)
                    Preview(prefs.fontSize, prefs.lineSpacing)
                    SettingsSwitchItem("Reduce motion", "Skip card-flip and heart animations", prefs.reduceMotion, viewModel::setReduceMotion, Icons.Default.Slideshow)
                }

                Group("Dictionary") {
                    ChoiceRow(
                        "Default search direction", Icons.Default.SwapHoriz, SearchDirection.entries, prefs.searchDirection,
                        { if (it == SearchDirection.EN_MRH) "English → Mara" else "Mara → English" }, viewModel::setSearchDirection,
                    )
                    SettingsSwitchItem("Resume where I left off", "Reopen the last screen, search and letter", prefs.resumeSession, viewModel::setResumeSession, Icons.Default.Replay)
                    SettingsActionItem("Search history", "${storage.searchHistory} saved searches", Icons.Default.History, onOpenHistory)
                }

                Group("Quick Lookup") {
                    SettingsActionItem(
                        "Look up words from any app", "Select or copy a word anywhere and see its Mara meaning in a small card",
                        Icons.Default.ContentPasteSearch, onOpenQuickLookup,
                    )
                }

                Group("Updates") {
                    Column(modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        SyncStatusChip(sync)
                        InfoRow("Words on this device", "%,d".format(sync.entryCount))
                        InfoRow("Built-in dictionary", sync.datasetLabel ?: "—")
                        InfoRow("Dictionary version", if (sync.dictionaryVersion > 0) sync.dictionaryVersion.toString() else "—")
                        InfoRow("Last successful update", if (sync.lastSuccessAt > 0) formatTime(sync.lastSuccessAt) else "Never")
                        if (sync.totalDownloadBytes > 0) {
                            InfoRow("Downloaded by the last update", Formatter.formatShortFileSize(context, sync.lastDownloadBytes))
                            InfoRow("Downloaded by updates in total", Formatter.formatShortFileSize(context, sync.totalDownloadBytes))
                        }
                        sync.lastError?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error) }
                        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.fillMaxWidth().padding(top = 4.dp)) {
                            Button(onClick = { viewModel.syncNow() }, enabled = !syncing && sync.phase != SyncPhase.SYNCING, modifier = Modifier.weight(1f)) {
                                if (syncing || sync.phase == SyncPhase.SYNCING) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp) else Text("Update now")
                            }
                            OutlinedButton(onClick = { viewModel.syncNow(fullRefresh = true) }, enabled = !syncing && sync.phase != SyncPhase.SYNCING, modifier = Modifier.weight(1f)) {
                                Text("Full refresh")
                            }
                        }
                    }
                    SettingsSwitchItem("Automatic updates", "Download new words automatically in the background", prefs.autoSync, viewModel::setAutoSync, Icons.Default.Sync)
                    SettingsSwitchItem(
                        "Wi-Fi only", "Automatic updates skip mobile data. “Update now” works on any connection.",
                        prefs.wifiOnly, viewModel::setWifiOnly, Icons.Default.Wifi,
                    )
                    SettingsSwitchItem(
                        "Tell me about big updates", "One quiet notification, never one per word",
                        prefs.notifyOnUpdates,
                        { on -> if (on) enableWithNotificationPermission { viewModel.setNotifyOnUpdates(true) } else viewModel.setNotifyOnUpdates(false) },
                        Icons.Default.Notifications,
                    )
                }

                Group("Learning") {
                    CommittedSlider("Daily goal", prefs.dailyGoal.toFloat(), 5f..100f, 18, { "${it.roundToInt()} cards" }) { viewModel.setDailyGoal(it.roundToInt()) }
                    CommittedSlider("New words per session", prefs.newWordsPerSession.toFloat(), 0f..30f, 29, { "${it.roundToInt()}" }) { viewModel.setNewWordsPerSession(it.roundToInt()) }
                    SettingsSwitchItem(
                        "Daily reminder", "At ${"%02d:00".format(prefs.reminderHour)} - only when words are due",
                        prefs.reviewReminder,
                        { on -> if (on) enableWithNotificationPermission { viewModel.setReviewReminder(true) } else viewModel.setReviewReminder(false) },
                        Icons.Default.Schedule,
                    )
                    if (prefs.reviewReminder) {
                        CommittedSlider("Reminder time", prefs.reminderHour.toFloat(), 0f..23f, 22, { "%02d:00".format(it.roundToInt()) }) { viewModel.setReminderHour(it.roundToInt()) }
                    }
                }

                Group("Speech") {
                    val voiceLabel = when {
                        prefs.englishVoice == null -> "Automatic"
                        else -> speech?.voices?.firstOrNull { it.name == prefs.englishVoice }?.label ?: "Saved voice (not installed)"
                    }
                    SettingsActionItem(
                        "English voice", if (speech == null) "Checking this device…" else voiceLabel,
                        Icons.Default.RecordVoiceOver, { showVoices = true },
                    )
                    CommittedSlider("Speech speed", prefs.speechRate, 0.5f..2f, 5, { String.format(Locale.getDefault(), "%.1f×", it) }, viewModel::setSpeechRate)
                    InfoRow(
                        "Mara voice",
                        when {
                            !SpeechFeatures.MARA_VOICE_AVAILABLE -> "In development"
                            speech?.maraAvailable == null -> "Checking…"
                            speech?.maraAvailable == true -> "Installed"
                            else -> "Not installed on this device"
                        },
                    )
                    SettingsActionItem(
                        "Text-to-speech settings", "Install or change voices in Android",
                        Icons.Default.Settings, { ExternalLinks.openSpeechSettings(context) },
                    )
                }

                Group("Data & storage") {
                    InfoRow("Dictionary database", Formatter.formatShortFileSize(context, storage.dictionaryBytes))
                    InfoRow("Favorites", storage.favorites.toString())
                    InfoRow("Cache", Formatter.formatShortFileSize(context, storage.cacheBytes))
                    if (storage.pendingSuggestions > 0) InfoRow("Suggestions waiting to be sent", storage.pendingSuggestions.toString())
                    SettingsActionItem("Back up my data", "Favorites, study progress, history and preferences → a file you choose", Icons.Default.Backup, { showBackupScope = true })
                    SettingsActionItem("Restore from a backup", "Merge or replace from a Haolei backup file", Icons.Default.Restore, { openBackup.launch(arrayOf("*/*")) })
                    SettingsActionItem("Clear search history", null, Icons.Default.DeleteSweep, { showClearHistory = true }, enabled = storage.searchHistory > 0)
                    SettingsActionItem("Clear recently viewed", null, Icons.Default.History, viewModel::clearRecentlyViewed)
                    SettingsActionItem("Clear cache", "Frees ${Formatter.formatShortFileSize(context, storage.cacheBytes)}", Icons.Default.Cached, viewModel::clearCache)
                    SettingsActionItem("Check data integrity", "Verify the dictionary database", Icons.Default.VerifiedUser, viewModel::checkIntegrity)
                }

                Group("About & support") {
                    InfoRow("Version", "${BuildConfig.VERSION_NAME} (build ${BuildConfig.VERSION_CODE})${if (BuildConfig.DEBUG) " · debug" else ""}")
                    SettingsActionItem("About Haolei", null, Icons.Default.Info, { showAbout = true })
                    SettingsActionItem("Website", "marareih.org", Icons.Default.Language, { ExternalLinks.open(context, "https://marareih.org") })
                    SettingsActionItem("Contact support", null, Icons.Default.Email, { ExternalLinks.email(context, "support@marareih.org", "Haolei support request") })
                    SettingsActionItem("Send feedback", null, Icons.Default.Feedback, { ExternalLinks.email(context, "feedback@marareih.org", "Haolei feedback") })
                    SettingsActionItem("Privacy", "What stays on this device and what is sent", Icons.Default.PrivacyTip, { showPrivacy = true })
                    SettingsActionItem("Open-source licenses", null, Icons.Default.Description, { showLicenses = true })
                }
                Spacer(Modifier.height(32.dp))
            }
        }
    }
}

private fun formatTime(millis: Long): String = DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(millis))

@Composable
internal fun Header(phase: SyncPhase) {
    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxWidth().padding(top = 4.dp)) {
        BrandMark(size = 76.dp)
        Spacer(Modifier.height(14.dp))
        Text("Haolei", style = MaterialTheme.typography.headlineMedium)
        Text("English ⇄ Mara dictionary", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.height(8.dp))
        TagPill("Version ${BuildConfig.VERSION_NAME}", color = MaterialTheme.colorScheme.primary)
    }
}

@Composable
internal fun Group(title: String, content: @Composable () -> Unit) {
    Column {
        SectionHeader(title = title)
        HaoleiCard(contentPadding = 6.dp) { Column { content() } }
    }
}

/** What the "List density" chips say. Short on purpose: the selected chip also carries a check mark. The stored name is unchanged. */
internal val LayoutDensity.label: String
    get() = when (this) {
        LayoutDensity.COMPACT -> "Compact"
        LayoutDensity.DEFAULT -> "Default"
        LayoutDensity.COMFORTABLE -> "Spacious"
    }

@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
internal fun <T> ChoiceRow(title: String, icon: androidx.compose.ui.graphics.vector.ImageVector, options: List<T>, current: T, label: (T) -> String, onSelect: (T) -> Unit) {
    Column(modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconBadge(icon, size = 36.dp)
            Spacer(Modifier.size(16.dp))
            Text(title, style = MaterialTheme.typography.bodyLarge)
        }
        Spacer(Modifier.height(10.dp))
        // A FlowRow, not a Row: when the chips do not fit side by side (a long label, a large system font, a small
        // phone) the last one moves to a second line instead of being squeezed until its word breaks in half.
        androidx.compose.foundation.layout.FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            options.forEach { option ->
                FilterChip(
                    selected = option == current,
                    onClick = { onSelect(option) },
                    label = { Text(label(option), maxLines = 1, softWrap = false) },
                    shape = RoundedCornerShape(50),
                    colors = haoleiFilterChipColors(),
                    leadingIcon = if (option == current) { { Icon(Icons.Default.Check, null, Modifier.size(16.dp)) } } else null,
                )
            }
        }
    }
}

/** Keeps the slider smooth locally and writes the preference once, when the finger lifts. */
@Composable
private fun CommittedSlider(title: String, value: Float, range: ClosedFloatingPointRange<Float>, steps: Int, display: (Float) -> String, onCommit: (Float) -> Unit) {
    var local by remember(value) { mutableFloatStateOf(value) }
    SettingsSliderItem(
        title = title,
        value = local,
        range = range,
        onValueChange = { local = it },
        valueDisplay = display(local),
        steps = steps,
        onValueChangeFinished = { onCommit(local) },
    )
}

private val Swatches = listOf(
    AppTheme.MIDNIGHT_BLUE to "Midnight", AppTheme.ABYSS to "Abyss", AppTheme.SLATE to "Slate",
    AppTheme.FOREST to "Forest", AppTheme.PAPER to "Paper", AppTheme.ARCTIC to "Arctic",
)

@Composable
internal fun ThemeSwatches(current: AppTheme, enabled: Boolean, onSelect: (AppTheme) -> Unit) {
    val dark = LocalIsDark.current
    Column(modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconBadge(Icons.Default.Colorize, size = 36.dp)
            Spacer(Modifier.size(16.dp))
            Text("Theme color", style = MaterialTheme.typography.bodyLarge)
        }
        Spacer(Modifier.height(14.dp))
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Swatches.forEach { (theme, name) ->
                val selected = enabled && current == theme
                val (primary, base) = HaoleiPalettes.swatch(theme, dark)
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Box(
                        modifier = Modifier
                            .size(48.dp)
                            .clip(RoundedCornerShape(16.dp))
                            .background(
                                androidx.compose.ui.graphics.Brush.linearGradient(
                                    listOf(base, androidx.compose.ui.graphics.lerp(base, primary, 0.55f), primary),
                                ),
                            )
                            .border(
                                if (selected) 3.dp else 1.dp,
                                if (selected) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.outlineVariant,
                                RoundedCornerShape(16.dp),
                            )
                            .semantics { role = Role.RadioButton; this.selected = selected; contentDescription = "$name theme" }
                            .clickable(enabled = enabled) { onSelect(theme) },
                        contentAlignment = Alignment.Center,
                    ) {
                        if (selected) Icon(Icons.Default.Check, null, tint = Color.White, modifier = Modifier.size(20.dp))
                    }
                    Spacer(Modifier.height(6.dp))
                    Text(
                        name,
                        style = MaterialTheme.typography.labelSmall,
                        color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
        if (!enabled) {
            Text("Turn off dynamic color to choose a theme color.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 10.dp))
        }
    }
}

@Composable
private fun Preview(fontSize: Float, lineSpacing: Float) {
    HaoleiCard(tone = CardTone.Quiet, cornerRadius = 16.dp, contentPadding = 16.dp, modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 8.dp)) {
        Text("PREVIEW", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
        Spacer(Modifier.height(8.dp))
        Text("This is how definitions will look. Adjust the sliders to see the change.", fontSize = fontSize.sp, lineHeight = (fontSize * lineSpacing).sp)
    }
}

@Composable
private fun BackupScopeDialog(onDismiss: () -> Unit, onConfirm: (BackupScope) -> Unit) {
    var scope by remember { mutableStateOf(BackupScope()) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Back up my data") },
        text = {
            Column {
                Text("Choose what goes into the backup file. The dictionary itself is not included - it is always available from the app.", style = MaterialTheme.typography.bodySmall)
                Spacer(Modifier.height(8.dp))
                ScopeRow("Favorites", scope.favorites) { scope = scope.copy(favorites = it) }
                ScopeRow("My word lists", scope.lists) { scope = scope.copy(lists = it) }
                ScopeRow("Study progress, sessions and streak", scope.learning) { scope = scope.copy(learning = it) }
                ScopeRow("Search history", scope.searchHistory) { scope = scope.copy(searchHistory = it) }
                ScopeRow("Appearance and learning preferences", scope.preferences) { scope = scope.copy(preferences = it) }
            }
        },
        confirmButton = {
            TextButton(onClick = { onConfirm(scope) }, enabled = scope.favorites || scope.lists || scope.learning || scope.searchHistory || scope.preferences) { Text("Choose location…") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

@Composable
private fun ScopeRow(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().clickable { onChange(!checked) }) {
        Checkbox(checked = checked, onCheckedChange = null, modifier = Modifier.padding(end = 12.dp, top = 8.dp, bottom = 8.dp))
        Text(label, style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
private fun BackupDialogs(state: BackupUiState, viewModel: SettingsViewModel) {
    when (state) {
        BackupUiState.Idle -> Unit
        BackupUiState.Working -> AlertDialog(
            onDismissRequest = {},
            confirmButton = {},
            title = { Text("Working…") },
            text = { Row(verticalAlignment = Alignment.CenterVertically) { CircularProgressIndicator(Modifier.size(24.dp)); Spacer(Modifier.size(16.dp)); Text("Please wait") } },
        )
        is BackupUiState.Done -> AlertDialog(
            onDismissRequest = viewModel::dismissBackup,
            title = { Text("Done") },
            text = { Text(state.message) },
            confirmButton = { TextButton(onClick = viewModel::dismissBackup) { Text("OK") } },
        )
        is BackupUiState.Failed -> AlertDialog(
            onDismissRequest = viewModel::dismissBackup,
            title = { Text("That didn't work") },
            text = { Text(state.message) },
            confirmButton = { TextButton(onClick = viewModel::dismissBackup) { Text("OK") } },
        )
        is BackupUiState.ReadyToRestore -> {
            var mode by remember { mutableStateOf(RestoreMode.MERGE) }
            val p = state.preview
            AlertDialog(
                onDismissRequest = viewModel::dismissBackup,
                title = { Text("Restore this backup?") },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text("Made ${p.createdAt.take(10)} with Haolei ${p.appVersion}", style = MaterialTheme.typography.bodySmall)
                        listOfNotNull(
                            p.favorites?.let { "$it favorites" }, p.lists?.let { "$it word lists" }, p.srsCards?.let { "$it study cards" },
                            p.sessions?.let { "$it study sessions" }, p.searchHistory?.let { "$it searches" },
                            if (p.hasPreferences) "preferences" else null,
                        ).forEach { Text("• $it", style = MaterialTheme.typography.bodyMedium) }
                        Spacer(Modifier.height(8.dp))
                        ModeRow("Merge (recommended)", "Adds what is missing and keeps what you have.", mode == RestoreMode.MERGE) { mode = RestoreMode.MERGE }
                        ModeRow("Replace", "Replaces your current data in these categories with the backup.", mode == RestoreMode.REPLACE) { mode = RestoreMode.REPLACE }
                    }
                },
                confirmButton = { TextButton(onClick = { viewModel.restore(state.file, mode) }) { Text("Restore") } },
                dismissButton = { TextButton(onClick = viewModel::dismissBackup) { Text("Cancel") } },
            )
        }
    }
}

@Composable
private fun ModeRow(title: String, subtitle: String, selected: Boolean, onClick: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().clickable(role = Role.RadioButton, onClick = onClick)) {
        RadioButton(selected = selected, onClick = null, modifier = Modifier.padding(end = 12.dp, top = 8.dp, bottom = 8.dp))
        Column {
            Text(title, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun IntegrityDialog(report: org.marareih.haolei.data.local.IntegrityReport, onRepair: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (report.isHealthy) "Everything looks good" else "Problems found") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("Database structure: ${if (report.sqliteCheckPassed) "OK" else "damaged"}")
                Text("Broken links between records: ${report.foreignKeyViolations}")
                Text("Words missing search data: ${report.entriesWithoutSearchTerms}")
                Text("Orphaned definitions: ${report.orphanMeanings}")
                if (!report.isHealthy) {
                    Text("Search data can be rebuilt on the device. If the database itself is damaged, a full update restores it.", style = MaterialTheme.typography.bodySmall)
                }
            }
        },
        confirmButton = {
            if (report.isHealthy) TextButton(onClick = onDismiss) { Text("OK") } else TextButton(onClick = onRepair) { Text("Repair") }
        },
        dismissButton = { if (!report.isHealthy) TextButton(onClick = onDismiss) { Text("Close") } },
    )
}

/** Where the two names in the About dialog lead. */
internal object AboutLinks {
    const val DEVELOPER = "https://laitei.dev"
    const val COPYRIGHT_HOLDER = "https://marareih.org"
}

/**
 * Settings > About Haolei. Who made the app and who holds the copyright, each name a link that opens in the browser, then the
 * Credits, Contributors and Partners the developer dashboard manages (loaded in the background; each group appears only when it has
 * someone in it, and nothing at all is drawn for them until the first list has arrived).
 */
@Composable
internal fun AboutDialog(
    credits: CreditsState? = null,
    imageFile: (String) -> File? = { null },
    onDismiss: () -> Unit,
) {
    val link = TextLinkStyles(SpanStyle(color = MaterialTheme.colorScheme.primary, textDecoration = TextDecoration.Underline))
    AlertDialog(
        onDismissRequest = onDismiss,
        confirmButton = { TextButton(onClick = onDismiss) { Text("Close") } },
        title = { Text("About Haolei") },
        text = {
            Column(modifier = Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Haolei is an offline-first dictionary for the English and Mara languages.")
                Text(
                    text = buildAnnotatedString {
                        append("Developed by ")
                        withLink(LinkAnnotation.Url(AboutLinks.DEVELOPER, link)) { append("Laitei") }
                    },
                    fontWeight = FontWeight.Bold,
                )
                Text(
                    text = buildAnnotatedString {
                        append("Copyright ")
                        withLink(LinkAnnotation.Url(AboutLinks.COPYRIGHT_HOLDER, link)) { append("Mara Language Preservation (MLP)") }
                    },
                )
                if (credits != null && !credits.list.isEmpty) {
                    Spacer(Modifier.height(4.dp))
                    CreditsSection(credits, imageFile)
                    Spacer(Modifier.height(4.dp))
                }
                Text("Version ${BuildConfig.VERSION_NAME} (build ${BuildConfig.VERSION_CODE})", style = MaterialTheme.typography.bodySmall)
            }
        },
    )
}

/**
 * A plain statement of what the app actually does with data. It lives in the app because the web pages
 * previously linked from here do not exist. Keep it in step with the code: the only network traffic is the
 * dictionary API (sync + suggestions) and nothing is sent to analytics or advertising services.
 */
@Composable
private fun PrivacyDialog(onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        confirmButton = { TextButton(onClick = onDismiss) { Text("Close") } },
        title = { Text("Privacy") },
        text = {
            Column(modifier = Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Stays on this device", style = MaterialTheme.typography.labelLarge)
                Text("Your favorites, search history, recently viewed words, study progress, streaks and settings are stored only on this device. Haolei has no accounts and does not upload them.")
                Text("Sent over the internet", style = MaterialTheme.typography.labelLarge)
                Text("• Dictionary updates: the app asks api.marareih.org for new or changed words. Like any web request, this reveals your IP address to that server; no identifier, account or search text is included.\n• Suggestions: only when you press Send, the words and notes you typed are sent to the same server, together with a random code made when Haolei was installed. The code is not an account and identifies nobody; it only lets the server limit abuse and lets this installation check on its own suggestion. It is not included in backups and is never sent with dictionary updates.\n• About screen: the same server is asked for the list of credits, contributors and partners, with their pictures, shown in Settings > About Haolei. Nothing that identifies you or your phone is included, and the list is kept on the device so it works offline.\n• Word of the Day: the same server is asked for today's word (the request holds only the date), and the answer is kept on the device so the Home card and the widget work offline. Nothing that identifies you or your phone is included.")
                Text("Not used", style = MaterialTheme.typography.labelLarge)
                Text("No analytics, advertising, tracking or crash-reporting services, and no location, contacts or microphone access. All connections use HTTPS.")
                Text("Quick Lookup", style = MaterialTheme.typography.labelLarge)
                Text("Off until you turn it on. When you look something up, the selected or copied word is checked against the dictionary on this phone and shown; it is never uploaded, logged or kept, and no clipboard history is made. Links, e-mail addresses, numbers and anything marked sensitive are ignored. The optional floating popup uses Android's \"Display over other apps\" permission only to draw that card.")
                Text("Backups", style = MaterialTheme.typography.labelLarge)
                Text("“Back up my data” writes a file to a location you choose. Haolei does not copy it anywhere else, so keep it somewhere you trust. The dictionary itself is not included.")
            }
        },
    )
}

@Composable
private fun VoiceDialog(info: SpeechInfo?, selected: String?, onSelect: (String?) -> Unit, onPreview: (String?) -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        confirmButton = { TextButton(onClick = onDismiss) { Text("Done") } },
        title = { Text("English voice") },
        text = {
            Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                when {
                    info == null -> Row(verticalAlignment = Alignment.CenterVertically) {
                        CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                        Spacer(Modifier.size(12.dp))
                        Text("Checking this device…")
                    }
                    else -> {
                        VoiceRow("Automatic", "Let your device choose", selected == null, { onSelect(null) }, { onPreview(null) })
                        info.voices.forEach { voice ->
                            VoiceRow(voice.label, if (voice.highQuality) "High quality" else null, selected == voice.name, { onSelect(voice.name) }, { onPreview(voice.name) })
                        }
                        if (info.voices.isEmpty()) {
                            Text(
                                "No offline English voices were reported by this device. You can install voices in Android's text-to-speech settings.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(top = 8.dp),
                            )
                        }
                    }
                }
            }
        },
    )
}

@Composable
private fun VoiceRow(title: String, subtitle: String?, selected: Boolean, onSelect: () -> Unit, onPreview: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.weight(1f).clickable(role = Role.RadioButton, onClick = onSelect).padding(vertical = 4.dp),
        ) {
            RadioButton(selected = selected, onClick = null, modifier = Modifier.padding(end = 12.dp))
            Column {
                Text(title, style = MaterialTheme.typography.bodyMedium)
                if (subtitle != null) Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        IconButton(onClick = onPreview) { Icon(Icons.Default.PlayArrow, contentDescription = "Hear $title") }
    }
}

@Composable
private fun LicensesDialog(onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        confirmButton = { TextButton(onClick = onDismiss) { Text("Close") } },
        title = { Text("Open-source licenses") },
        text = {
            Column(modifier = Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Haolei is built with these open-source libraries, all under the Apache License 2.0:", style = MaterialTheme.typography.bodySmall)
                listOf(
                    "Kotlin, kotlinx.coroutines, kotlinx.serialization (JetBrains)",
                    "AndroidX: Core, Activity, Lifecycle, Navigation, Room, Paging, DataStore, WorkManager, Glance",
                    "Jetpack Compose and Material 3 (Google)",
                    "Material Components for Android (Google)",
                    "Dagger / Hilt (Google)",
                    "Retrofit and OkHttp (Square)",
                ).forEach { Text("• $it", style = MaterialTheme.typography.bodyMedium) }
                Text("Typefaces, under the SIL Open Font License 1.1 (subset to Latin letters; full text in docs/licenses):", style = MaterialTheme.typography.bodySmall)
                listOf(
                    "Newsreader (The Newsreader Project Authors)",
                    "Inter (The Inter Project Authors)",
                ).forEach { Text("• $it", style = MaterialTheme.typography.bodyMedium) }
                Text("Full license text: apache.org/licenses/LICENSE-2.0", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        },
    )
}

/** Hands links and e-mail to other apps. Failures are swallowed on purpose: a missing browser must not crash Settings. */
private object ExternalLinks {
    fun open(context: Context, url: String) = launch(context, Intent(Intent.ACTION_VIEW, Uri.parse(url)))

    fun email(context: Context, to: String, subject: String) =
        launch(context, Intent(Intent.ACTION_SENDTO, Uri.parse("mailto:$to")).putExtra(Intent.EXTRA_SUBJECT, subject))

    /** Opens Android's own text-to-speech page; falls back to the main Settings app if a vendor removed it. */
    fun openSpeechSettings(context: Context) {
        val tts = Intent("com.android.settings.TTS_SETTINGS").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (!launch(context, tts)) launch(context, Intent(android.provider.Settings.ACTION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    private fun launch(context: Context, intent: Intent): Boolean = try {
        context.startActivity(intent)
        true
    } catch (_: Exception) {
        false
    }
}
