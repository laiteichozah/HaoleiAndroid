package org.marareih.haolei.data.repository

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import org.marareih.haolei.data.local.EntryWithMeanings
import org.marareih.haolei.data.local.FavoriteEntry
import org.marareih.haolei.data.local.RecentlyViewed
import org.marareih.haolei.data.local.SearchHistory
import org.marareih.haolei.data.local.UserDataDao
import javax.inject.Inject
import javax.inject.Singleton

/** Favorites, search history and recently viewed words - all personal data, all local, none touched by sync. */
@Singleton
class UserDataRepository @Inject constructor(
    private val dao: UserDataDao,
) {
    // ---- favorites ----

    fun observeFavorites(): Flow<List<EntryWithMeanings>> = dao.observeFavorites()

    fun observeFavoriteIds(): Flow<Set<Int>> = dao.observeFavoriteIds().map { it.toSet() }

    fun observeIsFavorite(entryId: Int): Flow<Boolean> = dao.observeIsFavorite(entryId)

    /** Returns the new state (true = now a favorite). Reads the stored state, so a stale UI cannot flip it the wrong way. */
    suspend fun toggleFavorite(entryId: Int): Boolean {
        val isFavorite = dao.observeIsFavorite(entryId).first()
        if (isFavorite) dao.removeFavorite(entryId) else dao.addFavorite(FavoriteEntry(entryId))
        return !isFavorite
    }

    suspend fun removeFavorites(entryIds: Collection<Int>) {
        entryIds.chunked(500).forEach { dao.removeFavorites(it) }
    }

    // ---- search history ----

    fun observeSearchHistory(limit: Int = 50): Flow<List<SearchHistory>> = dao.observeSearchHistory(limit)

    /** Stores the term the user actually opened. Re-searching moves it to the top instead of duplicating it. */
    suspend fun recordSearch(query: String) {
        val trimmed = query.trim()
        if (trimmed.length < 2) return
        dao.upsertSearchHistory(SearchHistory(trimmed))
    }

    suspend fun deleteSearch(query: String) = dao.deleteSearchHistory(query)

    suspend fun clearSearchHistory() = dao.clearSearchHistory()

    // ---- recently viewed ----

    fun observeRecentlyViewed(limit: Int = 10): Flow<List<EntryWithMeanings>> = dao.observeRecentlyViewed(limit)

    suspend fun recordViewed(entryId: Int) {
        dao.upsertRecentlyViewed(RecentlyViewed(entryId))
        dao.pruneRecentlyViewed(KEEP_RECENTLY_VIEWED)
    }

    suspend fun clearRecentlyViewed() = dao.clearRecentlyViewed()

    private companion object {
        const val KEEP_RECENTLY_VIEWED = 50
    }
}
