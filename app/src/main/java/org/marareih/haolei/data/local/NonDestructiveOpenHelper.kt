package org.marareih.haolei.data.local

import android.util.Log
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory

/**
 * Stops SQLite from deleting a database it thinks is corrupt.
 *
 * By default, when the framework meets a corrupt file it calls `Callback.onCorruption`, whose default implementation
 * **deletes the database file** and silently starts over. For Haolei that would destroy favorites and learning progress
 * with no copy kept. This factory turns that callback into a no-op: the corrupt-file exception then propagates to
 * `DictionaryInitializer`, which quarantines the file (keeping it) and salvages the personal tables before rebuilding.
 */
class NonDestructiveOpenHelperFactory(
    private val delegate: SupportSQLiteOpenHelper.Factory = FrameworkSQLiteOpenHelperFactory(),
) : SupportSQLiteOpenHelper.Factory {

    override fun create(configuration: SupportSQLiteOpenHelper.Configuration): SupportSQLiteOpenHelper =
        delegate.create(
            SupportSQLiteOpenHelper.Configuration.builder(configuration.context)
                .name(configuration.name)
                .callback(KeepFileCallback(configuration.callback))
                .noBackupDirectory(configuration.useNoBackupDirectory)
                .allowDataLossOnRecovery(false)
                .build()
        )

    private class KeepFileCallback(private val inner: SupportSQLiteOpenHelper.Callback) :
        SupportSQLiteOpenHelper.Callback(inner.version) {
        override fun onConfigure(db: SupportSQLiteDatabase) = inner.onConfigure(db)
        override fun onCreate(db: SupportSQLiteDatabase) = inner.onCreate(db)
        override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) = inner.onUpgrade(db, oldVersion, newVersion)
        override fun onDowngrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) = inner.onDowngrade(db, oldVersion, newVersion)
        override fun onOpen(db: SupportSQLiteDatabase) = inner.onOpen(db)

        override fun onCorruption(db: SupportSQLiteDatabase) {
            // Deliberately NOT calling super / inner: both delete the file.
            Log.e("NonDestructiveOpenHelper", "Database reported as corrupt; keeping the file for recovery: ${db.path}")
        }
    }
}
