package org.marareih.haolei.data.local

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.PrimaryKey

/**
 * The single-row (id = 1) record of how the local dictionary relates to the server. Replaces `sync_metadata`.
 *
 * The cursor is the newest `updated_at` the *server* reported - never the phone's clock - so clock skew or an
 * update committed while a sync was in flight cannot make the next delta skip records.
 */
@Entity(tableName = "sync_state")
data class SyncState(
    @PrimaryKey
    val id: Int = SINGLETON_ID,
    @ColumnInfo(name = "dictionary_version")
    val dictionaryVersion: Int = 0,
    /** Newest server `updated_at` applied locally, or null if no server data has been applied yet. */
    @ColumnInfo(name = "cursor")
    val cursor: String? = null,
    /** Human-readable label of the dataset shipped in the APK that was last merged in (shown in Settings). */
    @ColumnInfo(name = "bundled_dataset")
    val bundledDataset: String? = null,
    /** Version of that shipped dataset; when the APK ships a higher one it is merged in once (see BundledDictionary). */
    @ColumnInfo(name = "bundled_version")
    val bundledVersion: Int = 0,
    @ColumnInfo(name = "last_full_sync_at")
    val lastFullSyncAt: Long = 0L,
    @ColumnInfo(name = "last_success_at")
    val lastSuccessAt: Long = 0L,
    @ColumnInfo(name = "last_attempt_at")
    val lastAttemptAt: Long = 0L,
    @ColumnInfo(name = "last_error")
    val lastError: String? = null,
    /** Entries added/changed/removed by the last successful sync. */
    @ColumnInfo(name = "last_changes")
    val lastChanges: Int = 0,
    /** Entries whose headword changed in a delta that carried no definitions; a snapshot refresh is due. */
    @ColumnInfo(name = "stale_meaning_entries")
    val staleMeaningEntries: Int = 0,
    /** Version of the term-extraction algorithm the `search_terms` rows were built with. */
    @ColumnInfo(name = "index_version")
    val indexVersion: Int = 0,
    /** Bytes the most recent sync attempt received from the dictionary server (compressed, as sent over the network). */
    @ColumnInfo(name = "last_download_bytes", defaultValue = "0")
    val lastDownloadBytes: Long = 0L,
    /** Bytes received by all sync attempts since this counter began (schema 11). */
    @ColumnInfo(name = "total_download_bytes", defaultValue = "0")
    val totalDownloadBytes: Long = 0L,
) {
    companion object {
        const val SINGLETON_ID = 1
    }
}
