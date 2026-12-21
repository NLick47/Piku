package com.piku.client.core.source

import com.piku.client.core.model.FollowUser
import com.piku.client.core.model.WorkSource
import javax.inject.Inject
import javax.inject.Singleton

sealed interface SourceUserMatch {
    data class Account(val user: FollowUser) : SourceUserMatch

    data class NamedUser(
        val source: WorkSource,
        val username: String,
        val displayName: String,
        val avatarUrl: String?,
    ) : SourceUserMatch
}

interface SourceUserResolver {
    val sourceId: WorkSource
    val acceptsNumericId: Boolean get() = false
    fun matches(raw: String): Boolean
    suspend fun lookup(raw: String): SourceUserMatch?
}

@Singleton
class SourceUserResolverRegistry @Inject constructor(
    resolvers: Set<@JvmSuppressWildcards SourceUserResolver>,
) {
    private val bySource: Map<WorkSource, SourceUserResolver> =
        resolvers.associateBy { it.sourceId }

    fun bySourceOrNull(id: WorkSource): SourceUserResolver? = bySource[id]
}
