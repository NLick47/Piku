package com.piku.client.core.download

import android.content.Context
import android.os.Environment
import androidx.room.Room
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import java.io.File
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object DownloadModule {

    @Provides
    @Singleton
    fun provideDownloadDatabase(@ApplicationContext context: Context): DownloadDatabase =
        Room.databaseBuilder(context, DownloadDatabase::class.java, "downloads.db").build()

    @Provides
    fun provideDownloadDao(database: DownloadDatabase): DownloadDao = database.downloadDao()

    @Provides
    @Singleton
    fun provideDownloadStore(
        database: DownloadDatabase,
        dao: DownloadDao,
    ): DownloadStore = RoomDownloadStore(database, dao)

    @Provides
    @Singleton
    fun provideDownloadStorage(@ApplicationContext context: Context): DownloadStorage {
        val base = context.getExternalFilesDir(Environment.DIRECTORY_PICTURES) ?: context.filesDir
        return DownloadStorage(File(base, "downloads"))
    }

    @Provides
    @Singleton
    fun provideDownloadClock(): DownloadClock = DownloadClock { System.currentTimeMillis() }

    @Provides
    @Singleton
    fun provideDownloadServiceLauncher(
        @ApplicationContext context: Context,
    ): DownloadServiceLauncher = DownloadServiceLauncher {
        DownloadService.start(context.applicationContext)
    }
}
