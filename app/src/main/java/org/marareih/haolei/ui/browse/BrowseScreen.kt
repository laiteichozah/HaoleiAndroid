package org.marareih.haolei.ui.browse

import org.marareih.haolei.ui.components.cardFill
import org.marareih.haolei.ui.components.cardEdge
import org.marareih.haolei.ui.components.CardTone
import androidx.compose.foundation.border
import org.marareih.haolei.ui.components.HaoleiCenterTopAppBar
import org.marareih.haolei.ui.components.HaoleiScaffold
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.MenuBook
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.paging.compose.collectAsLazyPagingItems
import androidx.paging.compose.itemKey
import org.marareih.haolei.domain.text.DictLang
import org.marareih.haolei.ui.components.DictionaryRow
import org.marareih.haolei.ui.components.EmptyState
import org.marareih.haolei.ui.model.toRow

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BrowseScreen(
    onOpenEntry: (entryId: Int, headword: String, lang: DictLang) -> Unit,
    viewModel: BrowseViewModel = hiltViewModel(),
) {
    val lang by viewModel.lang.collectAsStateWithLifecycle()
    val letter by viewModel.selectedLetter.collectAsStateWithLifecycle()
    val letters by viewModel.letters.collectAsStateWithLifecycle()
    val counts by viewModel.letterCounts.collectAsStateWithLifecycle()
    val query by viewModel.searchQuery.collectAsStateWithLifecycle()
    val searchOutcome by viewModel.searchResults.collectAsStateWithLifecycle()
    val favoriteIds by viewModel.favoriteIds.collectAsStateWithLifecycle()
    val items = viewModel.browse.collectAsLazyPagingItems()

    val listState = rememberLazyListState()
    LaunchedEffect(letter, lang) { listState.scrollToItem(0) }

    HaoleiScaffold(
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        topBar = {
            Column {
                HaoleiCenterTopAppBar(
                    title = { Text("Browse", style = MaterialTheme.typography.headlineSmall) },
                    actions = {
                        Surface(
                            onClick = viewModel::toggleLang,
                            shape = RoundedCornerShape(50),
                            color = MaterialTheme.colorScheme.primary.copy(alpha = 0.16f),
                            modifier = Modifier.padding(end = 8.dp).semantics {
                                contentDescription = "Browse direction: ${if (lang == DictLang.EN) "English to Mara" else "Mara to English"}. Double tap to switch."
                            },
                        ) {
                            Text(
                                text = if (lang == DictLang.EN) "En ⇄ Mrh" else "Mrh ⇄ En",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                            )
                        }
                    },
                )
                OutlinedTextField(
                    value = query,
                    onValueChange = viewModel::onSearchQueryChange,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                    placeholder = { Text("Search words or meanings", style = MaterialTheme.typography.bodyMedium) },
                    leadingIcon = { Icon(Icons.Default.Search, null, modifier = Modifier.size(20.dp)) },
                    trailingIcon = {
                        if (query.isNotEmpty()) {
                            IconButton(onClick = { viewModel.onSearchQueryChange("") }) {
                                Icon(Icons.Default.Clear, contentDescription = "Clear search")
                            }
                        }
                    },
                    shape = RoundedCornerShape(28.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.85f),
                        unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.7f),
                        unfocusedBorderColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f),
                        focusedBorderColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.7f),
                    ),
                    singleLine = true,
                )
            }
        },
    ) { padding ->
        if (query.isNotBlank()) {
            val hits = searchOutcome?.hits.orEmpty()
            Box(modifier = Modifier.padding(padding).fillMaxSize()) {
                if (searchOutcome != null && hits.isEmpty()) {
                    EmptyState(
                        icon = Icons.Default.Search,
                        title = "No matches for “$query”",
                        message = searchOutcome?.suggestions?.takeIf { it.isNotEmpty() }?.let { "Did you mean: ${it.joinToString(", ")}?" }
                            ?: "Words and meanings in both languages were searched.",
                    )
                } else {
                    LazyColumn(modifier = Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 16.dp)) {
                        items(hits, key = { it.entry.entry.id }) { hit ->
                            val rowLang = if (hit.crossLanguage) lang.other else lang
                            DictionaryRow(
                                model = hit.entry.toRow(rowLang, matchedTerm = hit.headword),
                                query = query,
                                isFavorite = hit.entry.entry.id in favoriteIds,
                                onFavoriteClick = { viewModel.toggleFavorite(hit.entry.entry.id) },
                                onClick = {
                                    viewModel.onEntryOpened(hit.entry.entry.id)
                                    onOpenEntry(hit.entry.entry.id, hit.headword, rowLang)
                                },
                            )
                        }
                    }
                }
            }
            return@HaoleiScaffold
        }

        Box(modifier = Modifier.padding(padding).fillMaxSize()) {
            LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(end = 36.dp, bottom = 16.dp),
            ) {
                item(key = "header") {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.spacedBy(14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        val badge = RoundedCornerShape(18.dp)
                        Box(
                            modifier = Modifier
                                .size(60.dp)
                                .background(cardFill(CardTone.Accent), badge)
                                .border(cardEdge(CardTone.Accent)!!, badge),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(letter, style = MaterialTheme.typography.headlineMedium, color = MaterialTheme.colorScheme.primary)
                        }
                        val count = counts[letter] ?: 0
                        Column {
                            Text("Letter $letter", style = MaterialTheme.typography.titleLarge)
                            Text(
                                text = if (count == 1) "1 word" else "%,d words".format(count),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }

                if (items.itemCount == 0) {
                    item(key = "empty") {
                        EmptyState(
                            icon = Icons.Default.MenuBook,
                            title = "No words under $letter",
                            message = "Pick another letter from the index on the right.",
                            modifier = Modifier.fillMaxWidth().padding(vertical = 48.dp),
                        )
                    }
                }

                items(count = items.itemCount, key = items.itemKey { "${it.entry.id}:${it.matchedTerm}" }) { index ->
                    items[index]?.let { row ->
                        DictionaryRow(
                            model = row.toRow(lang),
                            isFavorite = row.entry.id in favoriteIds,
                            onFavoriteClick = { viewModel.toggleFavorite(row.entry.id) },
                            onClick = {
                                viewModel.onEntryOpened(row.entry.id)
                                onOpenEntry(row.entry.id, row.matchedTerm, lang)
                            },
                        )
                    }
                }
            }

            AlphabetScrubber(
                letters = letters,
                counts = counts,
                selected = letter,
                onSelect = viewModel::onLetterSelect,
                modifier = Modifier.align(Alignment.CenterEnd),
            )
        }
    }
}

/**
 * Right-edge index. Tap a letter or drag along the strip; the letter under the finger is shown in a large bubble.
 * Letters with no words are dimmed (still reachable, so the index never shifts under the user).
 */
@Composable
private fun AlphabetScrubber(
    letters: List<String>,
    counts: Map<String, Int>,
    selected: String,
    onSelect: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    var size by remember { mutableStateOf(IntSize.Zero) }
    var dragging by remember { mutableStateOf(false) }

    fun letterAt(y: Float): String? {
        if (size.height == 0 || letters.isEmpty()) return null
        val index = (y / size.height * letters.size).toInt().coerceIn(0, letters.lastIndex)
        return letters[index]
    }

    val capsule = RoundedCornerShape(20.dp)
    Box(modifier = modifier.fillMaxHeight().padding(vertical = 8.dp, horizontal = 4.dp), contentAlignment = Alignment.CenterEnd) {
        Column(
            modifier = Modifier
                .width(30.dp)
                .fillMaxHeight()
                .background(cardFill(CardTone.Glass), capsule)
                .border(cardEdge(CardTone.Glass)!!, capsule)
                .padding(vertical = 6.dp)
                .onSizeChanged { size = it }
                .pointerInput(letters) {
                    detectTapGestures { offset -> letterAt(offset.y)?.let(onSelect) }
                }
                .pointerInput(letters) {
                    detectDragGestures(
                        onDragStart = { offset -> dragging = true; letterAt(offset.y)?.let(onSelect) },
                        onDragEnd = { dragging = false },
                        onDragCancel = { dragging = false },
                    ) { change, _ ->
                        change.consume()
                        letterAt(change.position.y)?.let(onSelect)
                    }
                },
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.SpaceEvenly,
        ) {
            letters.forEach { letter ->
                val isSelected = letter == selected
                val empty = (counts[letter] ?: 0) == 0
                Box(
                    modifier = Modifier
                        .size(if (isSelected) 24.dp else 20.dp)
                        .clip(CircleShape)
                        .background(if (isSelected) MaterialTheme.colorScheme.primary else Color.Transparent)
                        .semantics {
                            role = Role.Button
                            this.selected = isSelected
                            contentDescription = "Letter $letter, ${counts[letter] ?: 0} ${if ((counts[letter] ?: 0) == 1) "word" else "words"}"
                        }
                        .clickable { onSelect(letter) },
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = letter,
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = if (isSelected) 11.sp else 9.sp),
                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal,
                        color = when {
                            isSelected -> MaterialTheme.colorScheme.onPrimary
                            empty -> MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.35f)
                            else -> MaterialTheme.colorScheme.onSurfaceVariant
                        },
                    )
                }
            }
        }
        if (dragging) {
            Surface(
                shape = RoundedCornerShape(24.dp),
                color = MaterialTheme.colorScheme.primaryContainer,
                modifier = Modifier.padding(end = 56.dp),
            ) {
                Text(
                    text = selected,
                    style = MaterialTheme.typography.displaySmall,
                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                    modifier = Modifier.padding(horizontal = 24.dp, vertical = 12.dp),
                )
            }
        }
    }
}
