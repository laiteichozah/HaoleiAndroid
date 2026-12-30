package org.marareih.haolei.ui.history

import org.marareih.haolei.ui.components.HaoleiCenterTopAppBar
import org.marareih.haolei.ui.components.HaoleiScaffold
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.CalendarToday
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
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
import kotlinx.coroutines.launch
import org.marareih.haolei.data.model.WordOfTheDay
import org.marareih.haolei.data.repository.SearchDirection
import org.marareih.haolei.data.repository.UserDataRepository
import org.marareih.haolei.data.repository.UserPreferencesRepository
import org.marareih.haolei.data.repository.WordOfTheDayRepository
import org.marareih.haolei.domain.text.DictLang
import org.marareih.haolei.ui.components.DictionaryRow
import org.marareih.haolei.ui.components.EmptyState
import org.marareih.haolei.ui.model.toRow
import java.time.LocalDate
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import javax.inject.Inject

@HiltViewModel
class WordOfTheDayHistoryViewModel @Inject constructor(
    wordOfTheDay: WordOfTheDayRepository,
    private val userData: UserDataRepository,
    preferences: UserPreferencesRepository,
) : ViewModel() {

    /** The words the server chose on earlier (UTC) days and today; null until the first answer. Newest day first. */
    val items: StateFlow<List<WordOfTheDay>?> = wordOfTheDay.observeHistory()
        .map<List<WordOfTheDay>, List<WordOfTheDay>?> { it }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    val favoriteIds: StateFlow<Set<Int>> = userData.observeFavoriteIds()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptySet())

    val lang: StateFlow<DictLang> = preferences.searchDirectionFlow
        .map { if (it == SearchDirection.EN_MRH) DictLang.EN else DictLang.MRH }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), DictLang.EN)

    fun toggleFavorite(entryId: Int) {
        viewModelScope.launch { userData.toggleFavorite(entryId) }
    }
}

/** "Today", "Yesterday", or the date in the user's own format. */
internal fun dayLabel(date: LocalDate, today: LocalDate, formatter: DateTimeFormatter): String = when (date) {
    today -> "Today"
    today.minusDays(1) -> "Yesterday"
    else -> formatter.format(date)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WordOfTheDayHistoryScreen(
    onBack: () -> Unit,
    onOpenEntry: (entryId: Int, headword: String, lang: DictLang) -> Unit,
    viewModel: WordOfTheDayHistoryViewModel = hiltViewModel(),
) {
    val items by viewModel.items.collectAsStateWithLifecycle()
    val favoriteIds by viewModel.favoriteIds.collectAsStateWithLifecycle()
    val lang by viewModel.lang.collectAsStateWithLifecycle()
    val formatter = remember { DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM) }
    val today = remember { LocalDate.now(ZoneOffset.UTC) } // a word belongs to a UTC date, so "today" is the UTC date

    HaoleiScaffold(
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        topBar = {
            HaoleiCenterTopAppBar(
                title = { Text("Previous words of the day") },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back") } },
            )
        },
    ) { padding ->
        val list = items
        when {
            list == null -> Box(Modifier.padding(padding).fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
            list.isEmpty() -> EmptyState(
                icon = Icons.Default.CalendarToday,
                title = "No earlier words yet",
                message = "The dictionary chooses one word each day. Each one is kept here for a couple of weeks, so tomorrow you will be able to look back at today's.",
                modifier = Modifier.padding(padding),
            )
            else -> LazyColumn(modifier = Modifier.padding(padding).fillMaxSize()) {
                items(list, key = { it.date }) { item ->
                    val row = item.toRow(lang)
                    val date = runCatching { LocalDate.parse(item.date) }.getOrNull() ?: return@items
                    Text(
                        dayLabel(date, today, formatter),
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 12.dp).semantics { heading() },
                    )
                    DictionaryRow(
                        model = row,
                        isFavorite = item.id in favoriteIds,
                        onFavoriteClick = { viewModel.toggleFavorite(item.id) },
                        onClick = { onOpenEntry(item.id, row.headword, lang) },
                    )
                }
            }
        }
    }
}
