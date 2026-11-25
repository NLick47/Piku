package com.piku.client.di

import android.content.Context
import android.content.SharedPreferences
import androidx.room.Room
import com.piku.client.core.storage.db.AppDatabase
import com.piku.client.core.storage.db.BookmarkMirrorDao
import com.piku.client.core.storage.repo.CustomTagRepository
import com.piku.client.core.storage.db.FavoriteDao
import com.piku.client.core.storage.db.FavoriteFolderDao
import com.piku.client.core.storage.db.HistoryDao
import com.piku.client.source.poipiku.data.local.PopularTagCacheRepository
import com.piku.client.core.storage.db.SearchKeywordDao
import com.piku.client.core.storage.prefs.SettingsRepository
import com.piku.client.core.storage.prefs.SearchFilterMemoryStore
import com.piku.client.core.storage.db.TranslationDao
import com.piku.client.core.storage.db.WorkPasswordDao
import com.piku.client.source.poipiku.data.local.WorkPasswordRepository
import com.piku.client.core.storage.prefs.CredentialCipher
import com.piku.client.core.storage.prefs.KeystoreCredentialCipher
import com.piku.client.core.storage.prefs.SharedPreferencesCredentialStorage
import com.piku.client.core.storage.db.DraftDao
import com.piku.client.core.translation.LlmSecretStore
import com.piku.client.core.translation.ManualProviderRepository
import kotlinx.serialization.json.Json
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object DatabaseModule {

    @Provides
    @Singleton
    fun provideSharedPreferences(@ApplicationContext context: Context): SharedPreferences =
        context.getSharedPreferences("piku_cache", Context.MODE_PRIVATE)

    @Provides
    @Singleton
    fun provideDatabase(@ApplicationContext context: Context): AppDatabase =
        Room.databaseBuilder(context, AppDatabase::class.java, "poipiku.db")
            .addMigrations(*AppDatabase.ALL_MIGRATIONS)
            .build()

    @Provides
    fun provideFavoriteDao(database: AppDatabase): FavoriteDao = database.favoriteDao()

    @Provides
    fun provideFavoriteFolderDao(database: AppDatabase): FavoriteFolderDao =
        database.favoriteFolderDao()

    @Provides
    fun provideBookmarkMirrorDao(database: AppDatabase): BookmarkMirrorDao =
        database.bookmarkMirrorDao()

    @Provides
    fun provideHistoryDao(database: AppDatabase): HistoryDao = database.historyDao()

    @Provides
    fun provideSearchKeywordDao(database: AppDatabase): SearchKeywordDao =
        database.searchKeywordDao()

    @Provides
    fun provideWorkPasswordDao(database: AppDatabase): WorkPasswordDao =
        database.workPasswordDao()

    @Provides
    fun provideTranslationDao(database: AppDatabase): TranslationDao =
        database.translationDao()

    @Provides
    fun provideDraftDao(database: AppDatabase): DraftDao =
        database.draftDao()

    @Provides
    @Singleton
    fun provideWorkPasswordRepository(
        dao: WorkPasswordDao,
        cipher: CredentialCipher,
    ): WorkPasswordRepository = WorkPasswordRepository(dao, cipher)

    @Provides
    @Singleton
    fun provideSettingsRepository(prefs: SharedPreferences): SettingsRepository =
        SettingsRepository(prefs)

    @Provides
    @Singleton
    fun provideSearchFilterMemoryStore(prefs: SharedPreferences): SearchFilterMemoryStore =
        SearchFilterMemoryStore(prefs)

    /** 手动大模型 API 的密钥存储：独立 Keystore alias，和账号凭据互不影响 */
    @Provides
    @Singleton
    fun provideLlmSecretStore(prefs: SharedPreferences): LlmSecretStore =
        LlmSecretStore(
            SharedPreferencesCredentialStorage(prefs),
            KeystoreCredentialCipher("piku_llm_provider"),
        )

    @Provides
    @Singleton
    fun provideManualProviderRepository(
        prefs: SharedPreferences,
        json: Json,
        secretStore: LlmSecretStore,
    ): ManualProviderRepository = ManualProviderRepository(prefs, json, secretStore)

    @Provides
    @Singleton
    fun provideCustomTagRepository(prefs: SharedPreferences): CustomTagRepository =
        CustomTagRepository(prefs)

    @Provides
    @Singleton
    fun providePopularTagCacheRepository(prefs: SharedPreferences): PopularTagCacheRepository =
        PopularTagCacheRepository(prefs)
}
