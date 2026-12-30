package org.marareih.haolei.ui.detail

import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.semantics.clearAndSetSemantics
import org.marareih.haolei.ui.theme.HaoleiSerif
import org.marareih.haolei.ui.components.TagPill
import org.marareih.haolei.ui.components.QuoteBlock
import org.marareih.haolei.ui.components.IconBadge
import org.marareih.haolei.ui.components.HaoleiChip
import org.marareih.haolei.ui.components.CardTone
import androidx.compose.foundation.layout.offset
import androidx.compose.material3.FilledTonalButton
import org.marareih.haolei.ui.components.HaoleiTopAppBar
import org.marareih.haolei.ui.components.HaoleiScaffold
import org.marareih.haolei.ui.lists.AddToListSheet
import androidx.compose.runtime.setValue
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.material.icons.automirrored.filled.PlaylistAddCheck
import androidx.compose.material.icons.automirrored.filled.PlaylistAdd
import android.content.Intent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.SearchOff
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SuggestionChip
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.launch
import org.marareih.haolei.data.local.EntryWithMeanings
import org.marareih.haolei.data.model.MeaningEntity
import org.marareih.haolei.domain.link.WordLink
import org.marareih.haolei.domain.text.DictLang
import org.marareih.haolei.domain.text.ListField
import org.marareih.haolei.domain.text.TextNormalizer
import org.marareih.haolei.ui.common.CollectMessages
import org.marareih.haolei.ui.components.EmptyState
import org.marareih.haolei.ui.components.FavoriteButton
import org.marareih.haolei.ui.components.HaoleiCard
import org.marareih.haolei.ui.components.SectionHeader
import org.marareih.haolei.ui.model.headwordFor
import org.marareih.haolei.ui.model.senseMaraWords
import org.marareih.haolei.ui.model.translationFor
import org.marareih.haolei.ui.theme.LocalFontSize
import org.marareih.haolei.ui.theme.LocalLineSpacing
import org.marareih.haolei.ui.theme.LocalShapes

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WordDetailScreen(
    onBackClick: () -> Unit,
    onSuggestImprovementClick: (entryId: Int) -> Unit,
    onOpenRelated: (entryId: Int, headword: String, lang: DictLang) -> Unit,
    viewModel: WordDetailViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val isFavorite by viewModel.isFavorite.collectAsStateWithLifecycle()
    val speech by viewModel.speech.collectAsStateWithLifecycle()
    val lists by viewModel.lists.collectAsStateWithLifecycle()
    val membership by viewModel.listMembership.collectAsStateWithLifecycle()
    var showLists by rememberSaveable { mutableStateOf(false) }
    val context = LocalContext.current
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    CollectMessages(viewModel.events, snackbar)

    val listState = rememberLazyListState()
    val showTitle by remember { derivedStateOf { listState.firstVisibleItemIndex > 0 || listState.firstVisibleItemScrollOffset > 200 } }
    val lang = viewModel.lang

    (state as? DetailUiState.Success)?.takeIf { showLists }?.let { success ->
        AddToListSheet(
            word = success.entries.first().entry.headwordFor(lang),
            lists = lists,
            memberOf = membership,
            onSetMember = viewModel::setInList,
            onCreate = viewModel::createListWithWord,
            onDismiss = { showLists = false },
        )
    }

    HaoleiScaffold(
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = {
            HaoleiTopAppBar(
                title = {
                    val success = state as? DetailUiState.Success
                    if (showTitle && success != null) {
                        Text(success.entries.first().entry.headwordFor(lang), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    }
                },
                navigationIcon = {
                    IconButton(onClick = onBackClick) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back") }
                },
                actions = {
                    val success = state as? DetailUiState.Success
                    if (success != null) {
                        val first = success.entries.first()
                        val word = first.entry.headwordFor(lang)
                        FavoriteButton(isFavorite = isFavorite, word = word, onToggle = viewModel::toggleFavorite, iconSize = 24.dp)
                        IconButton(onClick = { showLists = true }) {
                            Icon(
                                if (membership.isEmpty()) Icons.AutoMirrored.Filled.PlaylistAdd else Icons.AutoMirrored.Filled.PlaylistAddCheck,
                                contentDescription = if (membership.isEmpty()) "Add $word to a list" else "$word is in ${membership.size} of your lists",
                            )
                        }
                        IconButton(onClick = { shareWord(context, first, lang) }) {
                            Icon(Icons.Default.Share, contentDescription = "Share $word")
                        }
                    }
                },
            )
        },
    ) { padding ->
        Box(modifier = Modifier.padding(padding).fillMaxSize()) {
            when (val current = state) {
                DetailUiState.Loading -> CircularProgressIndicator(Modifier.align(Alignment.Center))
                DetailUiState.NotFound -> EmptyState(
                    icon = Icons.Default.SearchOff,
                    title = "Word not found",
                    message = "This word isn't in the dictionary on this device.",
                    action = { TextButton(onClick = onBackClick) { Text("Go back") } },
                )
                is DetailUiState.Error -> EmptyState(
                    icon = Icons.Default.ErrorOutline,
                    title = "Something went wrong",
                    message = current.message,
                    action = { Button(onClick = viewModel::load) { Text("Try again") } },
                )
                is DetailUiState.Success -> LazyColumn(
                    state = listState,
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    current.entries.forEachIndexed { index, entry ->
                        entrySection(
                            entry = entry,
                            lang = lang,
                            position = if (current.entries.size > 1) index + 1 to current.entries.size else null,
                            speech = speech,
                            onSpeak = viewModel::speak,
                            onRelated = { word ->
                                scope.launch {
                                    viewModel.resolveRelated(word)?.let { id -> onOpenRelated(id, word, lang) }
                                }
                            },
                        )
                    }
                    item(key = "help") {
                        val first = current.entries.first()
                        ContributeCard(word = first.entry.headwordFor(lang), onClick = { onSuggestImprovementClick(first.entry.id) })
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
internal fun androidx.compose.foundation.lazy.LazyListScope.entrySection(
    entry: EntryWithMeanings,
    lang: DictLang,
    position: Pair<Int, Int>?,
    speech: SpeechSupport,
    onSpeak: (String, DictLang) -> Unit,
    onRelated: (String) -> Unit,
) {
    val e = entry.entry
    val id = e.id

    item(key = "hero-$id") {
        val scheme = MaterialTheme.colorScheme
        HaoleiCard(modifier = Modifier.fillMaxWidth(), tone = CardTone.Accent, cornerRadius = 32.dp, contentPadding = 22.dp) {
            Box(modifier = Modifier.fillMaxWidth()) {
                // The word's initial, large and faint, like the drop-cap of a printed entry.
                Text(
                    text = e.headwordFor(lang).firstOrNull { it.isLetter() }?.uppercaseChar()?.toString().orEmpty(),
                    fontFamily = HaoleiSerif,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 230.sp,
                    color = scheme.primary.copy(alpha = 0.10f),
                    modifier = Modifier.align(Alignment.TopEnd).offset(x = 40.dp, y = (-64).dp).clearAndSetSemantics { },
                )
                Column(modifier = Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    position?.let { (i, n) ->
                        Text("Entry $i of $n", style = MaterialTheme.typography.labelMedium, color = scheme.onPrimaryContainer.copy(alpha = 0.7f))
                    }
                    e.displayPartOfSpeech?.let { TagPill(it.lowercase().replaceFirstChar { c -> c.uppercase() }) }
                    Text(
                        text = e.headwordFor(lang),
                        style = MaterialTheme.typography.displayMedium,
                        color = scheme.onPrimaryContainer,
                        modifier = Modifier.semantics { heading() },
                    )
                    val translations = TextNormalizer.splitTerms(e.translationFor(lang)).ifEmpty { listOf(e.translationFor(lang)) }
                    Text(
                        text = translations.joinToString(", "),
                        style = MaterialTheme.typography.headlineMedium,
                        color = scheme.primary,
                    )
                    e.pronunciation?.takeIf { it.isNotBlank() }?.let {
                        Text("Pronunciation: $it", style = MaterialTheme.typography.bodyLarge, color = scheme.onPrimaryContainer.copy(alpha = 0.8f))
                    }
                    ListField.parseWords(e.alternativeSpellings).takeIf { it.isNotEmpty() }?.let {
                        Text("Also spelled: ${it.joinToString(", ")}", style = MaterialTheme.typography.bodyMedium, color = scheme.onPrimaryContainer.copy(alpha = 0.8f))
                    }
                    Spacer(Modifier.height(10.dp))
                    // ONE Listen button, for the language of the headword: English in English -> Mara, Mara in Mara -> English.
                    // They are never shown together.
                    if (lang == DictLang.EN) {
                        SpeakChip("Listen in English", speech.english, enabledText = e.englishWord, language = DictLang.EN, onSpeak = onSpeak)
                    } else {
                        // Mara has no voice yet (see SpeechFeatures): shown, honestly labelled, and not tappable.
                        SpeakChip(
                            label = if (SpeechFeatures.MARA_VOICE_AVAILABLE) "Listen in Mara" else "Listen in Mara · coming soon",
                            supported = speech.mara, enabledText = e.maraWord, language = DictLang.MRH, onSpeak = onSpeak,
                            enabled = SpeechFeatures.canSpeak(DictLang.MRH),
                        )
                    }
                }
            }
        }
    }

    if (entry.meanings.isNotEmpty()) {
        item(key = "defs-title-$id") { SectionHeader("Definitions") }
        itemsIndexed(entry.meanings, key = { _, meaning -> "meaning-${meaning.id}" }) { index, meaning ->
            MeaningCard(
                index = index + 1,
                meaning = meaning,
                showNumber = entry.meanings.size > 1,
                maraWords = senseMaraWords(meaning, e, entry.meanings.size),
                onRelated = onRelated,
            )
        }
    }

    val wordLevel = listOf(
        "Synonyms" to ListField.parseWords(e.synonyms),
        "Antonyms" to ListField.parseWords(e.antonyms),
        "Related words" to ListField.parseWords(e.relatedWords),
    ).filter { it.second.isNotEmpty() }
    wordLevel.forEach { (title, words) ->
        item(key = "words-$title-$id") {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                SectionHeader(title)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    words.forEach { word ->
                        HaoleiChip(label = word, onClick = { onRelated(word) })
                    }
                }
            }
        }
    }

    listOf(
        "Grammar" to e.grammar,
        "Word origin" to e.etymology,
        "Usage notes" to e.notes,
    ).filter { !it.second.isNullOrBlank() }.forEach { (title, text) ->
        item(key = "text-$title-$id") {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                SectionHeader(title)
                Text(text.orEmpty(), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@Composable
private fun SpeakChip(
    label: String,
    supported: Boolean?,
    enabledText: String,
    language: DictLang,
    onSpeak: (String, DictLang) -> Unit,
    enabled: Boolean = true,
) {
    // `null` means the engine is still being probed; treat it as available so the tap gives real feedback either way.
    val available = supported != false
    FilledTonalButton(
        onClick = { onSpeak(enabledText.split(',').first().trim(), language) },
        enabled = enabled,
        contentPadding = androidx.compose.foundation.layout.PaddingValues(start = 14.dp, end = 18.dp),
    ) {
        Icon(Icons.AutoMirrored.Filled.VolumeUp, contentDescription = null, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(8.dp))
        Text(if (!enabled || available) label else "$label (no voice)")
    }
}

@Composable
private fun MeaningCard(index: Int, meaning: MeaningEntity, showNumber: Boolean, maraWords: List<String>, onRelated: (String) -> Unit) {
    val fontSize = LocalFontSize.current
    val lineSpacing = LocalLineSpacing.current
    val examples = ListField.parseExamples(meaning.exampleSentence)
    val synonyms = ListField.parseWords(meaning.synonyms)
    val antonyms = ListField.parseWords(meaning.antonyms)

    HaoleiCard(modifier = Modifier.fillMaxWidth(), contentPadding = 20.dp) {
        Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Row(verticalAlignment = Alignment.Top) {
                if (showNumber) {
                    Box(
                        modifier = Modifier.size(30.dp).background(MaterialTheme.colorScheme.primary.copy(alpha = 0.16f), CircleShape),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text("$index", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
                    }
                    Spacer(Modifier.width(14.dp))
                }
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    meaning.category?.takeIf { it.isNotBlank() }?.let { TagPill(it.uppercase()) }
                    Text(
                        text = meaning.definition,
                        style = MaterialTheme.typography.bodyLarge,
                        fontSize = fontSize.sp,
                        lineHeight = (fontSize * lineSpacing).sp,
                    )
                    SenseMaraWords(maraWords)
                }
            }
            examples.forEach { example -> QuoteBlock("“$example”") }
            RelatedWords("Similar", synonyms, MaterialTheme.colorScheme.primary, onRelated)
            RelatedWords("Opposite", antonyms, MaterialTheme.colorScheme.error, onRelated)
        }
    }
}

/** The Mara words of one sense, under its definition: a small "MARA" label and the words in the headword typeface. */
@Composable
private fun SenseMaraWords(words: List<String>) {
    if (words.isEmpty()) return
    val color = MaterialTheme.colorScheme.primary
    Column(modifier = Modifier.padding(top = 4.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text("MARA", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold, color = color.copy(alpha = 0.8f))
        Text(
            text = words.joinToString("  ·  "),
            style = MaterialTheme.typography.titleLarge,
            fontFamily = HaoleiSerif,
            fontWeight = FontWeight.SemiBold,
            color = color,
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun RelatedWords(title: String, words: List<String>, color: androidx.compose.ui.graphics.Color, onClick: (String) -> Unit) {
    if (words.isEmpty()) return
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(title.uppercase(), style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold, color = color.copy(alpha = 0.8f))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            words.forEach { word ->
                Surface(onClick = { onClick(word) }, shape = RoundedCornerShape(50), color = color.copy(alpha = 0.12f), contentColor = color) {
                    Text(word, modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp), style = MaterialTheme.typography.labelMedium)
                }
            }
        }
    }
}

@Composable
private fun ContributeCard(word: String, onClick: () -> Unit) {
    HaoleiCard(tone = CardTone.Quiet, contentPadding = 20.dp) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconBadge(Icons.Default.Edit, size = 40.dp, tint = MaterialTheme.colorScheme.tertiary)
            Spacer(Modifier.width(14.dp))
            Text("Help improve “$word”", style = MaterialTheme.typography.titleLarge)
        }
        Spacer(Modifier.height(10.dp))
        Text(
            "Know a better definition, translation or example? Suggest it - it is reviewed before it reaches the dictionary. Works offline: suggestions are sent when you're back online.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(16.dp))
        Button(onClick = onClick, modifier = Modifier.fillMaxWidth()) {
            Icon(Icons.Default.Edit, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Text("Suggest an improvement")
        }
    }
}

/**
 * What the Share button sends: the word and its translation, the start of the first definition, and the website's own link to the
 * word (`https://dic.marareih.org/word/<en|mrh>/<percent-encoded headword>`, see [WordLink.shareUrl]). With Haolei installed and the
 * domain verified (docs/APP_LINKS.md) that link opens the word in the app; otherwise it opens the website.
 */
internal fun shareText(entry: EntryWithMeanings, lang: DictLang): String {
    val e = entry.entry
    val primary = e.headwordFor(lang)
    val secondary = e.translationFor(lang)
    val definition = entry.meanings.firstOrNull()?.definition?.let { if (it.length > 200) it.take(200).trimEnd() + "…" else it }
    return buildString {
        append("$primary — $secondary")
        definition?.let { append("\n$it") }
        append("\n${WordLink.shareUrl(e.englishWord, e.maraWord, lang)}")
    }
}

private fun shareWord(context: android.content.Context, entry: EntryWithMeanings, lang: DictLang) {
    val send = Intent(Intent.ACTION_SEND).apply {
        type = "text/plain"
        putExtra(Intent.EXTRA_TEXT, shareText(entry, lang))
    }
    context.startActivity(Intent.createChooser(send, null))
}
