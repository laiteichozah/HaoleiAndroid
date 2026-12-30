package org.marareih.haolei.ui.favorites

import androidx.compose.ui.graphics.Color
import org.marareih.haolei.ui.components.haoleiTextFieldColors
import org.marareih.haolei.ui.components.haoleiFilterChipColors
import org.marareih.haolei.ui.components.HaoleiCenterTopAppBar
import org.marareih.haolei.ui.components.HaoleiScaffold
import org.marareih.haolei.ui.components.HaoleiTopAppBar
import org.marareih.haolei.ui.lists.WordListsContent
import androidx.compose.runtime.setValue
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.material3.Tab
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.SelectAll
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import org.marareih.haolei.domain.text.DictLang
import org.marareih.haolei.ui.components.DictionaryRow
import org.marareih.haolei.ui.components.EmptyState
import org.marareih.haolei.ui.model.headwordFor
import org.marareih.haolei.ui.model.toRow

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FavoritesScreen(
    onOpenEntry: (entryId: Int, headword: String, lang: DictLang) -> Unit,
    onOpenList: (listId: Long) -> Unit,
    viewModel: FavoritesViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    var tab by rememberSaveable { mutableIntStateOf(0) }

    HaoleiScaffold(
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        topBar = {
            if (state.selecting) {
                HaoleiTopAppBar(
                    title = { Text("${state.selection.size} selected") },
                    navigationIcon = {
                        IconButton(onClick = viewModel::clearSelection) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Cancel selection") }
                    },
                    actions = {
                        IconButton(onClick = viewModel::selectAllVisible) { Icon(Icons.Default.SelectAll, contentDescription = "Select all") }
                        IconButton(onClick = viewModel::removeSelected) { Icon(Icons.Default.DeleteOutline, contentDescription = "Remove selected from favorites") }
                    },
                )
            } else {
                HaoleiCenterTopAppBar(title = { Text("Favorites", style = MaterialTheme.typography.titleLarge) })
            }
        },
    ) { padding ->
        Column(modifier = Modifier.padding(padding).fillMaxSize()) {
            PrimaryTabRow(selectedTabIndex = tab, containerColor = Color.Transparent) {
                Tab(selected = tab == 0, onClick = { tab = 0 }, text = { Text("Favorites") })
                Tab(selected = tab == 1, onClick = { viewModel.clearSelection(); tab = 1 }, text = { Text("My lists") })
            }
            if (tab == 1) {
                WordListsContent(onOpenList = onOpenList)
                return@Column
            }
            if (state.total == 0) {
                EmptyState(
                    icon = Icons.Default.Favorite,
                    title = "No favorites yet",
                    message = "Tap the heart on any word to save it here. Favorites stay on your device and work offline.",
                )
                return@Column
            }
            OutlinedTextField(
                value = state.query,
                onValueChange = viewModel::onQueryChange,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                placeholder = { Text("Search your favorites") },
                leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                trailingIcon = {
                    if (state.query.isNotEmpty()) {
                        IconButton(onClick = { viewModel.onQueryChange("") }) { Icon(Icons.Default.Clear, contentDescription = "Clear search") }
                    }
                },
                singleLine = true,
                shape = RoundedCornerShape(28.dp),
                colors = haoleiTextFieldColors(),
            )
            Row(modifier = Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(selected = state.sort == FavoriteSort.RECENT, onClick = { viewModel.onSortChange(FavoriteSort.RECENT) }, label = { Text("Recently added") }, shape = RoundedCornerShape(50), colors = haoleiFilterChipColors())
                FilterChip(selected = state.sort == FavoriteSort.ALPHABETICAL, onClick = { viewModel.onSortChange(FavoriteSort.ALPHABETICAL) }, label = { Text("A–Z") }, shape = RoundedCornerShape(50), colors = haoleiFilterChipColors())
            }

            if (state.items.isEmpty()) {
                EmptyState(icon = Icons.Default.Search, title = "No matches", message = "None of your favorites match “${state.query}”.")
            } else {
                LazyColumn(modifier = Modifier.fillMaxSize()) {
                    items(state.items, key = { it.entry.id }) { entry ->
                        val selected = entry.entry.id in state.selection
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            if (state.selecting) {
                                Checkbox(checked = selected, onCheckedChange = { viewModel.toggleSelected(entry.entry.id) }, modifier = Modifier.padding(start = 8.dp))
                            }
                            DictionaryRow(
                                model = entry.toRow(state.lang),
                                query = state.query,
                                isFavorite = true,
                                onFavoriteClick = { viewModel.remove(entry.entry.id) },
                                onClick = {
                                    if (state.selecting) viewModel.toggleSelected(entry.entry.id)
                                    else onOpenEntry(entry.entry.id, entry.entry.headwordFor(state.lang), state.lang)
                                },
                                onLongClick = { viewModel.toggleSelected(entry.entry.id) },
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }
                }
            }
        }
    }
}
