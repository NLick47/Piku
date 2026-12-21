package com.piku.client.source.ao3.data.id

import com.piku.client.core.model.WorkSource
import com.piku.client.core.source.SourceUserMatch
import com.piku.client.core.source.SourceUserResolver
import com.piku.client.source.ao3.data.repository.Ao3Repository
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class Ao3UserResolver @Inject constructor(
    private val repository: Ao3Repository,
) : SourceUserResolver {

    override val sourceId = WorkSource.AO3

    override fun matches(raw: String): Boolean {
        val value = normalize(raw)
        return value.length in 1..MAX_USERNAME_LENGTH && USERNAME_PATTERN.matches(value)
    }

    override suspend fun lookup(raw: String): SourceUserMatch? {
        val username = normalize(raw)
        val profile = repository.userProfile(username).getOrNull() ?: return null
        if (!profile.hasProfileHeader) return null
        val avatarUrl = profile.iconUrl.takeIf {
            it.isNotBlank() && !it.contains("icon_user.png") && !it.contains("default_user")
        }
        return SourceUserMatch.NamedUser(
            source = WorkSource.AO3,
            username = profile.user,
            displayName = profile.displayName.ifBlank { profile.user },
            avatarUrl = avatarUrl,
        )
    }

    private fun normalize(raw: String): String = raw.trim().removePrefix("@").trim()

    private companion object {
        const val MAX_USERNAME_LENGTH = 64
        val USERNAME_PATTERN = Regex("""^[A-Za-z0-9_.-]+$""")
    }
}
