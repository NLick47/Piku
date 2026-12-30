package com.piku.client.core.download

import com.piku.client.core.model.Work
import com.piku.client.core.model.WorkKey

enum class DownloadStatus {
    QUEUED,
    DOWNLOADING,
    PAUSED,
    COMPLETED,
    FAILED,
    ;

    val active: Boolean get() = this == QUEUED || this == DOWNLOADING
    val resumable: Boolean get() = this == PAUSED || this == FAILED
}

data class DownloadItem(
    val key: WorkKey,
    val work: Work,
    val status: DownloadStatus,
    val pageCount: Int,
    val donePages: Int,
    val failedPages: Int,
    val bytes: Long,
    val coverUri: String?,
    val createdAt: Long,
    val updatedAt: Long,
    val error: String? = null,
) {
    val fraction: Float
        get() = if (pageCount > 0) {
            (donePages.toFloat() / pageCount).coerceIn(0f, 1f)
        } else {
            0f
        }
}

data class DownloadedPage(
    val ordinal: Int,
    val uri: String,
    val width: Int,
    val height: Int,
    val bytes: Long,
)

data class DownloadReaderData(
    val work: Work,
    val pages: List<DownloadedPage>,
)
