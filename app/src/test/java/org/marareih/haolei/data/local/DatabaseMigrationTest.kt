package org.marareih.haolei.data.local

import androidx.room.testing.MigrationTestHelper
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Runs the real migrations against the schemas Room exported for each shipped version. `runMigrationsAndValidate`
 * also checks that the migrated database matches the v10 schema exactly - tables, columns, indices, FTS - so a
 * migration that disagrees with the entities fails here instead of crashing on a user's phone.
 */
@RunWith(AndroidJUnit4::class)
class DatabaseMigrationTest {
    @get:Rule
    val helper = MigrationTestHelper(
        InstrumentationRegistry.getInstrumentation(),
        DictionaryDatabase::class.java,
        emptyList(),
        FrameworkSQLiteOpenHelperFactory(),
    )

    private val name = "migration-test"

    private fun SupportSQLiteDatabase.scalar(sql: String): Long = query(sql).use { it.moveToFirst(); it.getLong(0) }
    private fun SupportSQLiteDatabase.strings(sql: String): List<String> = query(sql).use { c -> buildList { while (c.moveToNext()) add(c.getString(0)) } }

    private fun populateV9(db: SupportSQLiteDatabase) {
        db.execSQL("INSERT INTO entries (id, english_word, mara_word, word_type, part_of_speech, status, updated_at) VALUES (1, 'hello', 'samaw, chibai', NULL, 'interjection', 'approved', '2026-07-11T14:14:55.401Z')")
        db.execSQL("INSERT INTO entries (id, english_word, mara_word, part_of_speech, status, updated_at) VALUES (2, 'water', 'ti', 'noun', 'approved', '2026-07-12T10:00:00.000Z')")
        db.execSQL("INSERT INTO entries (id, english_word, mara_word, status, updated_at) VALUES (3, 'road', 'lôh', 'approved', '2026-07-13T10:00:00.000Z')")
        db.execSQL("INSERT INTO meanings (id, entry_id, definition, example_sentence) VALUES (10, 1, 'A common greeting.', '[\"Samaw!\"]')")
        db.execSQL("INSERT INTO meanings (id, entry_id, definition) VALUES (20, 2, 'Clear liquid to drink.')")
        db.execSQL("INSERT INTO meanings (id, entry_id, definition) VALUES (99, 404, 'orphan of a missing entry')") // would have been unreachable
        db.execSQL("INSERT INTO favorites (entry_id, added_at) VALUES (1, 111), (2, 222)")
        db.execSQL("INSERT INTO search_history (`query`, searched_at) VALUES ('water', 333)")
        db.execSQL("INSERT INTO recent_searches (`query`, lang, searchedAt) VALUES ('old search', 'en', 444), ('water', 'en', 1)")
        db.execSQL("INSERT INTO srs_entries (entry_id, ease_factor, interval, repetition, next_review_at, last_reviewed_at, mastery_level) VALUES (1, 2.6, 6, 2, 5000, 4000, 'LEARNING')")
        db.execSQL("INSERT INTO study_sessions (started_at, ended_at, total_cards, correct_count, session_type) VALUES (10, 20, 5, 4, 'FLASHCARD')")
        db.execSQL("INSERT INTO user_streaks (id, current_streak, longest_streak, last_study_date) VALUES (1, 3, 9, 777)")
        db.execSQL("INSERT INTO sync_metadata (id, lastFullSyncAt, lastDeltaSyncAt) VALUES (4, 1700000000000, 1700000500000)")
    }

    @Test
    fun `migrating 9 to 10 keeps every personal record`() {
        helper.createDatabase(name, 9).use { populateV9(it) }
        val db = helper.runMigrationsAndValidate(name, 10, true, *DatabaseMigrations.ALL)

        assertEquals(2, db.scalar("SELECT COUNT(*) FROM favorites"))
        assertEquals(222, db.scalar("SELECT added_at FROM favorites WHERE entry_id = 2"))
        assertEquals(1, db.scalar("SELECT COUNT(*) FROM srs_entries WHERE entry_id = 1 AND interval = 6 AND repetition = 2 AND mastery_level = 'LEARNING'"))
        assertEquals(1, db.scalar("SELECT COUNT(*) FROM study_sessions WHERE total_cards = 5 AND correct_count = 4 AND session_key IS NULL"))
        assertEquals(1, db.scalar("SELECT COUNT(*) FROM user_streaks WHERE current_streak = 3 AND longest_streak = 9"))
        assertEquals(3, db.scalar("SELECT COUNT(*) FROM entries"))
    }

    @Test
    fun `migrating 9 to 10 builds search terms for every entry`() {
        helper.createDatabase(name, 9).use { populateV9(it) }
        val db = helper.runMigrationsAndValidate(name, 10, true, *DatabaseMigrations.ALL)

        assertEquals(listOf("samaw", "chibai"), db.strings("SELECT term FROM search_terms WHERE entry_id = 1 AND lang = 'mrh' ORDER BY id"))
        assertEquals(listOf("hello"), db.strings("SELECT term FROM search_terms WHERE entry_id = 1 AND lang = 'en'"))
        assertEquals(listOf("CH"), db.strings("SELECT letter FROM search_terms WHERE term = 'chibai'"))
        assertEquals(listOf("L"), db.strings("SELECT letter FROM search_terms WHERE entry_id = 3 AND lang = 'mrh'")) // "lôh": the ô is mid-word
        assertEquals(listOf("loh"), db.strings("SELECT folded FROM search_terms WHERE entry_id = 3 AND lang = 'mrh'"))
        assertEquals(0, db.scalar("SELECT COUNT(*) FROM entries e WHERE NOT EXISTS (SELECT 1 FROM search_terms t WHERE t.entry_id = e.id)"))
    }

    @Test
    fun `migrating 9 to 10 makes existing definitions full-text searchable`() {
        helper.createDatabase(name, 9).use { populateV9(it) }
        val db = helper.runMigrationsAndValidate(name, 10, true, *DatabaseMigrations.ALL)
        assertEquals(listOf("1"), db.strings("SELECT entry_id FROM meanings WHERE id IN (SELECT docid FROM meanings_fts WHERE meanings_fts MATCH 'greeting')"))
        assertEquals(listOf("2"), db.strings("SELECT entry_id FROM meanings WHERE id IN (SELECT docid FROM meanings_fts WHERE meanings_fts MATCH 'liquid*')"))
    }

    @Test
    fun `migrating 9 to 10 turns the old sync metadata into a server-based cursor`() {
        helper.createDatabase(name, 9).use { populateV9(it) }
        val db = helper.runMigrationsAndValidate(name, 10, true, *DatabaseMigrations.ALL)
        db.query("SELECT dictionary_version, cursor, last_full_sync_at, last_success_at, index_version FROM sync_state WHERE id = 1").use { c ->
            assertTrue(c.moveToFirst())
            assertEquals(4, c.getInt(0))
            assertEquals("2026-07-13T10:00:00.000Z", c.getString(1)) // newest SERVER timestamp, not the phone's clock
            assertEquals(1700000000000, c.getLong(2))
            assertEquals(1700000500000, c.getLong(3))
            assertEquals(EntryIndexer.VERSION, c.getInt(4))
        }
        assertEquals(0, db.scalar("SELECT COUNT(*) FROM sqlite_master WHERE name = 'sync_metadata'"))
    }

    @Test
    fun `migrating 9 to 10 folds the legacy recent searches into the history and drops the old table`() {
        helper.createDatabase(name, 9).use { populateV9(it) }
        val db = helper.runMigrationsAndValidate(name, 10, true, *DatabaseMigrations.ALL)
        assertEquals(setOf("water", "old search"), db.strings("SELECT `query` FROM search_history").toSet())
        assertEquals(333, db.scalar("SELECT searched_at FROM search_history WHERE `query` = 'water'")) // the existing row wins
        assertEquals(0, db.scalar("SELECT COUNT(*) FROM sqlite_master WHERE name = 'recent_searches'"))
    }

    @Test
    fun `migrating 9 to 10 removes definitions that belonged to no entry and passes the foreign key check`() {
        helper.createDatabase(name, 9).use { populateV9(it) }
        val db = helper.runMigrationsAndValidate(name, 10, true, *DatabaseMigrations.ALL)
        assertEquals(0, db.scalar("SELECT COUNT(*) FROM meanings WHERE id = 99"))
        assertEquals(0, db.query("PRAGMA foreign_key_check").use { it.count }.toLong())
        assertEquals("ok", db.strings("PRAGMA integrity_check").single())
    }

    @Test
    fun `an empty v9 database - the state of a phone that never finished its first download - migrates cleanly`() {
        helper.createDatabase(name, 9).use { it.execSQL("INSERT INTO sync_metadata (id, lastFullSyncAt, lastDeltaSyncAt) VALUES (0, 0, 0)") }
        val db = helper.runMigrationsAndValidate(name, 10, true, *DatabaseMigrations.ALL)
        db.query("SELECT cursor, last_full_sync_at, bundled_version FROM sync_state WHERE id = 1").use { c ->
            assertTrue(c.moveToFirst())
            assertTrue(c.isNull(0))                   // no cursor -> the next sync downloads a full snapshot
            assertEquals(0, c.getLong(1))
            assertEquals(0, c.getInt(2))              // so the bundled dataset still gets merged in
        }
    }

    @Test
    fun `migrating 8 to 10 in one step works, even though the exported v8 schema already had the status column`() {
        helper.createDatabase(name, 8).use { populateV9(it) }
        helper.runMigrationsAndValidate(name, 10, true, *DatabaseMigrations.ALL)
    }

    @Test
    fun `the 8 to 9 migration adds the status column only when it is missing`() {
        // A genuine pre-status v8 table has no `status` column; the migration must add it...
        val helper = FrameworkSQLiteOpenHelperFactory().create(
            SupportSQLiteOpenHelper.Configuration.builder(org.marareih.haolei.testing.TestData.context())
                .callback(object : SupportSQLiteOpenHelper.Callback(1) {
                    override fun onCreate(db: SupportSQLiteDatabase) =
                        db.execSQL("CREATE TABLE entries (id INTEGER NOT NULL PRIMARY KEY, english_word TEXT NOT NULL)")
                    override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
                })
                .build()
        )
        val old = helper.writableDatabase // name == null -> an in-memory database
        assertFalse(columns(old, "entries").contains("status"))
        DatabaseMigrations.MIGRATION_8_9.migrate(old)
        assertTrue(columns(old, "entries").contains("status"))
        // ...and the exported v8 schema already has it, so running again must not crash with "duplicate column name".
        DatabaseMigrations.MIGRATION_8_9.migrate(old)
        assertEquals(1, columns(old, "entries").count { it == "status" })
        helper.close()
    }

    private fun columns(db: SupportSQLiteDatabase, table: String): List<String> =
        db.query("PRAGMA table_info(`$table`)").use { c -> buildList { while (c.moveToNext()) add(c.getString(c.getColumnIndexOrThrow("name"))) } }

    @Test
    fun `migrating 10 to 11 adds lists and keeps all data`() {
        helper.createDatabase(name, 10).use { db ->
            db.execSQL("INSERT INTO entries (id, english_word, mara_word, status, updated_at) VALUES (1, 'hello', 'samaw', 'approved', '2026-07-11T00:00:00.000Z')")
            db.execSQL("INSERT INTO favorites (entry_id, added_at) VALUES (1, 111)")
            db.execSQL("INSERT INTO sync_state (id, dictionary_version, cursor, bundled_dataset, bundled_version, last_full_sync_at, last_success_at, last_attempt_at, last_error, last_changes, stale_meaning_entries, index_version) VALUES (1, 2, 'c1', 'seed', 1, 5, 6, 7, NULL, 3, 0, 1)")
        }
        val db = helper.runMigrationsAndValidate(name, 11, true, *DatabaseMigrations.ALL)
        assertEquals(1, db.scalar("SELECT COUNT(*) FROM entries"))
        assertEquals(111, db.scalar("SELECT added_at FROM favorites WHERE entry_id = 1"))
        assertEquals(listOf("c1"), db.strings("SELECT cursor FROM sync_state"))
        assertEquals(0, db.scalar("SELECT last_download_bytes FROM sync_state"))   // new counters start at zero
        assertEquals(0, db.scalar("SELECT total_download_bytes FROM sync_state"))
        db.execSQL("INSERT INTO word_lists (name, name_folded, created_at, updated_at) VALUES ('Food', 'food', 1, 1)")
        db.execSQL("INSERT INTO word_list_items (list_id, entry_id, added_at) VALUES (1, 1, 2)")
        db.execSQL("INSERT INTO wotd_history (epoch_day, entry_id, picked_at) VALUES (20000, 1, 3)")
        assertEquals(1, db.scalar("SELECT COUNT(*) FROM word_list_items"))
    }

    @Test
    fun `list names are unique ignoring case`() {
        helper.createDatabase(name, 10).close()
        val db = helper.runMigrationsAndValidate(name, 11, true, *DatabaseMigrations.ALL)
        db.execSQL("INSERT INTO word_lists (name, name_folded, created_at, updated_at) VALUES ('Food', 'food', 1, 1)")
        val duplicate = runCatching { db.execSQL("INSERT INTO word_lists (name, name_folded, created_at, updated_at) VALUES ('FOOD', 'food', 2, 2)") }
        assertTrue(duplicate.isFailure)
    }

    @Test
    fun `migrating 9 to 11 in one run keeps favorites and history`() {
        helper.createDatabase(name, 9).use { populateV9(it) }
        val db = helper.runMigrationsAndValidate(name, 11, true, *DatabaseMigrations.ALL)
        assertEquals(2, db.scalar("SELECT COUNT(*) FROM favorites"))
        assertEquals(1, db.scalar("SELECT COUNT(*) FROM srs_entries"))
        assertEquals(1, db.scalar("SELECT COUNT(*) FROM study_sessions"))
        assertEquals(0, db.scalar("SELECT COUNT(*) FROM word_lists"))
    }

    @Test
    fun `running the 10 to 11 migration twice is harmless`() {
        helper.createDatabase(name, 10).close()
        val db = helper.runMigrationsAndValidate(name, 11, true, *DatabaseMigrations.ALL)
        DatabaseMigrations.MIGRATION_10_11.migrate(db)   // every statement is IF NOT EXISTS / column-guarded
        assertEquals(0, db.scalar("SELECT COUNT(*) FROM word_lists"))
    }

    @Test
    fun `migrating 11 to 12 adds the Mara words of a sense, keeps everything, and asks for a fresh snapshot`() {
        helper.createDatabase(name, 11).use { db ->
            db.execSQL("INSERT INTO entries (id, english_word, mara_word, status, updated_at) VALUES (1, 'hello', 'samaw, chibai', 'approved', '2026-07-11T00:00:00.000Z')")
            db.execSQL("INSERT INTO meanings (id, entry_id, definition, example_sentence) VALUES (10, 1, 'A common greeting.', '[\"Samaw!\"]')")
            db.execSQL("INSERT INTO favorites (entry_id, added_at) VALUES (1, 111)")
            db.execSQL("INSERT INTO word_lists (name, name_folded, created_at, updated_at) VALUES ('Food', 'food', 1, 1)")
            db.execSQL("INSERT INTO sync_state (id, dictionary_version, cursor, bundled_dataset, bundled_version, last_full_sync_at, last_success_at, last_attempt_at, last_error, last_changes, stale_meaning_entries, index_version, last_download_bytes, total_download_bytes) VALUES (1, 9, '2026-11-17T08:55:03.899Z', 'seed', 2, 5, 6, 7, NULL, 3, 0, 1, 1000, 5000)")
        }
        val db = helper.runMigrationsAndValidate(name, 12, true, *DatabaseMigrations.ALL)
        assertTrue(columns(db, "meanings").contains("mara_words"))
        assertEquals(listOf("A common greeting."), db.strings("SELECT definition FROM meanings WHERE id = 10"))
        assertEquals(listOf("[\"Samaw!\"]"), db.strings("SELECT example_sentence FROM meanings WHERE id = 10"))
        assertEquals(0, db.scalar("SELECT COUNT(*) FROM meanings WHERE mara_words IS NOT NULL"))   // nothing is invented
        assertEquals(1, db.scalar("SELECT COUNT(*) FROM entries"))
        assertEquals(111, db.scalar("SELECT added_at FROM favorites WHERE entry_id = 1"))
        assertEquals(1, db.scalar("SELECT COUNT(*) FROM word_lists"))
        // The Mara words only come from the server. With no cursor the next sync downloads the whole dictionary (which carries
        // them for every sense) instead of a delta that would only deliver the words changed since.
        db.query("SELECT cursor, bundled_version, last_full_sync_at, total_download_bytes FROM sync_state WHERE id = 1").use { c ->
            assertTrue(c.moveToFirst())
            assertTrue(c.isNull(0))
            assertEquals(2, c.getInt(1))            // the rest of the bookkeeping is untouched
            assertEquals(5, c.getLong(2))
            assertEquals(5000, c.getLong(3))
        }
        assertEquals(listOf("1"), db.strings("SELECT entry_id FROM meanings WHERE id IN (SELECT docid FROM meanings_fts WHERE meanings_fts MATCH 'greeting')"))
        db.execSQL("UPDATE meanings SET mara_words = '[\"samaw\"]' WHERE id = 10")
        assertEquals(listOf("[\"samaw\"]"), db.strings("SELECT mara_words FROM meanings WHERE id = 10"))
        assertEquals(listOf("1"), db.strings("SELECT entry_id FROM meanings WHERE id IN (SELECT docid FROM meanings_fts WHERE meanings_fts MATCH 'greeting')"))  // the full-text triggers survive an update
    }

    @Test
    fun `running the 11 to 12 migration twice is harmless`() {
        helper.createDatabase(name, 11).close()
        val db = helper.runMigrationsAndValidate(name, 12, true, *DatabaseMigrations.ALL)
        DatabaseMigrations.MIGRATION_11_12.migrate(db)   // the column is only added when it is missing
        assertEquals(1, columns(db, "meanings").count { it == "mara_words" })
    }

    @Test
    fun `a phone that never finished its first download migrates to 12 with no cursor and no data`() {
        helper.createDatabase(name, 11).close()
        val db = helper.runMigrationsAndValidate(name, 12, true, *DatabaseMigrations.ALL)
        assertEquals(0, db.scalar("SELECT COUNT(*) FROM entries"))
        assertEquals(0, db.scalar("SELECT COUNT(*) FROM sync_state WHERE cursor IS NOT NULL"))
    }

    @Test
    fun `migrating 9 to 12 in one run keeps the personal data and ends with the new column`() {
        helper.createDatabase(name, 9).use { populateV9(it) }
        val db = helper.runMigrationsAndValidate(name, 12, true, *DatabaseMigrations.ALL)
        assertEquals(2, db.scalar("SELECT COUNT(*) FROM favorites"))
        assertEquals(1, db.scalar("SELECT COUNT(*) FROM srs_entries"))
        assertTrue(columns(db, "meanings").contains("mara_words"))
        assertEquals(0, db.scalar("SELECT COUNT(*) FROM sync_state WHERE cursor IS NOT NULL"))
    }

    @Test
    fun `a database created fresh at version 12 passes validation`() {
        helper.createDatabase(name, 12).use { assertFalse(it.isReadOnly) }
        helper.runMigrationsAndValidate(name, 12, true, *DatabaseMigrations.ALL)
    }

    @Test
    fun `a database created fresh at version 11 passes validation`() {
        helper.createDatabase(name, 11).use { assertFalse(it.isReadOnly) }
        helper.runMigrationsAndValidate(name, 11, true, *DatabaseMigrations.ALL)
    }

    @Test
    fun `a database created fresh at version 10 passes validation`() {
        helper.createDatabase(name, 10).use { assertFalse(it.isReadOnly) }
        helper.runMigrationsAndValidate(name, 10, true, *DatabaseMigrations.ALL)
    }
}
