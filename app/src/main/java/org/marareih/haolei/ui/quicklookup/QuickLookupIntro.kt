package org.marareih.haolei.ui.quicklookup

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ContentPasteSearch
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import org.marareih.haolei.quicklookup.QuickLookupSettingsRepository
import javax.inject.Inject

/** Where the "turn on Quick Lookup?" question is during one launch of Haolei. */
enum class QuickLookupIntroStage {
    /** Not looked at yet (the setting is still being read): nothing is on screen. */
    UNDECIDED,

    /** Quick Lookup is off: the question is on screen. */
    ASK,

    /** Quick Lookup was just turned on from the question: a short "how to use it" is on screen. */
    ENABLED,

    /** Nothing (more) to show until Haolei is opened again. */
    HIDDEN,
}

/**
 * Not everyone knows Quick Lookup exists, because it lives in Settings and does nothing until it is switched on. So every time
 * Haolei is opened and Quick Lookup is still off, it is offered once, up front. "Not now" only hides it until the next launch
 * (the stage is kept for this launch only, never stored in preferences); turning Quick Lookup on - here or in Settings - ends
 * the offers for good, because they are only made while the setting is off.
 *
 * Not offered when Haolei was opened by a link (a notification, a widget, a shortcut): that person came for a particular word.
 */
@HiltViewModel
class QuickLookupIntroViewModel @Inject constructor(
    private val repository: QuickLookupSettingsRepository,
    private val savedState: SavedStateHandle,
) : ViewModel() {

    private val _stage = MutableStateFlow(savedState.get<String>(KEY).toStage())
    val stage: StateFlow<QuickLookupIntroStage> = _stage

    /** Decides, once per launch, whether to ask. A rotation or a restore after the process was killed does not ask again. */
    fun decide(launchedByLink: Boolean) {
        viewModelScope.launch { decideNow(launchedByLink) }
    }

    /** "Turn on": exactly what the switch in Settings > Quick Lookup does. No Android permission is involved. */
    fun turnOn() {
        viewModelScope.launch { turnOnNow() }
    }

    /** "Not now": nothing is saved, so the question comes back the next time Haolei is opened. */
    fun notNow() = move(QuickLookupIntroStage.HIDDEN)

    /** "Done" / "More options" after turning it on. */
    fun finish() = move(QuickLookupIntroStage.HIDDEN)

    internal suspend fun decideNow(launchedByLink: Boolean) {
        if (_stage.value != QuickLookupIntroStage.UNDECIDED) return
        val enabled = repository.current().enabled
        if (_stage.value != QuickLookupIntroStage.UNDECIDED) return
        move(if (enabled || launchedByLink) QuickLookupIntroStage.HIDDEN else QuickLookupIntroStage.ASK)
    }

    internal suspend fun turnOnNow() {
        if (_stage.value != QuickLookupIntroStage.ASK) return
        repository.setEnabled(true)
        move(QuickLookupIntroStage.ENABLED)
    }

    private fun move(to: QuickLookupIntroStage) {
        _stage.value = to
        savedState[KEY] = to.name
    }

    private fun String?.toStage(): QuickLookupIntroStage =
        QuickLookupIntroStage.entries.firstOrNull { it.name == this } ?: QuickLookupIntroStage.UNDECIDED

    private companion object {
        const val KEY = "ql_intro_stage"
    }
}

/**
 * The offer, wired to its ViewModel. [onOpenSettings] opens Settings > Quick Lookup (the "More options" button after turning
 * it on).
 */
@Composable
fun QuickLookupIntro(
    launchedByLink: Boolean,
    onOpenSettings: () -> Unit,
    viewModel: QuickLookupIntroViewModel = hiltViewModel(),
) {
    LaunchedEffect(launchedByLink) { viewModel.decide(launchedByLink) }
    val stage by viewModel.stage.collectAsStateWithLifecycle()
    QuickLookupIntroDialog(
        stage = stage,
        onTurnOn = viewModel::turnOn,
        onNotNow = viewModel::notNow,
        onDone = viewModel::finish,
        onMoreOptions = {
            viewModel.finish()
            onOpenSettings()
        },
    )
}

/** State in, actions out. Draws nothing while [stage] is [QuickLookupIntroStage.UNDECIDED] or [QuickLookupIntroStage.HIDDEN]. */
@Composable
fun QuickLookupIntroDialog(
    stage: QuickLookupIntroStage,
    onTurnOn: () -> Unit,
    onNotNow: () -> Unit,
    onDone: () -> Unit,
    onMoreOptions: () -> Unit,
) {
    when (stage) {
        QuickLookupIntroStage.ASK -> AlertDialog(
            // An answer is needed: tapping outside or pressing Back does not close it, "Turn on" and "Not now" do.
            onDismissRequest = {},
            properties = DialogProperties(dismissOnBackPress = false, dismissOnClickOutside = false),
            icon = { Icon(Icons.Default.ContentPasteSearch, contentDescription = null) },
            title = { Text("Look up words in any app") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(
                        "Select or copy an English word in any app — a web page, a PDF, a message — and Haolei shows its Mara meaning in a small card. It works offline and keeps nothing about what you looked up.",
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    Text(
                        "Turn it on to add “Look up in Haolei” to the text-selection menu and the Share sheet, and a “Look up” tile to Quick Settings. It needs no permission.",
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    Text(
                        "You can change this any time in Settings › Quick Lookup. Until it is on, Haolei will ask again each time you open it.",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            },
            confirmButton = { TextButton(onClick = onTurnOn, modifier = Modifier.testTag("ql-intro-turn-on")) { Text("Turn on") } },
            dismissButton = { TextButton(onClick = onNotNow, modifier = Modifier.testTag("ql-intro-not-now")) { Text("Not now") } },
        )

        QuickLookupIntroStage.ENABLED -> AlertDialog(
            onDismissRequest = onDone,
            icon = { Icon(Icons.Default.ContentPasteSearch, contentDescription = null) },
            title = { Text("Quick Lookup is on") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(
                        "Select a word in any app, then choose “Look up in Haolei” from the menu. If you don't see it, tap ⋮ or More, or use Share and pick “Haolei: look up”.",
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    Text(
                        "Or copy a word and tap the “Look up” tile in Quick Settings. Swipe down and tap ✎ to add the tile.",
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    Text(
                        "Android doesn't let apps watch what you copy, so a lookup always starts when you tap. Haolei never reads your clipboard on its own.",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            },
            confirmButton = { TextButton(onClick = onDone, modifier = Modifier.testTag("ql-intro-done")) { Text("Done") } },
            dismissButton = { TextButton(onClick = onMoreOptions, modifier = Modifier.testTag("ql-intro-more")) { Text("More options") } },
        )

        QuickLookupIntroStage.UNDECIDED, QuickLookupIntroStage.HIDDEN -> Unit
    }
}
