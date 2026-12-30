package com.piku.client.source.ehentai.data.source

import android.content.Context
import com.piku.client.R
import com.piku.client.core.model.AppError
import com.piku.client.core.model.Work
import com.piku.client.core.model.WorkSource
import com.piku.client.core.model.WorkStats
import com.piku.client.core.source.ContentSource
import com.piku.client.core.source.SourceAuthorOpen
import com.piku.client.core.source.SourceFacet
import com.piku.client.core.source.SourceFacetGroup
import com.piku.client.core.source.SourceFacetStyle
import com.piku.client.core.source.SourceFeed
import com.piku.client.core.source.SourceLazyPages
import com.piku.client.core.source.SourcePage
import com.piku.client.core.source.SourceScope
import com.piku.client.core.source.SourceWorkOpen
import com.piku.client.core.source.SourceWorkPage
import com.piku.client.core.source.SourceWorkText
import com.piku.client.source.ehentai.data.auth.EhSessionStore
import com.piku.client.source.ehentai.data.remote.EhConfig
import com.piku.client.source.ehentai.data.remote.EhDetail
import com.piku.client.source.ehentai.data.repository.EhRepository
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.map
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class EhContentSource @Inject constructor(
    private val repository: EhRepository,
    private val session: EhSessionStore,
    @ApplicationContext private val context: Context,
) : ContentSource {

    override val id = WorkSource.EHENTAI

    override val labelRes = R.string.home_source_ehentai

    override val gatesAdultContent = false

    override val feeds = listOf(
        SourceFeed(
            id = FEED_LATEST,
            labelRes = R.string.ehentai_tab_latest,
            chronological = true,
        ),
        SourceFeed(
            id = FEED_POPULAR,
            labelRes = R.string.ehentai_tab_popular,
            paginated = false,
            chronological = false,
        ),
        SourceFeed(
            id = FEED_TOPLIST,
            labelRes = R.string.ehentai_tab_toplist,
            chronological = false,
            ranked = true,
        ),
    )

    override val facets = listOf(
        SourceFacetGroup(
            id = EhOptions.GROUP_CATEGORY,
            style = SourceFacetStyle.Dropdown,
            labelRes = R.string.ehentai_facet_category,
            feedId = FEED_LATEST,
            options = EhOptions.CATEGORY_OPTIONS.map { option ->
                SourceFacet(
                    id = option.id,
                    labelRes = option.labelRes,
                    selectedByDefault = option.id == EhOptions.OPTION_ALL,
                )
            },
        ),
        SourceFacetGroup(
            id = EhOptions.GROUP_LANGUAGE,
            style = SourceFacetStyle.Dropdown,
            labelRes = R.string.ehentai_facet_language,
            feedId = FEED_LATEST,
            options = EhOptions.LANGUAGE_OPTIONS.map { option ->
                SourceFacet(
                    id = option.id,
                    labelRes = option.labelRes,
                    selectedByDefault = option.id == EhOptions.OPTION_ALL,
                )
            },
        ),
    )

    override val lazyPages: SourceLazyPages = repository

    override val supportsImageDownload = true

    override val archiveExport = EhArchiveExport(repository)

    override val contentInvalidation: Flow<Unit> = session.site.drop(1).map { }

    override suspend fun page(
        feedId: String,
        facets: Map<String, String>,
        page: Int,
        scope: SourceScope?,
    ): Result<SourcePage> = when (feedId) {
        FEED_LATEST -> repository.loadLatest(
            categoryMask = EhOptions.categoryMask(facets),
            languageTag = EhOptions.languageTag(facets),
            minRating = 0,
            page = page,
        )
        FEED_POPULAR -> if (page == 0) {
            repository.loadPopular()
        } else {
            Result.success(SourcePage(items = emptyList(), hasNext = false))
        }
        FEED_TOPLIST -> repository.loadToplist(page)
        else -> Result.failure(AppError.NotFound)
    }

    override fun open(work: Work): SourceWorkOpen = SourceWorkOpen.InAppViewer

    override fun webUrl(work: Work): String = repository.webUrl(work)

    override fun authorPage(work: Work): SourceAuthorOpen? {
        val uploader = work.authorUser.ifBlank { work.authorName }.trim()
        if (uploader.isEmpty()) return null
        return SourceAuthorOpen.External(repository.uploaderUrl(uploader))
    }

    override suspend fun workPages(work: Work): Result<List<SourceWorkPage>> =
        repository.pageTable(work)

    override suspend fun workDetailText(work: Work): Result<SourceWorkText?> =
        repository.detail(work).map { detail -> toText(detail) }

    private fun toText(detail: EhDetail): SourceWorkText {
        val description = buildList {
            if (detail.rating > 0f) {
                val rating = String.format(Locale.US, "%.2f", detail.rating)
                val count = if (detail.ratingCount > 0) " (${detail.ratingCount})" else ""
                add("${context.getString(R.string.ehentai_meta_rating)}: $rating$count")
            }
            if (detail.language.isNotBlank()) {
                add("${context.getString(R.string.ehentai_meta_language)}: ${detail.language}")
            }
            if (detail.fileSize.isNotBlank()) {
                add("${context.getString(R.string.ehentai_meta_size)}: ${detail.fileSize}")
            }
            if (detail.posted.isNotBlank()) {
                add("${context.getString(R.string.ehentai_meta_posted)}: ${detail.posted}")
            }
            if (detail.favorited > 0) {
                add("${context.getString(R.string.ehentai_meta_favorited)}: ${detail.favorited}")
            }
        }.joinToString("\n")
        return SourceWorkText(
            title = detail.title.ifBlank { detail.titleJpn },
            authorName = detail.uploader,
            authorUser = detail.uploader,
            description = description,
            tags = detail.tags,
            stats = WorkStats(
                bookmarks = detail.favorited,
                postedAt = detail.posted,
                pageCount = detail.pages,
            ),
            isManga = EhConfig.isMangaCategory(detail.category),
        )
    }

    companion object {
        const val FEED_LATEST = "latest"
        const val FEED_POPULAR = "popular"
        const val FEED_TOPLIST = "toplist"
    }
}
