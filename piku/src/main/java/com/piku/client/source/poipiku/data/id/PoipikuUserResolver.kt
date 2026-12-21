package com.piku.client.source.poipiku.data.id

import com.piku.client.core.model.WorkSource
import com.piku.client.core.source.SourceUserMatch
import com.piku.client.core.source.SourceUserResolver
import com.piku.client.source.poipiku.data.repository.FeedRepository
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class PoipikuUserResolver @Inject constructor(
    private val repository: FeedRepository,
) : SourceUserResolver {

    override val sourceId = WorkSource.POIPIKU
    override val acceptsNumericId = true

    override fun matches(raw: String): Boolean {
        val value = normalize(raw)
        if (!ID_PATTERN.matches(value)) return false
        return value.toLongOrNull()?.let { it > 0L } == true
    }

    override suspend fun lookup(raw: String): SourceUserMatch? {
        val userId = normalize(raw).toLongOrNull() ?: return null
        return repository.getUserById(userId).getOrNull()?.let { SourceUserMatch.Account(it) }
    }

    private fun normalize(raw: String): String = raw.trim().removePrefix("@").trim()

    private companion object {
        val ID_PATTERN = Regex("""^\d+$""")
    }
}
