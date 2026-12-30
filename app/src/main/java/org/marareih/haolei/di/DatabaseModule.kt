package org.marareih.haolei.di

import android.content.Context
import androidx.room.Room
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import org.marareih.haolei.data.local.BundledDictionary
import org.marareih.haolei.data.local.DatabaseMigrations
import org.marareih.haolei.data.local.DictionaryDao
import org.marareih.haolei.data.local.DictionaryDatabase
import org.marareih.haolei.data.local.LearningDao
import org.marareih.haolei.data.local.NonDestructiveOpenHelperFactory
import org.marareih.haolei.data.local.SearchDao
import org.marareih.haolei.data.local.SyncDao
import org.marareih.haolei.data.local.UserDataDao
import org.marareih.haolei.data.local.WordListDao
import javax.inject.Qualifier
import javax.inject.Singleton

@Qualifier
@Retention(AnnotationRetention.RUNTIME)
annotation class ApplicationScope

@Qualifier
@Retention(AnnotationRetention.RUNTIME)
annotation class IoDispatcher

@Module
@InstallIn(SingletonComponent::class)
object DatabaseModule {

    /**
     * No destructive fallback, ever: a missing migration must surface (and be handled by `DatabaseRecovery`,
     * which preserves the old file) rather than silently erase favorites and learning progress.
     *
     * `createFromAsset` makes a *fresh install* start with the bundled dictionary already in place - no network
     * needed. Existing installs keep their file and migrate; `BundledDictionary.mergeIfNewer` tops them up.
     */
    @Provides
    @Singleton
    fun provideDatabase(@ApplicationContext context: Context): DictionaryDatabase =
        Room.databaseBuilder(context, DictionaryDatabase::class.java, DictionaryDatabase.NAME)
            .openHelperFactory(NonDestructiveOpenHelperFactory())
            .createFromAsset(BundledDictionary.DATABASE_ASSET)
            .addMigrations(*DatabaseMigrations.ALL)
            .build()

    @Provides fun provideDictionaryDao(db: DictionaryDatabase): DictionaryDao = db.dictionaryDao()
    @Provides fun provideSearchDao(db: DictionaryDatabase): SearchDao = db.searchDao()
    @Provides fun provideLearningDao(db: DictionaryDatabase): LearningDao = db.learningDao()
    @Provides fun provideUserDataDao(db: DictionaryDatabase): UserDataDao = db.userDataDao()
    @Provides fun provideSyncDao(db: DictionaryDatabase): SyncDao = db.syncDao()
    @Provides fun provideWordListDao(db: DictionaryDatabase): WordListDao = db.wordListDao()

    @Provides
    @Singleton
    @ApplicationScope
    fun provideApplicationScope(): CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    @Provides
    @IoDispatcher
    fun provideIoDispatcher(): CoroutineDispatcher = Dispatchers.IO
}
