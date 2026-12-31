package com.piku.client.core.source

import com.piku.client.core.model.Work

data class SourceArchiveOption(
    val id: String,
    val name: String,
    val size: String,
    val cost: String,
    val isHAtH: Boolean = false,
)

data class SourceArchiveOptions(
    val options: List<SourceArchiveOption>,
    val funds: String? = null,
)

sealed interface SourceArchiveRequest {
    data class Download(val url: String) : SourceArchiveRequest
    data object Requested : SourceArchiveRequest
}

sealed class ArchiveExportError : Exception() {
    data object InsufficientFunds : ArchiveExportError()
    data object NoHAtHClient : ArchiveExportError()
    data object Unavailable : ArchiveExportError()
}

interface SourceArchiveExport {
    suspend fun list(work: Work): Result<SourceArchiveOptions>

    suspend fun request(work: Work, option: SourceArchiveOption): Result<SourceArchiveRequest>
}
