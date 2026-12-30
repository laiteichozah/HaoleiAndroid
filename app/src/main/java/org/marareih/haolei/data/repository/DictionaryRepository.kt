package org.marareih.haolei.data.repository

import androidx.paging.Pager
import androidx.paging.PagingConfig
import androidx.paging.PagingData
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import org.marareih.haolei.data.local.BrowseRow
import org.marareih.haolei.data.local.DictionaryDao
import org.marareih.haolei.data.local.EntryWithMeanings
import org.marareih.haolei.domain.text.DictLang
import org.marareih.haolei.domain.text.TextNormalizer
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Read access to the local dictionary. Nothing here touches the network.
 *
 * It does not choose a "word of the day" - or any other word the user did not ask for. That word comes from the server only
 * ([WordOfTheDayRepository]).
 */
@Singleton
class DictionaryRepository @Inject constructor(
    private val dictionaryDao: DictionaryDao,
) {
    fun observeEntryCount(): Flow<Int> = dictionaryDao.observeEntryCount()

    suspend fun getEntry(id: Int): EntryWithMeanings? = dictionaryDao.getEntry(id)

    suspend fun getEntries(ids: List<Int>): List<EntryWithMeanings> =
        ids.chunked(500).flatMap { dictionaryDao.getEntries(it) }.let { found ->
            val byId = found.associateBy { it.entry.id }
            ids.mapNotNull { byId[it] } // keep the caller's order
        }

    /**
     * Entries whose headword (or one of its translations) equals [word], accent- and case-insensitively.
     * The given direction is tried first, then the other, so a related-word chip works whichever language it is in.
     */
    suspend fun resolveWord(word: String, lang: DictLang): List<EntryWithMeanings> {
        val folded = TextNormalizer.fold(word)
        if (folded.isEmpty()) return emptyList()
        return dictionaryDao.findByTerm(lang.code, folded).ifEmpty { dictionaryDao.findByTerm(lang.other.code, folded) }
    }

    fun browse(lang: DictLang, letter: String): Flow<PagingData<BrowseRow>> =
        Pager(
            config = PagingConfig(pageSize = 40, prefetchDistance = 20, enablePlaceholders = false),
            pagingSourceFactory = { dictionaryDao.browse(lang.code, letter) },
        ).flow

    fun observeLetterCounts(lang: DictLang): Flow<Map<String, Int>> =
        dictionaryDao.observeLetterCounts(lang.code).map { rows -> rows.associate { it.letter to it.count } }

    fun observeRecentlyUpdated(limit: Int): Flow<List<EntryWithMeanings>> = dictionaryDao.observeRecentlyUpdated(limit)
}
