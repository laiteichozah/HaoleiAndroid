package org.marareih.haolei.data.local

import androidx.room.Database
import androidx.room.RoomDatabase
import org.marareih.haolei.data.model.DictionaryEntry
import org.marareih.haolei.data.model.MeaningEntity

/**
 * Single Room database holding both the (server-owned) dictionary and the (user-owned) personal data.
 *
 * Ownership rules, enforced by schema design:
 *  * dictionary tables: `entries`, `meanings`, `meanings_fts`, `search_terms`, `sync_state` - replaced/merged by sync;
 *  * personal tables: `favorites`, `search_history`, `recently_viewed`, `srs_entries`, `review_log`, `study_sessions`,
 *    `user_streaks`, `pending_suggestions`, `word_lists`, `word_list_items`, `wotd_history` - never touched by sync and
 *    deliberately free of foreign keys into `entries`, so deleting/re-adding an entry can never cascade away user data
 *    (`word_list_items` references only its own `word_lists` row).
 *
 * Version history: 8/9 shipped before the schema was exported per-version; 10 adds search terms, FTS, review log,
 * sync state, recently viewed and the pending-suggestion queue; 11 adds vocabulary lists, the Word-of-the-Day
 * history and sync download counters; 12 adds the Mara words of each sense (`meanings.mara_words`), see `DatabaseMigrations`.
 */
@Database(
    entities = [
        DictionaryEntry::class,
        MeaningEntity::class,
        MeaningFts::class,
        SearchTerm::class,
        SyncState::class,
        SrsEntry::class,
        StudySession::class,
        ReviewLog::class,
        UserStreak::class,
        SearchHistory::class,
        FavoriteEntry::class,
        RecentlyViewed::class,
        PendingSuggestion::class,
        WordList::class,
        WordListItem::class,
        WordOfTheDayRecord::class,
    ],
    version = DictionaryDatabase.VERSION,
    exportSchema = true,
)
abstract class DictionaryDatabase : RoomDatabase() {
    abstract fun dictionaryDao(): DictionaryDao
    abstract fun searchDao(): SearchDao
    abstract fun learningDao(): LearningDao
    abstract fun userDataDao(): UserDataDao
    abstract fun syncDao(): SyncDao
    abstract fun wordListDao(): WordListDao

    companion object {
        const val VERSION = 12
        const val NAME = "haolei_database"
    }
}
