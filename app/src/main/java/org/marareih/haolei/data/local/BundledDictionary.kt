package org.marareih.haolei.data.local

import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import org.marareih.haolei.data.model.DictionaryEntry
import org.marareih.haolei.data.model.MeaningEntity
import java.io.File
import java.io.FileNotFoundException
import javax.inject.Inject
import javax.inject.Singleton

/** Describes the dictionary shipped inside the APK (`assets/databases/haolei_seed.json`, written by `tools/build_seed_db.py`). */
@Serializable
data class BundledManifest(
    val version: Int,
    val label: String,
    val entryCount: Int,
    /**
     * Server cursor the shipped data is complete up to, or null when the shipped data is only a partial/sample
     * dataset. A null cursor forces the first online sync to download a full snapshot rather than a delta -
     * a delta on top of a partial dataset would silently skip every older entry.
     */
    val cursor: String? = null,
)

sealed interface BundledMergeResult {
    data object NoBundledData : BundledMergeResult
    data class AlreadyCurrent(val version: Int) : BundledMergeResult
    data class Merged(val manifest: BundledManifest, val entriesApplied: Int) : BundledMergeResult
}

/**
 * Brings the APK's dictionary into the live database.
 *
 * Fresh installs never need this - Room creates the database straight from the bundled asset. It exists for
 * everyone else: users who installed an older version (their database was created before data was bundled, or
 * is empty because the first download never succeeded) and users updating to an APK with a newer dataset.
 *
 * The merge is conservative: a bundled row only replaces a stored row when it is strictly newer, so it can
 * never downgrade content that was already synchronised from the server.
 */
@Singleton
class BundledDictionary @Inject constructor(
    @ApplicationContext private val context: Context,
    private val db: DictionaryDatabase,
    private val writer: DictionaryWriter,
) {
    suspend fun readManifest(): BundledManifest? = withContext(Dispatchers.IO) {
        try {
            context.assets.open(MANIFEST_ASSET).use { Json.decodeFromString<BundledManifest>(it.reader().readText()) }
        } catch (_: FileNotFoundException) {
            null
        }
    }

    suspend fun mergeIfNewer(): BundledMergeResult = withContext(Dispatchers.IO) {
        val manifest = readManifest() ?: return@withContext BundledMergeResult.NoBundledData
        val state = db.syncDao().get() ?: SyncState()
        if (manifest.version <= state.bundledVersion) return@withContext BundledMergeResult.AlreadyCurrent(manifest.version)

        val copy = File(context.cacheDir, "haolei_seed_merge.db")
        try {
            context.assets.open(DATABASE_ASSET).use { input -> copy.outputStream().use { input.copyTo(it) } }
            var applied = 0
            SQLiteDatabase.openDatabase(copy.path, null, SQLiteDatabase.OPEN_READONLY).use { seed ->
                var afterId = Int.MIN_VALUE
                while (true) {
                    val entries = readEntries(seed, afterId, CHUNK)
                    if (entries.isEmpty()) break
                    afterId = entries.last().id
                    val newer = onlyNewerThanStored(entries)
                    if (newer.isEmpty()) continue
                    val meanings = readMeanings(seed, newer.map { it.id })
                    val payloads = newer.map { EntryPayload(it, meanings[it.id].orEmpty()) }
                    applied += writer.apply(DictionaryChanges(upserts = payloads)).totalChanges
                }
            }
            // Completion marker: written last, so an interrupted merge is simply repeated (it is idempotent).
            writer.apply(DictionaryChanges()) { current, _ ->
                current.copy(
                    bundledDataset = manifest.label,
                    bundledVersion = manifest.version,
                    cursor = current.cursor ?: manifest.cursor,
                    indexVersion = EntryIndexer.VERSION,
                )
            }
            BundledMergeResult.Merged(manifest, applied)
        } finally {
            copy.delete()
        }
    }

    private suspend fun onlyNewerThanStored(seedEntries: List<DictionaryEntry>): List<DictionaryEntry> {
        val stored = HashMap<Int, String>()
        seedEntries.map { it.id }.chunked(CHUNK).forEach { ids ->
            db.dictionaryDao().entryVersions(ids).forEach { stored[it.id] = it.updatedAt }
        }
        return seedEntries.filter { seed -> stored[seed.id].let { it == null || seed.updatedAt > it } }
    }

    private fun readEntries(seed: SQLiteDatabase, afterId: Int, limit: Int): List<DictionaryEntry> =
        seed.rawQuery("SELECT * FROM entries WHERE id > ? ORDER BY id LIMIT ?", arrayOf(afterId.toString(), limit.toString())).use { c ->
            buildList {
                while (c.moveToNext()) {
                    add(
                        DictionaryEntry(
                            id = c.int("id"),
                            englishWord = c.str("english_word").orEmpty(),
                            maraWord = c.str("mara_word").orEmpty(),
                            wordType = c.str("word_type"),
                            partOfSpeech = c.str("part_of_speech"),
                            pronunciation = c.str("pronunciation"),
                            synonyms = c.str("synonyms"),
                            antonyms = c.str("antonyms"),
                            notes = c.str("notes"),
                            relatedWords = c.str("related_words"),
                            alternativeSpellings = c.str("alternative_spellings"),
                            etymology = c.str("etymology"),
                            grammar = c.str("grammar"),
                            status = c.str("status"),
                            updatedAt = c.str("updated_at").orEmpty(),
                        )
                    )
                }
            }
        }

    private fun readMeanings(seed: SQLiteDatabase, entryIds: List<Int>): Map<Int, List<MeaningEntity>> {
        val result = HashMap<Int, MutableList<MeaningEntity>>()
        entryIds.chunked(CHUNK).forEach { ids ->
            val marks = ids.joinToString(",") { "?" }
            seed.rawQuery(
                "SELECT * FROM meanings WHERE entry_id IN ($marks) ORDER BY id",
                ids.map { it.toString() }.toTypedArray(),
            ).use { c ->
                while (c.moveToNext()) {
                    val meaning = MeaningEntity(
                        id = c.int("id"),
                        entryId = c.int("entry_id"),
                        definition = c.str("definition").orEmpty(),
                        category = c.str("category"),
                        exampleSentence = c.str("example_sentence"),
                        synonyms = c.str("synonyms"),
                        antonyms = c.str("antonyms"),
                        maraWords = c.str("mara_words"),
                    )
                    result.getOrPut(meaning.entryId) { ArrayList() } += meaning
                }
            }
        }
        return result
    }

    private fun Cursor.str(column: String): String? =
        getColumnIndex(column).let { if (it < 0 || isNull(it)) null else getString(it) }

    private fun Cursor.int(column: String): Int = getInt(getColumnIndexOrThrow(column))

    companion object {
        const val DATABASE_ASSET = "databases/haolei_seed.db"
        const val MANIFEST_ASSET = "databases/haolei_seed.json"
        private const val CHUNK = 500
    }
}
