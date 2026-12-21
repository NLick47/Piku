package com.piku.client.core.ui.feature.search


import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.piku.client.R
import com.piku.client.core.model.FollowUser
import com.piku.client.core.model.WorkSource
import com.piku.client.core.model.Work
import com.piku.client.core.source.SourceAuthorOpen
import com.piku.client.core.source.SourceListLayout
import com.piku.client.core.source.SourceLink
import com.piku.client.core.source.SourceUserMatch
import com.piku.client.core.ui.common.FeedbackHost
import com.piku.client.core.ui.common.PikuBackButton
import com.piku.client.core.ui.sheets.HomeSourceSheet
import com.piku.client.core.ui.theme.GlassHeaderTintDark
import com.piku.client.core.ui.theme.GlassBarBgDark
import com.piku.client.core.ui.theme.GlassBarBgLight
import com.piku.client.core.ui.theme.GlassHeaderTintLight
import com.piku.client.core.ui.theme.SoftBorderDark
import com.piku.client.core.ui.theme.SoftBorderLight
import com.piku.client.core.ui.theme.HomeBgBottomDark
import com.piku.client.core.ui.theme.HomeBgBottomLight
import com.piku.client.core.ui.theme.HomeBgTopDark
import com.piku.client.core.ui.theme.HomeBgTopLight
import com.piku.client.core.ui.theme.LocalDarkTheme
import com.piku.client.core.ui.theme.LoginTextFaintLight
import com.piku.client.core.ui.theme.LoginTextSecondaryDark
import com.piku.client.core.ui.theme.PikuColors
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private const val MAX_KEYWORD_LENGTH = 200

/** 待机态自动聚焦延迟，避免键盘与页面转场动画互相挤压 */
private const val FOCUS_DELAY_MS = 300L

/** 搜索页：关键词输入 → 作品 / 用户 / 标签 三个 tab 的统一结果页 */
@Composable
fun SearchScreen(
    onBack: () -> Unit,
    onSearch: (String, WorkSource) -> Unit,
    /** 打开一个精确标签的作品列表，另起一页并带上标签名 */
    onOpenTag: (String, WorkSource) -> Unit,
    onWorkClick: (Work) -> Unit,
    onUserClick: (WorkSource, FollowUser) -> Unit,
    onNamedUserClick: (SourceUserMatch.NamedUser) -> Unit,
    onOpenLink: (SourceLink) -> Unit,
    onOpenExternal: (String) -> Unit,
    onLoginClick: (WorkSource) -> Unit,
    onManageTags: (WorkSource) -> Unit,
    dark: Boolean = LocalDarkTheme.current,
) {
    val viewModel: SearchViewModel = hiltViewModel()
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val isTablet = LocalConfiguration.current.screenWidthDp >= 600
    val snackbarHostState = remember { SnackbarHostState() }
    val keyboardController = LocalSoftwareKeyboardController.current
    var query by rememberSaveable { mutableStateOf(state.keyword) }
    val focusRequester = remember { FocusRequester() }
    var inputFocused by remember { mutableStateOf(false) }
    var showFilterSheet by rememberSaveable { mutableStateOf(false) }
    var showSourceSheet by rememberSaveable { mutableStateOf(false) }

    // 去除 #/@ 前缀后的真实搜索词（# 可叠加，如站点分类标签 "##東方"）；空串表示待机态
    val searchTerm = state.keyword.trimStart('#').removePrefix("@").trim()
    val hasQuery = searchTerm.isNotEmpty()

    val tagWorksMode = hasQuery && state.tab == SearchTab.TAGS && state.selectedTagName != null

    // 实时识别站内链接（跨源解析，host 定源）：命中后操作按钮切换为"打开链接"，
    // 提交时直接跳转不写历史；与当前源无关，p 站源下贴 poipiku 链接照样识别
    val link = remember(query) { viewModel.resolveLink(query) }

    // 一键译搜：中日互译——纯汉字→日语，含假名→中文；@ 用户搜索与链接不出现
    val scope = rememberCoroutineScope()
    var jaTranslateJob by remember { mutableStateOf<Job?>(null) }
    var jaTranslating by remember { mutableStateOf(false) }
    var jaFailed by remember { mutableStateOf(false) }
    val jaDirection = remember(query) { translateDirection(query) }

    // 联想层：聚焦 + 有输入 + 有联想结果时浮出；链接输入不联想
    val showSuggestions = inputFocused && link == null &&
        query.trim().isNotEmpty() && state.suggestions.isNotEmpty()

    // 用户行去向按插件声明分流（出站 / 应用内作者页），未声明走默认用户页
    val handleUserClick: (FollowUser) -> Unit = { user ->
        when (val open = viewModel.userOpen(user)) {
            is SourceAuthorOpen.External -> onOpenExternal(open.url)
            SourceAuthorOpen.NativeDetail, SourceAuthorOpen.NativeProfile, null ->
                onUserClick(state.source, user)
        }
    }

    // 三个 tab 的登录引导共用：点击瞬间按当前源上抛，路由由导航层按该源登录插件解析
    val handleLoginClick: () -> Unit = { onLoginClick(state.source) }

    LaunchedEffect(Unit) {
        if (!hasQuery) {
            delay(FOCUS_DELAY_MS)
            focusRequester.requestFocus()
        }
    }


    FeedbackHost(channel = viewModel.feedback, snackbarHostState = snackbarHostState)

    fun doSubmit(raw: String) {
        val keyword = raw.trim()
        if (keyword.isEmpty()) return
        keyboardController?.hide()
        viewModel.clearSuggestions()
        val target = viewModel.resolveLink(keyword)
        if (target != null) {
            // 链接直达：导航到作品/作者页，不写入搜索历史
            onOpenLink(target)
            return
        }
        viewModel.record(keyword)
        onSearch(keyword.take(MAX_KEYWORD_LENGTH), state.source)
    }

    fun submit(raw: String) {
        jaTranslateJob?.cancel()
        jaTranslating = false
        doSubmit(raw)
    }

    fun translateAndSearch() {
        if (jaTranslating) return
        val text = query
        val toJa = jaDirection != TranslateDirection.TO_ZH
        jaTranslateJob = scope.launch {
            jaTranslating = true
            jaFailed = false
            val translated = viewModel.translateKeyword(text, toJa)
            jaTranslating = false
            if (translated == null) {
                jaFailed = true
            } else if (translated == state.keyword) {
                // 译文就是当前已搜索词（同形词透传/缓存重复）：结果已在屏上，收键盘即可
                keyboardController?.hide()
            } else {
                doSubmit(translated)
            }
        }
    }

    // 联想条目的去向：标签源点按直接看该标签的作品，其余源仍当关键词检索
    val handleEntryClick: (String) -> Unit = { name ->
        if (state.tagEntries) viewModel.openTag(name) else submit(name)
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    if (dark) listOf(HomeBgTopDark, HomeBgBottomDark)
                    else listOf(HomeBgTopLight, HomeBgBottomLight),
                ),
            ),
    ) {
        Column(Modifier.fillMaxSize()) {
            SearchTopBar(
                query = query,
                onQueryChange = { value ->
                    jaTranslateJob?.cancel()
                    jaTranslating = false
                    jaFailed = false
                    query = value
                    viewModel.onQueryInput(value)
                },
                onSubmit = { submit(query) },
                isLink = link != null,
                onBack = onBack,
                focusRequester = focusRequester,
                dark = dark,
                translateDirection = jaDirection,
                translateBusy = jaTranslating,
                translateFailed = jaFailed,
                onTranslateClick = { translateAndSearch() },
                onFocusedChanged = { inputFocused = it },
            )
            Box(Modifier.weight(1f)) {
                if (!hasQuery) {
                    // 热门条目的去向：标签源另起一页带标签名过去，待机态没有 tab 行不能就地切
                    val handleTrendingClick: (String) -> Unit = when {
                        state.tagEntries -> ({ tag -> onOpenTag(tag, state.source) })
                        state.pluginActive -> ({ tag -> submit(tag) })
                        else -> ({ tag -> submit("#$tag") })
                    }
                    IdleContent(
                        history = state.history,
                        customTags = state.customTags,
                        trending = state.trending,
                        trendingLoading = state.trendingLoading,
                        hintRes = state.idleHintRes,
                        listLayout = state.listLayout,
                        onSelect = { submit(it) },
                        onSelectCustomTag = { submit("#$it") },
                        onSelectTrending = handleTrendingClick,
                        onManageTags = { onManageTags(state.source) },
                        onRemoveHistory = viewModel::removeHistory,
                        onClearHistory = viewModel::clearHistory,
                        dark = dark,
                    )
                } else {
                    Column(Modifier.fillMaxSize()) {
                        SearchTabRow(
                            selected = state.tab,
                            onSelect = viewModel::selectTab,
                        )
                        // 换源是整页动作：源 chip 三个 tab 常驻居首；筛选摘要只在作品 tab
                        // 且插件声明了条件时出现（面板与摘要行都只看可见组，小说档下期间/对象组退场）。
                        // 标签作品模式不渲染筛选行：筛选入口挂在标签头行尾（TagFilterEntryChip，
                        // 角标=非默认条件数），点开的面板按模式取标签档可见组；poipiku 等无声明的源没有入口
                        val hasFilterSpec = state.visibleFilterGroups.isNotEmpty() ||
                            state.filterToggles.isNotEmpty() || state.visibleFilterRanges.isNotEmpty()
                        val tagHasFilters = state.pluginActive &&
                            (state.visibleTagFilterGroups.isNotEmpty() || state.filterToggles.isNotEmpty() ||
                                state.visibleTagFilterRanges.isNotEmpty())
                        val sourceLabel = stringResource(viewModel.sourceLabelRes(state.source))
                        if (!tagWorksMode) {
                            SearchFilterBar(
                                sourceLabel = sourceLabel,
                                showFilters = state.tab == SearchTab.WORKS && state.pluginActive && hasFilterSpec,
                                groups = state.visibleFilterGroups,
                                toggles = state.filterToggles,
                                ranges = state.visibleFilterRanges,
                                selected = state.selectedFilters,
                                onSourceClick = { showSourceSheet = true },
                                onResetGroup = { groupId ->
                                    val defaultId = state.visibleFilterGroups
                                        .firstOrNull { it.id == groupId }
                                        ?.options?.firstOrNull { it.default }?.id
                                        ?: state.visibleFilterRanges.firstOrNull { it.id == groupId }
                                            ?.presets?.firstOrNull()?.value
                                    if (defaultId != null) {
                                        viewModel.applyFilters(state.selectedFilters + (groupId to defaultId))
                                    }
                                },
                                onResetToggle = { toggleId ->
                                    viewModel.applyFilters(state.selectedFilters - toggleId)
                                },
                                onOpenSheet = { showFilterSheet = true },
                                layoutToggle = if (state.proportional && state.listLayout != SourceListLayout.List) {
                                    {
                                        LayoutToggleChip(
                                            seamless = state.seamless,
                                            onClick = { viewModel.setSeamless(!state.seamless) },
                                        )
                                    }
                                } else null,
                            )
                        }
                        when (state.tab) {
                            SearchTab.WORKS -> WorksTabContent(
                                state = state,
                                isTablet = isTablet,
                                onLoginClick = handleLoginClick,
                                onRetry = viewModel::retryWorks,
                                onLoadMore = viewModel::loadMoreWorks,
                                onRetryLoadMore = viewModel::retryLoadMoreWorks,
                                onToggleFavorite = viewModel::toggleFavorite,
                                onWorkClick = onWorkClick,
                                dark = dark,
                            )
                            SearchTab.USERS -> UsersTabContent(
                                state = state,
                                dark = dark,
                                onLoginClick = handleLoginClick,
                                onRetry = viewModel::retryUsers,
                                onLoadMore = viewModel::loadMoreUsers,
                                onRetryLoadMore = viewModel::retryLoadMoreUsers,
                                onUserClick = handleUserClick,
                                onNamedUserClick = onNamedUserClick,
                                onToggleFollow = viewModel::toggleFollow,
                            )
                            SearchTab.TAGS -> TagsTabContent(
                                state = state,
                                isTablet = isTablet,
                                sourceLabel = sourceLabel,
                                filterEntry = if (tagHasFilters) {
                                    {
                                        TagFilterEntryChip(
                                            groups = state.visibleTagFilterGroups,
                                            toggles = state.filterToggles,
                                            ranges = state.visibleTagFilterRanges,
                                            selected = state.selectedFilters,
                                            onOpen = { showFilterSheet = true },
                                        )
                                    }
                                } else null,
                                onSourceClick = { showSourceSheet = true },
                                onLoginClick = handleLoginClick,
                                onRetry = viewModel::retryTags,
                                onLoadMore = viewModel::loadMoreTags,
                                onRetryLoadMore = viewModel::retryLoadMoreTags,
                                onToggleFavorite = viewModel::toggleFavorite,
                                onTagClick = viewModel::selectTagCard,
                                onBackToSuggestions = viewModel::backToTagSuggestions,
                                onWorkClick = onWorkClick,
                                dark = dark,
                            )
                        }
                    }
                }
                if (showSuggestions) {
                    SuggestionScrim(onDismiss = { viewModel.clearSuggestions() })
                    SuggestionPanel(
                        query = query.trim(),
                        suggestions = state.suggestions,
                        onSelect = handleEntryClick,
                        onDirectSearch = { submit(query) },
                        dark = dark,
                    )
                }
            }
        }
        if (showFilterSheet) {
            // 标签作品模式开的是标签档面板：可见组与筛选行一致（pixiv 藏类型/对象组）
            SearchFilterSheet(
                groups = if (tagWorksMode) state.visibleTagFilterGroups else state.visibleFilterGroups,
                toggles = state.filterToggles,
                ranges = if (tagWorksMode) state.visibleTagFilterRanges else state.visibleFilterRanges,
                selected = state.selectedFilters,
                usingMemory = state.usingMemory,
                rememberFilters = state.rememberFilters,
                onRememberFiltersChange = { viewModel.setRememberFilters(it) },
                onApply = { selected ->
                    viewModel.applyFilters(selected)
                    showFilterSheet = false
                },
                onClearMemory = {
                    viewModel.clearFilterMemory()
                    showFilterSheet = false
                },
                onDismiss = { showFilterSheet = false },
                dark = dark,
            )
        }
        if (showSourceSheet) {
            HomeSourceSheet(
                selected = state.source,
                options = viewModel.sourceOptions,
                labelRes = viewModel::sourceLabelRes,
                onSelect = { source ->
                    viewModel.setSource(source)
                    showSourceSheet = false
                },
                onDismiss = { showSourceSheet = false },
                dark = dark,
            )
        }
        SnackbarHost(
            hostState = snackbarHostState,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(16.dp),
        )
    }
}

@Composable
private fun SearchTopBar(
    query: String,
    onQueryChange: (String) -> Unit,
    onSubmit: () -> Unit,
    isLink: Boolean,
    onBack: () -> Unit,
    focusRequester: FocusRequester,
    dark: Boolean,
    translateDirection: TranslateDirection?,
    translateBusy: Boolean,
    translateFailed: Boolean,
    onTranslateClick: () -> Unit,
    onFocusedChanged: (Boolean) -> Unit = {},
) {
    val primary = PikuColors.textPrimary
    val secondary = PikuColors.textSecondary

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .statusBarsPadding()
            .background(if (dark) GlassHeaderTintDark else GlassHeaderTintLight)
            .padding(start = 4.dp, end = 16.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        PikuBackButton(
            onClick = onBack,
            dark = dark,
            contentDescription = stringResource(R.string.back),
        )
        Row(
            modifier = Modifier
                .weight(1f)
                .clip(RoundedCornerShape(50))
                .background(if (dark) GlassBarBgDark else GlassBarBgLight)
                .border(
                    BorderStroke(
                        0.5.dp,
                        if (dark) SoftBorderDark else SoftBorderLight,
                    ),
                    RoundedCornerShape(50),
                )
                .height(42.dp)
                .padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                imageVector = Icons.Filled.Search,
                contentDescription = null,
                tint = secondary,
                modifier = Modifier.size(16.dp),
            )
            Spacer(Modifier.width(6.dp))
            Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                if (query.isEmpty()) {
                    Text(
                        text = stringResource(R.string.search_placeholder),
                        color = if (dark) LoginTextSecondaryDark else LoginTextFaintLight,
                        fontSize = 14.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                BasicTextField(
                    value = query,
                    onValueChange = onQueryChange,
                    singleLine = true,
                    textStyle = TextStyle(fontSize = 15.sp, color = primary),
                    cursorBrush = SolidColor(PikuColors.accent),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = { onSubmit() }),
                    modifier = Modifier
                        .fillMaxWidth()
                        .focusRequester(focusRequester)
                        .onFocusChanged { onFocusedChanged(it.isFocused) },
                )
            }
            if (translateDirection != null) {
                val chipTint = if (translateFailed) PikuColors.error else PikuColors.accent
                val chipDesc = stringResource(
                    if (translateDirection == TranslateDirection.TO_JA) {
                        R.string.search_translate_ja
                    } else {
                        R.string.search_translate_zh
                    },
                )
                Box(
                    modifier = Modifier
                        .size(28.dp)
                        .clip(CircleShape)
                        .background(chipTint.copy(alpha = if (dark) 0.16f else 0.10f))
                        .clickable(enabled = !translateBusy, onClick = onTranslateClick)
                        .semantics { contentDescription = chipDesc },
                    contentAlignment = Alignment.Center,
                ) {
                    if (translateBusy) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(11.dp),
                            strokeWidth = 1.4.dp,
                            color = chipTint,
                        )
                    } else {
                        Text(
                            text = "译",
                            color = chipTint,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                }
                Spacer(Modifier.width(6.dp))
            }
            if (query.isNotEmpty()) {
                IconButton(
                    onClick = { onQueryChange("") },
                    modifier = Modifier.size(24.dp),
                ) {
                    Icon(
                        imageVector = Icons.Filled.Close,
                        contentDescription = stringResource(R.string.search_clear),
                        tint = if (dark) LoginTextSecondaryDark else LoginTextFaintLight,
                        modifier = Modifier.size(14.dp),
                    )
                }
            }
        }
        Spacer(Modifier.width(8.dp))
        Text(
            text = stringResource(if (isLink) R.string.search_open_link else R.string.search_action),
            color = PikuColors.accent,
            fontSize = 15.sp,
            fontWeight = FontWeight.Medium,
            modifier = Modifier
                .clip(RoundedCornerShape(10.dp))
                .clickable(onClick = onSubmit)
                .padding(horizontal = 8.dp, vertical = 10.dp),
        )
    }
}

private enum class TranslateDirection { TO_JA, TO_ZH }

/** 方向判定：含假名按日语输入→译中文；纯汉字→译日语；英文/数字/空不给入口 */
private fun translateDirection(text: String): TranslateDirection? {
    val trimmed = text.trim()
    // @ 明确是用户搜索，用户名翻译没有意义，不出现译搜入口
    if (trimmed.startsWith("@")) return null
    var hasKana = false
    var hasHan = false
    for (ch in trimmed) {
        when (ch) {
            in '\u3040'..'\u30FF', in '\uFF66'..'\uFF9F' -> hasKana = true
            in '\u3400'..'\u4DBF', in '\u4E00'..'\u9FFF', in '\uF900'..'\uFAFF' -> hasHan = true
            else -> Unit
        }
    }
    return when {
        hasKana -> TranslateDirection.TO_ZH
        hasHan -> TranslateDirection.TO_JA
        else -> null
    }
}
