package com.piku.client.core.ui.shell

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LazyPageImageRecoveryTest {

    @Test
    fun coalescesDuplicateFailuresAndIgnoresStaleUrls() {
        val recovery = LazyPageImageRecovery()
        val current = setOf("https://img/first.webp")

        assertTrue(recovery.shouldRefresh(0, "https://img/first.webp", current))
        assertFalse(recovery.shouldRefresh(0, "https://img/first.webp", current))
        assertFalse(recovery.shouldRefresh(1, "https://img/old.webp", setOf("https://img/new.webp")))

        recovery.refreshFinished(0)
        assertTrue(recovery.shouldRefresh(0, "https://img/second.webp", setOf("https://img/second.webp")))
        assertFalse(recovery.shouldRefresh(0, "https://img/second.webp", setOf("https://img/second.webp")))
    }

    @Test
    fun capsRefreshesUntilTheImageActuallyLoads() {
        val recovery = LazyPageImageRecovery(maxRefreshes = 2)

        assertTrue(recovery.shouldRefresh(0, "https://img/1.webp", setOf("https://img/1.webp")))
        recovery.refreshFinished(0)
        assertTrue(recovery.shouldRefresh(0, "https://img/2.webp", setOf("https://img/2.webp")))
        recovery.refreshFinished(0)
        assertFalse(recovery.shouldRefresh(0, "https://img/3.webp", setOf("https://img/3.webp")))

        recovery.onImageLoaded(0, "https://img/3.webp", setOf("https://img/3.webp"))
        assertTrue(recovery.shouldRefresh(0, "https://img/4.webp", setOf("https://img/4.webp")))
    }

    @Test
    fun staleSuccessDoesNotResetBudget() {
        val recovery = LazyPageImageRecovery(maxRefreshes = 1)

        assertTrue(recovery.shouldRefresh(0, "https://img/1.webp", setOf("https://img/1.webp")))
        recovery.refreshFinished(0)
        recovery.onImageLoaded(0, "https://img/1.webp", setOf("https://img/2.webp"))
        assertFalse(recovery.shouldRefresh(0, "https://img/2.webp", setOf("https://img/2.webp")))
    }
}
