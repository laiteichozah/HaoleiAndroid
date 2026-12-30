package org.marareih.haolei.data.repository

import androidx.room.withTransaction
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import org.marareih.haolei.BuildConfig
import org.marareih.haolei.data.local.DictionaryDatabase
import org.marareih.haolei.data.local.FavoriteEntry
import org.marareih.haolei.data.local.ReviewLog
import org.marareih.haolei.data.local.SearchHistory
import org.marareih.haolei.data.local.SrsEntry
import org.marareih.haolei.data.local.StudySession
import org.marareih.haolei.data.local.UserStreak
import org.marareih.haolei.data.local.WordList
import org.marareih.haolei.data.local.WordListItem
import org.marareih.haolei.domain.text.TextNormalizer
import java.io.InputStream
import java.io.OutputStream
import java.time.Instant
import javax.inject.Inject
import javax.inject.Singleton

/** What goes into (or comes out of) a backup. The dictionary itself is never included: it comes from the app and sync. */
data class BackupScope(
    val favorites: Boolean = true,
    val searchHistory: Boolean = true,
    val learning: Boolean = true,
    val lists: Boolean = true,
    val preferences: Boolean = true,
)

enum class RestoreMode {
    /** Add what is missing, keep what is there. Never loses data. */
    MERGE,
    /** For each selected category, delete the current data first and take the backup's. */
    REPLACE,
}

class InvalidBackupException(message: String) : Exception(message)

data class BackupPreview(
    val createdAt: String,
    val appVersion: String,
    val favorites: Int?,
    val searchHistory: Int?,
    val srsCards: Int?,
    val sessions: Int?,
    val lists: Int?,
    val hasPreferences: Boolean,
)

data class RestoreSummary(val favorites: Int, val searchHistory: Int, val srsCards: Int, val sessions: Int, val lists: Int = 0)

// ---- on-disk format (JSON). Bump FORMAT_VERSION and keep reading old versions when it changes. ----

@Serializable
data class BackupFile(
    val format: String = BackupRepository.FORMAT,
    val formatVersion: Int = BackupRepository.FORMAT_VERSION,
    val createdAt: String,
    val appVersion: String,
    val schemaVersion: Int,
    // A null list means "this category was not included", an empty list means "included, but empty".
    val favorites: List<BackupFavorite>? = null,
    val searchHistory: List<BackupSearch>? = null,
    val srs: List<BackupSrs>? = null,
    val sessions: List<BackupSession>? = null,
    val reviews: List<BackupReview>? = null,
    val streak: BackupStreak? = null,
    /** Added in format 2. Older files simply have no lists. */
    val lists: List<BackupList>? = null,
    val preferences: PortablePreferences? = null,
)

@Serializable data class BackupFavorite(val entryId: Int, val addedAt: Long)
@Serializable data class BackupSearch(val query: String, val searchedAt: Long)

@Serializable
data class BackupSrs(
    val entryId: Int, val easeFactor: Double, val interval: Int, val repetition: Int,
    val nextReviewAt: Long, val lastReviewedAt: Long? = null, val masteryLevel: String,
)

@Serializable
data class BackupSession(
    val startedAt: Long, val endedAt: Long, val totalCards: Int, val correctCount: Int,
    val sessionType: String, val sessionKey: String? = null,
)

@Serializable data class BackupList(val name: String, val createdAt: Long, val updatedAt: Long, val items: List<BackupListItem>)
@Serializable data class BackupListItem(val entryId: Int, val addedAt: Long)

@Serializable data class BackupReview(val sessionKey: String, val entryId: Int, val quality: Int, val reviewedAt: Long)
@Serializable data class BackupStreak(val currentStreak: Int, val longestStreak: Int, val lastStudyDate: Long? = null)

/**
 * Everything personal as one self-contained, versioned snapshot - the seam a future account-based sync would build on
 * (the server contract, authentication and conflict policy for that do not exist yet, so there is deliberately no
 * remote implementation). Today the only implementation is the local file backup, [BackupRepository].
 */
interface PersonalDataSource {
    suspend fun capture(scope: BackupScope = BackupScope()): BackupFile
    suspend fun restore(file: BackupFile, mode: RestoreMode): RestoreSummary
}

/**
 * User-controlled backup & restore of personal data to any location the user picks (Storage Access Framework),
 * so it survives uninstalling the app. Restore is validated first and applied in one transaction: a bad or truncated
 * file changes nothing.
 */
@Singleton
class BackupRepository @Inject constructor(
    private val db: DictionaryDatabase,
    private val preferences: UserPreferencesRepository,
) : PersonalDataSource {
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true; prettyPrint = false }
    private val user = db.userDataDao()
    private val learning = db.learningDao()
    private val wordLists = db.wordListDao()

    suspend fun export(scope: BackupScope, out: OutputStream): BackupPreview = withContext(Dispatchers.IO) {
        val file = capture(scope)
        out.write(json.encodeToString(BackupFile.serializer(), file).toByteArray(Charsets.UTF_8))
        out.flush()
        preview(file)
    }

    /** Reads the chosen categories in one transaction, so the snapshot is consistent even while the app is in use. */
    override suspend fun capture(scope: BackupScope): BackupFile = withContext(Dispatchers.IO) {
        db.withTransaction {
            BackupFile(
                createdAt = Instant.now().toString(),
                appVersion = BuildConfig.VERSION_NAME,
                schemaVersion = DictionaryDatabase.VERSION,
                favorites = if (scope.favorites) user.allFavorites().map { BackupFavorite(it.entryId, it.addedAt) } else null,
                searchHistory = if (scope.searchHistory) user.allSearchHistory().map { BackupSearch(it.query, it.searchedAt) } else null,
                srs = if (scope.learning) learning.allSrsEntries().map {
                    BackupSrs(it.entryId, it.easeFactor, it.interval, it.repetition, it.nextReviewAt, it.lastReviewedAt, it.masteryLevel)
                } else null,
                sessions = if (scope.learning) learning.allSessions().map {
                    BackupSession(it.startedAt, it.endedAt, it.totalCards, it.correctCount, it.sessionType, it.sessionKey)
                } else null,
                reviews = if (scope.learning) learning.allReviews().map { BackupReview(it.sessionKey, it.entryId, it.quality, it.reviewedAt) } else null,
                streak = if (scope.learning) learning.getUserStreak()?.let { BackupStreak(it.currentStreak, it.longestStreak, it.lastStudyDate) } else null,
                lists = if (scope.lists) {
                    val items = wordLists.allItems().groupBy { it.listId }
                    wordLists.allLists().map { l ->
                        BackupList(l.name, l.createdAt, l.updatedAt, items[l.id].orEmpty().map { BackupListItem(it.entryId, it.addedAt) })
                    }
                } else null,
                preferences = if (scope.preferences) preferences.exportPortable() else null,
            )
        }
    }

    /** Parses and fully validates a backup without touching the database. */
    suspend fun read(input: InputStream): BackupFile = withContext(Dispatchers.IO) {
        val bytes = input.readNBytesLimited(MAX_BACKUP_BYTES)
        val file = try {
            json.decodeFromString(BackupFile.serializer(), bytes.toString(Charsets.UTF_8))
        } catch (e: SerializationException) {
            throw InvalidBackupException("This is not a Haolei backup file.")
        } catch (e: IllegalArgumentException) {
            throw InvalidBackupException("This is not a Haolei backup file.")
        }
        validate(file)
        file
    }

    fun preview(file: BackupFile) = BackupPreview(
        createdAt = file.createdAt,
        appVersion = file.appVersion,
        favorites = file.favorites?.size,
        searchHistory = file.searchHistory?.size,
        srsCards = file.srs?.size,
        sessions = file.sessions?.size,
        lists = file.lists?.size,
        hasPreferences = file.preferences != null,
    )

    /** Applies [file] atomically. If anything throws, nothing is changed. */
    override suspend fun restore(file: BackupFile, mode: RestoreMode): RestoreSummary = withContext(Dispatchers.IO) {
        validate(file)
        val summary = db.withTransaction {
            val replace = mode == RestoreMode.REPLACE
            var favorites = 0; var history = 0; var cards = 0; var sessions = 0; var lists = 0

            file.favorites?.let { list ->
                if (replace) user.clearFavorites()
                favorites = user.addFavorites(list.map { FavoriteEntry(it.entryId, it.addedAt) }).count { it != -1L }
            }
            file.searchHistory?.let { list ->
                if (replace) user.clearSearchHistory()
                user.addSearchHistory(list.map { SearchHistory(it.query, it.searchedAt) })
                history = list.size
            }
            if (file.srs != null || file.sessions != null || file.reviews != null || file.streak != null) {
                if (replace) { learning.clearSrs(); learning.clearSessions(); learning.clearReviews(); learning.clearStreak() }
            }
            file.srs?.let { list ->
                val existing = learning.allSrsEntries().associateBy { it.entryId }
                // Merging keeps the more recently reviewed record, so restoring an old backup cannot undo newer progress.
                val take = list.filter { incoming ->
                    val current = existing[incoming.entryId]
                    current == null || (incoming.lastReviewedAt ?: 0L) > (current.lastReviewedAt ?: 0L)
                }
                learning.upsertSrsEntries(take.map {
                    SrsEntry(it.entryId, it.easeFactor, it.interval, it.repetition, it.nextReviewAt, it.lastReviewedAt, it.masteryLevel)
                })
                cards = take.size
            }
            file.sessions?.let { list ->
                val known = learning.allSessions().map { Triple(it.startedAt, it.endedAt, it.totalCards) }.toHashSet()
                val fresh = list.filter { known.add(Triple(it.startedAt, it.endedAt, it.totalCards)) }
                sessions = learning.insertSessions(fresh.map {
                    StudySession(0, it.startedAt, it.endedAt, it.totalCards, it.correctCount, it.sessionType, it.sessionKey)
                }).count { it != -1L }
            }
            file.reviews?.let { list ->
                learning.insertReviews(list.map { ReviewLog(0, it.sessionKey, it.entryId, it.quality, it.reviewedAt) })
            }
            file.streak?.let { incoming ->
                val current = learning.getUserStreak()
                val useIncoming = current == null || (incoming.lastStudyDate ?: 0L) > (current.lastStudyDate ?: 0L)
                val longest = maxOf(incoming.longestStreak, current?.longestStreak ?: 0)
                val base = if (useIncoming) incoming else BackupStreak(current!!.currentStreak, current.longestStreak, current.lastStudyDate)
                learning.upsertUserStreak(UserStreak(1, base.currentStreak, longest, base.lastStudyDate))
            }
            file.lists?.let { incoming ->
                if (replace) wordLists.clearLists() // cascades to the items
                // Merging matches lists by name (accent/case-insensitive) and only adds the words that are missing.
                val byName = wordLists.allLists().associateTo(HashMap()) { it.nameFolded to it.id }
                for (list in incoming) {
                    val name = WordListRepository.cleanName(list.name)
                    val folded = TextNormalizer.fold(name)
                    val existing = byName[folded]
                    val id = when {
                        existing != null -> existing
                        byName.size >= WordListRepository.MAX_LISTS -> continue
                        else -> wordLists.insertList(
                            WordList(name = name, nameFolded = folded, createdAt = list.createdAt, updatedAt = list.updatedAt)
                        ).also { byName[folded] = it }
                    }
                    wordLists.addItems(list.items.map { WordListItem(id, it.entryId, it.addedAt) })
                    lists++
                }
            }
            RestoreSummary(favorites, history, cards, sessions, lists)
        }
        file.preferences?.let { preferences.importPortable(it) }
        summary
    }

    private fun validate(file: BackupFile) {
        if (file.format != FORMAT) throw InvalidBackupException("This is not a Haolei backup file.")
        if (file.formatVersion !in 1..FORMAT_VERSION) {
            throw InvalidBackupException("This backup was made by a newer version of Haolei (format ${file.formatVersion}). Update the app to restore it.")
        }
        if (file.schemaVersion > DictionaryDatabase.VERSION) {
            throw InvalidBackupException("This backup comes from a newer database version. Update the app to restore it.")
        }
        fun bad(what: String): Nothing = throw InvalidBackupException("The backup is damaged ($what).")
        val sizes = listOfNotNull(file.favorites?.size, file.searchHistory?.size, file.srs?.size, file.sessions?.size, file.reviews?.size)
        file.lists?.let { lists ->
            if (lists.size > WordListRepository.MAX_LISTS) bad("too many lists")
            lists.forEach { l ->
                try { WordListRepository.cleanName(l.name) } catch (_: InvalidListNameException) { bad("a list name") }
                if (l.createdAt < 0 || l.updatedAt < 0 || l.items.size > MAX_ITEMS) bad("a list")
                l.items.forEach { if (it.entryId <= 0 || it.addedAt < 0) bad("a list item") }
            }
        }
        if (sizes.any { it > MAX_ITEMS }) bad("too many records")
        file.favorites?.forEach { if (it.entryId <= 0 || it.addedAt < 0) bad("a favorite") }
        file.searchHistory?.forEach { if (it.query.isBlank() || it.query.length > 200 || it.searchedAt < 0) bad("a search") }
        file.srs?.forEach {
            if (it.entryId <= 0 || it.easeFactor !in 1.3..5.0 || it.interval < 0 || it.repetition < 0 || it.nextReviewAt < 0 ||
                it.masteryLevel !in MASTERY
            ) bad("a study card")
        }
        file.sessions?.forEach {
            if (it.startedAt < 0 || it.endedAt < it.startedAt || it.totalCards < 0 || it.correctCount !in 0..it.totalCards) bad("a study session")
        }
        file.reviews?.forEach { if (it.entryId <= 0 || it.quality !in 0..5 || it.sessionKey.isBlank() || it.reviewedAt < 0) bad("a review") }
        file.streak?.let { if (it.currentStreak < 0 || it.longestStreak < it.currentStreak) bad("the streak") }
    }

    private fun InputStream.readNBytesLimited(limit: Int): ByteArray {
        val out = java.io.ByteArrayOutputStream()
        val buffer = ByteArray(8192)
        while (true) {
            val n = read(buffer)
            if (n < 0) break
            out.write(buffer, 0, n)
            if (out.size() > limit) throw InvalidBackupException("This file is too large to be a Haolei backup.")
        }
        return out.toByteArray()
    }

    companion object {
        const val FORMAT = "haolei-backup"
        /** 2 added vocabulary lists. Files of format 1 are still read; an older app refuses format 2 rather than dropping lists. */
        const val FORMAT_VERSION = 2
        private const val MAX_BACKUP_BYTES = 50 * 1024 * 1024
        private const val MAX_ITEMS = 2_000_000
        private val MASTERY = setOf("NEW", "LEARNING", "FAMILIAR", "MASTERED")
    }
}
