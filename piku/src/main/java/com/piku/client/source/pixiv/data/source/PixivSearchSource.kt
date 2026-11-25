package com.piku.client.source.pixiv.data.source

import com.piku.client.R
import com.piku.client.source.pixiv.data.repository.PixivRepository
import com.piku.client.source.pixiv.data.remote.PixivAppConfig
import com.piku.client.core.model.FollowUser
import com.piku.client.core.model.WorkSource
import com.piku.client.core.source.SourceAuthorOpen
import com.piku.client.core.source.FILTER_TOGGLE_ON
import com.piku.client.core.source.SourcePage
import com.piku.client.core.source.SearchFilterGroupSpec
import com.piku.client.core.source.SearchFilterOptionSpec
import com.piku.client.core.source.SearchFilterToggleSpec
import com.piku.client.core.source.SearchFilterPresetSpec
import com.piku.client.core.source.SearchFilterRangeSpec
import com.piku.client.core.source.RangeKind
import com.piku.client.core.source.encodeRange
import com.piku.client.core.source.decodeRange
import com.piku.client.core.source.SourceSuggestion
import com.piku.client.core.source.SourceSearch
import com.piku.client.core.source.SourceTrendingTag
import android.util.Log
import javax.inject.Inject
import javax.inject.Singleton

/**
 * pixiv 检索插件：作品/用户搜索、标签联想、热门标签墙、检索筛选。
 * 筛选组与 app-api 参数一一对应（枚举值经 pixivpy 核对），不发明接口给不了的条件。
 */
@Singleton
class PixivSearchSource @Inject constructor(
    private val repository: PixivRepository,
) : SourceSearch {

    override val sourceId = WorkSource.PIXIV

    override val proportional = true

    override val supportsUsers = true

    /** 检索是日语站口径：中文先译日语再搜 */
    override val idleHintRes = R.string.search_hint_pixiv

    override val filterGroups = FILTER_GROUPS

    override val filterToggles = FILTER_TOGGLES

    override val filterRanges = FILTER_RANGES

    override fun hiddenFilterRanges(selected: Map<String, String>, loggedIn: Boolean): Set<String> = buildSet {
        if (selected[SourceSearch.FILTER_KIND] == SourceSearch.KIND_NOVEL) {
            add(RANGE_DATE); add(RANGE_BOOKMARKS)
        }
        if (!loggedIn) add(RANGE_BOOKMARKS)
    }

    override suspend fun trendingTags(): Result<List<SourceTrendingTag>> =
        repository.trendingTags()

    override suspend fun suggest(query: String): Result<List<SourceSuggestion>> =
        repository.suggest(query)

    override suspend fun suggestTags(query: String): Result<List<SourceSuggestion>> =
        repository.suggestTags(query)

    override fun hiddenFilterGroups(selected: Map<String, String>): Set<String> =
        if (selected[SourceSearch.FILTER_KIND] == SourceSearch.KIND_NOVEL) {
            setOf(GROUP_TARGET)
        } else {
            emptySet()
        }

    override fun hiddenTagFilterGroups(): Set<String> = setOf(SourceSearch.FILTER_KIND, GROUP_TARGET)

    /**
     * 未登录走网页端匿名链路，人気順是会员功能、请求被服务端静默忽略（2026-11 实测），
     * 留着只会让用户选了人気順却拿到新着——藏掉，登录后三项齐全。
     */
    override fun hiddenFilterOptions(loggedIn: Boolean): Map<String, Set<String>> =
        if (loggedIn) emptyMap() else mapOf(GROUP_SORT to setOf(SORT_POPULAR))

    override suspend fun searchWorks(
        query: String,
        filters: Map<String, String>,
        page: Int,
    ): Result<SourcePage> {
        val minBookmarks = decodeRange(filters[RANGE_BOOKMARKS])?.first?.toIntOrNull()
        val parsedDuration = filters[RANGE_DATE]?.takeIf { it != DATE_ALL }
        Log.d(
            TAG,
            "source.searchWorks word=$query page=$page filters=$filters parsedDuration=$parsedDuration " +
                "minBookmarks=$minBookmarks rawBookmarks=${filters[RANGE_BOOKMARKS]}",
        )
        return repository.searchWorks(
            word = query,
            searchTarget = filters[GROUP_TARGET]?.ifBlank { null } ?: TARGET_PARTIAL,
            sort = filters[GROUP_SORT]?.ifBlank { null } ?: SORT_NEW,
            duration = parsedDuration,
            startDate = null,
            endDate = null,
            minBookmarks = minBookmarks,
            hideAi = filters[TOGGLE_HIDE_AI] == FILTER_TOGGLE_ON,
            illustType = filters[SourceSearch.FILTER_KIND],
            page = page,
        )
    }

    override suspend fun searchNovels(
        query: String,
        filters: Map<String, String>,
        page: Int,
    ): Result<SourcePage> = repository.searchNovels(
        word = query,
        sort = filters[GROUP_SORT]?.ifBlank { null } ?: SORT_NEW,
        hideAi = filters[TOGGLE_HIDE_AI] == FILTER_TOGGLE_ON,
        offset = page * PixivAppConfig.PAGE_SIZE,
    )

    // 标签 tab 点中的是确定的标签，按完全一致检索，其余筛选照常生效
    override suspend fun searchTagWorks(
        tag: String,
        filters: Map<String, String>,
        page: Int,
    ): Result<SourcePage> = searchWorks(tag, filters + (GROUP_TARGET to TARGET_EXACT), page)

    override suspend fun searchUsers(query: String, page: Int): Result<List<FollowUser>> =
        repository.searchUsers(query, page * PixivAppConfig.PAGE_SIZE)

    override suspend fun toggleFollow(userId: Long, follow: Boolean): Result<Unit> =
        repository.followUser(userId, follow)

    // 画师主页由主壳承载，与详情页作者行一致
    override fun userPage(user: FollowUser): SourceAuthorOpen = SourceAuthorOpen.NativeProfile

    companion object {
        const val TAG = "PikuDiag"

        const val GROUP_SORT = "sort"
        const val GROUP_TARGET = "target"
        const val TOGGLE_HIDE_AI = "hide_ai"
        const val RANGE_DATE = "date_range"
        const val RANGE_BOOKMARKS = "bookmarks_range"
        const val GROUP_DURATION = RANGE_DATE

        /** app-api sort 枚举 */
        const val SORT_NEW = "date_desc"
        const val SORT_OLD = "date_asc"
        const val SORT_POPULAR = "popular_desc"

        /** app-api search_target 枚举 */
        const val TARGET_PARTIAL = "partial_match_for_tags"
        const val TARGET_EXACT = "exact_match_for_tags"
        const val TARGET_TITLE = "title_and_caption"

        const val DATE_ALL = ""
        const val DURATION_ALL = DATE_ALL
        const val DURATION_DAY = "within_last_day"
        const val DURATION_WEEK = "within_last_week"
        const val DURATION_MONTH = "within_last_month"
        const val DURATION_HALF_YEAR = "within_last_half_year"
        const val DURATION_YEAR = "within_last_year"

        /** 声明是纯数据，单独暴露以便不构造本类即可测试与断言 */
        val FILTER_GROUPS = listOf(
            SearchFilterGroupSpec(
                id = SourceSearch.FILTER_KIND,
                labelRes = R.string.search_filter_kind,
                options = listOf(
                    SearchFilterOptionSpec(
                        id = SourceSearch.KIND_ALL,
                        labelRes = R.string.search_filter_kind_all,
                        default = true,
                    ),
                    SearchFilterOptionSpec(
                        id = SourceSearch.KIND_ILLUST,
                        labelRes = R.string.search_filter_kind_illust,
                    ),
                    SearchFilterOptionSpec(
                        id = SourceSearch.KIND_MANGA,
                        labelRes = R.string.search_filter_kind_manga,
                    ),
                    SearchFilterOptionSpec(
                        id = SourceSearch.KIND_NOVEL,
                        labelRes = R.string.search_filter_kind_novel,
                    ),
                ),
            ),
            SearchFilterGroupSpec(
                id = GROUP_SORT,
                labelRes = R.string.search_filter_sort,
                options = listOf(
                    SearchFilterOptionSpec(id = SORT_NEW, labelRes = R.string.search_filter_sort_new, default = true),
                    SearchFilterOptionSpec(id = SORT_OLD, labelRes = R.string.search_filter_sort_old),
                    SearchFilterOptionSpec(id = SORT_POPULAR, labelRes = R.string.search_filter_sort_popular,
                        badgeRes = R.string.search_filter_premium_badge, hintRes = R.string.search_filter_premium_hint),
                ),
            ),
            SearchFilterGroupSpec(
                id = GROUP_TARGET,
                labelRes = R.string.search_filter_target,
                options = listOf(
                    SearchFilterOptionSpec(id = TARGET_PARTIAL, labelRes = R.string.search_filter_target_partial, default = true),
                    SearchFilterOptionSpec(id = TARGET_EXACT, labelRes = R.string.search_filter_target_exact),
                    SearchFilterOptionSpec(id = TARGET_TITLE, labelRes = R.string.search_filter_target_title),
                ),
            ),
        )

        val FILTER_RANGES = listOf(
            SearchFilterRangeSpec(
                id = RANGE_DATE,
                labelRes = R.string.search_filter_duration,
                kind = RangeKind.DATE,
                presets = listOf(
                    SearchFilterPresetSpec(id = "all", labelRes = R.string.search_filter_duration_all, value = DATE_ALL),
                    SearchFilterPresetSpec(id = "day", labelRes = R.string.search_filter_duration_day, value = DURATION_DAY),
                    SearchFilterPresetSpec(id = "week", labelRes = R.string.search_filter_duration_week, value = DURATION_WEEK),
                    SearchFilterPresetSpec(id = "month", labelRes = R.string.search_filter_duration_month, value = DURATION_MONTH),
                    SearchFilterPresetSpec(id = "half_year", labelRes = R.string.search_filter_duration_half_year, value = DURATION_HALF_YEAR),
                    SearchFilterPresetSpec(id = "year", labelRes = R.string.search_filter_duration_year, value = DURATION_YEAR),
                ),
            ),
            SearchFilterRangeSpec(
                id = RANGE_BOOKMARKS,
                labelRes = R.string.search_filter_bookmarks,
                kind = RangeKind.NUMBER,
                presets = listOf(
                    SearchFilterPresetSpec(id = "all", labelRes = R.string.search_filter_bookmarks_all, value = ""),
                    SearchFilterPresetSpec(id = "100", labelRes = R.string.search_filter_bookmarks_100, value = encodeRange("100", "")),
                    SearchFilterPresetSpec(id = "1000", labelRes = R.string.search_filter_bookmarks_1000, value = encodeRange("1000", "")),
                    SearchFilterPresetSpec(id = "10000", labelRes = R.string.search_filter_bookmarks_10000, value = encodeRange("10000", "")),
                    SearchFilterPresetSpec(id = "custom", labelRes = R.string.search_filter_bookmarks_custom_label, value = null),
                ),
            ),
        )

        val FILTER_TOGGLES = listOf(
            SearchFilterToggleSpec(
                id = TOGGLE_HIDE_AI,
                labelRes = R.string.search_filter_hide_ai,
            ),
        )
    }
}
