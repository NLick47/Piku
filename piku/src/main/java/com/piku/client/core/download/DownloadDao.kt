package com.piku.client.core.download

import androidx.room.Dao
import androidx.room.Query
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

@Dao
interface DownloadDao {

    @Query("SELECT * FROM work_downloads ORDER BY updatedAt DESC, createdAt DESC")
    fun observeAll(): Flow<List<DownloadEntity>>

    @Query("SELECT * FROM work_downloads WHERE source = :source AND workId = :workId")
    fun observe(source: String, workId: String): Flow<DownloadEntity?>

    @Query("SELECT * FROM work_downloads ORDER BY updatedAt DESC, createdAt DESC")
    suspend fun all(): List<DownloadEntity>

    @Query("SELECT * FROM work_downloads WHERE source = :source AND workId = :workId")
    suspend fun get(source: String, workId: String): DownloadEntity?

    @Query("SELECT * FROM work_downloads WHERE status = 'QUEUED' ORDER BY createdAt ASC LIMIT 1")
    suspend fun firstQueued(): DownloadEntity?

    @Upsert
    suspend fun upsert(entity: DownloadEntity)

    @Query("DELETE FROM work_downloads WHERE source = :source AND workId = :workId")
    suspend fun deleteWork(source: String, workId: String)

    @Query("SELECT * FROM download_pages WHERE source = :source AND workId = :workId ORDER BY ordinal ASC")
    suspend fun pages(source: String, workId: String): List<DownloadPageEntity>

    @Upsert
    suspend fun upsertPage(page: DownloadPageEntity)

    @Query("DELETE FROM download_pages WHERE source = :source AND workId = :workId AND ordinal = :ordinal")
    suspend fun deletePage(source: String, workId: String, ordinal: Int)

    @Query("DELETE FROM download_pages WHERE source = :source AND workId = :workId")
    suspend fun deletePages(source: String, workId: String)
}
