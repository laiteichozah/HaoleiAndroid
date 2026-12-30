package org.marareih.haolei.ui.quicklookup

import android.provider.Settings
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import kotlinx.coroutines.delay
import org.marareih.haolei.data.repository.AppTheme
import org.marareih.haolei.data.repository.LayoutDensity
import org.marareih.haolei.data.repository.ThemeMode
import org.marareih.haolei.data.repository.UserPreferencesRepository
import org.marareih.haolei.quicklookup.PopupTheme
import org.marareih.haolei.quicklookup.QuickLookupPhase
import org.marareih.haolei.quicklookup.QuickLookupSession
import org.marareih.haolei.quicklookup.QuickLookupSettings
import org.marareih.haolei.ui.theme.HaoleiTheme
import org.marareih.haolei.ui.theme.LocalReduceMotion

/**
 * Haolei's look for a popup: the user's palette and fonts, light/dark per the "Popup theme" setting, and the popup's own
 * text size on top of the system font scale. No full-screen backdrop - the popup is a card over someone else's app.
 */
@Composable
fun QuickLookupTheme(
    preferences: UserPreferencesRepository,
    settings: QuickLookupSettings,
    content: @Composable () -> Unit,
) {
    val appTheme by preferences.themeFlow.collectAsState(AppTheme.MIDNIGHT_BLUE)
    val appMode by preferences.themeModeFlow.collectAsState(ThemeMode.SYSTEM)
    val dynamic by preferences.dynamicColorFlow.collectAsState(false)
    val density by preferences.densityFlow.collectAsState(LayoutDensity.DEFAULT)
    val fontSize by preferences.fontSizeFlow.collectAsState(15f)
    val lineSpacing by preferences.lineSpacingFlow.collectAsState(1.4f)
    val reduceMotionPref by preferences.reduceMotionFlow.collectAsState(false)

    val context = LocalContext.current
    val systemMotionOff = remember {
        runCatching { Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f }.getOrDefault(false)
    }
    val systemDark = isSystemInDarkTheme()
    val dark = when (settings.theme) {
        PopupTheme.APP -> when (appMode) {
            ThemeMode.SYSTEM -> systemDark
            ThemeMode.LIGHT -> false
            ThemeMode.DARK -> true
        }
        PopupTheme.SYSTEM -> systemDark
        PopupTheme.LIGHT -> false
        PopupTheme.DARK -> true
    }
    val base = LocalDensity.current
    CompositionLocalProvider(LocalDensity provides Density(base.density, base.fontScale * settings.textSize.scale)) {
        HaoleiTheme(
            darkTheme = dark,
            dynamicColor = dynamic,
            appTheme = appTheme,
            density = density,
            fontSize = fontSize,
            lineSpacing = lineSpacing,
            reduceMotion = reduceMotionPref || systemMotionOff,
            backdrop = false,
            content = content,
        )
    }
}

/** Open/close choreography shared by the activity (which also fades a scrim) and the overlay window. */
@Stable
class PopupLifecycle internal constructor() {
    internal var opened by mutableStateOf(false)
    internal var closing by mutableStateOf(false)
    val visible: Boolean get() = opened && !closing

    /** Starts the exit animation; the host's `onFinished` runs when it is over. */
    fun close() {
        closing = true
    }
}

@Composable
fun rememberPopupLifecycle(onFinished: () -> Unit): PopupLifecycle {
    val lifecycle = remember { PopupLifecycle() }
    val reduceMotion = LocalReduceMotion.current
    val finished by rememberUpdatedState(onFinished)
    LaunchedEffect(Unit) { lifecycle.opened = true }
    LaunchedEffect(lifecycle.closing) {
        if (lifecycle.closing) {
            if (!reduceMotion) delay(EXIT_MS)
            finished()
        }
    }
    return lifecycle
}

/**
 * One popup: the card, its animations, its auto-dismiss countdown, and the wiring from its buttons to [session].
 * [onDragBy] receives header drags in pixels; the host moves the window or the card.
 */
@Composable
fun QuickLookupPopup(
    session: QuickLookupSession,
    settings: QuickLookupSettings,
    lifecycle: PopupLifecycle,
    maxBodyHeight: Dp,
    onOpenInApp: (query: String, entryId: Int?, langCode: String?) -> Unit,
    onOpenSettings: () -> Unit,
    onDragBy: (Offset) -> Unit,
    modifier: Modifier = Modifier,
) {
    val state by session.state.collectAsState()
    val reduceMotion = LocalReduceMotion.current

    // The countdown restarts on every new touch, and never runs while the user is reading the expanded card.
    var touches by remember { mutableIntStateOf(0) }
    val counting = settings.durationSeconds > 0 && !state.expanded && state.phase != QuickLookupPhase.LOADING
    LaunchedEffect(touches, counting, state.phase, state.query, state.notice) {
        if (counting) {
            delay(settings.durationSeconds * 1_000L)
            lifecycle.close()
        }
    }

    val actions = QuickLookupActions(
        onClose = lifecycle::close,
        onToggleExpanded = session::toggleExpanded,
        onToggleFavorite = session::toggleFavorite,
        onCopy = session::copyMeaning,
        onSpeak = session::speak,
        onOpenInApp = {
            val card = state.primary
            onOpenInApp(state.query, card?.entryId, card?.lang?.code)
        },
        onLookup = session::lookup,
        onRetry = session::retry,
        onOpenSettings = onOpenSettings,
        onNoticeShown = session::clearNotice,
    )

    val enter = if (reduceMotion) EnterTransition.None
    else fadeIn(tween(160)) + scaleIn(tween(220), initialScale = 0.94f) + slideInVertically(tween(220)) { it / 10 }
    val exit = if (reduceMotion) ExitTransition.None else fadeOut(tween(EXIT_MS.toInt())) + scaleOut(tween(EXIT_MS.toInt()), targetScale = 0.96f)

    AnimatedVisibility(visible = lifecycle.visible, enter = enter, exit = exit, modifier = modifier) {
        QuickLookupCard(
            state = state,
            settings = settings,
            actions = actions,
            maxBodyHeight = maxBodyHeight,
            modifier = Modifier.pointerInput(Unit) {
                // Only watches (Initial pass, never consumes): any new finger down or up restarts the dismiss countdown.
                awaitPointerEventScope {
                    while (true) {
                        val event = awaitPointerEvent(PointerEventPass.Initial)
                        if (event.changes.any { it.pressed != it.previousPressed }) touches++
                    }
                }
            },
            dragHandle = Modifier.pointerInput(Unit) {
                detectDragGestures { change, drag ->
                    change.consume()
                    onDragBy(drag)
                }
            },
        )
    }
}

const val EXIT_MS = 160L
