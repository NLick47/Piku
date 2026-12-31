package com.piku.client.source.ehentai.data.source

import com.piku.client.R
import com.piku.client.core.model.WorkSource
import com.piku.client.core.source.SearchFilterGroupSpec
import com.piku.client.core.source.SearchFilterOptionSpec
import com.piku.client.core.source.SourcePage
import com.piku.client.core.source.SourceSearch
import com.piku.client.source.ehentai.data.repository.EhRepository
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class EhSearchSource @Inject constructor(
    private val repository: EhRepository,
) : SourceSearch {

    override val sourceId = WorkSource.EHENTAI

    override val proportional = false

    override val supportsUsers = false

    override val tagEntries = false

    override val searchNeedsLogin = false

    override val idleHintRes = R.string.ehentai_search_hint

    override val filterGroups = listOf(
        SearchFilterGroupSpec(
            id = EhOptions.GROUP_CATEGORY,
            labelRes = R.string.ehentai_facet_category,
            options = EhOptions.CATEGORY_OPTIONS.map { option ->
                SearchFilterOptionSpec(
                    id = option.id,
                    labelRes = option.labelRes,
                    default = option.id == EhOptions.OPTION_ALL,
                )
            },
        ),
        SearchFilterGroupSpec(
            id = EhOptions.GROUP_LANGUAGE,
            labelRes = R.string.ehentai_facet_language,
            options = EhOptions.LANGUAGE_OPTIONS.map { option ->
                SearchFilterOptionSpec(
                    id = option.id,
                    labelRes = option.labelRes,
                    default = option.id == EhOptions.OPTION_ALL,
                )
            },
        ),
        SearchFilterGroupSpec(
            id = EhOptions.GROUP_RATING,
            labelRes = R.string.ehentai_meta_rating,
            options = EhOptions.RATING_OPTIONS.map { option ->
                SearchFilterOptionSpec(
                    id = option.id,
                    labelRes = option.labelRes,
                    default = option.id == EhOptions.OPTION_ANY,
                )
            },
        ),
    )

    override suspend fun searchWorks(
        query: String,
        filters: Map<String, String>,
        page: Int,
    ): Result<SourcePage> = repository.search(
        query = query,
        categoryMask = EhOptions.categoryMask(filters),
        languageTag = EhOptions.languageTag(filters),
        minRating = EhOptions.minRating(filters),
        page = page,
    )

    override suspend fun searchTagWorks(
        tag: String,
        filters: Map<String, String>,
        page: Int,
    ): Result<SourcePage> = repository.searchTag(tag, page)
}
