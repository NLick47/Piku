package com.piku.client.core.ui.feature.search

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.piku.client.R
import com.piku.client.core.storage.prefs.SettingsRepository
import com.piku.client.source.poipiku.data.repository.AuthRepository
import com.piku.client.source.poipiku.data.repository.reloadOnSessionChange
import com.piku.client.source.poipiku.data.repository.DetailRepository
import com.piku.client.source.poipiku.data.repository.FollowResult
import com.piku.client.core.model.AppError
import com.piku.client.core.model.FollowUser
import com.piku.client.core.model.PopularTag
import com.piku.client.core.model.TagCard
import com.piku.client.core.model.Work
import com.piku.client.core.model.WorkKey
import com.piku.client.core.model.WorkSource
import com.piku.client.core.model.key
import com.piku.client.core.source.SearchFilterGroupSpec
import com.piku.client.core.source.SearchFilterRangeSpec
import com.piku.client.core.source.SearchFilterToggleSpec
import com.piku.client.core.storage.prefs.SearchFilterMemoryStore
import com.piku.client.core.source.SourceAuthorOpen
import com.piku.client.core.source.SourceListLayout
import com.piku.client.core.source.SourceSearch
import com.piku.client.core.source.SourceSearchRegistry
import com.piku.client.core.source.SourceUserMatch
import com.piku.client.core.source.SourceUserResolverRegistry
import com.piku.client.core.source.SourceAuthRegistry
import com.piku.client.core.source.SourceLink
import com.piku.client.core.source.SourceLinkResolver
import com.piku.client.core.source.SourceRegistry
import com.piku.client.core.source.SourceSuggestion
import com.piku.client.core.source.SourceTrendingTag
import com.piku.client.core.usecase.ClearSearchHistoryUseCase
import com.piku.client.source.poipiku.domain.usecase.LoadKeywordFeedUseCase
import com.piku.client.source.poipiku.domain.usecase.LoadPopularTagsUseCase
import com.piku.client.source.poipiku.domain.usecase.LoadTagFeedUseCase
import com.piku.client.source.poipiku.domain.usecase.LoadTagSuggestionsUseCase
import com.piku.client.source.poipiku.domain.usecase.LoadUserSearchUseCase
import com.piku.client.core.usecase.ObserveCustomTagsUseCase
import com.piku.client.core.usecase.ObserveFavoriteIdsUseCase
import com.piku.client.core.usecase.ObserveSearchHistoryUseCase
import com.piku.client.core.usecase.RecordSearchKeywordUseCase
import com.piku.client.core.usecase.RemoveSearchKeywordUseCase
import com.piku.client.core.usecase.ToggleFavoriteUseCase
import com.piku.client.core.usecase.TranslateSearchKeywordUseCase
import com.piku.client.core.ui.common.mergePage
import com.piku.client.core.ui.common.toFeedErrorRes
import dagger.hilt.android.lifecycle.HiltViewModel
import com.piku.client.core.ui.common.FeedbackChannel
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch
import javax.inject.Inject

enum class SearchTab { WORKS, USERS, TAGS }

/** 联想防抖与长度上限 */
private const val SUGGEST_DEBOUNCE_MS = 250L
private const val MAX_SUGGEST_LENGTH = 40

/**
 * 统一搜索页状态：
 * - 作品 tab：关键词搜索作品（SearchIllustByKeywordPcV）
 * - 用户 tab：作者搜索（SearchUserByKeywordPcV，需登录）
 * - 标签 tab：标签建议（SearchTagByKeywordPcV，标签卡片）+ 选中标签的作品（SearchIllustByTagPcV）
 */
data class SearchUiState(
    /** 路由传入的原始关键词（可为空串表示未搜索） */
    val keyword: String = "",
    val history: List<String> = emptyList(),
    val tab: SearchTab = SearchTab.WORKS,
    val works: List<Work> = emptyList(),
    val worksLoading: Boolean = false,
    val worksLoadingMore: Boolean = false,
    val worksErrorRes: Int? = null,
    val worksLoadMoreErrorRes: Int? = null,
    val worksEndReached: Boolean = false,
    val worksNeedLogin: Boolean = false,
    val users: List<FollowUser> = emptyList(),
    val usersLoading: Boolean = false,
    val usersLoadingMore: Boolean = false,
    val usersErrorRes: Int? = null,
    val usersLoadMoreErrorRes: Int? = null,
    val usersEndReached: Boolean = false,
    val usersNeedLogin: Boolean = false,
    /** 本源不提供用户检索（supportsUsers=false）：列表给"不支持"终态，别拿通用空态说"没找到" */
    val usersUnsupported: Boolean = false,
    val userIdMatches: List<SourceUserMatch> = emptyList(),
    val userIdMatchesLoading: Boolean = false,
    /** 标签建议（包含关键字的标签卡片，SearchTagByKeywordPcV） */
    val tagSuggestions: List<TagCard> = emptyList(),
    val tagSuggestionsLoading: Boolean = false,
    val tagSuggestionsLoadingMore: Boolean = false,
    val tagSuggestionsErrorRes: Int? = null,
    val tagSuggestionsLoadMoreErrorRes: Int? = null,
    val tagSuggestionsEndReached: Boolean = false,
    /** 选中的精确标签（非空 = 作品模式：展示该标签下的作品）；空 = 建议模式：展示标签卡片 */
    val selectedTagName: String? = null,
    /** 选中标签下的作品（SearchIllustByTagPcV） */
    val tagWorks: List<Work> = emptyList(),
    val tagWorksLoading: Boolean = false,
    val tagWorksLoadingMore: Boolean = false,
    val tagWorksErrorRes: Int? = null,
    val tagWorksLoadMoreErrorRes: Int? = null,
    val tagWorksEndReached: Boolean = false,
    /**
     * 标签建议不可用（接口 SearchTagByKeywordPcV 需登录）。
     * 作品模式不需要登录，所以该标记只在建议模式（[selectedTagName] 为空）下弹登录引导；
     * 非空时 UI 隐藏"返回标签建议"入口。
     */
    val tagNeedLogin: Boolean = false,
    val customTags: List<String> = emptyList(),
    val favoriteIds: Set<WorkKey> = emptySet(),
    /** 正在切换关注状态的用户 ID 集合，防止连点 */
    val followPendingIds: Set<Long> = emptySet(),
    /** 本地乐观覆盖：userId -> 目标关注态，服务端确认后以服务端结果为准 */
    val followOverrides: Map<Long, Boolean> = emptyMap(),
    // ---- 检索插件（pixiv 等）声明的能力区；未声明时全部保持默认，外壳走原链路 ----
    val source: WorkSource = WorkSource.POIPIKU,
    val pluginActive: Boolean = false,
    /** 联想/热门条目是站点的精确标签：点按进该标签的作品列表 */
    val tagEntries: Boolean = false,
    /** 待机态底部的用法提示，按源声明 */
    val idleHintRes: Int = R.string.search_hint,
    /** 结果卡片按原图比例排版 */
    val proportional: Boolean = false,
    /** 列表版式（源声明）：文字源单列 blurb，其余双列网格 */
    val listLayout: SourceListLayout = SourceListLayout.Grid,
    /** 待机态热门标签墙（带代表作缩略图）：插件源取 trendingTags，poipiku 由热门标签页映射，两路互斥 */
    val trending: List<SourceTrendingTag> = emptyList(),
    /** 热门墙是否有请求在飞；UI 按它 + 宽限期决定出占位还是空态文案 */
    val trendingLoading: Boolean = true,
    /** 输入联想（标签 + 译名） */
    val suggestions: List<SourceSuggestion> = emptyList(),
    /** 检索筛选声明与当前选中值（组 → 选项 id，开关 → "1"） */
    val filterGroups: List<SearchFilterGroupSpec> = emptyList(),
    val filterToggles: List<SearchFilterToggleSpec> = emptyList(),
    val filterRanges: List<SearchFilterRangeSpec> = emptyList(),
    val visibleFilterRanges: List<SearchFilterRangeSpec> = emptyList(),
    val visibleTagFilterRanges: List<SearchFilterRangeSpec> = emptyList(),
    val usingMemory: Boolean = false,
    val rememberFilters: Boolean = false,
    val seamless: Boolean = false,
    /** 按档位收敛后的可见组（小说档藏期间/对象），筛选行与面板都渲染这份 */
    val visibleFilterGroups: List<SearchFilterGroupSpec> = emptyList(),
    /** 标签作品模式可见组：声明组减去 hiddenTagFilterGroups（pixiv 强制完全一致，藏类型/对象） */
    val visibleTagFilterGroups: List<SearchFilterGroupSpec> = emptyList(),
    val selectedFilters: Map<String, String> = emptyMap(),
)

@HiltViewModel
class SearchViewModel @Inject constructor(
    private val savedStateHandle: SavedStateHandle,
    private val settingsRepository: SettingsRepository,
    private val searchFilterMemory: SearchFilterMemoryStore,
    private val sourceSearchRegistry: SourceSearchRegistry,
    private val sourceUserResolverRegistry: SourceUserResolverRegistry,
    private val sourceRegistry: SourceRegistry,
    private val sourceAuthRegistry: SourceAuthRegistry,
    private val observeSearchHistoryUseCase: ObserveSearchHistoryUseCase,
    private val recordSearchKeywordUseCase: RecordSearchKeywordUseCase,
    private val removeSearchKeywordUseCase: RemoveSearchKeywordUseCase,
    private val clearSearchHistoryUseCase: ClearSearchHistoryUseCase,
    private val translateSearchKeywordUseCase: TranslateSearchKeywordUseCase,
    private val loadPopularTagsUseCase: LoadPopularTagsUseCase,
    private val loadKeywordFeedUseCase: LoadKeywordFeedUseCase,
    private val loadTagSuggestionsUseCase: LoadTagSuggestionsUseCase,
    private val loadTagFeedUseCase: LoadTagFeedUseCase,
    private val loadUserSearchUseCase: LoadUserSearchUseCase,
    private val observeFavoriteIdsUseCase: ObserveFavoriteIdsUseCase,
    private val toggleFavoriteUseCase: ToggleFavoriteUseCase,
    private val observeCustomTagsUseCase: ObserveCustomTagsUseCase,
    private val detailRepository: DetailRepository,
    private val authRepository: AuthRepository,
    private val linkResolver: SourceLinkResolver,
) : ViewModel() {

    private val keyword: String = savedStateHandle["keyword"] ?: ""

    /**
     * 去除 #/@ 前缀并去首尾空白后的真实搜索词；
     * # 可叠加（站点作者分类标签写作 "##東方"），一并去掉；
     * 空串表示未搜索（历史 + 热门标签的待机态）。
     */
    private val base: String =
        keyword.trimStart('#').removePrefix("@").trim()

    /**
     * 详情页点标签进来时带的精确标签名（空串 = 从搜索框进来）。
     * 非空则落地即该标签的作品列表，跳过"标签建议 → 点卡片"这一步——
     * 用户点的是确定的标签，再让他从建议里挑一次是多余的。
     */
    private val presetTag: String = (savedStateHandle["tag"] ?: "").trim()

    private val routeSource: WorkSource? =
        (savedStateHandle["source"] ?: "")
            .takeIf { it.isNotEmpty() }
            ?.let { name -> WorkSource.entries.firstOrNull { it.name == name } }

    private var source: WorkSource = routeSource ?: settingsRepository.homeSource.value
    private var searchPlugin: SourceSearch? = sourceSearchRegistry.byIdOrNull(source)

    private val numericUserIdInput: Boolean =
        base.isNotEmpty() &&
            base == keyword.trim() &&
            base.all { it.isDigit() } &&
            sourceUserResolverRegistry.bySourceOrNull(source)?.let {
                it.acceptsNumericId && it.matches(base)
            } == true

    /** 初始 tab：带精确标签 / # 前缀直达标签 tab，@ 前缀或纯数字用户 ID 直达用户 tab，普通词停在作品 tab */
    private val initialTab: SearchTab = when {
        presetTag.isNotEmpty() -> SearchTab.TAGS
        keyword.startsWith("#") && base.isNotEmpty() -> SearchTab.TAGS
        keyword.startsWith("@") && base.isNotEmpty() -> SearchTab.USERS
        numericUserIdInput -> SearchTab.USERS
        else -> SearchTab.WORKS
    }

    /** 换源代数：每次换源自增；load 协程持旧代数返回的结果直接丢弃，防止旧源内容写进新源列表 */
    private var sourceGeneration = 0

    private fun defaultFilters(plugin: SourceSearch): Map<String, String> = buildMap {
        plugin.filterGroups.forEach { group ->
            group.options.firstOrNull { it.default }?.let { put(group.id, it.id) }
        }
        plugin.filterRanges.forEach { range ->
            range.presets.firstOrNull()?.value?.let { put(range.id, it) }
        }
    }

    private fun currentAccount(): String? =
        sourceAuthRegistry.byId(source)?.account?.value?.account?.ifBlank { null }

    private fun initialFilters(plugin: SourceSearch): Triple<Map<String, String>, Boolean, Boolean> {
        val defaults = defaultFilters(plugin)
        val memory = searchFilterMemory.read(source, currentAccount()) ?: return Triple(defaults, false, false)
        val declared = plugin.filterGroups.map { it.id } + plugin.filterToggles.map { it.id } +
            plugin.filterRanges.map { it.id }
        val merged = defaults + memory.filterKeys { it in declared }
        val selected = normalizeFilters(plugin, merged)
        val using = selected != defaults
        android.util.Log.d(
            "PikuDiag",
            "initialFilters source=${source.name} account=${currentAccount()} defaults=$defaults memory=$memory " +
                "merged=$merged normalized=$selected dropped=${memory.keys - declared} usingMemory=$using",
        )
        return Triple(selected, using, true)
    }

    /**
     * 检索登录态：源声明不要求登录的直接算就绪，否则看本源登录插件，poipiku 走自己的会话
     */
    private fun isLoggedInForSearch(): Boolean {
        val plugin = searchPlugin
        if (plugin != null && !plugin.searchNeedsLogin) return true
        return when (plugin) {
            null -> authRepository.isLoggedIn()
            else -> sourceAuthRegistry.isLoggedIn(source)
        }
    }

    /**
     * 可见筛选组：整组隐藏（[SourceSearch.hiddenFilterGroups]）+ 组内个别选项隐藏
     * （[SourceSearch.hiddenFilterOptions]，如未登录的 pixiv 人気順）。
     * 面板与筛选行渲染的都是这份，所以藏掉的选项点不到。
     */
    private fun visibleGroupsOf(
        plugin: SourceSearch,
        hiddenGroupIds: Set<String>,
    ): List<SearchFilterGroupSpec> {
        val hiddenOptions = plugin.hiddenFilterOptions(isLoggedInForSearch())
        return plugin.filterGroups
            .filterNot { it.id in hiddenGroupIds }
            .map { group ->
                val hidden = hiddenOptions[group.id]
                if (hidden.isNullOrEmpty()) group else group.copy(options = group.options.filterNot { it.id in hidden })
            }
    }

    /**
     * 选中值归一：落在已藏选项上的选择（登录时选了人気順、随后登出）回落该组默认项，
     * 否则筛选行会挂着一个服务端根本不认的条件。
     */
    private fun normalizeFilters(
        plugin: SourceSearch,
        selected: Map<String, String>,
    ): Map<String, String> {
        val hiddenOptions = plugin.hiddenFilterOptions(isLoggedInForSearch())
        val hiddenRanges = plugin.hiddenFilterRanges(selected, isLoggedInForSearch())
        if (hiddenOptions.isEmpty() && hiddenRanges.isEmpty()) return selected
        return buildMap {
            putAll(selected)
            hiddenOptions.forEach { (groupId, hidden) ->
                val current = selected[groupId] ?: return@forEach
                if (current !in hidden) return@forEach
                val defaultId = plugin.filterGroups.firstOrNull { it.id == groupId }
                    ?.options?.firstOrNull { it.default }?.id
                android.util.Log.d(
                    "PikuDiag",
                    "normalizeFilters drop hidden option group=$groupId value=$current default=$defaultId " +
                        "loggedIn=${isLoggedInForSearch()}",
                )
                if (defaultId != null) put(groupId, defaultId) else remove(groupId)
            }
            hiddenRanges.forEach { rangeId ->
                val current = selected[rangeId] ?: return@forEach
                val default = plugin.filterRanges.firstOrNull { it.id == rangeId }
                    ?.presets?.firstOrNull()?.value
                android.util.Log.d(
                    "PikuDiag",
                    "normalizeFilters drop hidden range=$rangeId value=$current default=$default " +
                        "loggedIn=${isLoggedInForSearch()}",
                )
                if (default != null) put(rangeId, default) else remove(rangeId)
            }
        }
    }

    /** 作品 tab 的可见组：按选中值决定整组隐藏（小说档藏期间/对象） */
    private fun worksVisibleGroups(
        plugin: SourceSearch,
        selected: Map<String, String>,
    ): List<SearchFilterGroupSpec> = visibleGroupsOf(plugin, plugin.hiddenFilterGroups(selected))

    /** 标签作品模式的可见组：整组隐藏与选中值无关（pixiv 藏类型/对象） */
    private fun tagVisibleGroups(plugin: SourceSearch?): List<SearchFilterGroupSpec> =
        plugin?.let { visibleGroupsOf(it, it.hiddenTagFilterGroups()) } ?: emptyList()

    private fun visibleRangesOf(plugin: SourceSearch, selected: Map<String, String>): List<SearchFilterRangeSpec> {
        val hidden = plugin.hiddenFilterRanges(selected, isLoggedInForSearch())
        return plugin.filterRanges.filterNot { it.id in hidden }
    }

    private val _uiState = MutableStateFlow(
        searchPlugin?.let { plugin ->
            val (selected, usingMemory, hasMemory) = initialFilters(plugin)
            SearchUiState(
                keyword = keyword,
                tab = initialTab,
                source = source,
                pluginActive = true,
                tagEntries = plugin.tagEntries,
                idleHintRes = plugin.idleHintRes,
                proportional = plugin.proportional,
                listLayout = listLayoutFor(source),
                filterGroups = plugin.filterGroups,
                filterToggles = plugin.filterToggles,
                filterRanges = plugin.filterRanges,
                visibleFilterRanges = visibleRangesOf(plugin, selected),
                visibleTagFilterRanges = visibleRangesOf(plugin, selected),
                visibleFilterGroups = worksVisibleGroups(plugin, selected),
                visibleTagFilterGroups = tagVisibleGroups(plugin),
                selectedFilters = selected,
                usingMemory = usingMemory,
                rememberFilters = searchFilterMemory.enabled,
                seamless = searchFilterMemory.getLayout(source),
            )
        } ?: SearchUiState(
            keyword = keyword,
            tab = initialTab,
            source = source,
            listLayout = listLayoutFor(source),
        ),
    )
    val uiState: StateFlow<SearchUiState> = _uiState.asStateFlow()

    /** 一次性反馈（关注操作结果） */
    val feedback = FeedbackChannel()

    private var worksPage = 0
    /** 连续被客户端筛选筛空的页数，用来止住自动续页 */
    private var emptyPageStreak = 0
    private var usersPage = 0
    private var tagSuggestionsPage = 0
    private var tagWorksPage = 0
    private var suggestJob: Job? = null
    private var userIdLookupJob: Job? = null
    private var customTagsJob: Job? = null
    private var sourceAuthJob: Job? = null

    init {
        viewModelScope.launch {
            observeSearchHistoryUseCase().collect { keywords ->
                _uiState.update { it.copy(history = keywords) }
            }
        }
        viewModelScope.launch {
            observeFavoriteIdsUseCase().collect { ids ->
                _uiState.update { it.copy(favoriteIds = ids) }
            }
        }
        observeCustomTags()
        observeSourceAuth()
        loadIdleContent()
        // 登录成功（含从登录引导回来）、自动重登、登出都要重载三个 tab：
        // 搜索结果与身份相关，登出后不能继续显示上一个账号才看得见的内容
        viewModelScope.reloadOnSessionChange(authRepository.sessionVersion) {
            usersPage = 0
            loadUsers(append = false)
            loadWorks(append = false)
            loadTagsByMode(append = false)
        }
        if (base.isNotEmpty() || presetTag.isNotEmpty()) {
            // 作品 tab 始终预载（关键词搜索，切 tab 免等待）
            loadWorks(append = false)
            when {
                // 详情页点标签进来：直达该标签的作品列表，跳过标签建议
                // （匿名时"返回标签建议"入口由 loadTagWorks 按登录态隐藏）
                presetTag.isNotEmpty() -> selectTagCard(presetTag)
                initialTab == SearchTab.TAGS -> loadTagSuggestions(append = false)
                // 用户 tab：无条件调用，内部处理未登录态（usersNeedLogin）
                initialTab == SearchTab.USERS -> loadUsers(append = false)
                // 已登录用户直接预载作者列表，切到用户 tab 时无需等待
                else -> if (isLoggedInForSearch()) loadUsers(append = false)
            }
        }
    }

    /** 自定义标签按源隔离：换源后取消旧订阅，重新收集新源的标签流 */
    private fun observeCustomTags() {
        customTagsJob?.cancel()
        customTagsJob = viewModelScope.launch {
            observeCustomTagsUseCase(source).collect { tags ->
                _uiState.update { it.copy(customTags = tags) }
            }
        }
    }

    /**
     * 按源订阅登录态：pixiv 等插件源的登录/登出不经过 poipiku 的 sessionVersion，
     * 而筛选选项的可见性跟登录态走（未登录没有人気順），结果集也与身份相关
     * （登录后走 app-api，R-18 与筛选参数才全量生效）。换源时随 [sourceGeneration] 重启。
     */
    private fun observeSourceAuth() {
        sourceAuthJob?.cancel()
        sourceAuthJob = viewModelScope.launch {
            val auth = sourceAuthRegistry.byId(source) ?: return@launch
            val generation = sourceGeneration
            // 跳过订阅时的当前值：首屏加载在 init 里已经发过，别重发一遍
            auth.status.drop(1).collect {
                if (generation != sourceGeneration) return@collect
                val plugin = searchPlugin ?: return@collect
                val selected = normalizeFilters(plugin, _uiState.value.selectedFilters)
                _uiState.update {
                    it.copy(
                        selectedFilters = selected,
                        visibleFilterGroups = worksVisibleGroups(plugin, selected),
                        visibleTagFilterGroups = tagVisibleGroups(plugin),
                        visibleFilterRanges = visibleRangesOf(plugin, selected),
                        visibleTagFilterRanges = visibleRangesOf(plugin, selected),
                    )
                }
                if (base.isEmpty() && presetTag.isEmpty()) return@collect
                usersPage = 0
                loadUsers(append = false)
                loadWorks(append = false)
                loadTagsByMode(append = false)
            }
        }
    }

    /** 待机态热门区：poipiku 走热门标签页（代表作图墙），声明检索插件的源用自己的 trendingTags，互不混用 */
    private fun loadIdleContent() {
        val generation = sourceGeneration
        val plugin = searchPlugin
        _uiState.update { it.copy(trendingLoading = true) }
        if (plugin == null) {
            viewModelScope.launch {
                val result = loadPopularTagsUseCase()
                if (generation == sourceGeneration) {
                    _uiState.update {
                        it.copy(
                            trending = result.getOrDefault(emptyList()).map { tag -> tag.toTrendingTag() },
                            trendingLoading = false,
                        )
                    }
                }
            }
        } else {
            viewModelScope.launch {
                val result = plugin.trendingTags()
                if (generation == sourceGeneration) {
                    _uiState.update {
                        it.copy(
                            trending = result.getOrDefault(emptyList()),
                            trendingLoading = false,
                        )
                    }
                }
            }
        }
    }

    /**
     * 整页重置——四组分页归零、三个 tab 列表清空、筛选按新源声明回到默认，然后已搜词乐观重搜
     * （作品 tab 始终预载，当前 tab 立即重搜，其余 tab 留空由 selectTab 兜底加载）、
     * 待机态热门区重载、自定义标签重新订阅。关注覆盖的 key 是各源自己的 userId
     * 命名空间，不能跨源残留，一并清掉。
     */
    private fun applySource(newSource: WorkSource) {
        if (newSource == source) return
        source = newSource
        searchPlugin = sourceSearchRegistry.byIdOrNull(newSource)
        sourceGeneration++
        suggestJob?.cancel()
        userIdLookupJob?.cancel()
        worksPage = 0
        usersPage = 0
        tagSuggestionsPage = 0
        tagWorksPage = 0
        _uiState.update {
            val plugin = searchPlugin
            val (selected, usingMemory, _) = plugin?.let(::initialFilters)
                ?: Triple(emptyMap<String, String>(), false, false)
            it.copy(
                source = newSource,
                pluginActive = plugin != null,
                tagEntries = plugin?.tagEntries == true,
                idleHintRes = plugin?.idleHintRes ?: R.string.search_hint,
                proportional = plugin?.proportional == true,
                listLayout = listLayoutFor(newSource),
                filterGroups = plugin?.filterGroups ?: emptyList(),
                filterToggles = plugin?.filterToggles ?: emptyList(),
                filterRanges = plugin?.filterRanges ?: emptyList(),
                visibleFilterRanges = plugin?.let { p -> visibleRangesOf(p, selected) } ?: emptyList(),
                visibleTagFilterRanges = plugin?.let { p -> visibleRangesOf(p, selected) } ?: emptyList(),
                visibleFilterGroups = plugin?.let { p -> worksVisibleGroups(p, selected) } ?: emptyList(),
                visibleTagFilterGroups = tagVisibleGroups(plugin),
                selectedFilters = selected,
                usingMemory = usingMemory,
                seamless = searchFilterMemory.getLayout(newSource),
                suggestions = emptyList(),
                trending = emptyList(),
                trendingLoading = true,
                followPendingIds = emptySet(),
                followOverrides = emptyMap(),
                works = emptyList(),
                worksLoading = false,
                worksLoadingMore = false,
                worksErrorRes = null,
                worksLoadMoreErrorRes = null,
                worksEndReached = false,
                worksNeedLogin = false,
                users = emptyList(),
                usersLoading = false,
                usersLoadingMore = false,
                usersErrorRes = null,
                usersLoadMoreErrorRes = null,
                usersEndReached = false,
                usersNeedLogin = false,
                usersUnsupported = false,
                userIdMatches = emptyList(),
                userIdMatchesLoading = false,
                tagSuggestions = emptyList(),
                tagSuggestionsLoading = false,
                tagSuggestionsLoadingMore = false,
                tagSuggestionsErrorRes = null,
                tagSuggestionsLoadMoreErrorRes = null,
                tagSuggestionsEndReached = false,
                tagWorks = emptyList(),
                tagWorksLoading = false,
                tagWorksLoadingMore = false,
                tagWorksErrorRes = null,
                tagWorksLoadMoreErrorRes = null,
                tagWorksEndReached = false,
                tagNeedLogin = false,
            )
        }
        observeCustomTags()
        observeSourceAuth()
        loadIdleContent()
        if (base.isNotEmpty() || presetTag.isNotEmpty()) {
            loadWorks(append = false)
            when (_uiState.value.tab) {
                SearchTab.TAGS -> loadTagsByMode(append = false)
                SearchTab.USERS -> loadUsers(append = false)
                SearchTab.WORKS -> Unit
            }
        }
    }

    fun record(keyword: String) {
        viewModelScope.launch { recordSearchKeywordUseCase(keyword) }
    }

    /** 一键译搜：纯汉字→日语、含假名→中文（保留 #/@ 前缀）；null = 翻译失败 */
    suspend fun translateKeyword(keyword: String, toJapanese: Boolean): String? =
        translateSearchKeywordUseCase(keyword, toJapanese)

    fun removeHistory(keyword: String) {
        viewModelScope.launch { removeSearchKeywordUseCase(keyword) }
    }

    fun clearHistory() {
        viewModelScope.launch { clearSearchHistoryUseCase() }
    }

    fun selectTab(tab: SearchTab) {
        val state = _uiState.value
        if (tab == state.tab || base.isEmpty()) return
        _uiState.update { it.copy(tab = tab) }
        when (tab) {
            SearchTab.WORKS -> if (state.works.isEmpty() && !state.worksLoading && !state.worksEndReached) loadWorks(append = false)
            SearchTab.USERS -> {
                if (state.users.isEmpty() && !state.usersLoading && !state.usersEndReached) {
                    loadUsers(append = false)
                } else {
                    startUserIdLookup(sourceGeneration)
                }
            }
            SearchTab.TAGS -> {
                val selected = state.selectedTagName != null
                val empty = if (selected) state.tagWorks.isEmpty() else state.tagSuggestions.isEmpty()
                val loading = if (selected) state.tagWorksLoading else state.tagSuggestionsLoading
                val endReached = if (selected) state.tagWorksEndReached else state.tagSuggestionsEndReached
                if (empty && !loading && !endReached) loadTagsByMode(append = false)
            }
        }
    }

    fun retryWorks() = loadWorks(append = false)

    fun retryUsers() = loadUsers(append = false)

    fun retryTags() {
        if (_uiState.value.selectedTagName != null) loadTagWorks(append = false)
        else loadTagSuggestions(append = false)
    }

    fun loadMoreWorks() {
        val state = _uiState.value
        if (base.isEmpty() || state.worksLoading || state.worksLoadingMore ||
            state.worksEndReached || state.worksErrorRes != null || state.worksLoadMoreErrorRes != null
        ) return
        loadWorks(append = true)
    }

    fun retryLoadMoreWorks() {
        val state = _uiState.value
        if (state.worksLoadMoreErrorRes == null) return
        _uiState.update { it.copy(worksLoadMoreErrorRes = null) }
        loadWorks(append = true)
    }

    fun loadMoreUsers() {
        val state = _uiState.value
        if (base.isEmpty() || state.usersLoading || state.usersLoadingMore ||
            state.usersEndReached || state.usersErrorRes != null || state.usersLoadMoreErrorRes != null
        ) return
        loadUsers(append = true)
    }

    fun retryLoadMoreUsers() {
        val state = _uiState.value
        if (state.usersLoadMoreErrorRes == null) return
        _uiState.update { it.copy(usersLoadMoreErrorRes = null) }
        loadUsers(append = true)
    }

    fun loadMoreTags() {
        val state = _uiState.value
        val selected = state.selectedTagName != null
        val loading = if (selected) state.tagWorksLoading || state.tagWorksLoadingMore
        else state.tagSuggestionsLoading || state.tagSuggestionsLoadingMore
        val endReached = if (selected) state.tagWorksEndReached else state.tagSuggestionsEndReached
        val hasError = if (selected) {
            state.tagWorksErrorRes != null || state.tagWorksLoadMoreErrorRes != null
        } else {
            state.tagSuggestionsErrorRes != null || state.tagSuggestionsLoadMoreErrorRes != null
        }
        if (base.isEmpty() || loading || endReached || hasError) return
        if (selected) loadTagWorks(append = true) else loadTagSuggestions(append = true)
    }

    fun retryLoadMoreTags() {
        val state = _uiState.value
        val selected = state.selectedTagName != null
        val loadMoreError = if (selected) state.tagWorksLoadMoreErrorRes else state.tagSuggestionsLoadMoreErrorRes
        if (loadMoreError == null) return
        _uiState.update {
            if (selected) it.copy(tagWorksLoadMoreErrorRes = null)
            else it.copy(tagSuggestionsLoadMoreErrorRes = null)
        }
        if (selected) loadTagWorks(append = true) else loadTagSuggestions(append = true)
    }

    fun selectTagCard(name: String) {
        if (name.isEmpty() || _uiState.value.selectedTagName == name) return
        tagWorksPage = 0
        _uiState.update {
            it.copy(
                selectedTagName = name,
                tagWorks = emptyList(),
                tagWorksLoading = false,
                tagWorksLoadingMore = false,
                tagWorksErrorRes = null,
                tagWorksLoadMoreErrorRes = null,
                tagWorksEndReached = false,
            )
        }
        // tagNeedLogin 由 loadTagWorks 按登录态刷新，这里不碰
        loadTagWorks(append = false)
    }

    /**
     * 点精确标签条目：切到标签 tab 直接看该标签的作品，与 [selectTagCard] 只差入口
     */
    fun openTag(name: String) {
        if (name.isEmpty()) return
        clearSuggestions()
        _uiState.update { it.copy(tab = SearchTab.TAGS) }
        selectTagCard(name)
    }

    /**
     * 返回标签建议模式。
     * 直达标签作品列表进来时建议还没请求过（[presetTag] 路径），此处补载一次，
     * 否则会停在"未找到相关标签"的空态且不会自己加载。
     */
    fun backToTagSuggestions() {
        if (_uiState.value.selectedTagName == null) return
        _uiState.update {
            it.copy(
                selectedTagName = null,
                tagWorks = emptyList(),
                tagWorksLoading = false,
                tagWorksLoadingMore = false,
                tagWorksErrorRes = null,
                tagWorksLoadMoreErrorRes = null,
                tagWorksEndReached = false,
            )
        }
        val state = _uiState.value
        if (state.tagSuggestions.isEmpty() && !state.tagSuggestionsLoading && !state.tagSuggestionsEndReached) {
            loadTagSuggestions(append = false)
        }
    }

    fun toggleFavorite(work: Work) {
        viewModelScope.launch { toggleFavoriteUseCase(work) }
    }

    /** 输入联想：防抖拉标签建议；空串/超长/未登录不发，链接输入不联想 */
    fun onQueryInput(text: String) {
        suggestJob?.cancel()
        val plugin = searchPlugin ?: return
        val q = text.trim()
        if (q.isEmpty() || q.length > MAX_SUGGEST_LENGTH || !isLoggedInForSearch()) {
            clearSuggestions()
            return
        }
        suggestJob = viewModelScope.launch {
            delay(SUGGEST_DEBOUNCE_MS)
            plugin.suggest(q)
                .onSuccess { list -> _uiState.update { it.copy(suggestions = list) } }
                .onFailure { _uiState.update { it.copy(suggestions = emptyList()) } }
        }
    }

    fun clearSuggestions() {
        suggestJob?.cancel()
        if (_uiState.value.suggestions.isNotEmpty()) {
            _uiState.update { it.copy(suggestions = emptyList()) }
        }
    }

    fun applyFilters(selected: Map<String, String>) {
        val plugin = searchPlugin ?: return
        val normalized = normalizeFilters(plugin, selected)
        searchFilterMemory.save(source, currentAccount(), normalized)
        _uiState.update {
            it.copy(
                selectedFilters = normalized,
                visibleFilterGroups = worksVisibleGroups(plugin, normalized),
                visibleFilterRanges = visibleRangesOf(plugin, normalized),
                visibleTagFilterRanges = visibleRangesOf(plugin, normalized),
                usingMemory = false,
            )
        }
        if (base.isEmpty()) return
        worksPage = 0
        emptyPageStreak = 0
        loadWorks(append = false)
        if (_uiState.value.selectedTagName != null) {
            tagWorksPage = 0
            loadTagWorks(append = false)
        }
    }

    fun setSeamless(seamless: Boolean) {
        searchFilterMemory.setLayout(source, seamless)
        _uiState.update { it.copy(seamless = seamless) }
        android.util.Log.d("PikuDiag", "setSeamless source=${source.name} seamless=$seamless")
    }

    fun setRememberFilters(enabled: Boolean) {
        searchFilterMemory.setEnabled(enabled)
        _uiState.update { it.copy(rememberFilters = enabled, usingMemory = false) }
        if (!enabled) {
            val plugin = searchPlugin ?: return
            val defaults = defaultFilters(plugin)
            val normalized = normalizeFilters(plugin, defaults)
            _uiState.update {
                it.copy(
                    selectedFilters = normalized,
                    visibleFilterGroups = worksVisibleGroups(plugin, normalized),
                    visibleFilterRanges = visibleRangesOf(plugin, normalized),
                    visibleTagFilterRanges = visibleRangesOf(plugin, normalized),
                )
            }
        }
        android.util.Log.d("PikuDiag", "setRememberFilters enabled=$enabled")
    }

    fun clearFilterMemory() {
        val plugin = searchPlugin ?: return
        searchFilterMemory.clear(source, currentAccount())
        val defaults = defaultFilters(plugin)
        val normalized = normalizeFilters(plugin, defaults)
        _uiState.update {
            it.copy(
                selectedFilters = normalized,
                visibleFilterGroups = worksVisibleGroups(plugin, normalized),
                visibleFilterRanges = visibleRangesOf(plugin, normalized),
                visibleTagFilterRanges = visibleRangesOf(plugin, normalized),
                usingMemory = false,
            )
        }
        if (base.isEmpty()) return
        worksPage = 0
        emptyPageStreak = 0
        loadWorks(append = false)
        if (_uiState.value.selectedTagName != null) {
            tagWorksPage = 0
            loadTagWorks(append = false)
        }
    }

    /** 点用户的去向：插件声明了就照声明（pixiv 进应用内画师主页），null 走默认用户页 */
    fun userOpen(user: FollowUser): SourceAuthorOpen? = searchPlugin?.userPage(user)

    /**
     * 站内链接识别：跨源解析（host 定源），命中即「打开链接」直达，不走当前源的检索，
     * 也不写搜索历史。与当前源是哪个无关——p 站源下贴 poipiku 链接照样识别。
     */
    fun resolveLink(raw: String): SourceLink? = linkResolver.parse(raw)

    /** 换源面板的可选源与文案：与首页换源面板完全同一套（声明序即展示序） */
    val sourceOptions: List<WorkSource> get() = sourceRegistry.all.sortedBy { it.id.ordinal }.map { it.id }

    /** 版式是内容源的声明而不是检索插件的：没有检索能力的源也要按源定版式 */
    private fun listLayoutFor(source: WorkSource): SourceListLayout =
        sourceRegistry.byId(source)?.listLayout ?: SourceListLayout.Grid

    fun sourceLabelRes(id: WorkSource): Int = sourceRegistry.byId(id).labelRes

    fun setSource(source: WorkSource) {
        savedStateHandle["source"] = source.name
        applySource(source)
    }

    private fun followedOf(state: SearchUiState, userId: Long): Boolean =
        state.followOverrides[userId]
            ?: state.users.firstOrNull { it.userId == userId }?.followed
            ?: state.userIdMatches.firstNotNullOfOrNull { match ->
                (match as? SourceUserMatch.Account)?.user
                    ?.takeIf { it.userId == userId }
                    ?.followed
            }
            ?: false

    fun toggleFollow(userId: Long) {
        val plugin = searchPlugin
        if (plugin != null) {
            toggleFollowPlugin(plugin, userId)
            return
        }
        val state = _uiState.value
        if (userId in state.followPendingIds) return
        val current = followedOf(state, userId)
        val target = !current
        _uiState.update {
            it.copy(
                followPendingIds = it.followPendingIds + userId,
                followOverrides = it.followOverrides + (userId to target),
            )
        }
        viewModelScope.launch {
            val result = detailRepository.updateFollow(userId)
            _uiState.update { s ->
                val stillPending = s.followPendingIds - userId
                when (result) {
                    is FollowResult.Followed -> s.copy(
                        followPendingIds = stillPending,
                        followOverrides = s.followOverrides + (userId to true),
                    )
                    is FollowResult.Unfollowed -> s.copy(
                        followPendingIds = stillPending,
                        followOverrides = s.followOverrides + (userId to false),
                    )
                    is FollowResult.NotLoggedIn -> s.copy(
                        followPendingIds = stillPending,
                        followOverrides = s.followOverrides - userId,
                    )
                    is FollowResult.Failure -> s.copy(
                        followPendingIds = stillPending,
                        followOverrides = s.followOverrides - userId,
                    )
                }
            }
            feedback.show(
                when (result) {
                    is FollowResult.Followed -> R.string.detail_follow_sent
                    is FollowResult.Unfollowed -> R.string.detail_unfollow_sent
                    is FollowResult.NotLoggedIn -> R.string.detail_follow_login_hint
                    is FollowResult.Failure -> R.string.detail_follow_failed
                },
            )
        }
    }

    /** 插件源的关注切换：与 poipiku 路径同一套乐观覆盖与防连点 */
    private fun toggleFollowPlugin(plugin: SourceSearch, userId: Long) {
        val state = _uiState.value
        if (userId in state.followPendingIds) return
        val current = followedOf(state, userId)
        val target = !current
        _uiState.update {
            it.copy(
                followPendingIds = it.followPendingIds + userId,
                followOverrides = it.followOverrides + (userId to target),
            )
        }
        viewModelScope.launch {
            val result = plugin.toggleFollow(userId, target)
            _uiState.update { s ->
                val stillPending = s.followPendingIds - userId
                if (result.isSuccess) {
                    s.copy(
                        followPendingIds = stillPending,
                        followOverrides = s.followOverrides + (userId to target),
                    )
                } else {
                    s.copy(
                        followPendingIds = stillPending,
                        followOverrides = s.followOverrides - userId,
                    )
                }
            }
            feedback.show(
                when {
                    result.isSuccess && target -> R.string.detail_follow_sent
                    result.isSuccess -> R.string.detail_unfollow_sent
                    else -> R.string.detail_follow_failed
                },
            )
        }
    }

    // 站点作者搜索会返回重复条目，而列表以 userId 作 key，重复 key 会让 LazyColumn 直接崩
    private fun loadWorks(append: Boolean) {
        if (base.isEmpty()) return
        val plugin = searchPlugin
        val generation = sourceGeneration
        if (plugin != null) {
            loadWorksViaPlugin(plugin, append)
            return
        }
        val targetPage = if (append) worksPage + 1 else 0
        if (!authRepository.isLoggedIn()) {
            _uiState.update {
                it.copy(
                    worksLoading = false,
                    worksLoadingMore = false,
                    worksErrorRes = null,
                    worksLoadMoreErrorRes = null,
                    worksEndReached = true,
                    worksNeedLogin = true,
                    works = if (append) it.works else emptyList(),
                )
            }
            return
        }
        _uiState.update {
            if (append) it.copy(worksLoadingMore = true, worksLoadMoreErrorRes = null)
            else it.copy(worksLoading = true, worksErrorRes = null, worksLoadMoreErrorRes = null, worksNeedLogin = false)
        }
        viewModelScope.launch {
            loadKeywordFeedUseCase(base, targetPage)
                .onSuccess { list ->
                    if (generation != sourceGeneration) return@onSuccess
                    worksPage = targetPage
                    _uiState.update { state ->
                        val merged = if (append) mergePage(state.works, list) { w -> w.key } else list
                        state.copy(
                            worksLoading = false,
                            worksLoadingMore = false,
                            worksLoadMoreErrorRes = null,
                            works = merged,
                            // 站点把相邻页返回成同一批（分页飘）时合并后没有新增：视作到底，别再续页
                            worksEndReached = list.isEmpty() || (append && merged.size == state.works.size),
                        )
                    }
                }
                .onFailure { error ->
                    if (generation != sourceGeneration) return@onFailure
                    android.util.Log.d(
                        "PikuDiag",
                        "search works load fail keyword=$base append=$append page=$targetPage " +
                            "error=${error::class.simpleName}: ${error.message}",
                        error,
                    )
                    _uiState.update {
                        if (append) {
                            it.copy(
                                worksLoading = false,
                                worksLoadingMore = false,
                                worksLoadMoreErrorRes = (error as? AppError)?.toFeedErrorRes(),
                            )
                        } else {
                            it.copy(
                                worksLoading = false,
                                worksLoadingMore = false,
                                worksErrorRes = (error as? AppError)?.toFeedErrorRes(),
                            )
                        }
                    }
                }
        }
    }

    private fun loadWorksViaPlugin(plugin: SourceSearch, append: Boolean) {
        val generation = sourceGeneration
        val targetPage = if (append) worksPage + 1 else 0
        _uiState.update {
            if (append) it.copy(worksLoadingMore = true, worksLoadMoreErrorRes = null)
            else it.copy(worksLoading = true, worksErrorRes = null, worksLoadMoreErrorRes = null, worksNeedLogin = false)
        }
        viewModelScope.launch {
            // 小说档走专用接口：type 维度是筛选不是 tab，结果也换小说卡片
            val filters = _uiState.value.selectedFilters
            val searchNovel = plugin.filterGroups.any { it.id == SourceSearch.FILTER_KIND } &&
                filters[SourceSearch.FILTER_KIND] == SourceSearch.KIND_NOVEL
            android.util.Log.d(
                "PikuDiag",
                "search request source=${plugin.sourceId} keyword=$base page=$targetPage novel=$searchNovel " +
                    "filters=$filters usingMemory=${_uiState.value.usingMemory}",
            )
            val request = if (searchNovel) {
                plugin.searchNovels(base, filters, targetPage)
            } else {
                plugin.searchWorks(base, filters, targetPage)
            }
            request.onSuccess { page ->
                    if (generation != sourceGeneration) return@onSuccess
                    worksPage = targetPage
                    _uiState.update { state ->
                        val merged = if (append) mergePage(state.works, page.items) { w -> w.key } else page.items
                        // 客户端按插画/漫画筛过的一页可能变短甚至为空，到底只认站点给的 hasNext
                        val endReached = page.hasNext?.let { !it } ?: page.items.isEmpty()
                        state.copy(
                            worksLoading = false,
                            worksLoadingMore = false,
                            worksLoadMoreErrorRes = null,
                            works = merged,
                            worksEndReached = endReached ||
                                (append && merged.size == state.works.size && page.hasNext != true),
                        )
                    }
                    // 整页被筛空时列表没有可滚的内容，不自动续页就成了假空态
                    if (page.items.isEmpty() && page.hasNext == true && emptyPageStreak < EMPTY_PAGE_RETRY_LIMIT) {
                        emptyPageStreak++
                        loadWorks(append = true)
                    } else if (page.items.isNotEmpty()) {
                        emptyPageStreak = 0
                    }
                }
                .onFailure { error ->
                    if (generation != sourceGeneration) return@onFailure
                    android.util.Log.d(
                        "PikuDiag",
                        "pixiv search works fail keyword=$base filters=${_uiState.value.selectedFilters} " +
                            "append=$append page=$targetPage error=${error::class.simpleName}: ${error.message}",
                        error,
                    )
                    // 会话失效/未登录撞上登录独占的档（如小说）：整页换登录引导，别给解析失败
                    val needLogin = error is AppError.LoginRequired
                    _uiState.update {
                        if (append) {
                            it.copy(
                                worksLoading = false,
                                worksLoadingMore = false,
                                worksLoadMoreErrorRes = if (needLogin) null else (error as? AppError)?.toFeedErrorRes(),
                                worksNeedLogin = needLogin,
                            )
                        } else {
                            it.copy(
                                worksLoading = false,
                                worksLoadingMore = false,
                                worksErrorRes = if (needLogin) null else (error as? AppError)?.toFeedErrorRes(),
                                worksNeedLogin = needLogin,
                            )
                        }
                    }
                }
        }
    }

    private fun startUserIdLookup(generation: Int) {
        userIdLookupJob?.cancel()
        val resolver = sourceUserResolverRegistry.bySourceOrNull(source)
        if (base.isEmpty() || resolver == null || !resolver.matches(base)) {
            _uiState.update { it.copy(userIdMatches = emptyList(), userIdMatchesLoading = false) }
            return
        }
        _uiState.update { it.copy(userIdMatches = emptyList(), userIdMatchesLoading = true) }
        userIdLookupJob = viewModelScope.launch {
            val match = resolver.lookup(base)
            if (generation != sourceGeneration) return@launch
            _uiState.update {
                it.copy(
                    userIdMatches = listOfNotNull(match),
                    userIdMatchesLoading = false,
                )
            }
        }
    }

    private fun loadUsers(append: Boolean) {
        if (base.isEmpty()) return
        val generation = sourceGeneration
        if (!append && _uiState.value.tab == SearchTab.USERS) {
            startUserIdLookup(generation)
        }
        val plugin = searchPlugin
        if (plugin != null) {
            if (plugin.supportsUsers) {
                loadUsersViaPlugin(plugin, append)
            } else {
                _uiState.update {
                    it.copy(
                        usersLoading = false,
                        usersEndReached = true,
                        users = if (append) it.users else emptyList(),
                        usersUnsupported = true,
                    )
                }
            }
            return
        }
        val targetPage = if (append) usersPage + 1 else 0
        if (!authRepository.isLoggedIn()) {
            _uiState.update {
                it.copy(
                    usersLoading = false,
                    usersLoadingMore = false,
                    usersErrorRes = null,
                    usersLoadMoreErrorRes = null,
                    usersEndReached = true,
                    usersNeedLogin = true,
                    users = if (append) it.users else emptyList(),
                )
            }
            return
        }
        _uiState.update {
            if (append) it.copy(usersLoadingMore = true, usersLoadMoreErrorRes = null)
            else it.copy(usersLoading = true, usersErrorRes = null, usersLoadMoreErrorRes = null, usersNeedLogin = false)
        }
        viewModelScope.launch {
            loadUserSearchUseCase(base, targetPage)
                .onSuccess { list ->
                    if (generation != sourceGeneration) return@onSuccess
                    usersPage = targetPage
                    _uiState.update {
                        val merged = if (append) mergePage(it.users, list) { u -> u.userId }
                            else list.distinctBy { u -> u.userId }
                        it.copy(
                            usersLoading = false,
                            usersLoadingMore = false,
                            usersLoadMoreErrorRes = null,
                            users = merged,
                            usersEndReached = list.isEmpty() || (append && merged.size == it.users.size),
                        )
                    }
                }
                .onFailure { error ->
                    if (generation != sourceGeneration) return@onFailure
                    android.util.Log.d(
                        "PikuDiag",
                        "search users load fail keyword=$base append=$append page=$targetPage " +
                            "error=${error::class.simpleName}: ${error.message}",
                        error,
                    )
                    _uiState.update {
                        if (append) {
                            it.copy(
                                usersLoading = false,
                                usersLoadingMore = false,
                                usersLoadMoreErrorRes = (error as? AppError)?.toFeedErrorRes(),
                            )
                        } else {
                            it.copy(
                                usersLoading = false,
                                usersLoadingMore = false,
                                usersErrorRes = (error as? AppError)?.toFeedErrorRes(),
                            )
                        }
                    }
                }
        }
    }

    private fun loadUsersViaPlugin(plugin: SourceSearch, append: Boolean) {
        val generation = sourceGeneration
        val targetPage = if (append) usersPage + 1 else 0
        if (!isLoggedInForSearch()) {
            _uiState.update {
                it.copy(
                    usersLoading = false,
                    usersLoadingMore = false,
                    usersErrorRes = null,
                    usersLoadMoreErrorRes = null,
                    usersEndReached = true,
                    usersNeedLogin = true,
                    users = if (append) it.users else emptyList(),
                )
            }
            return
        }
        _uiState.update {
            if (append) it.copy(usersLoadingMore = true, usersLoadMoreErrorRes = null)
            else it.copy(usersLoading = true, usersErrorRes = null, usersLoadMoreErrorRes = null, usersNeedLogin = false)
        }
        viewModelScope.launch {
            plugin.searchUsers(base, targetPage)
                .onSuccess { list ->
                    if (generation != sourceGeneration) return@onSuccess
                    usersPage = targetPage
                    _uiState.update {
                        val merged = if (append) mergePage(it.users, list) { u -> u.userId }
                            else list.distinctBy { u -> u.userId }
                        it.copy(
                            usersLoading = false,
                            usersLoadingMore = false,
                            usersLoadMoreErrorRes = null,
                            users = merged,
                            usersEndReached = list.isEmpty() || (append && merged.size == it.users.size),
                        )
                    }
                }
                .onFailure { error ->
                    if (generation != sourceGeneration) return@onFailure
                    android.util.Log.d(
                        "PikuDiag",
                        "pixiv search users fail keyword=$base append=$append page=$targetPage " +
                            "error=${error::class.simpleName}: ${error.message}",
                        error,
                    )
                    _uiState.update {
                        if (append) {
                            it.copy(
                                usersLoading = false,
                                usersLoadingMore = false,
                                usersLoadMoreErrorRes = (error as? AppError)?.toFeedErrorRes(),
                            )
                        } else {
                            it.copy(
                                usersLoading = false,
                                usersLoadingMore = false,
                                usersErrorRes = (error as? AppError)?.toFeedErrorRes(),
                            )
                        }
                    }
                }
        }
    }

    private fun loadTagsByMode(append: Boolean) {
        if (_uiState.value.selectedTagName != null) loadTagWorks(append) else loadTagSuggestions(append)
    }

    private fun loadTagSuggestions(append: Boolean) {
        if (base.isEmpty()) return
        val plugin = searchPlugin
        val generation = sourceGeneration
        if (plugin != null) {
            loadTagSuggestionsViaPlugin(plugin)
            return
        }
        val targetPage = if (append) tagSuggestionsPage + 1 else 0
        if (!authRepository.isLoggedIn()) {
            _uiState.update {
                it.copy(
                    tagSuggestionsLoading = false,
                    tagSuggestionsLoadingMore = false,
                    tagSuggestionsErrorRes = null,
                    tagSuggestionsLoadMoreErrorRes = null,
                    tagSuggestionsEndReached = true,
                    tagNeedLogin = true,
                    tagSuggestions = if (append) it.tagSuggestions else emptyList(),
                )
            }
            return
        }
        _uiState.update {
            if (append) it.copy(tagSuggestionsLoadingMore = true, tagSuggestionsLoadMoreErrorRes = null)
            else it.copy(
                tagSuggestionsLoading = true,
                tagSuggestionsErrorRes = null,
                tagSuggestionsLoadMoreErrorRes = null,
                tagNeedLogin = false,
            )
        }
        viewModelScope.launch {
            loadTagSuggestionsUseCase(base, targetPage)
                .onSuccess { list ->
                    if (generation != sourceGeneration) return@onSuccess
                    tagSuggestionsPage = targetPage
                    _uiState.update { state ->
                        val merged = if (append) mergePage(state.tagSuggestions, list) { c -> c.name } else list
                        state.copy(
                            tagSuggestionsLoading = false,
                            tagSuggestionsLoadingMore = false,
                            tagSuggestionsLoadMoreErrorRes = null,
                            tagSuggestions = merged,
                            // 站点把相邻页返回成同一批（分页飘）时合并后没有新增：视作到底，别再续页
                            tagSuggestionsEndReached = list.isEmpty() || (append && merged.size == state.tagSuggestions.size),
                        )
                    }
                    tagFallbackTarget(base, list, append)?.let(::selectTagCard)
                }
                .onFailure { error ->
                    if (generation != sourceGeneration) return@onFailure
                    android.util.Log.d(
                        "PikuDiag",
                        "search tags load fail keyword=$base append=$append page=$targetPage " +
                            "error=${error::class.simpleName}: ${error.message}",
                        error,
                    )
                    _uiState.update {
                        if (append) {
                            it.copy(
                                tagSuggestionsLoading = false,
                                tagSuggestionsLoadingMore = false,
                                tagSuggestionsLoadMoreErrorRes = (error as? AppError)?.toFeedErrorRes(),
                            )
                        } else {
                            it.copy(
                                tagSuggestionsLoading = false,
                                tagSuggestionsLoadingMore = false,
                                tagSuggestionsErrorRes = (error as? AppError)?.toFeedErrorRes(),
                            )
                        }
                    }
                }
        }
    }

    /** 插件源的标签建议：suggestTags（联想名单 + 人气预览代表图），一次取完即到底（无翻页） */
    private fun loadTagSuggestionsViaPlugin(plugin: SourceSearch) {
        val generation = sourceGeneration
        if (!isLoggedInForSearch()) {
            _uiState.update {
                it.copy(
                    tagSuggestionsLoading = false,
                    tagSuggestionsLoadingMore = false,
                    tagSuggestionsErrorRes = null,
                    tagSuggestionsLoadMoreErrorRes = null,
                    tagSuggestionsEndReached = true,
                    tagNeedLogin = true,
                    tagSuggestions = emptyList(),
                )
            }
            return
        }
        _uiState.update {
            it.copy(
                tagSuggestionsLoading = true,
                tagSuggestionsErrorRes = null,
                tagSuggestionsLoadMoreErrorRes = null,
                tagNeedLogin = false,
            )
        }
        viewModelScope.launch {
            plugin.suggestTags(base)
                .onSuccess { list ->
                    if (generation != sourceGeneration) return@onSuccess
                    val cards = list.map { s -> TagCard(name = s.name, thumbnailUrl = s.thumbnailUrl, count = s.count) }
                    _uiState.update {
                        it.copy(
                            tagSuggestionsLoading = false,
                            tagSuggestions = cards,
                            tagSuggestionsEndReached = true,
                        )
                    }
                    tagFallbackTarget(base, cards, append = false)?.let(::selectTagCard)
                }
                .onFailure { error ->
                    if (generation != sourceGeneration) return@onFailure
                    _uiState.update {
                        it.copy(
                            tagSuggestionsLoading = false,
                            tagSuggestionsErrorRes = (error as? AppError)?.toFeedErrorRes(),
                        )
                    }
                }
        }
    }

    private fun loadTagWorks(append: Boolean) {
        val tag = _uiState.value.selectedTagName ?: return
        val plugin = searchPlugin
        val generation = sourceGeneration
        if (plugin != null) {
            loadTagWorksViaPlugin(plugin, tag, append)
            return
        }
        val targetPage = if (append) tagWorksPage + 1 else 0
        // 精确标签的作品列表（SearchIllustByTagPcV）匿名可用——网页端与标签页都一样，
        // 所以这里不设登录门；需要登录的是标签建议（SearchTagByKeywordPcV）。
        // 登录态同时决定 tagNeedLogin（未登录 = 建议不可用，UI 隐藏"返回标签建议"），
        // 所以每次全量加载都按当前登录态刷新它，登录成功后不会残留匿名时的标记
        _uiState.update {
            if (append) it.copy(tagWorksLoadingMore = true, tagWorksLoadMoreErrorRes = null)
            else it.copy(
                tagWorksLoading = true,
                tagWorksErrorRes = null,
                tagWorksLoadMoreErrorRes = null,
                tagNeedLogin = !authRepository.isLoggedIn(),
            )
        }
        viewModelScope.launch {
            loadTagFeedUseCase(tag, targetPage)
                .onSuccess { list ->
                    if (generation != sourceGeneration || _uiState.value.selectedTagName != tag) return@onSuccess
                    tagWorksPage = targetPage
                    _uiState.update { state ->
                        val merged = if (append) mergePage(state.tagWorks, list) { w -> w.key } else list
                        state.copy(
                            tagWorksLoading = false,
                            tagWorksLoadingMore = false,
                            tagWorksLoadMoreErrorRes = null,
                            tagWorks = merged,
                            // 站点把相邻页返回成同一批（分页飘）时合并后没有新增：视作到底，别再续页
                            tagWorksEndReached = list.isEmpty() || (append && merged.size == state.tagWorks.size),
                        )
                    }
                }
                .onFailure { error ->
                    if (generation != sourceGeneration || _uiState.value.selectedTagName != tag) return@onFailure
                    android.util.Log.d(
                        "PikuDiag",
                        "search tag works load fail tag=$tag append=$append page=$targetPage " +
                            "error=${error::class.simpleName}: ${error.message}",
                        error,
                    )
                    _uiState.update {
                        if (append) {
                            it.copy(
                                tagWorksLoading = false,
                                tagWorksLoadingMore = false,
                                tagWorksLoadMoreErrorRes = (error as? AppError)?.toFeedErrorRes(),
                            )
                        } else {
                            it.copy(
                                tagWorksLoading = false,
                                tagWorksLoadingMore = false,
                                tagWorksErrorRes = (error as? AppError)?.toFeedErrorRes(),
                            )
                        }
                    }
                }
        }
    }

    /** 插件源的标签作品：按完全一致检索该标签，其余筛选照常生效 */
    private fun loadTagWorksViaPlugin(plugin: SourceSearch, tag: String, append: Boolean) {
        val generation = sourceGeneration
        val targetPage = if (append) tagWorksPage + 1 else 0
        _uiState.update {
            if (append) it.copy(tagWorksLoadingMore = true, tagWorksLoadMoreErrorRes = null)
            else it.copy(
                tagWorksLoading = true,
                tagWorksErrorRes = null,
                tagWorksLoadMoreErrorRes = null,
                tagNeedLogin = false,
            )
        }
        viewModelScope.launch {
            plugin.searchTagWorks(tag, _uiState.value.selectedFilters, targetPage)
                .onSuccess { page ->
                    if (generation != sourceGeneration || _uiState.value.selectedTagName != tag) return@onSuccess
                    tagWorksPage = targetPage
                    _uiState.update { state ->
                        val merged = if (append) mergePage(state.tagWorks, page.items) { w -> w.key } else page.items
                        state.copy(
                            tagWorksLoading = false,
                            tagWorksLoadingMore = false,
                            tagWorksLoadMoreErrorRes = null,
                            tagWorks = merged,
                            // 站点把相邻页返回成同一批（分页飘）时合并后没有新增：视作到底，别再续页
                            tagWorksEndReached = page.items.isEmpty() || (append && merged.size == state.tagWorks.size),
                        )
                    }
                }
                .onFailure { error ->
                    if (generation != sourceGeneration || _uiState.value.selectedTagName != tag) return@onFailure
                    android.util.Log.d(
                        "PikuDiag",
                        "pixiv search tag works fail tag=$tag append=$append page=$targetPage " +
                            "error=${error::class.simpleName}: ${error.message}",
                        error,
                    )
                    _uiState.update {
                        if (append) {
                            it.copy(
                                tagWorksLoading = false,
                                tagWorksLoadingMore = false,
                                tagWorksLoadMoreErrorRes = (error as? AppError)?.toFeedErrorRes(),
                            )
                        } else {
                            it.copy(
                                tagWorksLoading = false,
                                tagWorksLoadingMore = false,
                                tagWorksErrorRes = (error as? AppError)?.toFeedErrorRes(),
                            )
                        }
                    }
                }
        }
    }
}

/**
 * 标签建议为空时是否改按精确标签直接出作品（返回要用的标签名，null = 仍停在建议模式）。
 * pixiv 的联想接口对 ≥11 字符的输入一律返回空，长标签（如"角色(作品)"形态）必踩，
 * 建议模式下没有别的出口，只能把输入词当确定的标签。
 */
internal fun tagFallbackTarget(word: String, suggestions: List<TagCard>, append: Boolean): String? =
    word.takeIf { !append && suggestions.isEmpty() && it.isNotBlank() }

/** 热门标签 → 待机态图墙条目；缺封面的标签也进墙（格子画中性占位），不替用户筛掉任何一个 */
internal fun PopularTag.toTrendingTag(): SourceTrendingTag =
    SourceTrendingTag(name = name, thumbnailUrl = thumbnailUrl.orEmpty())

/** 自动续页上限：连续这么多页都被筛空就停，避免深页码下无限空转 */
private const val EMPTY_PAGE_RETRY_LIMIT = 6
