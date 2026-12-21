package com.piku.client.source.pixiv.data.id

import com.piku.client.core.model.WorkSource
import com.piku.client.core.source.SourceUserMatch
import com.piku.client.core.source.SourceUserResolver
import com.piku.client.source.pixiv.data.repository.PixivRepository
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class PixivUserResolver @Inject constructor(
    private val repository: PixivRepository,
) : SourceUserResolver {

    override val sourceId = WorkSource.PIXIV
    override val acceptsNumericId = true

    override fun matches(raw: String): Boolean {
        val value = raw.trim()
        if (!ID_PATTERN.matches(value)) return false
        return value.toLongOrNull()?.let { it > 0L } == true
    }

    override suspend fun lookup(raw: String): SourceUserMatch? {
        val userId = raw.trim().toLongOrNull() ?: return null
        return repository.userById(userId).getOrNull()?.let { SourceUserMatch.Account(it) }
    }

    private companion object {
        val ID_PATTERN = Regex("""^\d+$""")
    }
}
