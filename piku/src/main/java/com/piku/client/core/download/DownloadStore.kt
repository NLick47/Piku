package com.piku.client.core.download

import androidx.room.withTransaction
import com.piku.client.core.model.WorkKey
import kotlinx.coroutines.flow.Flow

interface DownloadStore {
    fun observeAll(): Flow<List<DownloadEntity>>

    fun observe(key: WorkKey): Flow<DownloadEntity?>

    suspend fun all(): List<DownloadEntity>

    suspend fun get(key: WorkKey): DownloadEntity?

    suspend fun firstQueued(): DownloadEntity?

    suspend fun upsert(entity: DownloadEntity)

    suspend fun delete(key: WorkKey)

    suspend fun pages(key: WorkKey): List<DownloadPageEntity>

    suspend fun savePage(work: DownloadEntity, page: DownloadPageEntity)

    suspend fun deletePage(key: WorkKey, ordinal: Int)
}

internal class RoomDownloadStore(
    private val database: DownloadDatabase,
    private val dao: DownloadDao,
) : DownloadStore {

    override fun observeAll(): Flow<List<DownloadEntity>> = dao.observeAll()

    override fun observe(key: WorkKey): Flow<DownloadEntity?> =
        dao.observe(key.source.name, key.workId)

    override suspend fun all(): List<DownloadEntity> = dao.all()

    override suspend fun get(key: WorkKey): DownloadEntity? =
        dao.get(key.source.name, key.workId)

    override suspend fun firstQueued(): DownloadEntity? = dao.firstQueued()

    override suspend fun upsert(entity: DownloadEntity) = dao.upsert(entity)

    override suspend fun delete(key: WorkKey) {
        database.withTransaction {
            dao.deletePages(key.source.name, key.workId)
            dao.deleteWork(key.source.name, key.workId)
        }
    }

    override suspend fun pages(key: WorkKey): List<DownloadPageEntity> =
        dao.pages(key.source.name, key.workId)

    override suspend fun savePage(work: DownloadEntity, page: DownloadPageEntity) {
        database.withTransaction {
            dao.upsertPage(page)
            dao.upsert(work)
        }
    }

    override suspend fun deletePage(key: WorkKey, ordinal: Int) =
        dao.deletePage(key.source.name, key.workId, ordinal)
}
