package com.piku.client.core.data

import com.piku.client.core.model.FavoriteSyncData
import com.piku.client.core.model.SyncMembership
import com.piku.client.core.model.SyncTombstone
import com.piku.client.core.model.SyncWork
import com.piku.client.core.model.WorkSource
import org.junit.Assert.assertEquals
import org.junit.Test

class FavoriteSyncSourceFilterTest {

    private fun work(source: String, id: String) = SyncWork(
        source = source,
        workId = id,
        authorId = 1L,
        title = "title-$id",
        authorName = "author",
        thumbnailUrl = "",
        authorAvatarUrl = null,
        imageCount = 1,
        r18 = false,
        addedAt = 100L,
    )

    private fun membership(source: String, id: String) = SyncMembership(
        folderId = 1L,
        source = source,
        workId = id,
        addedAt = 100L,
    )

    @Test
    fun excludedSourceIsDroppedWhileOtherAndUnknownSourcesRemain() {
        val data = FavoriteSyncData(
            version = FavoriteSyncData.CURRENT_VERSION,
            syncedAt = 100L,
            folders = emptyList(),
            works = listOf(
                work(WorkSource.POIPIKU.name, "p1"),
                work(WorkSource.EHENTAI.name, "e1"),
                work("FUTURE", "f1"),
            ),
            memberships = listOf(
                membership(WorkSource.POIPIKU.name, "p1"),
                membership(WorkSource.EHENTAI.name, "e1"),
                membership("FUTURE", "f1"),
            ),
            tombstones = listOf(
                SyncTombstone.folder("A", 100L),
                SyncTombstone.membership("B", WorkSource.EHENTAI, "e2", 100L),
                SyncTombstone.membership("C", WorkSource.POIPIKU, "p2", 100L),
            ),
        )

        val filtered = data.withoutSyncSources(setOf(WorkSource.EHENTAI.name))

        assertEquals(listOf("p1", "f1"), filtered.works.map { it.workId })
        assertEquals(listOf("p1", "f1"), filtered.memberships.map { it.workId })
        assertEquals(
            listOf(SyncTombstone.KIND_FOLDER, SyncTombstone.KIND_MEMBERSHIP),
            filtered.tombstones.map { it.kind },
        )
        assertEquals(WorkSource.POIPIKU.name, filtered.tombstones.last().source)
    }
}
