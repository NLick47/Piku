package com.piku.client.core.storage.db

import com.piku.client.core.model.SyncWork
import com.piku.client.core.model.Work
import com.piku.client.core.model.WorkSource
import com.piku.client.core.network.http.PikuJson
import org.junit.Assert.assertEquals
import org.junit.Test

class WorkEntityMapperSourceKeyTest {

    private val work = Work(
        id = 4442070L,
        authorId = 0L,
        authorName = "uploader",
        authorAvatarUrl = null,
        categoryCd = 2,
        categoryName = "Doujinshi",
        title = "Sample",
        thumbnailUrl = "https://ehgt.org/t.webp",
        imageCount = 325,
        r18 = true,
        source = WorkSource.EHENTAI,
        authorUser = "uploader",
        sourceKey = "f9cfcac1dd",
    )

    @Test
    fun favoriteEntityRoundTripKeepsSourceKey() {
        val entity = work.toFavoriteEntity(addedAt = 123L)
        assertEquals("f9cfcac1dd", entity.sourceKey)
        val back = entity.toWork()
        assertEquals(4442070L, back.id)
        assertEquals(WorkSource.EHENTAI, back.source)
        assertEquals("f9cfcac1dd", back.sourceKey)
    }

    @Test
    fun historyEntityRoundTripKeepsSourceKey() {
        val entity = work.toHistoryEntity(visitedAt = 123L)
        assertEquals("f9cfcac1dd", entity.sourceKey)
        assertEquals("f9cfcac1dd", entity.toWork().sourceKey)
    }

    @Test
    fun syncWorkCarriesSourceKeyAndOldPayloadDefaultsEmpty() {
        assertEquals("f9cfcac1dd", work.toFavoriteEntity().toSyncWork().sourceKey)
        val old = PikuJson.decodeFromString(
            SyncWork.serializer(),
            """{"source":"AO3","workId":"n1","authorId":0,"title":"t","authorName":"a","thumbnailUrl":"","authorAvatarUrl":null,"imageCount":1,"r18":false,"addedAt":1}""",
        )
        assertEquals("", old.sourceKey)
    }
}
