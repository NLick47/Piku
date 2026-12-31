package com.piku.client.source.ehentai.data.source

import com.piku.client.core.model.Work
import com.piku.client.core.source.SourceArchiveExport
import com.piku.client.core.source.SourceArchiveOption
import com.piku.client.core.source.SourceArchiveOptions
import com.piku.client.core.source.SourceArchiveRequest
import com.piku.client.source.ehentai.data.repository.EhRepository

class EhArchiveExport(
    private val repository: EhRepository,
) : SourceArchiveExport {

    override suspend fun list(work: Work): Result<SourceArchiveOptions> =
        repository.archiveOptions(work)

    override suspend fun request(work: Work, option: SourceArchiveOption): Result<SourceArchiveRequest> =
        repository.requestArchive(work, option)
}
