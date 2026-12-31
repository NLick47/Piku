package com.piku.client.core.ui.shell
import com.piku.client.core.ui.shell.FeedTab
import com.piku.client.source.poipiku.ui.home.HomeUiState

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.staggeredgrid.LazyStaggeredGridState
import androidx.compose.foundation.lazy.staggeredgrid.LazyVerticalStaggeredGrid
import androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridCells
import androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridItemSpan
import androidx.compose.foundation.lazy.staggeredgrid.items
import androidx.compose.foundation.lazy.staggeredgrid.rememberLazyStaggeredGridState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.outlined.SystemUpdate
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.SingletonImageLoader
import coil3.memory.MemoryCache
import coil3.request.ImageRequest
import coil3.size.Size as CoilSize
import com.piku.client.R
import com.piku.client.core.data.GitHubRelease
import com.piku.client.core.model.Work
import com.piku.client.core.model.WorkKey
import com.piku.client.core.model.key
import com.piku.client.core.ui.common.LoaderDots
import com.piku.client.core.ui.common.WorkCard
import com.piku.client.core.data.ThumbnailTier
import com.piku.client.core.data.ThumbnailUrls
import com.piku.client.core.ui.theme.AccentDark
import com.piku.client.core.ui.theme.FollowDark
import com.piku.client.core.ui.theme.FollowLight
import com.piku.client.core.ui.theme.GlassCardBgDark
import com.piku.client.core.ui.theme.LoginBackgroundDark
import com.piku.client.core.ui.theme.LoginButtonDark
import com.piku.client.core.ui.theme.LoginButtonLight
import com.piku.client.core.ui.theme.PikuColors
import com.piku.client.core.ui.theme.PikuLayout
import com.piku.client.core.ui.theme.SoftBorderLight
import com.piku.client.core.ui.theme.WorkCardBgDark
import com.piku.client.core.ui.theme.WorkCardBorderDark
import com.piku.client.core.ui.theme.WorkCardPlaceholderDark
import com.piku.client.core.ui.theme.feedCardWidthPx
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.roundToInt

/** 首屏可见 item 数超过该值（约 6 行）时显示"回到顶部"悬浮按钮 */
internal const val FAB_SHOW_AFTER_ITEMS = 12

/** 触底加载：距末尾不足该数量的 item 时拉下一页，两壳共用 */
internal const val LOAD_MORE_NEAR_END = 6

internal const val PREFETCH_IMAGE_COUNT = 12

internal const val GO_TOP_ANIMATE_MAX_ITEMS = 50

/** 详情页回顶阈值：滚过这个像素数（约两屏）就直跳，否则保留下滑动画 */
internal const val GO_TOP_ANIMATE_MAX_PX = 6000

/** 回顶：深位置直跳、近距离保留下滑动画 */
internal fun LazyStaggeredGridState.scrollToTopSmart(scope: CoroutineScope) {
    scope.launch {
        if (firstVisibleItemIndex > GO_TOP_ANIMATE_MAX_ITEMS) {
            scrollToItem(0)
        } else {
            animateScrollToItem(0)
        }
    }
}

/** 回顶（ScrollState 版，作品详情页用）：与网格版同语义 */
internal fun ScrollState.scrollToTopSmart(scope: CoroutineScope) {
    scope.launch {
        if (value > GO_TOP_ANIMATE_MAX_PX) {
            scrollTo(0)
        } else {
            animateScrollTo(0)
        }
    }
}

/**
 * 已滚过的比例 = 首个可见 item 的序号 + 它在视口上方滚掉的比例。
 * 只按"最后一个可见 item 序号 / 总数"算的话，列表停在顶部就已经有一大截进度。
 */
internal fun scrollProgressOf(
    firstIndex: Int,
    firstOffsetPx: Int,
    itemHeightPx: Int,
    totalItems: Int,
): Float {
    if (totalItems <= 0) return 0f
    val scrolledPast = firstIndex +
        (-firstOffsetPx).coerceAtLeast(0) / itemHeightPx.coerceAtLeast(1).toFloat()
    return (scrolledPast / totalItems).coerceIn(0f, 1f)
}

internal fun LazyStaggeredGridState.feedScrollProgress(): Float {
    val info = layoutInfo
    val first = info.visibleItemsInfo.firstOrNull() ?: return 0f
    return scrollProgressOf(
        firstIndex = first.index,
        firstOffsetPx = first.offset.y,
        itemHeightPx = first.size.height,
        totalItems = info.totalItemsCount,
    )
}

internal fun LazyStaggeredGridState.scrolledOverTopPx(): Int {
    val first = layoutInfo.visibleItemsInfo.minByOrNull { it.index } ?: return 0
    return parallaxSourcePx(first.index, first.offset.y)
}

internal fun parallaxSourcePx(firstVisibleIndex: Int, firstVisibleOffsetY: Int): Int {
    val cap = HERO_PARALLAX_MAX_PX.roundToInt()
    if (firstVisibleIndex > 0) return cap
    return (-firstVisibleOffsetY).coerceIn(0, cap)
}

internal const val HERO_PARALLAX_MAX_PX = 90f

internal const val BACKDROP_PARALLAX_MAX_PX = 24f

internal fun heroParallaxOffsetPx(scrolledPx: Int): Float =
    scrolledPx.coerceAtLeast(0).toFloat().coerceAtMost(HERO_PARALLAX_MAX_PX)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun HomeContent(
    state: HomeUiState,
    onRetry: () -> Unit,
    onLoadMore: () -> Unit,
    onRetryLoadMore: () -> Unit,
    onShuffle: () -> Unit,
    onToggleFavorite: (Work) -> Unit,
    onWorkClick: (Work) -> Unit,
    onAuthorClick: ((Work) -> Unit)?,
    onLoginClick: () -> Unit,
    onDismissRefreshNotice: () -> Unit,
    onGoTop: () -> Unit,
    onOpenUpdate: () -> Unit,
    onDismissUpdateBanner: () -> Unit,
    dark: Boolean,
    isScrolling: MutableState<Boolean>,
    gridState: LazyStaggeredGridState,
) {
    val currentState by rememberUpdatedState(state)
    LaunchedEffect(Unit) {
        snapshotFlow { isScrolling.value to currentState.refreshNotice }
            .distinctUntilChanged()
            .collect { (scrolling, notice) ->
                if (scrolling && notice == 0) onDismissRefreshNotice()
            }
    }
    Box(Modifier.fillMaxSize()) {
        when {
        state.loading && state.works.isEmpty() -> {
            SkeletonGrid(dark = dark)
        }
        state.errorRes != null && state.works.isEmpty() -> {
            ErrorState(errorRes = state.errorRes, onRetry = onRetry, dark = dark)
        }
        state.works.isEmpty() && !state.loading -> {
            val emptyRes = when {
                state.feedTab == FeedTab.FOLLOW && state.needLogin -> R.string.home_follow_login
                state.feedTab == FeedTab.FOLLOW -> R.string.home_follow_empty
                else -> R.string.home_empty
            }
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        text = stringResource(emptyRes),
                        color = PikuColors.textSecondary,
                        fontSize = 13.sp,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.padding(horizontal = 32.dp),
                    )
                    if (state.feedTab == FeedTab.FOLLOW && state.needLogin) {
                        Spacer(Modifier.height(14.dp))
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(18.dp))
                                .background(if (dark) LoginButtonDark else LoginButtonLight)
                                .clickable(onClick = onLoginClick)
                                .padding(horizontal = 24.dp, vertical = 9.dp),
                        ) {
                            Text(
                                text = stringResource(R.string.login_button),
                                color = if (dark) LoginBackgroundDark else Color.White,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold,
                            )
                        }
                    }
                }
            }
        }
        else -> {
            Box(Modifier.fillMaxSize()) {
                PullToRefreshBox(
                    isRefreshing = state.loading,
                    onRefresh = onRetry,
                    modifier = Modifier.fillMaxSize(),
                ) {
                    WorkWaterfall(
                        works = state.works,
                        favoriteIds = state.favoriteIds,
                        loadingMore = state.loadingMore,
                        loadMoreErrorRes = state.loadMoreErrorRes,
                        endReached = state.endReached,
                        showShuffle = state.feedTab == FeedTab.RANDOM,
                        onLoadMore = onLoadMore,
                        onRetryLoadMore = onRetryLoadMore,
                        onShuffle = onShuffle,
                        onGoTop = onGoTop,
                        onToggleFavorite = onToggleFavorite,
                        onWorkClick = onWorkClick,
                        onAuthorClick = onAuthorClick,
                        dark = dark,
                        isScrolling = isScrolling,
                        gridState = gridState,
                    )
                }
                AnimatedVisibility(
                    visible = state.refreshNotice != null,
                    modifier = Modifier.align(Alignment.TopCenter),
                    enter = slideInVertically(initialOffsetY = { -it / 2 }) + fadeIn(),
                    exit = slideOutVertically(targetOffsetY = { -it / 2 }) + fadeOut(),
                ) {
                    RefreshNoticeBar(
                        count = state.refreshNotice ?: 0,
                        onDismiss = onDismissRefreshNotice,
                        onGoTop = onGoTop,
                        dark = dark,
                    )
                }
            }
        }
        }
        state.updateBanner?.let { release ->
            UpdateBannerBar(
                release = release,
                onOpen = onOpenUpdate,
                onDismiss = onDismissUpdateBanner,
                dark = dark,
                modifier = Modifier.align(Alignment.TopCenter),
            )
        }
    }
}

@Composable
internal fun UpdateBannerBar(
    release: GitHubRelease,
    onOpen: () -> Unit,
    onDismiss: () -> Unit,
    dark: Boolean,
    modifier: Modifier = Modifier,
) {
    val primary = PikuColors.textPrimary
    val pill = RoundedCornerShape(22.dp)
    val currentOnDismiss by rememberUpdatedState(onDismiss)
    LaunchedEffect(release.tagName) {
        delay(8_000)
        currentOnDismiss()
    }
    Row(
        modifier = modifier
            .padding(horizontal = 16.dp, vertical = 8.dp)
            .shadow(10.dp, pill)
            .clip(pill)
            .background(PikuColors.surface, pill)
            .border(
                BorderStroke(0.5.dp, PikuColors.border),
                pill,
            )
            .clickable(onClick = onOpen)
            .padding(start = 16.dp, end = 6.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = Icons.Outlined.SystemUpdate,
            contentDescription = null,
            tint = AccentDark,
            modifier = Modifier.size(17.dp),
        )
        Spacer(Modifier.width(8.dp))
        Text(
            text = stringResource(R.string.update_available, release.tagName),
            color = primary,
            fontSize = 12.sp,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Spacer(Modifier.width(6.dp))
        Text(
            text = stringResource(R.string.update_open),
            color = AccentDark,
            fontSize = 12.sp,
            fontWeight = FontWeight.SemiBold,
        )
        Spacer(Modifier.width(4.dp))
        Box(
            modifier = Modifier
                .size(28.dp)
                .clip(CircleShape)
                .clickable(onClick = onDismiss),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = Icons.Filled.Close,
                contentDescription = stringResource(R.string.detail_fullscreen_close),
                tint = PikuColors.textFaint,
                modifier = Modifier.size(14.dp),
            )
        }
    }
}

@Composable
internal fun RefreshNoticeBar(
    count: Int,
    onDismiss: () -> Unit,
    onGoTop: () -> Unit,
    dark: Boolean,
) {
    val isNew = count > 0
    val primary = PikuColors.textPrimary
    val pill = RoundedCornerShape(22.dp)
    LaunchedEffect(isNew) {
        delay(if (isNew) 3500 else 1600)
        onDismiss()
    }
    Row(
        modifier = Modifier
            .padding(top = 10.dp)
            .shadow(10.dp, pill)
            .clip(pill)
            .background(PikuColors.surface, pill)
            .border(
                BorderStroke(0.5.dp, PikuColors.border),
                pill,
            )
            .clickable {
                if (isNew) {
                    onGoTop()
                    onDismiss()
                } else {
                    onDismiss()
                }
            }
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = if (isNew) Icons.Filled.KeyboardArrowUp else Icons.Filled.Check,
            contentDescription = null,
            tint = if (isNew) AccentDark else if (dark) FollowDark else FollowLight,
            modifier = Modifier.size(16.dp),
        )
        Spacer(Modifier.width(6.dp))
        Text(
            text = if (isNew) {
                stringResource(R.string.home_refresh_new, count)
            } else {
                stringResource(R.string.home_refresh_fresh)
            },
            color = primary,
            fontSize = 12.sp,
            fontWeight = FontWeight.Medium,
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun WorkWaterfall(
    works: List<Work>,
    favoriteIds: Set<WorkKey>,
    loadingMore: Boolean,
    loadMoreErrorRes: Int?,
    endReached: Boolean,
    showShuffle: Boolean,
    onLoadMore: () -> Unit,
    onRetryLoadMore: () -> Unit,
    onShuffle: () -> Unit,
    onGoTop: () -> Unit,
    onToggleFavorite: (Work) -> Unit,
    onWorkClick: (Work) -> Unit,
    onAuthorClick: ((Work) -> Unit)?,
    dark: Boolean,
    isScrolling: MutableState<Boolean>,
    gridState: LazyStaggeredGridState,
) {
    val isTablet = LocalConfiguration.current.screenWidthDp >= 600
    val showFab = remember {
        derivedStateOf { gridState.firstVisibleItemIndex > FAB_SHOW_AFTER_ITEMS }
    }

    LaunchedEffect(gridState) {
        snapshotFlow { gridState.isScrollInProgress }
            .distinctUntilChanged()
            .collect { isScrolling.value = it }
    }

    LaunchedEffect(gridState, works.size, loadMoreErrorRes) {
        snapshotFlow {
            val info = gridState.layoutInfo
            val lastVisible = info.visibleItemsInfo.lastOrNull()?.index ?: 0
            lastVisible >= info.totalItemsCount - LOAD_MORE_NEAR_END
        }
            .distinctUntilChanged()
            .collect { nearEnd ->
                if (nearEnd && !endReached && !loadingMore && loadMoreErrorRes == null) {
                    onLoadMore()
                }
            }
    }

    ThumbnailPrefetchEffect(works = works, gridState = gridState)

    Box(Modifier.fillMaxSize()) {
        LazyVerticalStaggeredGrid(
            columns = if (isTablet) StaggeredGridCells.Adaptive(220.dp) else StaggeredGridCells.Fixed(2),
            state = gridState,
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                start = PikuLayout.ScreenInset,
                end = PikuLayout.ScreenInset,
                top = 10.dp,
                bottom = 80.dp,
            ),
            horizontalArrangement = Arrangement.spacedBy(PikuLayout.GridGap),
            verticalItemSpacing = PikuLayout.GridGap,
        ) {
            items(works, key = { it.id }) { work ->
                WorkCard(
                    work = work,
                    isFavorite = work.key in favoriteIds,
                    onToggleFavorite = onToggleFavorite,
                    onClick = onWorkClick,
                    dark = dark,
                    onAuthorClick = onAuthorClick,
                )
            }
            if (loadMoreErrorRes != null) {
                item(span = StaggeredGridItemSpan.FullLine) {
                    LoadMoreErrorItem(
                        errorRes = loadMoreErrorRes,
                        onRetry = onRetryLoadMore,
                        dark = dark,
                    )
                }
            } else if (showShuffle) {
                item(span = StaggeredGridItemSpan.FullLine) {
                    ShuffleItem(onShuffle = onShuffle, dark = dark)
                }
            } else if (loadingMore) {
                item(span = StaggeredGridItemSpan.FullLine) {
                    Box(
                        Modifier.fillMaxWidth().padding(vertical = 12.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        LoaderDots(dark = dark)
                    }
                }
            } else if (endReached) {
                item(span = StaggeredGridItemSpan.FullLine) {
                    NoMoreItem(dark = dark)
                }
            }
        }
        BackToTopFab(
            showFab = showFab,
            isScrolling = isScrolling,
            onGoTop = onGoTop,
            dark = dark,
        )
    }
}

/** 向后预取接下来几张缩略图；响应可见位置（滚动/翻页/重建都跟上），itemOffset 是网格头部占位数（榜单 hero） */
@Composable
internal fun ThumbnailPrefetchEffect(
    works: List<Work>,
    gridState: LazyStaggeredGridState,
    itemOffset: Int = 0,
) {
    val context = LocalContext.current
    val density = LocalDensity.current
    val configuration = LocalConfiguration.current
    val fallbackSidePx = remember(configuration.screenWidthDp >= 600, configuration.screenWidthDp, density) {
        if (configuration.screenWidthDp >= 600) {
            512
        } else {
            feedCardWidthPx(configuration.screenWidthDp, density.density).roundToInt().coerceAtLeast(1)
        }
    }
    LaunchedEffect(works, gridState, itemOffset) {
        val loader = SingletonImageLoader.get(context)
        val memoryCache = loader.memoryCache
        val inFlight = ConcurrentHashMap.newKeySet<String>()
        snapshotFlow { gridState.layoutInfo.visibleItemsInfo.lastOrNull()?.index }
            .distinctUntilChanged()
            .collect { lastGrid ->
                // 布局未就绪或滚到 footer：夹回合法区间，drop 出不了负数也越不过头尾
                val lastWork = ((lastGrid ?: -1) - itemOffset).coerceIn(-1, works.lastIndex)
                val side = gridState.layoutInfo.visibleItemsInfo
                    .firstOrNull { it.index >= itemOffset }?.size?.width?.takeIf { it > 0 }
                    ?: fallbackSidePx
                works
                    .drop(lastWork + 1)
                    .take(PREFETCH_IMAGE_COUNT)
                    .forEach { work ->
                        val url = ThumbnailUrls.forTier(work.thumbnailUrl, ThumbnailTier.SQUARE)
                        if (url.isBlank()) return@forEach
                        if (memoryCache?.get(MemoryCache.Key(url)) != null) return@forEach
                        if (!inFlight.add(url)) return@forEach
                        loader.enqueue(
                            ImageRequest.Builder(context)
                                .data(url)
                                .size(CoilSize(side, side))
                                .listener(
                                    onSuccess = { _, _ -> inFlight.remove(url) },
                                    onError = { _, _ -> inFlight.remove(url) },
                                    onCancel = { inFlight.remove(url) },
                                )
                                .build(),
                        )
                    }
            }
    }
}

@Composable
internal fun BoxScope.BackToTopFab(
    showFab: State<Boolean>,
    isScrolling: State<Boolean>,
    onGoTop: () -> Unit,
    dark: Boolean,
    bottomExtra: Dp = 0.dp,
) {
    AnimatedVisibility(
        visible = showFab.value && !isScrolling.value,
        modifier = Modifier
            .align(Alignment.BottomEnd)
            .navigationBarsPadding()
            .padding(end = PikuLayout.ScreenInset, bottom = 12.dp + bottomExtra),
        enter = fadeIn() + scaleIn(initialScale = 0.8f),
        exit = fadeOut() + scaleOut(targetScale = 0.8f),
    ) {
        BackToTopButton(onClick = onGoTop, dark = dark)
    }
}

@Composable
private fun BackToTopButton(onClick: () -> Unit, dark: Boolean) {
    val pill = RoundedCornerShape(22.dp)
    Box(
        modifier = Modifier
            .size(44.dp)
            .shadow(10.dp, pill, ambientColor = Color(0x33000000), spotColor = Color(0x40000000))
            .clip(pill)
            .background(if (dark) Color(0xE63A3834) else Color(0xE6FFFFFF))
            .border(
                BorderStroke(0.5.dp, if (dark) Color(0x59FFFFFF) else Color(0x59C8C2B8)),
                pill,
            )
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = Icons.Filled.KeyboardArrowUp,
            contentDescription = stringResource(R.string.home_back_to_top),
            tint = PikuColors.accent,
            modifier = Modifier.size(20.dp),
        )
    }
}

@Composable
private fun LoadMoreErrorItem(errorRes: Int, onRetry: () -> Unit, dark: Boolean) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 14.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = stringResource(errorRes),
            color = PikuColors.textSecondary,
            fontSize = 12.sp,
        )
        Spacer(Modifier.width(10.dp))
        Box(
            modifier = Modifier
                .clip(RoundedCornerShape(14.dp))
                .background(if (dark) GlassCardBgDark else Color.White)
                .border(
                    BorderStroke(0.5.dp, PikuColors.border),
                    RoundedCornerShape(14.dp),
                )
                .clickable(onClick = onRetry)
                .padding(horizontal = 14.dp, vertical = 6.dp),
        ) {
            Text(
                text = stringResource(R.string.home_retry),
                color = PikuColors.accent,
                fontSize = 12.sp,
                fontWeight = FontWeight.Medium,
            )
        }
    }
}

@Composable
private fun NoMoreItem(dark: Boolean) {
    Box(
        Modifier.fillMaxWidth().padding(vertical = 14.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = stringResource(R.string.home_no_more),
            color = PikuColors.textFaint,
            fontSize = 11.sp,
        )
    }
}

@Composable
private fun ShuffleItem(onShuffle: () -> Unit, dark: Boolean) {
    Box(
        Modifier.fillMaxWidth().padding(vertical = 14.dp),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier = Modifier
                .clip(RoundedCornerShape(16.dp))
                .background(if (dark) GlassCardBgDark else Color.White)
                .border(
                    BorderStroke(0.5.dp, PikuColors.border),
                    RoundedCornerShape(16.dp),
                )
                .clickable(onClick = onShuffle)
                .padding(horizontal = 18.dp, vertical = 8.dp),
        ) {
            Text(
                text = stringResource(R.string.home_random_more),
                color = PikuColors.accent,
                fontSize = 12.sp,
                fontWeight = FontWeight.Medium,
            )
        }
    }
}

@Composable
internal fun SkeletonGrid(
    dark: Boolean,
    singleColumn: Boolean = false,
    header: (@Composable () -> Unit)? = null,
) {
    val isTablet = LocalConfiguration.current.screenWidthDp >= 600
    LazyVerticalStaggeredGrid(
        columns = when {
            singleColumn -> StaggeredGridCells.Fixed(1)
            isTablet -> StaggeredGridCells.Adaptive(220.dp)
            else -> StaggeredGridCells.Fixed(2)
        },
        state = rememberLazyStaggeredGridState(),
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(
            start = PikuLayout.ScreenInset,
            end = PikuLayout.ScreenInset,
            top = 10.dp,
            bottom = 96.dp,
        ),
        horizontalArrangement = Arrangement.spacedBy(PikuLayout.GridGap),
        verticalItemSpacing = PikuLayout.GridGap,
    ) {
        if (header != null) {
            item(span = StaggeredGridItemSpan.FullLine) { header() }
        }
        items(if (singleColumn) 4 else 6) {
            // 骨架要和真内容同尺寸：单列源摆 blurb 形状，双列源摆方图卡形状
            if (singleColumn) SkeletonBlurb(dark = dark) else SkeletonCard(dark = dark)
        }
    }
}

@Composable
private fun SkeletonBlurb(dark: Boolean) {
    val shape = RoundedCornerShape(PikuLayout.CardCorner)
    val placeholder = if (dark) WorkCardPlaceholderDark else Color(0xFFE8E4DE)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(if (dark) WorkCardBgDark else Color(0xE6FFFFFF))
            .border(
                BorderStroke(0.5.dp, if (dark) WorkCardBorderDark else SoftBorderLight),
                shape,
            )
            .padding(PikuLayout.CardPadding + 2.dp),
    ) {
        Box(
            modifier = Modifier
                .width(34.dp)
                .height(14.dp)
                .clip(RoundedCornerShape(999.dp))
                .background(placeholder),
        )
        Spacer(Modifier.height(10.dp))
        Box(
            modifier = Modifier
                .fillMaxWidth(0.66f)
                .height(13.dp)
                .clip(RoundedCornerShape(4.dp))
                .background(placeholder),
        )
        Spacer(Modifier.height(9.dp))
        repeat(3) { line ->
            Box(
                modifier = Modifier
                    .fillMaxWidth(if (line == 2) 0.5f else 1f)
                    .height(10.dp)
                    .clip(RoundedCornerShape(4.dp))
                    .background(placeholder),
            )
            Spacer(Modifier.height(5.dp))
        }
        Spacer(Modifier.height(6.dp))
        Box(
            modifier = Modifier
                .fillMaxWidth(0.4f)
                .height(10.dp)
                .clip(RoundedCornerShape(4.dp))
                .background(placeholder),
        )
    }
}

@Composable
internal fun SkeletonCard(dark: Boolean) {
    val shape = RoundedCornerShape(PikuLayout.CardCorner)
    val placeholder = if (dark) WorkCardPlaceholderDark else Color(0xFFE8E4DE)
    Column(
        modifier = Modifier
            .clip(shape)
            .background(if (dark) WorkCardBgDark else Color(0xE6FFFFFF))
            .border(
                BorderStroke(0.5.dp, if (dark) WorkCardBorderDark else SoftBorderLight),
                shape,
            ),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(1f)
                .background(placeholder),
        )
        Column(
            Modifier.padding(
                start = PikuLayout.CardPadding,
                end = PikuLayout.CardPadding,
                top = 10.dp,
                bottom = 12.dp,
            ),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(11.dp)
                    .clip(RoundedCornerShape(4.dp))
                    .background(placeholder),
            )
            Spacer(Modifier.height(6.dp))
            Box(
                modifier = Modifier
                    .fillMaxWidth(0.6f)
                    .height(11.dp)
                    .clip(RoundedCornerShape(4.dp))
                    .background(placeholder),
            )
        }
    }
}

@Composable
private fun ErrorState(errorRes: Int, onRetry: () -> Unit, dark: Boolean) {
    Column(
        modifier = Modifier.fillMaxSize(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Text(
            text = stringResource(errorRes),
            color = PikuColors.textSecondary,
            fontSize = 13.sp,
        )
        Spacer(Modifier.height(16.dp))
        Box(
            modifier = Modifier
                .clip(RoundedCornerShape(16.dp))
                .border(
                    BorderStroke(0.5.dp, PikuColors.border),
                    RoundedCornerShape(16.dp),
                )
                .clickable(onClick = onRetry)
                .padding(horizontal = 24.dp, vertical = 10.dp),
        ) {
            Text(
                text = stringResource(R.string.home_retry),
                color = PikuColors.textPrimary,
                fontSize = 13.sp,
                onTextLayout = {},
            )
        }
    }
}
