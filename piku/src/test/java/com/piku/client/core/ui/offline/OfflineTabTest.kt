package com.piku.client.core.ui.offline

import org.junit.Assert.assertEquals
import org.junit.Test

class OfflineTabTest {

    @Test
    fun requestedTabOverridesContent() {
        assertEquals(OfflineTab.IMAGES, resolveOfflineTab("images", hasImages = false, hasNovels = true))
        assertEquals(OfflineTab.NOVELS, resolveOfflineTab("novels", hasImages = true, hasNovels = false))
    }

    @Test
    fun defaultTabPrefersImagesUnlessOnlyNovelsExist() {
        assertEquals(OfflineTab.IMAGES, resolveOfflineTab("", hasImages = true, hasNovels = true))
        assertEquals(OfflineTab.IMAGES, resolveOfflineTab("", hasImages = false, hasNovels = false))
        assertEquals(OfflineTab.NOVELS, resolveOfflineTab("", hasImages = false, hasNovels = true))
    }
}
