package org.marareih.haolei.ui.favorites

import androidx.lifecycle.ViewModel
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
import org.marareih.haolei.data.repository.SearchDirection
import org.marareih.haolei.data.repository.UserDataRepository
import org.marareih.haolei.data.repository.UserPreferencesRepository
import org.marareih.haolei.domain.text.Alphabet
import org.marareih.haolei.domain.text.DictLang
import org.marareih.haolei.domain.text.TextNormalizer
import org.marareih.haolei.ui.model.headwordFor
import javax.inject.Inject

enum class FavoriteSort { RECENT, ALPHABETICAL }

data class FavoritesUiState(
    val items: List<EntryWithMeanings> = emptyList(),
    val total: Int = 0,
    val lang: DictLang = DictLang.EN,
    val query: String = "",
    val sort: FavoriteSort = FavoriteSort.RECENT,
    val selection: Set<Int> = emptySet(),
) {
    val selecting: Boolean get() = selection.isNotEmpty()
}

@HiltViewModel
class FavoritesViewModel @Inject constructor(
    private val userData: UserDataRepository,
    preferences: UserPreferencesRepository,
) : ViewModel() {

    private val query = MutableStateFlow("")
    private val sort = MutableStateFlow(FavoriteSort.RECENT)
    private val selection = MutableStateFlow<Set<Int>>(emptySet())

    private val lang = preferences.searchDirectionFlow.map { if (it == SearchDirection.EN_MRH) DictLang.EN else DictLang.MRH }

    val state: StateFlow<FavoritesUiState> = combine(
        userData.observeFavorites(), lang, query, sort, selection,
    ) { favorites, lang, q, sort, selected ->
        val folded = TextNormalizer.fold(q)
        val filtered = if (folded.isEmpty()) favorites else favorites.filter { fav ->
            TextNormalizer.fold(fav.entry.englishWord).contains(folded) ||
                TextNormalizer.fold(fav.entry.maraWord).contains(folded) ||
                fav.meanings.any { TextNormalizer.fold(it.definition).contains(folded) }
        }
        val ordered = when (sort) {
            FavoriteSort.RECENT -> filtered // the query already orders by when it was favorited
            FavoriteSort.ALPHABETICAL -> filtered.sortedBy { Alphabet.of(lang).sortKey(it.entry.headwordFor(lang)) }
        }
        // Drop selected ids that no longer exist (e.g. removed from elsewhere) so the action bar cannot get stuck.
        FavoritesUiState(ordered, favorites.size, lang, q, sort, selected.intersect(favorites.mapTo(HashSet()) { it.entry.id }))
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), FavoritesUiState())

    fun onQueryChange(text: String) { query.value = text }

    fun onSortChange(value: FavoriteSort) { sort.value = value }

    fun toggleSelected(entryId: Int) {
        selection.update { if (entryId in it) it - entryId else it + entryId }
    }

    fun clearSelection() { selection.value = emptySet() }

    fun selectAllVisible() { selection.value = state.value.items.mapTo(HashSet()) { it.entry.id } }

    fun removeSelected() {
        val ids = selection.value
        viewModelScope.launch {
            userData.removeFavorites(ids)
            selection.value = emptySet()
        }
    }

    fun remove(entryId: Int) {
        viewModelScope.launch { userData.toggleFavorite(entryId) }
    }
}
