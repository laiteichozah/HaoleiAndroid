package org.marareih.haolei.ui.lists

import androidx.compose.material.icons.automirrored.filled.PlaylistAddCheck
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.Row
import org.marareih.haolei.ui.components.IconBadge
import org.marareih.haolei.ui.components.HaoleiCard
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.PlaylistAdd
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import org.marareih.haolei.data.local.WordListSummary
import org.marareih.haolei.data.repository.WordListRepository
import org.marareih.haolei.ui.components.EmptyState
import javax.inject.Inject

@HiltViewModel
class WordListsViewModel @Inject constructor(
    private val lists: WordListRepository,
) : ViewModel() {

    /** Null until the first database answer, so the screen can tell "loading" from "no lists yet". */
    val summaries: StateFlow<List<WordListSummary>?> = lists.observeSummaries()
        .map<List<WordListSummary>, List<WordListSummary>?> { it }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    suspend fun create(name: String): String? = nameProblem { lists.create(name) }
}

/** The "My lists" tab of the Favorites screen. */
@Composable
fun WordListsContent(
    onOpenList: (listId: Long) -> Unit,
    modifier: Modifier = Modifier,
    viewModel: WordListsViewModel = hiltViewModel(),
) {
    val lists by viewModel.summaries.collectAsStateWithLifecycle()
    var creating by rememberSaveable { mutableStateOf(false) }

    if (creating) {
        ListNameDialog(
            title = "New list",
            confirmLabel = "Create",
            onConfirm = viewModel::create,
            onDismiss = { creating = false },
        )
    }

    Box(modifier = modifier.fillMaxSize()) {
        val current = lists
        when {
            current == null -> CircularProgressIndicator(Modifier.align(Alignment.Center))
            current.isEmpty() -> EmptyState(
                icon = Icons.AutoMirrored.Filled.PlaylistAdd,
                title = "No lists yet",
                message = "Group words your own way - a topic, a lesson, a person. Add a word to a list from its page, then study the list in Learn.",
                action = { Button(onClick = { creating = true }) { Text("Create a list") } },
            )
            else -> LazyColumn(modifier = Modifier.fillMaxSize()) {
                item(key = "new") {
                    OutlinedButton(
                        onClick = { creating = true },
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
                    ) {
                        Icon(Icons.Default.Add, contentDescription = null)
                        Text("New list", modifier = Modifier.padding(start = 8.dp))
                    }
                }
                items(current, key = { it.id }) { list ->
                    HaoleiCard(
                        onClick = { onOpenList(list.id) },
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
                        contentPadding = 14.dp,
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            IconBadge(Icons.AutoMirrored.Filled.PlaylistAddCheck, size = 44.dp)
                            Spacer(Modifier.width(14.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(list.name, style = MaterialTheme.typography.titleMedium)
                                Text(
                                    if (list.itemCount == 1) "1 word" else "${list.itemCount} words",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            Icon(Icons.Default.ChevronRight, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
        }
    }
}
