package org.marareih.haolei.ui.browse

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.paging.PagingData
import androidx.paging.cachedIn
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import org.marareih.haolei.data.local.BrowseRow
import org.marareih.haolei.data.repository.DictionaryRepository
import org.marareih.haolei.data.repository.SearchDirection
import org.marareih.haolei.data.repository.SearchOutcome
import org.marareih.haolei.data.repository.SearchRepository
import org.marareih.haolei.data.repository.UserDataRepository
import org.marareih.haolei.data.repository.UserPreferencesRepository
import org.marareih.haolei.domain.search.SearchQueryParser
import org.marareih.haolei.domain.text.Alphabet
import org.marareih.haolei.domain.text.DictLang
import javax.inject.Inject

@OptIn(ExperimentalCoroutinesApi::class, FlowPreview::class)
@HiltViewModel
class BrowseViewModel @Inject constructor(
    private val dictionary: DictionaryRepository,
    private val search: SearchRepository,
    private val userData: UserDataRepository,
    private val preferences: UserPreferencesRepository,
) : ViewModel() {

    val lang: StateFlow<DictLang> = preferences.searchDirectionFlow
        .map { if (it == SearchDirection.EN_MRH) DictLang.EN else DictLang.MRH }
        .stateIn(viewModelScope, SharingStarted.Eagerly, DictLang.EN)

    private val requestedLetter = MutableStateFlow<String?>(null)

    /** The letter shown. A saved letter that does not exist in the current language's alphabet falls back to its first. */
    val selectedLetter: StateFlow<String> = combine(requestedLetter, lang) { letter, lang ->
        val alphabet = Alphabet.of(lang)
        letter?.takeIf { it in alphabet.letters || it == Alphabet.OTHER } ?: alphabet.letters.first()
    }.stateIn(viewModelScope, SharingStarted.Eagerly, "A")

    /** Letters of the current alphabet, plus "#" when some terms start with something else. */
    val letters: StateFlow<List<String>> = combine(lang, observeCounts()) { lang, counts ->
        Alphabet.of(lang).letters + if ((counts[Alphabet.OTHER] ?: 0) > 0) listOf(Alphabet.OTHER) else emptyList()
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT), Alphabet.of(DictLang.EN).letters)

    val letterCounts: StateFlow<Map<String, Int>> = observeCounts()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT), emptyMap())

    val browse: Flow<PagingData<BrowseRow>> = combine(lang, selectedLetter) { lang, letter -> lang to letter }
        .flatMapLatest { (lang, letter) -> dictionary.browse(lang, letter) }
        .cachedIn(viewModelScope)

    private val _searchQuery = MutableStateFlow("")
    val searchQuery: StateFlow<String> = _searchQuery

    val searchResults: StateFlow<SearchOutcome?> = combine(_searchQuery.debounce(DEBOUNCE_MS), lang) { q, lang -> q to lang }
        .mapLatest { (q, lang) -> if (q.isBlank()) null else search.search(SearchQueryParser.parse(q), lang) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT), null)

    val favoriteIds: StateFlow<Set<Int>> = userData.observeFavoriteIds()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT), emptySet())

    init {
        viewModelScope.launch {
            if (preferences.resumeSessionFlow.first()) requestedLetter.value = preferences.lastBrowseLetterFlow.first()
        }
    }

    private fun observeCounts(): Flow<Map<String, Int>> = lang.flatMapLatest { dictionary.observeLetterCounts(it) }

    fun onLetterSelect(letter: String) {
        if (letter == selectedLetter.value) return
        requestedLetter.value = letter
        viewModelScope.launch { preferences.updateLastBrowseLetter(letter) }
    }

    fun onSearchQueryChange(text: String) {
        _searchQuery.value = text
    }

    fun toggleLang() {
        viewModelScope.launch {
            preferences.updateSearchDirection(if (lang.value == DictLang.EN) SearchDirection.MRH_EN else SearchDirection.EN_MRH)
        }
    }

    fun toggleFavorite(entryId: Int) {
        viewModelScope.launch { userData.toggleFavorite(entryId) }
    }

    fun onEntryOpened(entryId: Int) {
        viewModelScope.launch { userData.recordViewed(entryId) }
    }

    private companion object {
        const val DEBOUNCE_MS = 200L
        const val STOP_TIMEOUT = 5_000L
    }
}
