package org.marareih.haolei.data.repository

import androidx.room.withTransaction
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import org.marareih.haolei.data.local.DictionaryDatabase
import org.marareih.haolei.data.local.EntryWithMeanings
import org.marareih.haolei.data.local.WordList
import org.marareih.haolei.data.local.WordListItem
import org.marareih.haolei.data.local.WordListSummary
import org.marareih.haolei.domain.text.TextNormalizer
import org.marareih.haolei.sync.Clock
import javax.inject.Inject
import javax.inject.Singleton

/** The user typed something that cannot be a list name. [message] is written for the user and shown as is. */
class InvalidListNameException(message: String) : Exception(message)

/**
 * The user's own vocabulary lists. Local-only personal data: a dictionary update never adds, removes or reorders
 * anything here, and a list keeps a word even while that word is temporarily missing from the dictionary.
 */
@Singleton
class WordListRepository @Inject constructor(
    private val db: DictionaryDatabase,
    private val clock: Clock,
) {
    private val dao = db.wordListDao()

    fun observeSummaries(): Flow<List<WordListSummary>> = dao.observeSummaries()

    fun observeList(id: Long): Flow<WordList?> = dao.observeList(id)

    fun observeEntries(listId: Long): Flow<List<EntryWithMeanings>> = dao.observeEntries(listId)

    fun observeListIdsContaining(entryId: Int): Flow<Set<Long>> = dao.observeListIdsContaining(entryId).map { it.toSet() }

    /** @throws InvalidListNameException when the name is empty, too long, already used or the list limit is reached. */
    suspend fun create(name: String): Long = db.withTransaction {
        val clean = cleanName(name)
        val folded = TextNormalizer.fold(clean)
        if (dao.findIdByFoldedName(folded) != null) throw InvalidListNameException("You already have a list called “$clean”.")
        if (dao.listCount() >= MAX_LISTS) throw InvalidListNameException("You can have up to $MAX_LISTS lists. Delete one first.")
        val now = clock.nowMillis()
        dao.insertList(WordList(name = clean, nameFolded = folded, createdAt = now, updatedAt = now))
    }

    /** Creates a list and puts [entryId] in it as one step (the "New list" button of the add-to-list sheet). */
    suspend fun createWith(name: String, entryId: Int): Long = db.withTransaction {
        val id = create(name)
        dao.addItems(listOf(WordListItem(id, entryId, clock.nowMillis())))
        id
    }

    suspend fun rename(id: Long, name: String) = db.withTransaction {
        val clean = cleanName(name)
        val folded = TextNormalizer.fold(clean)
        val owner = dao.findIdByFoldedName(folded)
        if (owner != null && owner != id) throw InvalidListNameException("You already have a list called “$clean”.")
        dao.rename(id, clean, folded, clock.nowMillis())
    }

    suspend fun delete(id: Long) = dao.deleteList(id)

    suspend fun setMember(listId: Long, entryId: Int, member: Boolean) = db.withTransaction {
        if (member) dao.addItems(listOf(WordListItem(listId, entryId, clock.nowMillis())))
        else dao.removeItems(listId, listOf(entryId))
        dao.touch(listId, clock.nowMillis())
    }

    suspend fun addEntries(listId: Long, entryIds: Collection<Int>) = db.withTransaction {
        val now = clock.nowMillis()
        entryIds.chunked(500).forEach { chunk -> dao.addItems(chunk.map { WordListItem(listId, it, now) }) }
        dao.touch(listId, now)
    }

    suspend fun removeEntries(listId: Long, entryIds: Collection<Int>) = db.withTransaction {
        entryIds.chunked(500).forEach { dao.removeItems(listId, it) }
        dao.touch(listId, clock.nowMillis())
    }

    companion object {
        const val MAX_NAME_LENGTH = 40
        const val MAX_LISTS = 100

        /**
         * Trims, collapses inner whitespace and checks length/characters. Returns the name to store.
         * Shared with backup restore so a damaged file cannot smuggle in a name the UI would refuse.
         * @throws InvalidListNameException
         */
        fun cleanName(raw: String): String {
            val clean = raw.trim().replace(Regex("\\s+"), " ")
            if (clean.isEmpty()) throw InvalidListNameException("Give the list a name.")
            if (clean.length > MAX_NAME_LENGTH) throw InvalidListNameException("Use at most $MAX_NAME_LENGTH characters.")
            if (clean.any { it.isISOControl() }) throw InvalidListNameException("That name contains characters that cannot be used.")
            return clean
        }
    }
}
