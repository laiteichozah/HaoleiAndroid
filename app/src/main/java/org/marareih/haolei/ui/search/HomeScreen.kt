package org.marareih.haolei.ui.search

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.School
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SearchBar
import androidx.compose.material3.SearchBarDefaults
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import org.marareih.haolei.data.local.EntryWithMeanings
import org.marareih.haolei.data.model.WordOfTheDay
import org.marareih.haolei.data.repository.SearchHit
import org.marareih.haolei.data.repository.SearchSort
import org.marareih.haolei.domain.search.MatchKind
import org.marareih.haolei.domain.text.DictLang
import org.marareih.haolei.sync.SyncPhase
import org.marareih.haolei.sync.SyncStatus
import org.marareih.haolei.ui.common.CollectMessages
import org.marareih.haolei.ui.components.BrandMark
import org.marareih.haolei.ui.components.DictionaryRow
import org.marareih.haolei.ui.components.EmptyState
import org.marareih.haolei.ui.components.HaoleiCard
import org.marareih.haolei.ui.components.HaoleiChip
import org.marareih.haolei.ui.components.HaoleiScaffold
import org.marareih.haolei.ui.components.IconBadge
import org.marareih.haolei.ui.components.SectionHeader
import org.marareih.haolei.ui.components.SyncStatusChip
import org.marareih.haolei.ui.components.WotdHeroCard
import org.marareih.haolei.ui.detail.SpeechFeatures
import org.marareih.haolei.ui.components.haoleiFilterChipColors
import org.marareih.haolei.ui.model.headwordFor
import org.marareih.haolei.ui.model.toRow
import org.marareih.haolei.ui.theme.LocalIsDark
import org.marareih.haolei.ui.theme.LocalReduceMotion
import org.marareih.haolei.ui.theme.LocalSpacing

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(
    onOpenEntry: (entryId: Int, headword: String, lang: DictLang) -> Unit,
    onNavigateToLearn: () -> Unit,
    onNavigateToFavorites: () -> Unit,
    onNavigateToSettings: () -> Unit,
    onOpenWordHistory: () -> Unit,
    viewModel: HomeViewModel = hiltViewModel(),
) {
    val query by viewModel.query.collectAsStateWithLifecycle()
    val searchState by viewModel.searchState.collectAsStateWithLifecycle()
    val lang by viewModel.lang.collectAsStateWithLifecycle()
    val sort by viewModel.sort.collectAsStateWithLifecycle()
    val content by viewModel.content.collectAsStateWithLifecycle()
    val favoriteIds by viewModel.favoriteIds.collectAsStateWithLifecycle()

    var active by remember { mutableStateOf(false) }
    val snackbar = remember { SnackbarHostState() }
    CollectMessages(viewModel.events, snackbar)
    LaunchedEffect(Unit) { viewModel.focusSearch.collect { active = true } }

    val reduceMotion = LocalReduceMotion.current
    val searchBarPadding by animateDpAsState(
        targetValue = if (active) 0.dp else 16.dp,
        animationSpec = tween(durationMillis = if (reduceMotion) 0 else 250),
        label = "searchBarPadding",
    )
    val scheme = MaterialTheme.colorScheme
    val dark = LocalIsDark.current
    val searchShape = RoundedCornerShape(28.dp)

    HaoleiScaffold(
        snackbarHost = { SnackbarHost(snackbar) },
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
    ) { padding ->
        Column(modifier = Modifier.fillMaxSize().padding(padding)) {
            if (!active) {
                HomeHeader(entryCount = content.entryCount, status = content.status, onStatusClick = onNavigateToSettings)
            }

            SearchBar(
                query = query,
                onQueryChange = viewModel::onQueryChange,
                onSearch = { active = false },
                active = active,
                onActiveChange = { active = it },
                placeholder = { Text("Search English or Mara…", style = MaterialTheme.typography.bodyLarge) },
                leadingIcon = {
                    Icon(Icons.Default.Search, contentDescription = null, tint = if (active) scheme.primary else scheme.onSurfaceVariant)
                },
                trailingIcon = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (query.isNotEmpty()) {
                            IconButton(onClick = { viewModel.onQueryChange("") }) {
                                Icon(Icons.Default.Clear, contentDescription = "Clear search")
                            }
                        }
                        LanguageToggle(lang = lang, onToggle = viewModel::toggleLang)
                    }
                },
                shape = searchShape,
                tonalElevation = 0.dp,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = searchBarPadding)
                    .padding(bottom = if (active) 0.dp else 16.dp),
                colors = SearchBarDefaults.colors(
                    containerColor = scheme.surfaceContainerHigh.copy(alpha = if (active) 0.96f else if (dark) 0.86f else 0.96f),
                    dividerColor = scheme.outlineVariant,
                ),
            ) {
                SearchResults(
                    query = query,
                    state = searchState,
                    history = content.history.map { it.query },
                    lang = lang,
                    sort = sort,
                    favoriteIds = favoriteIds,
                    onSortChange = viewModel::onSortChange,
                    onHitClick = { hit ->
                        viewModel.onResultOpened(hit)
                        onOpenEntry(hit.entry.entry.id, hit.headword, if (hit.crossLanguage) lang.other else lang)
                        active = false
                    },
                    onFavorite = viewModel::toggleFavorite,
                    onPickText = viewModel::onQueryChange,
                    onDeleteHistory = viewModel::deleteHistory,
                    onClearHistory = viewModel::clearHistory,
                )
            }

            if (!active) {
                Dashboard(
                    content = content,
                    lang = lang,
                    favoriteIds = favoriteIds,
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = LocalSpacing.current.small),
                    onOpenEntry = { entry ->
                        viewModel.onEntryOpened(entry.entry.id)
                        onOpenEntry(entry.entry.id, entry.entry.headwordFor(lang), lang)
                    },
                    onOpenWordOfTheDay = { word ->
                        viewModel.openWordOfTheDay(word.id) { onOpenEntry(word.id, word.toRow(lang).headword, lang) }
                    },
                    onFavorite = viewModel::toggleFavorite,
                    onSpeak = viewModel::speak,
                    onHistoryChip = { viewModel.onQueryChange(it); active = true },
                    onNavigateToLearn = onNavigateToLearn,
                    onOpenWordHistory = onOpenWordHistory,
                    onNavigateToFavorites = onNavigateToFavorites,
                    onSyncNow = viewModel::syncNow,
                )
            }
        }
    }
}

/** The brand, the size of the local dictionary and its state. */
@Composable
internal fun HomeHeader(entryCount: Int, status: SyncStatus, onStatusClick: () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .statusBarsPadding()
            .padding(start = 20.dp, end = 20.dp, top = 14.dp, bottom = 14.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            BrandMark(size = 46.dp)
            Spacer(Modifier.width(14.dp))
            Column {
                Text("Haolei", style = MaterialTheme.typography.headlineMedium)
                Text(
                    text = wordCountLine(entryCount),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        Spacer(Modifier.height(14.dp))
        SyncStatusChip(status, onClick = onStatusClick)
    }
}

private fun wordCountLine(count: Int): String = when (count) {
    0 -> "No words yet"
    1 -> "1 word available offline"
    else -> "%,d words available offline".format(count)
}

@Composable
private fun LanguageToggle(lang: DictLang, onToggle: () -> Unit) {
    val label = if (lang == DictLang.EN) "English → Mara" else "Mara → English"
    Surface(
        onClick = onToggle,
        shape = RoundedCornerShape(50),
        color = MaterialTheme.colorScheme.primary.copy(alpha = 0.16f),
        modifier = Modifier.padding(end = 8.dp).semantics { contentDescription = "Search direction: $label. Double tap to switch." },
    ) {
        Text(
            text = if (lang == DictLang.EN) "En ⇄ Mrh" else "Mrh ⇄ En",
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
        )
    }
}

@Composable
internal fun Dashboard(
    content: HomeContent,
    lang: DictLang,
    favoriteIds: Set<Int>,
    contentPadding: PaddingValues,
    onOpenEntry: (EntryWithMeanings) -> Unit,
    onOpenWordOfTheDay: (WordOfTheDay) -> Unit,
    onFavorite: (Int) -> Unit,
    onSpeak: (String, DictLang) -> Unit,
    onHistoryChip: (String) -> Unit,
    onNavigateToLearn: () -> Unit,
    onNavigateToFavorites: () -> Unit,
    onOpenWordHistory: () -> Unit,
    onSyncNow: () -> Unit,
) {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = contentPadding,
        verticalArrangement = Arrangement.spacedBy(20.dp),
    ) {
        if (content.entryCount == 0 && content.status.phase != SyncPhase.INITIALIZING) {
            item(key = "empty") {
                EmptyState(
                    icon = Icons.Default.Search,
                    title = "The dictionary is empty",
                    message = "Connect to the internet once to download it. After that Haolei works fully offline.",
                    modifier = Modifier.height(320.dp),
                    action = { Button(onClick = onSyncNow) { Text("Download dictionary") } },
                )
            }
        }

        content.wordOfTheDay?.let { wotd ->
            item(key = "wotd") {
                // The word the server chose for today, drawn from its answer - not from the local dictionary.
                val row = wotd.toRow(lang)
                WotdHeroCard(
                    model = row,
                    definition = wotd.definition,
                    example = wotd.example,
                    isFavorite = wotd.id in favoriteIds,
                    onFavoriteClick = { onFavorite(wotd.id) },
                    // No Mara voice yet: in Mara -> English mode the headword is Mara, so there is nothing to play.
                    onSpeakClick = if (SpeechFeatures.canSpeak(lang)) {
                        { onSpeak(row.headword, lang) }
                    } else {
                        null
                    },
                    onClick = { onOpenWordOfTheDay(wotd) },
                    secondaryAction = { TextButton(onClick = onOpenWordHistory) { Text("Previous words") } },
                )
            }
        }

        if (content.entryCount > 0) {
            item(key = "practice") {
                PracticeCard(content = content, onStart = onNavigateToLearn)
            }
        }

        item(key = "shortcuts") {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                ShortcutTile(
                    modifier = Modifier.weight(1f),
                    icon = Icons.Default.School,
                    title = "Learn",
                    subtitle = "Flashcards",
                    onClick = onNavigateToLearn,
                )
                ShortcutTile(
                    modifier = Modifier.weight(1f),
                    icon = Icons.Default.Favorite,
                    title = "Favorites",
                    subtitle = "Words and lists",
                    tint = MaterialTheme.colorScheme.tertiary,
                    onClick = onNavigateToFavorites,
                )
            }
        }

        if (content.recentlyViewed.isNotEmpty()) {
            item(key = "viewed") {
                Column {
                    SectionHeader("Recently viewed")
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(content.recentlyViewed, key = { it.entry.id }) { entry ->
                            HaoleiChip(label = entry.entry.headwordFor(lang), onClick = { onOpenEntry(entry) })
                        }
                    }
                }
            }
        }

        if (content.history.isNotEmpty()) {
            item(key = "history") {
                Column {
                    SectionHeader("Recent searches")
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(content.history.take(10), key = { it.query }) { item ->
                            HaoleiChip(label = item.query, onClick = { onHistoryChip(item.query) }, icon = Icons.Default.History)
                        }
                    }
                }
            }
        }
        item(key = "bottom") { Spacer(Modifier.height(16.dp)) }
    }
}

@Composable
private fun ShortcutTile(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    title: String,
    subtitle: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    tint: Color = MaterialTheme.colorScheme.primary,
) {
    HaoleiCard(modifier = modifier, onClick = onClick, contentPadding = 16.dp) {
        IconBadge(icon, size = 44.dp, tint = tint)
        Spacer(Modifier.height(14.dp))
        Text(title, style = MaterialTheme.typography.titleLarge)
        Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun PracticeCard(content: HomeContent, onStart: () -> Unit) {
    val goal = content.dailyGoal.coerceAtLeast(1)
    val progress = (content.reviewsToday.toFloat() / goal).coerceIn(0f, 1f)
    val scheme = MaterialTheme.colorScheme
    HaoleiCard(onClick = onStart) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(contentAlignment = Alignment.Center, modifier = Modifier.size(60.dp)) {
                CircularProgressIndicator(
                    progress = { progress },
                    modifier = Modifier
                        .fillMaxSize()
                        .semantics { contentDescription = "Daily goal progress ${(progress * 100).toInt()} percent" },
                    strokeWidth = 6.dp,
                    color = scheme.primary,
                    trackColor = scheme.onSurface.copy(alpha = 0.10f),
                    strokeCap = StrokeCap.Round,
                )
                Text("${(progress * 100).toInt()}%", style = MaterialTheme.typography.labelMedium)
            }
            Spacer(Modifier.width(16.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text("Today's practice", style = MaterialTheme.typography.titleLarge)
                Text(
                    text = "${content.reviewsToday} of $goal cards" + if (content.streak > 0) " · ${content.streak}-day streak" else "",
                    style = MaterialTheme.typography.bodySmall,
                    color = scheme.onSurfaceVariant,
                )
                if (content.dueCards > 0) {
                    Text(
                        text = "${content.dueCards} due for review",
                        style = MaterialTheme.typography.labelMedium,
                        color = scheme.tertiary,
                        modifier = Modifier.padding(top = 2.dp),
                    )
                }
            }
            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null, tint = scheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun SearchResults(
    query: String,
    state: SearchUiState,
    history: List<String>,
    lang: DictLang,
    sort: SearchSort,
    favoriteIds: Set<Int>,
    onSortChange: (SearchSort) -> Unit,
    onHitClick: (SearchHit) -> Unit,
    onFavorite: (Int) -> Unit,
    onPickText: (String) -> Unit,
    onDeleteHistory: (String) -> Unit,
    onClearHistory: () -> Unit,
) {
    if (query.isBlank()) {
        LazyColumn(modifier = Modifier.fillMaxSize()) {
            if (history.isNotEmpty()) {
                item {
                    SectionHeader(
                        title = "Recent searches",
                        modifier = Modifier.padding(horizontal = 16.dp),
                        action = { TextButton(onClick = onClearHistory) { Text("Clear all") } },
                    )
                }
                items(history, key = { it }) { text ->
                    ListItem(
                        headlineContent = { Text(text) },
                        leadingContent = { Icon(Icons.Default.History, contentDescription = null) },
                        trailingContent = {
                            IconButton(onClick = { onDeleteHistory(text) }) {
                                Icon(Icons.Default.Close, contentDescription = "Remove $text from history")
                            }
                        },
                        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                        modifier = Modifier.clickable { onPickText(text) },
                    )
                }
            }
            item { SearchTips(modifier = Modifier.padding(16.dp)) }
        }
        return
    }

    val done = state as? SearchUiState.Done
    LazyColumn(modifier = Modifier.fillMaxSize()) {
        item {
            LazyRow(
                modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp),
                contentPadding = PaddingValues(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                items(SearchSort.entries.toList()) { option ->
                    FilterChip(
                        selected = sort == option,
                        onClick = { onSortChange(option) },
                        label = { Text(sortLabel(option)) },
                        shape = RoundedCornerShape(50),
                        colors = haoleiFilterChipColors(),
                    )
                }
            }
        }

        done?.outcome?.unsupportedOperators?.takeIf { it.isNotEmpty() }?.let { unsupported ->
            item {
                Text(
                    text = "Not supported: ${unsupported.joinToString(", ")}. See the search tips below.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                )
            }
        }

        done?.outcome?.suggestions?.takeIf { it.isNotEmpty() }?.let { suggestions ->
            item {
                SectionHeader(title = "Did you mean?", modifier = Modifier.padding(horizontal = 16.dp))
                LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(suggestions) { suggestion -> HaoleiChip(label = suggestion, onClick = { onPickText(suggestion) }) }
                }
            }
        }

        if (done != null && done.outcome.hits.isEmpty()) {
            item {
                Column(modifier = Modifier.fillMaxWidth().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("No results for “${done.query}”", style = MaterialTheme.typography.titleLarge)
                    Spacer(Modifier.height(6.dp))
                    Text(
                        "Check the spelling or try a shorter word. Words in the other language are found too.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            item { SearchTips(modifier = Modifier.padding(16.dp)) }
        }

        items(done?.outcome?.hits.orEmpty(), key = { it.entry.entry.id }) { hit ->
            val rowLang = if (hit.crossLanguage) lang.other else lang
            DictionaryRow(
                model = hit.entry.toRow(rowLang, matchedTerm = hit.headword),
                query = done?.query.orEmpty(),
                isFavorite = hit.entry.entry.id in favoriteIds,
                onFavoriteClick = { onFavorite(hit.entry.entry.id) },
                onClick = { onHitClick(hit) },
                note = matchNote(hit, lang),
            )
        }
    }
}

private fun sortLabel(sort: SearchSort) = when (sort) {
    SearchSort.RELEVANCE -> "Best match"
    SearchSort.ALPHABETICAL -> "A–Z"
    SearchSort.RECENT -> "Recently updated"
}

/** Tells the user *why* a result is there when it is not a plain headword match. */
private fun matchNote(hit: SearchHit, lang: DictLang): String? = when {
    hit.crossLanguage -> "Found in ${if (lang == DictLang.EN) "Mara" else "English"}"
    hit.kind == MatchKind.DEFINITION -> "Matches the definition"
    hit.kind == MatchKind.EXAMPLE -> "Matches an example sentence"
    else -> null
}

@Composable
private fun SearchTips(modifier: Modifier = Modifier) {
    HaoleiCard(modifier = modifier) {
        Text("Search tips", style = MaterialTheme.typography.titleLarge)
        Spacer(Modifier.height(10.dp))
        listOf(
            "pos:noun" to "only nouns (also verb, adjective, …)",
            "starts:ch" to "headwords beginning with “ch”",
            "has:example" to "entries with an example sentence",
            "has:meaning" to "entries with a definition",
            "\"water\"" to "exact word only",
        ).forEach { (syntax, meaning) ->
            Row(modifier = Modifier.padding(vertical = 3.dp)) {
                Text(syntax, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.primary, modifier = Modifier.width(112.dp))
                Text(meaning, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        Spacer(Modifier.height(6.dp))
        Text(
            "Accents don’t matter: “tlah” finds “tlâh”. Combine operators with a word, e.g. pos:verb go.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}
