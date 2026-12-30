package org.marareih.haolei.ui.lists

import org.marareih.haolei.ui.components.HaoleiTopAppBar
import org.marareih.haolei.ui.components.HaoleiScaffold
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.PlaylistAdd
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.SelectAll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import org.marareih.haolei.data.local.EntryWithMeanings
import org.marareih.haolei.data.local.WordList
import org.marareih.haolei.data.repository.SearchDirection
import org.marareih.haolei.data.repository.UserDataRepository
import org.marareih.haolei.data.repository.UserPreferencesRepository
import org.marareih.haolei.data.repository.WordListRepository
import org.marareih.haolei.domain.text.DictLang
import org.marareih.haolei.ui.components.DictionaryRow
import org.marareih.haolei.ui.components.EmptyState
import org.marareih.haolei.ui.model.headwordFor
import org.marareih.haolei.ui.model.toRow
import javax.inject.Inject

data class WordListUiState(
    /** False until the database has answered once. */
    val loaded: Boolean = false,
    /** Null once loaded means the list does not exist (deleted elsewhere, stale link). */
    val list: WordList? = null,
    val items: List<EntryWithMeanings> = emptyList(),
    val lang: DictLang = DictLang.EN,
    val favoriteIds: Set<Int> = emptySet(),
    val selection: Set<Int> = emptySet(),
) {
    val selecting: Boolean get() = selection.isNotEmpty()
}

@HiltViewModel
class WordListViewModel @Inject constructor(
    private val lists: WordListRepository,
    private val userData: UserDataRepository,
    preferences: UserPreferencesRepository,
    handle: SavedStateHandle,
) : ViewModel() {

    private val listId: Long = handle.get<Long>("id") ?: -1L
    private val selection = MutableStateFlow<Set<Int>>(emptySet())

    val state: StateFlow<WordListUiState> = combine(
        lists.observeList(listId),
        lists.observeEntries(listId),
        userData.observeFavoriteIds(),
        preferences.searchDirectionFlow.map { if (it == SearchDirection.EN_MRH) DictLang.EN else DictLang.MRH },
        selection,
    ) { list, items, favorites, lang, selected ->
        // Drop selected ids that left the list so the action bar cannot get stuck on a ghost selection.
        WordListUiState(true, list, items, lang, favorites, selected.intersect(items.mapTo(HashSet()) { it.entry.id }))
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), WordListUiState())

    fun toggleSelected(entryId: Int) = selection.update { if (entryId in it) it - entryId else it + entryId }
    fun clearSelection() { selection.value = emptySet() }
    fun selectAll() { selection.value = state.value.items.mapTo(HashSet()) { it.entry.id } }

    fun removeSelected() {
        val ids = selection.value
        viewModelScope.launch {
            lists.removeEntries(listId, ids)
            selection.value = emptySet()
        }
    }

    fun toggleFavorite(entryId: Int) {
        viewModelScope.launch { userData.toggleFavorite(entryId) }
    }

    suspend fun rename(name: String): String? = nameProblem { lists.rename(listId, name) }

    fun delete(onDone: () -> Unit) {
        viewModelScope.launch {
            lists.delete(listId)
            onDone()
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WordListScreen(
    onBack: () -> Unit,
    onOpenEntry: (entryId: Int, headword: String, lang: DictLang) -> Unit,
    viewModel: WordListViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    var renaming by rememberSaveable { mutableStateOf(false) }
    var confirmingDelete by rememberSaveable { mutableStateOf(false) }

    // A list that no longer exists (deleted, or a stale link) has nothing to show: go back instead of an empty page.
    LaunchedEffect(state.loaded, state.list) { if (state.loaded && state.list == null) onBack() }

    val list = state.list
    if (renaming && list != null) {
        ListNameDialog(
            title = "Rename list", confirmLabel = "Save", initialName = list.name,
            onConfirm = viewModel::rename, onDismiss = { renaming = false },
        )
    }
    if (confirmingDelete && list != null) {
        AlertDialog(
            onDismissRequest = { confirmingDelete = false },
            title = { Text("Delete “${list.name}”?") },
            text = { Text("The list is removed. The words themselves stay in the dictionary and in your favorites.") },
            confirmButton = { TextButton(onClick = { confirmingDelete = false; viewModel.delete(onBack) }) { Text("Delete") } },
            dismissButton = { TextButton(onClick = { confirmingDelete = false }) { Text("Cancel") } },
        )
    }

    HaoleiScaffold(
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        topBar = {
            if (state.selecting) {
                HaoleiTopAppBar(
                    title = { Text("${state.selection.size} selected") },
                    navigationIcon = { IconButton(onClick = viewModel::clearSelection) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Cancel selection") } },
                    actions = {
                        IconButton(onClick = viewModel::selectAll) { Icon(Icons.Default.SelectAll, contentDescription = "Select all") }
                        IconButton(onClick = viewModel::removeSelected) { Icon(Icons.Default.DeleteOutline, contentDescription = "Remove selected from this list") }
                    },
                )
            } else {
                HaoleiTopAppBar(
                    title = { Text(list?.name.orEmpty(), maxLines = 1) },
                    navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back") } },
                    actions = {
                        if (list != null) {
                            IconButton(onClick = { renaming = true }) { Icon(Icons.Default.Edit, contentDescription = "Rename list") }
                            IconButton(onClick = { confirmingDelete = true }) { Icon(Icons.Default.DeleteOutline, contentDescription = "Delete list") }
                        }
                    },
                )
            }
        },
    ) { padding ->
        when {
            !state.loaded -> androidx.compose.foundation.layout.Box(Modifier.padding(padding).fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator()
            }
            state.items.isEmpty() -> EmptyState(
                icon = Icons.AutoMirrored.Filled.PlaylistAdd,
                title = "This list is empty",
                message = "Open a word and tap the list button in the top bar to add it here.",
                modifier = Modifier.padding(padding),
            )
            else -> LazyColumn(modifier = Modifier.padding(padding).fillMaxSize()) {
                items(state.items, key = { it.entry.id }) { entry ->
                    val id = entry.entry.id
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (state.selecting) {
                            Checkbox(checked = id in state.selection, onCheckedChange = { viewModel.toggleSelected(id) }, modifier = Modifier.padding(start = 8.dp))
                        }
                        DictionaryRow(
                            model = entry.toRow(state.lang),
                            isFavorite = id in state.favoriteIds,
                            onFavoriteClick = { viewModel.toggleFavorite(id) },
                            onClick = {
                                if (state.selecting) viewModel.toggleSelected(id)
                                else onOpenEntry(id, entry.entry.headwordFor(state.lang), state.lang)
                            },
                            onLongClick = { viewModel.toggleSelected(id) },
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            }
        }
    }
}
