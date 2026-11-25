package com.piku.client.core.storage.prefs

import com.piku.client.core.model.WorkSource
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test

class SearchFilterMemoryStoreTest {

    @Test
    fun defaultDisabledAndIgnoresReads() {
        val prefs = InMemorySharedPreferences()
        val store = SearchFilterMemoryStore(prefs)
        assertFalse(store.enabled)
        assertNull(store.read(WorkSource.PIXIV, "alice"))
        store.save(WorkSource.PIXIV, "alice", mapOf("sort" to "popular"))
        assertNull(store.read(WorkSource.PIXIV, "alice"))
    }

    @Test
    fun saveReadClearPerAccount() {
        val prefs = InMemorySharedPreferences()
        val store = SearchFilterMemoryStore(prefs)
        store.setEnabled(true)
        store.save(WorkSource.PIXIV, "alice", mapOf("sort" to "oldest"))
        store.save(WorkSource.PIXIV, "bob", mapOf("sort" to "newest"))
        assertEquals(mapOf("sort" to "oldest"), store.read(WorkSource.PIXIV, "alice"))
        assertEquals(mapOf("sort" to "newest"), store.read(WorkSource.PIXIV, "bob"))
        store.clear(WorkSource.PIXIV, "alice")
        assertNull(store.read(WorkSource.PIXIV, "alice"))
        assertEquals(mapOf("sort" to "newest"), store.read(WorkSource.PIXIV, "bob"))
    }

    @Test
    fun disableClearsAllMemory() {
        val prefs = InMemorySharedPreferences()
        val store = SearchFilterMemoryStore(prefs)
        store.setEnabled(true)
        store.save(WorkSource.PIXIV, "alice", mapOf("sort" to "oldest"))
        store.setEnabled(false)
        store.setEnabled(true)
        assertNull(store.read(WorkSource.PIXIV, "alice"))
    }

    @Test
    fun corruptJsonDoesNotCrash() {
        val prefs = InMemorySharedPreferences().apply {
            edit().putString("search_filter_memory_PIXIV_alice", "not json").commit()
        }
        val store = SearchFilterMemoryStore(prefs)
        store.setEnabled(true)
        assertNull(store.read(WorkSource.PIXIV, "alice"))
    }
}
