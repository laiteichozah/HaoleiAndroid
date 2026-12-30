package org.marareih.haolei.di

import dagger.Binds
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import kotlinx.serialization.json.Json
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.logging.HttpLoggingInterceptor
import org.marareih.haolei.BuildConfig
import org.marareih.haolei.core.network.AndroidNetworkMonitor
import org.marareih.haolei.core.network.DownloadCounter
import org.marareih.haolei.core.network.DownloadCountingInterceptor
import org.marareih.haolei.core.network.NetworkMonitor
import org.marareih.haolei.data.local.DictionaryGate
import org.marareih.haolei.data.local.DictionaryInitializer
import org.marareih.haolei.data.repository.BackupRepository
import org.marareih.haolei.data.repository.CreditsStorage
import org.marareih.haolei.data.repository.FileCreditsStorage
import org.marareih.haolei.data.repository.FileWordOfTheDayStorage
import org.marareih.haolei.data.repository.WordOfTheDayStorage
import org.marareih.haolei.data.repository.PersonalDataSource
import org.marareih.haolei.data.repository.SuggestionFlushScheduler
import org.marareih.haolei.data.repository.WorkManagerSuggestionScheduler
import org.marareih.haolei.data.remote.CreditImageSource
import org.marareih.haolei.data.remote.OkHttpCreditImageSource
import org.marareih.haolei.data.remote.DictionaryApiService
import org.marareih.haolei.data.remote.DictionaryRemote
import org.marareih.haolei.data.remote.InstallId
import org.marareih.haolei.data.remote.InstallIdSource
import org.marareih.haolei.data.remote.RetrofitDictionaryRemote
import org.marareih.haolei.sync.Clock
import retrofit2.Retrofit
import retrofit2.converter.kotlinx.serialization.asConverterFactory
import java.util.concurrent.TimeUnit
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
abstract class BindingsModule {
    @Binds abstract fun bindRemote(impl: RetrofitDictionaryRemote): DictionaryRemote
    @Binds abstract fun bindInstallId(impl: InstallId): InstallIdSource
    @Binds abstract fun bindNetworkMonitor(impl: AndroidNetworkMonitor): NetworkMonitor
    @Binds abstract fun bindGate(impl: DictionaryInitializer): DictionaryGate
    @Binds abstract fun bindSuggestionScheduler(impl: WorkManagerSuggestionScheduler): SuggestionFlushScheduler
    @Binds abstract fun bindPersonalData(impl: BackupRepository): PersonalDataSource
    @Binds abstract fun bindCreditsStorage(impl: FileCreditsStorage): CreditsStorage
    @Binds abstract fun bindWordOfTheDayStorage(impl: FileWordOfTheDayStorage): WordOfTheDayStorage
    @Binds abstract fun bindCreditImages(impl: OkHttpCreditImageSource): CreditImageSource
}

@Module
@InstallIn(SingletonComponent::class)
object NetworkModule {

    /**
     * The dictionary API (`API.md`, version 1). HTTPS only; there is no cleartext exception anywhere in the manifest or
     * network-security config. The value is a build setting (`API_BASE_URL`), so a debug build can point elsewhere.
     */
    @Provides
    @Singleton
    fun provideApiBaseUrl(): HttpUrl = BuildConfig.API_BASE_URL.toHttpUrl()

    @Provides
    fun provideClock(): Clock = Clock { System.currentTimeMillis() }

    @Provides
    @Singleton
    fun provideJson(): Json = Json {
        ignoreUnknownKeys = true
        coerceInputValues = true
        explicitNulls = false
    }

    @Provides
    @Singleton
    fun provideOkHttpClient(downloads: DownloadCounter): OkHttpClient {
        // BASIC only (method, URL, status, timing): the snapshot is megabytes and suggestions are user text,
        // so bodies are never logged, not even in debug builds.
        val logging = HttpLoggingInterceptor().apply {
            level = if (BuildConfig.DEBUG) HttpLoggingInterceptor.Level.BASIC else HttpLoggingInterceptor.Level.NONE
        }
        return OkHttpClient.Builder()
            .addInterceptor(logging)
            .addNetworkInterceptor(DownloadCountingInterceptor(downloads))
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(60, TimeUnit.SECONDS) // the full snapshot can be large on a slow link
            .writeTimeout(30, TimeUnit.SECONDS)
            .callTimeout(5, TimeUnit.MINUTES)
            .retryOnConnectionFailure(true)
            .build()
    }

    @Provides
    @Singleton
    fun provideRetrofit(json: Json, okHttpClient: OkHttpClient, baseUrl: HttpUrl): Retrofit =
        Retrofit.Builder()
            .baseUrl(baseUrl)
            .client(okHttpClient)
            .addConverterFactory(json.asConverterFactory("application/json".toMediaType()))
            .build()

    @Provides
    @Singleton
    fun provideApiService(retrofit: Retrofit): DictionaryApiService = retrofit.create(DictionaryApiService::class.java)
}
