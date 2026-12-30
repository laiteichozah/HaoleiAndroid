package org.marareih.haolei.data.local

import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

/**
 * Room migrations. Rules for every migration in this file:
 *  * additive wherever possible, and never drop a table that holds user data without copying it first;
 *  * SQL is copied from the exported schema JSON (`app/schemas/.../<version>.json`) so Room's post-migration
 *    schema validation passes - `DatabaseMigrationTest` runs every migration against those exported schemas.
 *
 * Supported upgrade paths: 8 -> 9 -> 10 -> 11 -> 12. Schema JSON for versions before 8 was never exported, so those cannot be
 * verified; a database that old is quarantined and rebuilt from the bundled dictionary by `DatabaseRecovery`
 * instead of crashing on launch.
 */
object DatabaseMigrations {

    /** v8 -> v9: adds `entries.status`. Defensive because the exported v8 schema already lists the column. */
    val MIGRATION_8_9 = object : Migration(8, 9) {
        override fun migrate(db: SupportSQLiteDatabase) {
            if (!db.hasColumn("entries", "status")) {
                db.execSQL("ALTER TABLE entries ADD COLUMN status TEXT DEFAULT 'approved'")
            }
        }
    }

    /**
     * v9 -> v10:
     *  * `search_terms` (+ back-fill via [EntryIndexer]) and external-content FTS over meanings;
     *  * `sync_state` replaces `sync_metadata`;
     *  * idempotent study sessions (`session_key`) and the `review_log`;
     *  * `recently_viewed` and `pending_suggestions`;
     *  * legacy `recent_searches` rows are folded into `search_history` and the table is dropped.
     * Favorites, SRS progress, sessions, streaks and search history are not modified.
     */
    val MIGRATION_9_10 = object : Migration(9, 10) {
        override fun migrate(db: SupportSQLiteDatabase) {
            // Integrity: meanings whose entry vanished (possible when FK enforcement was off) can never be shown.
            db.execSQL("DELETE FROM meanings WHERE entry_id NOT IN (SELECT id FROM entries)")

            db.execSQL("CREATE INDEX IF NOT EXISTS `index_entries_updated_at` ON `entries` (`updated_at`)")
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_meanings_entry_id` ON `meanings` (`entry_id`)")

            createSearchTerms(db)
            backfillSearchTerms(db)
            createMeaningsFts(db)
            createSyncState(db)

            if (!db.hasColumn("study_sessions", "session_key")) {
                db.execSQL("ALTER TABLE study_sessions ADD COLUMN session_key TEXT")
            }
            db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_study_sessions_session_key` ON `study_sessions` (`session_key`)")

            db.execSQL(
                "CREATE TABLE IF NOT EXISTS `review_log` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                    "`session_key` TEXT NOT NULL, `entry_id` INTEGER NOT NULL, `quality` INTEGER NOT NULL, " +
                    "`reviewed_at` INTEGER NOT NULL)"
            )
            db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_review_log_session_key_entry_id` ON `review_log` (`session_key`, `entry_id`)")
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_review_log_reviewed_at` ON `review_log` (`reviewed_at`)")

            db.execSQL(
                "CREATE TABLE IF NOT EXISTS `recently_viewed` (`entry_id` INTEGER NOT NULL, `viewed_at` INTEGER NOT NULL, " +
                    "PRIMARY KEY(`entry_id`))"
            )
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_recently_viewed_viewed_at` ON `recently_viewed` (`viewed_at`)")

            db.execSQL(
                "CREATE TABLE IF NOT EXISTS `pending_suggestions` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                    "`entry_id` INTEGER, `english_word` TEXT NOT NULL, `mara_word` TEXT NOT NULL, `definition` TEXT NOT NULL, " +
                    "`example_sentence` TEXT, `created_at` INTEGER NOT NULL, `status` TEXT NOT NULL, `attempts` INTEGER NOT NULL, " +
                    "`last_error` TEXT)"
            )
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_pending_suggestions_status_created_at` ON `pending_suggestions` (`status`, `created_at`)")

            // Keep the user's old "recent searches" instead of discarding them with the legacy table.
            db.execSQL(
                "INSERT OR IGNORE INTO search_history (`query`, searched_at) SELECT `query`, searchedAt FROM recent_searches"
            )
            db.execSQL("DROP TABLE IF EXISTS recent_searches")
        }
    }

    /**
     * v10 -> v11: purely additive.
     *  * `word_lists` / `word_list_items` - the user's vocabulary lists;
     *  * `wotd_history` - which word was shown on which day;
     *  * two download counters on `sync_state`.
     * No existing table is rewritten, so favorites, progress and the dictionary are untouched.
     */
    val MIGRATION_10_11 = object : Migration(10, 11) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL(
                "CREATE TABLE IF NOT EXISTS `word_lists` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `name` TEXT NOT NULL, " +
                    "`name_folded` TEXT NOT NULL, `created_at` INTEGER NOT NULL, `updated_at` INTEGER NOT NULL)"
            )
            db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_word_lists_name_folded` ON `word_lists` (`name_folded`)")
            db.execSQL(
                "CREATE TABLE IF NOT EXISTS `word_list_items` (`list_id` INTEGER NOT NULL, `entry_id` INTEGER NOT NULL, " +
                    "`added_at` INTEGER NOT NULL, PRIMARY KEY(`list_id`, `entry_id`), " +
                    "FOREIGN KEY(`list_id`) REFERENCES `word_lists`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE )"
            )
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_word_list_items_entry_id` ON `word_list_items` (`entry_id`)")
            db.execSQL(
                "CREATE TABLE IF NOT EXISTS `wotd_history` (`epoch_day` INTEGER NOT NULL, `entry_id` INTEGER NOT NULL, " +
                    "`picked_at` INTEGER NOT NULL, PRIMARY KEY(`epoch_day`))"
            )
            if (!db.hasColumn("sync_state", "last_download_bytes")) {
                db.execSQL("ALTER TABLE `sync_state` ADD COLUMN `last_download_bytes` INTEGER NOT NULL DEFAULT 0")
            }
            if (!db.hasColumn("sync_state", "total_download_bytes")) {
                db.execSQL("ALTER TABLE `sync_state` ADD COLUMN `total_download_bytes` INTEGER NOT NULL DEFAULT 0")
            }
        }
    }

    /**
     * v11 -> v12: `meanings.mara_words`, the Mara words of each sense (JSON array text). Additive: no row is rewritten.
     *
     * The words only come from the server, and the server only sends a word again when it changed, so a delta would leave every
     * stored sense without them. The sync cursor is therefore cleared: with no cursor the next sync downloads the complete
     * dictionary (a single verified file, which carries the Mara words of every sense) instead of paging through changes. The
     * dictionary stays fully usable offline meanwhile, favorites, lists, progress and the rest of the bookkeeping are not touched.
     */
    val MIGRATION_11_12 = object : Migration(11, 12) {
        override fun migrate(db: SupportSQLiteDatabase) {
            if (!db.hasColumn("meanings", "mara_words")) {
                db.execSQL("ALTER TABLE `meanings` ADD COLUMN `mara_words` TEXT")
            }
            db.execSQL("UPDATE `sync_state` SET `cursor` = NULL")
        }
    }

    val ALL: Array<Migration> = arrayOf(MIGRATION_8_9, MIGRATION_9_10, MIGRATION_10_11, MIGRATION_11_12)

    // ---- helpers ----

    private fun createSearchTerms(db: SupportSQLiteDatabase) {
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `search_terms` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                "`entry_id` INTEGER NOT NULL, `lang` TEXT NOT NULL, `term` TEXT NOT NULL, `folded` TEXT NOT NULL, " +
                "`letter` TEXT NOT NULL, `sort_key` TEXT NOT NULL, " +
                "FOREIGN KEY(`entry_id`) REFERENCES `entries`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE )"
        )
        db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_search_terms_entry_id_lang_folded` ON `search_terms` (`entry_id`, `lang`, `folded`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_search_terms_lang_folded` ON `search_terms` (`lang`, `folded`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_search_terms_lang_letter_sort_key` ON `search_terms` (`lang`, `letter`, `sort_key`)")
    }

    private fun backfillSearchTerms(db: SupportSQLiteDatabase) {
        val insert = db.compileStatement(
            "INSERT OR IGNORE INTO search_terms (entry_id, lang, term, folded, letter, sort_key) VALUES (?, ?, ?, ?, ?, ?)"
        )
        try {
            db.query("SELECT id, english_word, mara_word FROM entries ORDER BY id").use { cursor ->
                while (cursor.moveToNext()) {
                    for (term in EntryIndexer.termsFor(cursor.getInt(0), cursor.getString(1), cursor.getString(2))) {
                        insert.clearBindings()
                        insert.bindLong(1, term.entryId.toLong())
                        insert.bindString(2, term.lang)
                        insert.bindString(3, term.term)
                        insert.bindString(4, term.folded)
                        insert.bindString(5, term.letter)
                        insert.bindString(6, term.sortKey)
                        insert.executeInsert()
                    }
                }
            }
        } finally {
            insert.close()
        }
    }

    /** DDL is identical to what Room generates for [MeaningFts]; see the exported schema. */
    private fun createMeaningsFts(db: SupportSQLiteDatabase) {
        db.execSQL(
            "CREATE VIRTUAL TABLE IF NOT EXISTS `meanings_fts` USING FTS4(`definition` TEXT NOT NULL, " +
                "`example_sentence` TEXT, tokenize=unicode61, content=`meanings`)"
        )
        db.execSQL("CREATE TRIGGER IF NOT EXISTS room_fts_content_sync_meanings_fts_BEFORE_UPDATE BEFORE UPDATE ON `meanings` BEGIN DELETE FROM `meanings_fts` WHERE `docid`=OLD.`rowid`; END")
        db.execSQL("CREATE TRIGGER IF NOT EXISTS room_fts_content_sync_meanings_fts_BEFORE_DELETE BEFORE DELETE ON `meanings` BEGIN DELETE FROM `meanings_fts` WHERE `docid`=OLD.`rowid`; END")
        db.execSQL("CREATE TRIGGER IF NOT EXISTS room_fts_content_sync_meanings_fts_AFTER_UPDATE AFTER UPDATE ON `meanings` BEGIN INSERT INTO `meanings_fts`(`docid`, `definition`, `example_sentence`) VALUES (NEW.`rowid`, NEW.`definition`, NEW.`example_sentence`); END")
        db.execSQL("CREATE TRIGGER IF NOT EXISTS room_fts_content_sync_meanings_fts_AFTER_INSERT AFTER INSERT ON `meanings` BEGIN INSERT INTO `meanings_fts`(`docid`, `definition`, `example_sentence`) VALUES (NEW.`rowid`, NEW.`definition`, NEW.`example_sentence`); END")
        db.execSQL("INSERT INTO `meanings_fts`(`meanings_fts`) VALUES ('rebuild')")
    }

    private fun createSyncState(db: SupportSQLiteDatabase) {
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `sync_state` (`id` INTEGER NOT NULL, `dictionary_version` INTEGER NOT NULL, " +
                "`cursor` TEXT, `bundled_dataset` TEXT, `bundled_version` INTEGER NOT NULL, `last_full_sync_at` INTEGER NOT NULL, " +
                "`last_success_at` INTEGER NOT NULL, `last_attempt_at` INTEGER NOT NULL, `last_error` TEXT, " +
                "`last_changes` INTEGER NOT NULL, `stale_meaning_entries` INTEGER NOT NULL, `index_version` INTEGER NOT NULL, " +
                "PRIMARY KEY(`id`))"
        )
        // Carry over what the old table knew. Its "delta time" was the phone's clock, which is not a valid server
        // cursor, so the cursor is rebuilt from the data itself (newest server updated_at actually stored).
        db.execSQL(
            """
            INSERT OR REPLACE INTO sync_state
                (id, dictionary_version, cursor, bundled_dataset, bundled_version, last_full_sync_at, last_success_at,
                 last_attempt_at, last_error, last_changes, stale_meaning_entries, index_version)
            SELECT 1,
                   COALESCE((SELECT id FROM sync_metadata LIMIT 1), 0),
                   (SELECT MAX(updated_at) FROM entries),
                   NULL, 0,
                   COALESCE((SELECT lastFullSyncAt FROM sync_metadata LIMIT 1), 0),
                   COALESCE((SELECT lastDeltaSyncAt FROM sync_metadata LIMIT 1), 0),
                   0, NULL, 0, 0, ${EntryIndexer.VERSION}
            """.trimIndent()
        )
        db.execSQL("DROP TABLE IF EXISTS sync_metadata")
    }

    internal fun SupportSQLiteDatabase.hasColumn(table: String, column: String): Boolean =
        query("PRAGMA table_info(`$table`)").use { c ->
            val nameIndex = c.getColumnIndexOrThrow("name")
            var found = false
            while (c.moveToNext()) if (c.getString(nameIndex) == column) found = true
            found
        }
}
