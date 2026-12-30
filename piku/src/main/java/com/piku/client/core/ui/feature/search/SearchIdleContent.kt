package com.piku.client.core.ui.feature.search

/** 搜索页待机态：我的标签 / 搜索历史 / 热门标签墙 */


import androidx.annotation.StringRes
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Label
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.outlined.DeleteSweep
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Whatshot
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import com.piku.client.R
import com.piku.client.core.source.SourceListLayout
import com.piku.client.core.source.SourceTrendingTag
import com.piku.client.core.ui.common.SkeletonBlock
import com.piku.client.core.ui.common.rememberSkeletonPulse
import com.piku.client.core.ui.theme.LocalDarkTheme
import com.piku.client.core.ui.theme.PikuColors
import com.piku.client.core.ui.theme.imageTone
import com.piku.client.core.ui.theme.GlassBarBgDark
import com.piku.client.core.ui.theme.GlassBarBgLight
import com.piku.client.core.ui.theme.OnAccentDark
import com.piku.client.core.ui.theme.SoftBorderDark
import com.piku.client.core.ui.theme.SoftBorderLight
import com.piku.client.core.ui.theme.WorkCardPlaceholderDark
import kotlinx.coroutines.delay
import kotlin.math.roundToInt

/** 热门标签格子：目标宽度与高度、格子间距（三列排布按屏宽折算列数） */
private const val TRENDING_CELL_DP = 120
private const val TRENDING_GAP_DP = 8

/**
 * 请求超过这个时长才画占位格子：pixiv 这类秒回的源整段占位都来不及出现，
 * 慢源（poipiku 热门页）则换来一个和真格子等大的骨架，不会从空文案闪成内容
 */
private const val TRENDING_HINT_DELAY_MS = 400L

/** 行式热门榜占位摆几行，够铺满首屏 */
private const val TAG_ENTRY_SKELETON_ROWS = 8

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun IdleContent(
    history: List<String>,
    customTags: List<String>,
    trending: List<SourceTrendingTag>,
    trendingLoading: Boolean,
    /** 待机态底部提示，按源声明 */
    @StringRes hintRes: Int,
    /** 源声明的版式：整行式不摆图墙 */
    listLayout: SourceListLayout,
    onSelect: (String) -> Unit,
    onSelectCustomTag: (String) -> Unit,
    onSelectTrending: (String) -> Unit,
    onManageTags: () -> Unit,
    onRemoveHistory: (String) -> Unit,
    onClearHistory: () -> Unit,
    dark: Boolean,
) {
    val asRows = listLayout == SourceListLayout.List
    val title = PikuColors.textSecondary
    // 空态/加载提示用次级字：faint 的暗色值(#5C5852)在近黑页面上只有 2.4:1，读不出来
    val hint = PikuColors.textSecondary
    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(start = 20.dp, end = 20.dp, top = 8.dp, bottom = 32.dp),
    ) {
        MyTagsRow(
            tags = customTags,
            activeTag = null,
            onSelect = onSelectCustomTag,
            onManage = onManageTags,
            dark = dark,
        )
        Spacer(Modifier.height(24.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                imageVector = Icons.Outlined.History,
                contentDescription = null,
                tint = title,
                modifier = Modifier.size(14.dp),
            )
            Spacer(Modifier.width(6.dp))
            Text(
                text = stringResource(R.string.search_recent),
                color = title,
                fontSize = 13.sp,
                fontWeight = FontWeight.Medium,
                modifier = Modifier.weight(1f),
            )
            if (history.isNotEmpty()) {
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .clickable(onClick = onClearHistory)
                        .padding(horizontal = 10.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        imageVector = Icons.Outlined.DeleteSweep,
                        contentDescription = null,
                        tint = title,
                        modifier = Modifier.size(16.dp),
                    )
                    Spacer(Modifier.width(4.dp))
                    Text(
                        text = stringResource(R.string.search_clear),
                        color = title,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium,
                    )
                }
            }
        }
        Spacer(Modifier.height(10.dp))
        if (history.isEmpty()) {
            Text(
                text = stringResource(R.string.search_history_empty),
                color = hint,
                fontSize = 12.sp,
            )
        } else {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                history.forEach { keyword ->
                    SearchKeywordChip(
                        keyword = keyword,
                        onClick = { onSelect(keyword) },
                        onDelete = { onRemoveHistory(keyword) },
                        dark = dark,
                    )
                }
            }
        }
        Spacer(Modifier.height(24.dp))
        // 热门标签墙：代表作缩略图两列铺开，点按即搜（poipiku 与插件源同款渲染）
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                imageVector = Icons.Outlined.Whatshot,
                contentDescription = null,
                tint = title,
                modifier = Modifier.size(14.dp),
            )
            Spacer(Modifier.width(6.dp))
            Text(
                text = stringResource(R.string.search_hot_tags),
                color = title,
                fontSize = 13.sp,
                fontWeight = FontWeight.Medium,
            )
        }
        Spacer(Modifier.height(10.dp))
        // 占位延时到点才画；loading 一结束 produceState 就取消等待，秒回的源整段占位都不会出现
        val hintReady by produceState(initialValue = false, trendingLoading) {
            delay(TRENDING_HINT_DELAY_MS)
            value = true
        }
        if (shouldShowTrendingSkeleton(trending, trendingLoading, hintReady)) {
            if (asRows) TagEntrySkeleton() else TrendingSkeletonGrid()
        } else if (trending.isEmpty()) {
            Text(
                text = stringResource(R.string.search_hot_tags_empty),
                color = hint,
                fontSize = 12.sp,
            )
        } else if (asRows) {
            Column {
                trending.forEach { tag ->
                    TagEntryRow(
                        name = tag.name,
                        count = tag.count,
                        onClick = { onSelectTrending(tag.name) },
                    )
                }
            }
        } else {
            TrendingGrid(tags = trending, onSelect = onSelectTrending)
        }
        Spacer(Modifier.height(24.dp))
        Text(
            text = stringResource(hintRes),
            color = hint,
            fontSize = 11.sp,
        )
    }
}

/**
 * 占位格子的显示判定：请求在飞、还没数据、且过去了 [TRENDING_HINT_DELAY_MS] 才画。
 * 秒回的源第三个条件永远不成立，不会闪出一段占位
 */
internal fun shouldShowTrendingSkeleton(
    trending: List<SourceTrendingTag>,
    loading: Boolean,
    hintReady: Boolean,
): Boolean = loading && trending.isEmpty() && hintReady

/** 热门标签墙：等宽等高的小格子铺开，图整张 Fit 居中含在格子里（不裁不切），点按直接检索该标签 */
@Composable
private fun TrendingGrid(
    tags: List<SourceTrendingTag>,
    onSelect: (String) -> Unit,
) {
    TrendingGridLayout(items = tags) { tag, cellModifier ->
        TrendingCard(tag = tag, onSelect = onSelect, modifier = cellModifier)
    }
}

/** 首屏占位：格子数量与样式跟真墙一致，数据一到是原地换内容，不用整段重排 */
@Composable
private fun TrendingSkeletonGrid() {
    val pulse = rememberSkeletonPulse("searchTrending")
    val description = stringResource(R.string.search_hot_tags_loading)
    TrendingGridLayout(items = List(trendingColumns(LocalConfiguration.current.screenWidthDp)) { Unit }) { _, cellModifier ->
        SkeletonBlock(
            pulse = pulse.value,
            modifier = cellModifier
                .height(TRENDING_CELL_DP.dp)
                .semantics { contentDescription = description },
            shape = RoundedCornerShape(12.dp),
        )
    }
}

/** 行式热门榜的首屏占位，行高与真行一致 */
@Composable
private fun TagEntrySkeleton() {
    val pulse = rememberSkeletonPulse("searchTagEntries")
    val description = stringResource(R.string.search_hot_tags_loading)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .semantics { contentDescription = description },
    ) {
        repeat(TAG_ENTRY_SKELETON_ROWS) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 13.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                SkeletonBlock(
                    pulse = pulse.value,
                    modifier = Modifier
                        .weight(0.55f)
                        .height(17.dp),
                    shape = RoundedCornerShape(4.dp),
                )
                Spacer(Modifier.weight(0.45f))
                SkeletonBlock(
                    pulse = pulse.value,
                    modifier = Modifier
                        .width(56.dp)
                        .height(12.dp),
                    shape = RoundedCornerShape(4.dp),
                )
            }
        }
    }
}

/** 真墙与占位共用的排布：一行 [columns] 格，末行不足补空位，格子宽度才和上面几行一致 */
@Composable
private fun <T> TrendingGridLayout(
    items: List<T>,
    cell: @Composable (T, Modifier) -> Unit,
) {
    val columns = trendingColumns(LocalConfiguration.current.screenWidthDp)
    Column(verticalArrangement = Arrangement.spacedBy(TRENDING_GAP_DP.dp)) {
        items.chunked(columns).forEach { rowItems ->
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(TRENDING_GAP_DP.dp),
            ) {
                rowItems.forEach { item ->
                    cell(item, Modifier.weight(1f))
                }
                repeat(columns - rowItems.size) {
                    Spacer(Modifier.weight(1f))
                }
            }
        }
    }
}

/** 列数按屏宽折算：扣掉两侧 20dp 内边距后一格目标宽约 120dp，手机 3 列，平板跟着加列 */
internal fun trendingColumns(screenWidthDp: Int): Int =
    ((screenWidthDp - 40) / 120f).roundToInt().coerceAtLeast(3)

@Composable
private fun TrendingCard(
    tag: SourceTrendingTag,
    onSelect: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier
            .height(TRENDING_CELL_DP.dp)
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = { onSelect(tag.name) }),
    ) {
        if (tag.thumbnailUrl.isBlank()) {
            // 没有封面的标签照样进墙：中性占位而不是把它筛掉
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(if (LocalDarkTheme.current) WorkCardPlaceholderDark else PikuColors.surfaceSoft),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Outlined.Label,
                    contentDescription = tag.translatedName ?: tag.name,
                    tint = PikuColors.textSecondary,
                    modifier = Modifier.size(28.dp),
                )
            }
        } else {
            AsyncImage(
                model = tag.thumbnailUrl,
                contentDescription = tag.translatedName ?: tag.name,
                modifier = Modifier
                    .fillMaxSize()
                    .background(if (LocalDarkTheme.current) WorkCardPlaceholderDark else PikuColors.surfaceSoft)
                    .imageTone(PikuColors.thumbnailImageTone),
                contentScale = ContentScale.Fit,
            )
        }
        Box(
            Modifier
                .matchParentSize()
                .background(
                    Brush.verticalGradient(
                        0.45f to Color.Transparent,
                        1f to Color.Black.copy(alpha = 0.55f),
                    ),
                ),
        )
        Text(
            text = "#${tag.name}",
            color = Color.White,
            fontSize = 11.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier
                .align(Alignment.BottomStart)
                .padding(start = 8.dp, end = 8.dp, bottom = 7.dp),
        )
    }
}


@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun MyTagsRow(
    tags: List<String>,
    activeTag: String?,
    onSelect: (String) -> Unit,
    onManage: () -> Unit,
    dark: Boolean,
    modifier: Modifier = Modifier,
) {
    val title = PikuColors.textSecondary
    val hint = PikuColors.textSecondary
    Column(modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                imageVector = Icons.AutoMirrored.Outlined.Label,
                contentDescription = null,
                tint = title,
                modifier = Modifier.size(14.dp),
            )
            Spacer(Modifier.width(6.dp))
            Text(
                text = stringResource(R.string.menu_my_tags),
                color = title,
                fontSize = 13.sp,
                fontWeight = FontWeight.Medium,
                modifier = Modifier.weight(1f),
            )
            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .clickable(onClick = onManage)
                    .padding(horizontal = 10.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = stringResource(R.string.search_manage_tags),
                    color = title,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium,
                )
            }
        }
        Spacer(Modifier.height(10.dp))
        if (tags.isEmpty()) {
            Text(
                text = stringResource(R.string.my_tags_empty),
                color = hint,
                fontSize = 12.sp,
            )
        } else {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                tags.forEach { tag ->
                    TagPill(
                        text = "#$tag",
                        active = tag == activeTag,
                        onClick = { onSelect(tag) },
                        dark = dark,
                    )
                }
            }
        }
    }
}

@Composable
private fun TagPill(
    text: String,
    active: Boolean,
    onClick: () -> Unit,
    dark: Boolean,
) {
    val shape = RoundedCornerShape(16.dp)
    Row(
        modifier = Modifier
            .clip(shape)
            .background(
                when {
                    active -> PikuColors.accent
                    else -> if (dark) GlassBarBgDark else GlassBarBgLight
                },
            )
            .border(
                BorderStroke(
                    0.5.dp,
                    when {
                        active -> PikuColors.accent
                        else -> if (dark) SoftBorderDark else SoftBorderLight
                    },
                ),
                shape,
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = text,
            color = when {
                active -> if (dark) OnAccentDark else Color.White
                else -> PikuColors.chipLabel
            },
            fontSize = 12.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.widthIn(max = 160.dp),
        )
    }
}

@Composable
private fun SearchKeywordChip(
    keyword: String,
    onClick: () -> Unit,
    onDelete: () -> Unit,
    dark: Boolean,
) {
    val shape = RoundedCornerShape(16.dp)
    Row(
        modifier = Modifier
            .clip(shape)
            .background(if (dark) GlassBarBgDark else GlassBarBgLight)
            .border(
                BorderStroke(0.5.dp, if (dark) SoftBorderDark else SoftBorderLight),
                shape,
            )
            .clickable(onClick = onClick)
            .padding(start = 12.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = keyword,
            color = PikuColors.chipLabel,
            fontSize = 12.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.widthIn(max = 150.dp),
        )
        Box(
            modifier = Modifier
                .padding(start = 8.dp)
                .size(22.dp)
                .clip(RoundedCornerShape(11.dp))
                .clickable(onClick = onDelete),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = Icons.Filled.Close,
                contentDescription = stringResource(R.string.search_delete),
                tint = PikuColors.textSecondary,
                modifier = Modifier.size(11.dp),
            )
        }
    }
}
