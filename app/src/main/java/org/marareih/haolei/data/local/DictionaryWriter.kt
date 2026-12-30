package org.marareih.haolei.data.local

import androidx.room.withTransaction
import org.marareih.haolei.data.model.DictionaryEntry
import org.marareih.haolei.data.model.MeaningEntity
import javax.inject.Inject
import javax.inject.Singleton

/**
 * One entry arriving from the server or from the bundled dataset.
 *
 * [meanings] distinguishes "this entry has no definitions" (empty list: replace with nothing) from "the source did
 * not say" (null: keep whatever definitions are stored). Collapsing the two would either wipe definitions on every
 * headword-only delta or make it impossible to ever remove one.
 */
data class EntryPayload(
    val entry: DictionaryEntry,
    val meanings: List<MeaningEntity>?,
    /**
     * True when the source does not describe the whole entry: the server's `/api/updates` rows carry the headwords and the
     * senses but no pronunciation, etymology, grammar, notes, alternative spellings or related words. For an entry that is
     * already stored, those columns are kept as they are instead of being overwritten with "nothing".
     */
    val partial: Boolean = false,
)

/** A batch of dictionary changes that is applied all-or-nothing. */
data class DictionaryChanges(
    val upserts: List<EntryPayload> = emptyList(),
    val deletedIds: Set<Int> = emptySet(),
    /**
     * True for a complete snapshot: stored entries that are absent from [upserts] are removed too.
     * Guarded by [DictionaryWriter.MAX_SNAPSHOT_DELETE_FRACTION] so a truncated payload cannot erase the dictionary.
     */
    val isCompleteSnapshot: Boolean = false,
)

data class ApplyResult(
    val added: Int,
    val updated: Int,
    val deleted: Int,
    /** Entries written without a definitions payload (their stored definitions were left as they were). */
    val entriesWithoutMeaningsPayload: Int,
    /** Newest `updated_at` among the applied entries, or null if the batch carried none. */
    val newestUpdatedAt: String?,
    /** Stored entries rewritten from a partial source: their extra details (pronunciation...) were kept, not refreshed. */
    val partialEntriesUpdated: Int = 0,
) {
    val totalChanges: Int get() = added + updated + deleted
}

class InvalidDictionaryPayloadException(message: String) : IllegalArgumentException(message)

/**
 * The only component allowed to write dictionary tables. Everything in [apply] - validation, entries, meanings,
 * search terms, deletions and the sync-state update - happens inside ONE Room transaction, so a crash, a
 * validation failure or a constraint error leaves the previous, fully working dictionary untouched.
 */
@Singleton
class DictionaryWriter @Inject constructor(
    private val db: DictionaryDatabase,
) {
    private val dictionary = db.dictionaryDao()
    private val syncDao = db.syncDao()

    /**
     * @param stateUpdate receives the current [SyncState] and the result, and returns the state to persist. It runs
     *   in the same transaction, so the cursor can only advance together with the data it describes.
     */
    suspend fun apply(
        changes: DictionaryChanges,
        stateUpdate: (current: SyncState, result: ApplyResult) -> SyncState = { current, _ -> current },
    ): ApplyResult {
        val upserts = validateAndDedupe(changes.upserts)
        val upsertIds = upserts.mapTo(HashSet()) { it.entry.id }
        // A tombstone wins over an upsert for the same id in the same batch.
        val deleteRequested = changes.deletedIds
        val effectiveUpserts = upserts.filter { it.entry.id !in deleteRequested }

        return db.withTransaction {
            val existingBefore = HashSet<Int>().also { set ->
                effectiveUpserts.map { it.entry.id }.chunked(CHUNK).forEach { set += dictionary.existingEntryIds(it) }
            }

            val toDelete = LinkedHashSet<Int>()
            deleteRequested.chunked(CHUNK).forEach { toDelete += dictionary.existingEntryIds(it) }
            if (changes.isCompleteSnapshot) {
                val stored = dictionary.allEntryIds()
                val missing = stored.filter { it !in upsertIds }
                guardMassDeletion(missing.size, stored.size)
                toDelete += missing
            }
            toDelete.toList().chunked(CHUNK).forEach { dictionary.deleteEntries(it) } // cascades meanings + terms

            // A partial update keeps the details it cannot speak for; everything it does carry is replaced.
            val kept = HashMap<Int, DictionaryEntry>()
            effectiveUpserts.filter { it.partial && it.entry.id in existingBefore }.map { it.entry.id }
                .chunked(CHUNK).forEach { ids -> dictionary.entriesByIds(ids).forEach { kept[it.id] = it } }
            val toWrite = effectiveUpserts.map { payload ->
                val old = kept[payload.entry.id]
                if (old == null) payload.entry else payload.entry.copy(
                    wordType = old.wordType,
                    pronunciation = old.pronunciation,
                    notes = old.notes,
                    relatedWords = old.relatedWords,
                    alternativeSpellings = old.alternativeSpellings,
                    etymology = old.etymology,
                    grammar = old.grammar,
                )
            }
            toWrite.chunked(CHUNK).forEach { dictionary.upsertEntries(it) }

            val withMeanings = effectiveUpserts.filter { it.meanings != null }
            withMeanings.map { it.entry.id }.chunked(CHUNK).forEach { dictionary.deleteMeaningsOfEntries(it) }
            val incomingMeanings = withMeanings.flatMap { it.meanings.orEmpty() }
            // A meaning id may have moved between entries on the server; free the id before inserting it again.
            incomingMeanings.map { it.id }.chunked(CHUNK).forEach { dictionary.deleteMeaningsByIds(it) }
            incomingMeanings.chunked(CHUNK).forEach { dictionary.insertMeanings(it) }

            val changedIds = effectiveUpserts.map { it.entry.id }
            changedIds.chunked(CHUNK).forEach { dictionary.deleteTermsOfEntries(it) }
            toWrite.flatMap { EntryIndexer.termsFor(it) }.chunked(CHUNK).forEach { dictionary.insertTerms(it) }

            val result = ApplyResult(
                added = effectiveUpserts.count { it.entry.id !in existingBefore },
                updated = effectiveUpserts.count { it.entry.id in existingBefore },
                deleted = toDelete.size,
                entriesWithoutMeaningsPayload = effectiveUpserts.count { it.meanings == null && it.entry.id in existingBefore },
                newestUpdatedAt = effectiveUpserts.maxOfOrNull { it.entry.updatedAt },
                partialEntriesUpdated = kept.size,
            )
            val current = syncDao.get() ?: SyncState()
            syncDao.put(stateUpdate(current, result))
            result
        }
    }

    /** Rebuilds the derived `search_terms` for every entry. Used when [EntryIndexer.VERSION] changes. */
    suspend fun rebuildSearchTerms(): Int = db.withTransaction {
        var after = Int.MIN_VALUE
        var total = 0
        while (true) {
            val batch = dictionary.entriesAfter(after, REINDEX_BATCH)
            if (batch.isEmpty()) break
            val ids = batch.map { it.id }
            ids.chunked(CHUNK).forEach { dictionary.deleteTermsOfEntries(it) }
            batch.flatMap { EntryIndexer.termsFor(it) }.chunked(CHUNK).forEach { dictionary.insertTerms(it) }
            total += batch.size
            after = batch.last().id
        }
        val state = syncDao.get() ?: SyncState()
        syncDao.put(state.copy(indexVersion = EntryIndexer.VERSION))
        total
    }

    private fun validateAndDedupe(payloads: List<EntryPayload>): List<EntryPayload> {
        val byId = LinkedHashMap<Int, EntryPayload>()
        val seenMeaningIds = HashSet<Int>()
        for (payload in payloads) {
            val entry = payload.entry
            if (entry.id <= 0) throw InvalidDictionaryPayloadException("Entry id must be positive, got ${entry.id}")
            if (entry.englishWord.isBlank() && entry.maraWord.isBlank()) {
                throw InvalidDictionaryPayloadException("Entry ${entry.id} has neither an English nor a Mara word")
            }
            if (!ISO_TIMESTAMP.containsMatchIn(entry.updatedAt)) {
                throw InvalidDictionaryPayloadException("Entry ${entry.id} has an unparseable updated_at '${entry.updatedAt}'")
            }
            payload.meanings?.forEach { meaning ->
                if (meaning.entryId != entry.id) {
                    throw InvalidDictionaryPayloadException(
                        "Meaning ${meaning.id} belongs to entry ${meaning.entryId} but was delivered with entry ${entry.id}"
                    )
                }
            }
            // The same entry delivered twice (retried page, overlapping cursor) is normal: newest wins.
            val previous = byId[entry.id]
            if (previous == null || entry.updatedAt >= previous.entry.updatedAt) byId[entry.id] = payload
        }
        val result = byId.values.map { payload ->
            payload.copy(meanings = payload.meanings?.filter { it.definition.isNotBlank() })
        }
        result.forEach { payload ->
            payload.meanings?.forEach { meaning ->
                if (!seenMeaningIds.add(meaning.id)) {
                    throw InvalidDictionaryPayloadException("Meaning id ${meaning.id} appears more than once in one batch")
                }
            }
        }
        return result
    }

    private fun guardMassDeletion(toDelete: Int, stored: Int) {
        if (stored >= MIN_ENTRIES_FOR_GUARD && toDelete > stored * MAX_SNAPSHOT_DELETE_FRACTION) {
            throw InvalidDictionaryPayloadException(
                "Snapshot would delete $toDelete of $stored entries; refusing because the payload looks truncated"
            )
        }
    }

    companion object {
        /** Stays below SQLite's 999 bound-variable limit for `IN (...)` queries. */
        private const val CHUNK = 500
        private const val REINDEX_BATCH = 1000
        private const val MIN_ENTRIES_FOR_GUARD = 20
        const val MAX_SNAPSHOT_DELETE_FRACTION = 0.2
        private val ISO_TIMESTAMP = Regex("""^\d{4}-\d{2}-\d{2}T\d{2}:\d{2}""")
    }
}
