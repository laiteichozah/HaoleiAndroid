package org.marareih.haolei.data.local

import android.content.Context
import android.database.Cursor
import android.database.DatabaseErrorHandler
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteException
import android.util.Log
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

data class RecoveryReport(
    val quarantinedFile: File?,
    /** Personal tables whose rows were carried over into the rebuilt database. */
    val salvagedTables: List<String>,
    /** Tables that could not be read (missing in an old schema, or damaged pages), with the reason. */
    val failedTables: List<String>,
)

/**
 * Last line of defence for a database that cannot be opened: corrupted file, or a schema too old for any supported
 * migration. Instead of crashing on every launch (or wiping everything), it
 *  1. moves the broken files aside - never deletes them, so nothing is lost for good;
 *  2. lets Room rebuild a clean database (from the bundled asset / the bundled-dataset merge);
 *  3. reads the user's personal tables out of the quarantined file, table by table, and writes them into the new one.
 *
 * It reads with plain read-only SQLite and writes through the DAOs (no `ATTACH`, which behaves differently on Android
 * depending on journal mode), and one unreadable table never stops the others being salvaged.
 * It relies on [NonDestructiveOpenHelperFactory]: without it the framework deletes a corrupt file before we can react.
 */
@Singleton
class DatabaseRecovery @Inject constructor(
    @ApplicationContext private val context: Context,
) {
    /** Failures that mean "the file is unusable" rather than "the code has a bug". */
    fun isRecoverable(error: Throwable): Boolean {
        var cause: Throwable? = error
        while (cause != null) {
            if (cause is SQLiteException) return true
            val message = cause.message.orEmpty()
            if (cause is IllegalStateException &&
                (message.contains("migration", ignoreCase = true) || message.contains("Room cannot verify the data integrity", true))
            ) return true
            cause = cause.cause
        }
        return false
    }

    suspend fun recover(db: DictionaryDatabase): RecoveryReport = withContext(Dispatchers.IO) {
        db.close()
        val main = context.getDatabasePath(DictionaryDatabase.NAME)
        val quarantined = quarantine(main)

        // Room recreates the database on the next open.
        db.openHelper.writableDatabase

        val salvaged = ArrayList<String>()
        val failed = ArrayList<String>()
        if (quarantined != null) {
            val openErrors = ArrayList<String>()
            val old = openForSalvage(quarantined, openErrors) ?: run {
                failed += "database file (could not be opened; size=${quarantined.length()} bytes; ${openErrors.joinToString("; ")})"
                null
            }
            old?.use { source ->
                val user = db.userDataDao()
                val learning = db.learningDao()
                suspend fun salvage(name: String, copy: suspend () -> Unit) {
                    try {
                        copy()
                        salvaged += name
                    } catch (e: Exception) {
                        Log.w(TAG, "Could not salvage $name: ${e.message}")
                        failed += "$name (${e.message})"
                    }
                }
                salvage("favorites") {
                    user.addFavorites(source.rows("favorites") { FavoriteEntry(int("entry_id"), long("added_at")) })
                }
                salvage("search_history") {
                    user.addSearchHistory(source.rows("search_history") { SearchHistory(string("query"), long("searched_at")) })
                }
                salvage("srs_entries") {
                    learning.upsertSrsEntries(
                        source.rows("srs_entries") {
                            SrsEntry(
                                entryId = int("entry_id"), easeFactor = double("ease_factor"), interval = int("interval"),
                                repetition = int("repetition"), nextReviewAt = long("next_review_at"),
                                lastReviewedAt = longOrNull("last_reviewed_at"), masteryLevel = string("mastery_level"),
                            )
                        }
                    )
                }
                salvage("study_sessions") {
                    learning.insertSessions(
                        source.rows("study_sessions") {
                            StudySession(
                                startedAt = long("started_at"), endedAt = long("ended_at"), totalCards = int("total_cards"),
                                correctCount = int("correct_count"), sessionType = string("session_type"),
                                sessionKey = optionalString("session_key"),
                            )
                        }
                    )
                }
                salvage("user_streaks") {
                    source.rows("user_streaks") {
                        UserStreak(id = int("id"), currentStreak = int("current_streak"), longestStreak = int("longest_streak"), lastStudyDate = longOrNull("last_study_date"))
                    }.firstOrNull()?.let { learning.upsertUserStreak(it) }
                }
                salvage("recently_viewed") {
                    source.rows("recently_viewed") { RecentlyViewed(int("entry_id"), long("viewed_at")) }.forEach { user.upsertRecentlyViewed(it) }
                }
            }
        }
        RecoveryReport(quarantined, salvaged, failed)
    }

    /**
     * Moves the database AND its sidecar files aside under one quarantine name.
     *
     * In WAL mode (Room's default) recently committed data lives in `-wal` and has not been merged into the main file yet,
     * and a WAL database cannot be opened without its `-shm`. Moving only the main file - or deleting the sidecars - would
     * silently drop the newest data and make the file unreadable. Nothing is ever deleted here.
     */
    private fun quarantine(main: File): File? {
        if (!main.exists()) return null
        val target = File(main.parentFile, "${main.name}.quarantine-${System.currentTimeMillis()}")
        if (!moveFile(main, target)) return null
        for (suffix in SIDECARS) {
            val sidecar = File(main.path + suffix)
            if (sidecar.exists()) moveFile(sidecar, File(target.path + suffix))
        }
        return target
    }

    /** Rename, or copy-then-delete when the OS refuses to rename a file that is momentarily held open. */
    private fun moveFile(from: File, to: File): Boolean {
        if (from.renameTo(to)) return true
        return try {
            from.copyTo(to, overwrite = true)
            from.delete()
            true
        } catch (e: Exception) {
            Log.w(TAG, "Could not move ${from.name}: ${e.message}")
            false
        }
    }

    /** Reads every row of [table] with [map]. Throws if the table is missing or unreadable, which marks just that table failed. */
    private fun <T> SQLiteDatabase.rows(table: String, map: Cursor.() -> T): List<T> =
        rawQuery("SELECT * FROM `$table`", null).use { c ->
            buildList { while (c.moveToNext()) add(c.map()) }
        }

    private fun Cursor.int(column: String) = getInt(getColumnIndexOrThrow(column))
    private fun Cursor.long(column: String) = getLong(getColumnIndexOrThrow(column))
    private fun Cursor.double(column: String) = getDouble(getColumnIndexOrThrow(column))
    private fun Cursor.string(column: String) = getString(getColumnIndexOrThrow(column))
    private fun Cursor.longOrNull(column: String) = getColumnIndexOrThrow(column).let { if (isNull(it)) null else getLong(it) }
    private fun Cursor.optionalString(column: String) = getColumnIndex(column).let { if (it < 0 || isNull(it)) null else getString(it) }

    /**
     * Read-write first. A WAL-mode database cannot be opened read-only once its `-shm` is gone, and a failed read-only attempt
     * can poison the retry; opening read-write also merges any pending WAL into the main file, which leaves the kept copy a
     * single self-contained file. The copy is quarantined, so touching it is fine. Read-only is the fallback for a file the
     * OS will not let us write.
     */
    private fun openForSalvage(file: File, errors: MutableList<String>): SQLiteDatabase? {
        for (flags in listOf(SQLiteDatabase.OPEN_READWRITE, SQLiteDatabase.OPEN_READONLY)) {
            try {
                return SQLiteDatabase.openDatabase(file.path, null, flags, KEEP_FILE_ON_CORRUPTION)
            } catch (e: Exception) {
                Log.w(TAG, "Could not open quarantined database (flags=$flags): ${e.message}")
                errors += "flags=$flags ${e.javaClass.simpleName}: ${e.message?.substringAfter("': ")}"
            }
        }
        return null
    }

    private companion object {
        const val TAG = "DatabaseRecovery"

        /** The default handler deletes a database file it finds corrupt - exactly what quarantining is meant to prevent. */
        val KEEP_FILE_ON_CORRUPTION = DatabaseErrorHandler { db -> Log.w(TAG, "Quarantined database is corrupt; keeping it: ${db.path}") }
        val SIDECARS = listOf("-wal", "-shm", "-journal")
    }
}
