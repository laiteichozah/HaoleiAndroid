package org.marareih.haolei.ui.quicklookup

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.UnfoldLess
import androidx.compose.material.icons.filled.UnfoldMore
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import org.marareih.haolei.domain.text.DictLang
import org.marareih.haolei.quicklookup.LookupCard
import org.marareih.haolei.quicklookup.LookupProblem
import org.marareih.haolei.quicklookup.QuickLookupPhase
import org.marareih.haolei.quicklookup.QuickLookupSettings
import org.marareih.haolei.quicklookup.QuickLookupUiState
import org.marareih.haolei.ui.components.BrandMark
import org.marareih.haolei.ui.components.FavoriteButton
import org.marareih.haolei.ui.components.QuoteBlock
import org.marareih.haolei.ui.components.TagPill

/** Everything the card can ask its host to do. The card itself holds no state beyond what it is given. */
data class QuickLookupActions(
    val onClose: () -> Unit = {},
    val onToggleExpanded: () -> Unit = {},
    val onToggleFavorite: () -> Unit = {},
    val onCopy: () -> Unit = {},
    val onSpeak: () -> Unit = {},
    val onOpenInApp: () -> Unit = {},
    val onLookup: (String) -> Unit = {},
    val onRetry: () -> Unit = {},
    val onOpenSettings: () -> Unit = {},
    val onNoticeShown: () -> Unit = {},
)

/** What to tell the user when there is nothing to look up. Plain sentences; never repeats the copied text. */
fun problemMessage(problem: LookupProblem): Pair<String, String> = when (problem) {
    LookupProblem.EMPTY -> "Nothing to look up" to "Copy a word, then try again. Android only lets Haolei see the clipboard while this window is open."
    LookupProblem.NOT_TEXT -> "Not text" to "What you copied isn't text, so there is nothing to look up."
    LookupProblem.SENSITIVE -> "Skipped for your privacy" to "This looks like a password, code or number, so Haolei didn't look it up or keep it."
    LookupProblem.TOO_LONG -> "That's more than a word" to "Select just the word or short phrase you want, then try again."
    LookupProblem.URL_OR_EMAIL -> "Links aren't looked up" to "Web addresses and e-mail addresses are ignored."
    LookupProblem.NOT_A_WORD -> "That doesn't look like a word" to "Haolei looks up words and short phrases made of letters."
    LookupProblem.OWN_COPY -> "Already copied" to "That's the meaning Haolei just copied, so there's nothing new to look up."
    LookupProblem.UNAVAILABLE -> "Haolei can't read the clipboard here" to "Android didn't allow it. Select the word and choose Haolei in the text menu, or search in the app."
    LookupProblem.DISABLED -> "Quick Lookup is off" to "Turn it on in Settings to look up words you select or copy."
}

/**
 * The Quick Lookup popup: a solid, rounded card (never translucent - it sits over other apps' content and must always be
 * readable). Shared by the translucent activity and the overlay window. [dragHandle] is applied to the header, so the
 * host decides what dragging means.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun QuickLookupCard(
    state: QuickLookupUiState,
    settings: QuickLookupSettings,
    actions: QuickLookupActions,
    modifier: Modifier = Modifier,
    maxBodyHeight: Dp = 360.dp,
    dragHandle: Modifier = Modifier,
) {
    val scheme = MaterialTheme.colorScheme
    Surface(
        modifier = modifier
            .testTag("ql-card")
            .semantics { paneTitle = "Haolei Quick Lookup" },
        shape = RoundedCornerShape(28.dp),
        color = scheme.surfaceContainerHigh,
        contentColor = scheme.onSurface,
        shadowElevation = 16.dp,
        border = BorderStroke(1.dp, scheme.outlineVariant.copy(alpha = 0.7f)),
    ) {
        Column(
            modifier = Modifier
                .background(Brush.verticalGradient(listOf(scheme.primary.copy(alpha = 0.10f), Color.Transparent), endY = 260f))
                .animateContentSize(),
        ) {
            Header(state, actions, dragHandle)
            // The body scrolls when it is taller than the allowed height - a long expanded card, or a large system font on
            // a small screen - so the buttons at its end are always reachable.
            Column(
                modifier = Modifier
                    .heightIn(max = maxBodyHeight)
                    .verticalScroll(rememberScrollState())
                    .semantics { liveRegion = LiveRegionMode.Polite },
            ) {
                when (state.phase) {
                    QuickLookupPhase.IDLE, QuickLookupPhase.LOADING -> Loading(state.query)
                    QuickLookupPhase.FOUND -> Found(state, settings, actions)
                    QuickLookupPhase.NOT_FOUND -> NotFound(state, actions)
                    QuickLookupPhase.PROBLEM -> Problem(state.problem ?: LookupProblem.EMPTY, actions)
                    QuickLookupPhase.ERROR -> ErrorBody(actions)
                }
            }
        }
    }
}

@Composable
private fun Header(state: QuickLookupUiState, actions: QuickLookupActions, dragHandle: Modifier) {
    val canExpand = state.phase == QuickLookupPhase.FOUND && hasMore(state)
    Column(modifier = dragHandle.fillMaxWidth().testTag("ql-header")) {
        // The pill is only a visual cue that the card can be moved; dragging works anywhere on the header.
        Box(Modifier.fillMaxWidth().padding(top = 8.dp), contentAlignment = Alignment.Center) {
            Box(Modifier.size(width = 36.dp, height = 4.dp).background(MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(50)))
        }
        Row(
            modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            BrandMark(size = 24.dp)
            Spacer(Modifier.width(8.dp))
            Text("Haolei", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.weight(1f))
            if (canExpand) {
                IconButton(onClick = actions.onToggleExpanded, modifier = Modifier.testTag("ql-expand")) {
                    Icon(
                        if (state.expanded) Icons.Default.UnfoldLess else Icons.Default.UnfoldMore,
                        contentDescription = if (state.expanded) "Show less" else "Show more meanings",
                    )
                }
            }
            IconButton(onClick = actions.onClose, modifier = Modifier.testTag("ql-close")) {
                Icon(Icons.Default.Close, contentDescription = "Close")
            }
        }
    }
}

private fun hasMore(state: QuickLookupUiState): Boolean {
    val card = state.primary ?: return false
    return card.meanings.size > 1 || state.cards.size > 1 || card.meanings.any { it.examples.isNotEmpty() }
}

@Composable
private fun Loading(query: String) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 20.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
        Text(
            if (query.isBlank()) "Looking at what you copied…" else "Looking up “$query”…",
            style = MaterialTheme.typography.bodyLarge,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun Found(state: QuickLookupUiState, settings: QuickLookupSettings, actions: QuickLookupActions) {
    val card = state.primary ?: return
    val scheme = MaterialTheme.colorScheme
    Column(modifier = Modifier.padding(start = 20.dp, end = 20.dp, bottom = 8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        state.matchedForm?.let {
            Text("Showing “$it” for “${state.query}”", style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant, modifier = Modifier.testTag("ql-matched"))
        }
        Row(verticalAlignment = Alignment.Top) {
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(card.headword, style = MaterialTheme.typography.headlineSmall, modifier = Modifier.semantics { heading() }.testTag("ql-headword"))
                val showPron = settings.showPronunciation && card.pronunciation != null
                if (card.partOfSpeech != null || showPron) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        card.partOfSpeech?.let { TagPill(it, color = scheme.tertiary) }
                        if (showPron) Text(card.pronunciation!!, style = MaterialTheme.typography.bodyMedium, color = scheme.onSurfaceVariant, modifier = Modifier.testTag("ql-pronunciation"))
                    }
                }
            }
            if (settings.showPronunciation && state.canSpeak != false) {
                IconButton(onClick = actions.onSpeak, modifier = Modifier.testTag("ql-speak")) {
                    Icon(Icons.AutoMirrored.Filled.VolumeUp, contentDescription = "Pronounce ${card.headword}")
                }
            }
        }
        Text(
            if (card.lang == DictLang.EN) "Mara" else "English",
            style = MaterialTheme.typography.labelSmall,
            color = scheme.onSurfaceVariant,
        )
        Text(card.translation, style = MaterialTheme.typography.titleLarge, color = scheme.primary, modifier = Modifier.testTag("ql-translation"))

        if (state.expanded) {
            Column(modifier = Modifier.testTag("ql-details"), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                card.meanings.forEachIndexed { index, meaning ->
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (card.meanings.size > 1) Text("${index + 1}.", style = MaterialTheme.typography.bodyMedium, color = scheme.onSurfaceVariant)
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(meaning.definition, style = MaterialTheme.typography.bodyMedium)
                            if (settings.showExamples) meaning.examples.take(MAX_EXAMPLES).forEach { QuoteBlock(it) }
                        }
                    }
                }
                if (state.cards.size > 1) {
                    Text("Also", style = MaterialTheme.typography.labelLarge, color = scheme.onSurfaceVariant)
                    state.cards.drop(1).forEach { other -> OtherEntry(other) }
                }
            }
        } else {
            card.meanings.firstOrNull()?.let { first ->
                Text(first.definition, style = MaterialTheme.typography.bodyMedium, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.testTag("ql-definition"))
            }
            val extra = (card.meanings.size - 1).coerceAtLeast(0) + (state.cards.size - 1).coerceAtLeast(0)
            if (extra > 0) {
                Text(
                    if (extra == 1) "1 more meaning" else "$extra more meanings",
                    style = MaterialTheme.typography.labelMedium, color = scheme.onSurfaceVariant,
                )
            }
        }

        Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            FavoriteButton(isFavorite = state.favorite, word = card.headword, onToggle = actions.onToggleFavorite, modifier = Modifier.testTag("ql-favorite"))
            IconButton(onClick = actions.onCopy, modifier = Modifier.testTag("ql-copy")) {
                Icon(Icons.Default.ContentCopy, contentDescription = "Copy ${card.headword} and its meaning")
            }
            Spacer(Modifier.weight(1f))
            TextButton(onClick = actions.onOpenInApp, modifier = Modifier.testTag("ql-open")) {
                Text("Open in Haolei")
                Spacer(Modifier.width(6.dp))
                Icon(Icons.AutoMirrored.Filled.OpenInNew, contentDescription = null, modifier = Modifier.size(18.dp))
            }
        }
        Notice(state.notice, actions.onNoticeShown)
    }
}

@Composable
private fun OtherEntry(card: LookupCard) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        Text("${card.headword} → ${card.translation}", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f, fill = false))
        card.partOfSpeech?.let { TagPill(it) }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun NotFound(state: QuickLookupUiState, actions: QuickLookupActions) {
    val scheme = MaterialTheme.colorScheme
    Column(modifier = Modifier.padding(start = 20.dp, end = 20.dp, bottom = 12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("No definition found", style = MaterialTheme.typography.headlineSmall, modifier = Modifier.semantics { heading() })
        Text(
            "“${state.query}” isn't in the Haolei dictionary on this phone.",
            style = MaterialTheme.typography.bodyMedium, color = scheme.onSurfaceVariant, modifier = Modifier.testTag("ql-notfound"),
        )
        if (state.suggestions.isNotEmpty()) {
            Text("Did you mean", style = MaterialTheme.typography.labelLarge, color = scheme.onSurfaceVariant)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                state.suggestions.forEach { word ->
                    AssistChip(onClick = { actions.onLookup(word) }, label = { Text(word) }, modifier = Modifier.testTag("ql-suggestion"))
                }
            }
        }
        if (state.words.isNotEmpty()) {
            Text("Look up one word", style = MaterialTheme.typography.labelLarge, color = scheme.onSurfaceVariant)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                state.words.forEach { word ->
                    AssistChip(onClick = { actions.onLookup(word) }, label = { Text(word) }, modifier = Modifier.testTag("ql-word"))
                }
            }
        }
        OutlinedButton(onClick = actions.onOpenInApp, modifier = Modifier.testTag("ql-search-app")) {
            Icon(Icons.Default.Search, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Text("Search in Haolei")
        }
    }
}

@Composable
private fun Problem(problem: LookupProblem, actions: QuickLookupActions) {
    val (title, body) = problemMessage(problem)
    Column(modifier = Modifier.padding(start = 20.dp, end = 20.dp, bottom = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Icon(Icons.Default.ErrorOutline, contentDescription = null, tint = MaterialTheme.colorScheme.tertiary)
            Text(title, style = MaterialTheme.typography.titleLarge, modifier = Modifier.semantics { heading() }.testTag("ql-problem-title"))
        }
        Text(body, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.testTag("ql-problem-body"))
        when (problem) {
            LookupProblem.DISABLED -> Button(onClick = actions.onOpenSettings, modifier = Modifier.testTag("ql-settings")) { Text("Open settings") }
            LookupProblem.UNAVAILABLE, LookupProblem.EMPTY -> OutlinedButton(onClick = actions.onOpenInApp, modifier = Modifier.testTag("ql-search-app")) { Text("Open Haolei") }
            else -> Unit
        }
    }
}

@Composable
private fun ErrorBody(actions: QuickLookupActions) {
    Column(modifier = Modifier.padding(start = 20.dp, end = 20.dp, bottom = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Couldn't look that up", style = MaterialTheme.typography.titleLarge, modifier = Modifier.semantics { heading() })
        Text("Something went wrong reading the dictionary. Your words and favorites are safe.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Button(onClick = actions.onRetry, modifier = Modifier.testTag("ql-retry")) { Text("Try again") }
    }
}

/** A short confirmation ("Copied") that fades away on its own. */
@Composable
private fun Notice(text: String?, onShown: () -> Unit) {
    LaunchedEffect(text) {
        if (text != null) {
            delay(NOTICE_MS)
            onShown()
        }
    }
    AnimatedVisibility(visible = text != null) {
        Text(
            text.orEmpty(),
            style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.padding(start = 4.dp, bottom = 4.dp).alpha(0.95f).semantics { contentDescription = text.orEmpty() }.testTag("ql-notice"),
        )
    }
}

private const val MAX_EXAMPLES = 3
private const val NOTICE_MS = 2_200L
