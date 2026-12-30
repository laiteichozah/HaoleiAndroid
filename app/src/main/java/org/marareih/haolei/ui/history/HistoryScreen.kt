package org.marareih.haolei.ui.history

import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.unit.dp
import androidx.compose.ui.graphics.Color
import androidx.compose.material3.ListItemDefaults
import org.marareih.haolei.ui.components.HaoleiCenterTopAppBar
import org.marareih.haolei.ui.components.HaoleiScaffold
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.History
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import org.marareih.haolei.data.local.SearchHistory
import org.marareih.haolei.data.repository.UserDataRepository
import org.marareih.haolei.ui.common.SearchLauncher
import org.marareih.haolei.ui.components.EmptyState
import java.text.DateFormat
import java.util.Date
import javax.inject.Inject

@HiltViewModel
class HistoryViewModel @Inject constructor(
    private val userData: UserDataRepository,
    private val launcher: SearchLauncher,
) : ViewModel() {
    val history: StateFlow<List<SearchHistory>?> = userData.observeSearchHistory(limit = 500)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    fun delete(query: String) { viewModelScope.launch { userData.deleteSearch(query) } }
    fun clear() { viewModelScope.launch { userData.clearSearchHistory() } }
    /** Hands the term to Home's search bar. */
    fun search(query: String) = launcher.open(query)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HistoryScreen(
    onBack: () -> Unit,
    onSearch: () -> Unit,
    viewModel: HistoryViewModel = hiltViewModel(),
) {
    val history by viewModel.history.collectAsStateWithLifecycle()
    var confirmClear by remember { mutableStateOf(false) }
    val format = remember { DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT) }

    if (confirmClear) {
        AlertDialog(
            onDismissRequest = { confirmClear = false },
            title = { Text("Clear search history?") },
            text = { Text("This removes every saved search from this device. Favorites and learning progress are not affected.") },
            confirmButton = { TextButton(onClick = { viewModel.clear(); confirmClear = false }) { Text("Clear") } },
            dismissButton = { TextButton(onClick = { confirmClear = false }) { Text("Cancel") } },
        )
    }

    HaoleiScaffold(
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        topBar = {
            HaoleiCenterTopAppBar(
                title = { Text("Search history") },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back") } },
                actions = {
                    if (!history.isNullOrEmpty()) {
                        IconButton(onClick = { confirmClear = true }) { Icon(Icons.Default.DeleteSweep, contentDescription = "Clear all history") }
                    }
                },
            )
        },
    ) { padding ->
        val items = history
        when {
            items == null -> Unit
            items.isEmpty() -> EmptyState(
                icon = Icons.Default.History,
                title = "No searches yet",
                message = "Words you open from search results appear here. History stays on this device.",
                modifier = Modifier.padding(padding),
            )
            else -> LazyColumn(modifier = Modifier.padding(padding)) {
                items(items, key = { it.query }) { item ->
                    ListItem(
                        headlineContent = { Text(item.query) },
                        supportingContent = { Text(format.format(Date(item.searchedAt))) },
                        leadingContent = { Icon(Icons.Default.History, contentDescription = null) },
                        trailingContent = {
                            IconButton(onClick = { viewModel.delete(item.query) }) {
                                Icon(Icons.Default.Close, contentDescription = "Remove ${item.query} from history")
                            }
                        },
                        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                        modifier = Modifier.clickable {
                            viewModel.search(item.query)
                            onSearch()
                        },
                    )
                    HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp), color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
                }
            }
        }
    }
}
