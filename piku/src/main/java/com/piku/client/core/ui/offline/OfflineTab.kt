package com.piku.client.core.ui.offline

internal enum class OfflineTab { IMAGES, NOVELS }

internal fun resolveOfflineTab(requested: String, hasImages: Boolean, hasNovels: Boolean): OfflineTab =
    when (requested) {
        "images" -> OfflineTab.IMAGES
        "novels" -> OfflineTab.NOVELS
        else -> if (!hasImages && hasNovels) OfflineTab.NOVELS else OfflineTab.IMAGES
    }
