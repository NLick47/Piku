package com.piku.client.source.pixiv.ui.detail

import android.graphics.Bitmap
import android.util.Log
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import com.piku.client.R
import com.piku.client.core.model.AppLanguage
import com.piku.client.core.model.Work
import com.piku.client.core.model.WorkDetail
import com.piku.client.core.model.WorkStats
import com.piku.client.core.ui.common.SkeletonBlock
import com.piku.client.core.ui.common.WorkImageCountBadge
import com.piku.client.core.ui.common.rememberSkeletonPulse
import com.piku.client.core.ui.detail.ImagePager
import com.piku.client.core.ui.detail.HeadlineTranslateChip
import com.piku.client.core.ui.detail.TagFlow
import com.piku.client.core.ui.detail.TagsTranslateChip
import com.piku.client.core.ui.detail.linkify
import com.piku.client.core.ui.detail.tagsTranslationShown
import com.piku.client.app.navigation.sharedWorkBounds
import com.piku.client.core.ui.theme.GlassBarBgDark
import com.piku.client.core.ui.theme.GlassBarBgLight
import com.piku.client.core.ui.theme.HeartDark
import com.piku.client.core.ui.theme.HeartLight
import com.piku.client.core.ui.theme.PikuColors
import com.piku.client.core.ui.theme.imageTone
import com.piku.client.core.ui.theme.PikuLayout
import com.piku.client.core.ui.theme.ShadowAmbient
import com.piku.client.core.ui.theme.ShadowSpot
import com.piku.client.core.ui.theme.SoftBorderDark
import com.piku.client.core.ui.theme.SoftBorderLight
import kotlinx.coroutines.flow.distinctUntilChanged
import java.util.Locale

/** 信息区左右留白（与 poipiku 详情同一把尺子） */
private val PIXIV_CONTENT_PADDING = 20.dp

private val RELATED_COLUMN_WIDTH = 112.dp
private val RELATED_THUMB_COLUMN_WIDTH = 80.dp

@Composable
internal fun PixivDetailContent(
    detail: WorkDetail,
    stats: WorkStats?,
    dark: Boolean,
    language: AppLanguage,
    /** 由页面持有的列表状态：顶栏据此决定标题是否淡入 */
    listState: LazyListState = rememberLazyListState(),
    /** 顶部让位给浮起来的顶栏 */
    topInset: Dp = 12.dp,
    /** 图区共享元素 key：与列表卡片配对做 hero 形变；空串 = 不参与过渡 */
    sharedKey: String = "",
    /** 来源页缩略图：首图到位前的低清打底 */
    sourceThumbnailUrl: String = "",
    initialImagePage: Int = 0,
    /** 作品真实宽高比（列表卡带的宽高）：图区首帧就按它摆好，不再按缩略图裁切比例"长大" */
    knownAspect: Float? = null,
    prefetchEnabled: Boolean = true,
    onImageClick: (Int) -> Unit,
    onImageLongPress: (Int) -> Unit,
    /** 该页有图成功上屏：把 painter 交出去，看图器拿它当零延迟垫底 */
    onImageShown: ((Int, Painter) -> Unit)? = null,
    onAuthorClick: () -> Unit,
    authorClickable: Boolean = true,
    onTagClick: (String) -> Unit,
    /** 已加入个人标签的标签名（PIXIV 那一份） */
    customTags: Set<String> = emptySet(),
    onToggleCustomTag: (String) -> Unit = {},
    imageTranslated: Boolean = false,
    imageTranslatingPage: Int? = null,
    translatedImages: Map<Int, Bitmap> = emptyMap(),
    onPageChanged: ((Int) -> Unit)? = null,
    showTranslation: Boolean = false,
    translating: Boolean = false,
    onToggleTranslation: () -> Unit = {},
    /** 长按 chip：换模型重翻 */
    onRetranslate: () -> Unit = {},
    /** 标签独立态：默认显示/懒翻译都由它驱动，与正文统一切换隔离 */
    showTranslatedTags: Boolean = false,
    tagsTranslating: Boolean = false,
    onToggleTagsTranslation: () -> Unit = {},
    /** 底部相关作品；空列表时不渲染这一块 */
    related: List<Work> = emptyList(),
    /** 相关作品在途：先摆骨架占位。它比详情晚到，空着会被看成「没有相关作品」 */
    relatedLoading: Boolean = false,
    onRelatedClick: (Work) -> Unit = {},
    /** 收藏（本地）与关注：收藏走右下浮动 ♡，关注在作者行 */
    isFavorite: Boolean = false,
    followed: Boolean = false,
    showFollow: Boolean = false,
    followSending: Boolean = false,
    /** 当前关注是否为悄悄关注：胶囊文字旁带小锁 */
    followQuiet: Boolean = false,
    onBookmarkToggle: () -> Unit = {},
    /** 长按收藏格：打开收藏夹面板 */
    onBookmarkLongPress: () -> Unit = {},
    onFollowClick: () -> Unit = {},
    onHeartFabHiddenChange: (Boolean) -> Unit = {},
    onImageLoaded: ((Int, String) -> Unit)? = null,
    onImageError: ((Int, String) -> Unit)? = null,
) {
    var contentHeightPx by remember { mutableFloatStateOf(0f) }
    var cardBottomPx by remember { mutableFloatStateOf(Float.MAX_VALUE) }
    val relatedTopEstimatePx = cardBottomPx + with(LocalDensity.current) { 18.dp.toPx() }
    val relatedUnderHeartFab = related.isNotEmpty() && relatedTopEstimatePx < contentHeightPx * 0.5f
    LaunchedEffect(relatedUnderHeartFab) {
        onHeartFabHiddenChange(relatedUnderHeartFab)
    }
    val illustTitle = stringResource(R.string.pixiv_related_works)
    val mangaTitle = stringResource(R.string.pixiv_related_manga)
    BoxWithConstraints(
        Modifier
            .fillMaxSize()
            .onGloballyPositioned { contentHeightPx = it.size.height.toFloat() },
    ) {
        val contentWidth = (maxWidth - PIXIV_CONTENT_PADDING - PIXIV_CONTENT_PADDING)
            .coerceAtLeast(0.dp)
        val illustColumns = (contentWidth / RELATED_THUMB_COLUMN_WIDTH).toInt().coerceIn(2, 4)
        val mangaColumns = (contentWidth / RELATED_COLUMN_WIDTH).toInt().coerceIn(2, 4)
        val illustCount = related.count { !it.isManga }
        val mangaCount = related.count { it.isManga }
        val totalRows = (illustCount + illustColumns - 1) / illustColumns +
            (mangaCount + mangaColumns - 1) / mangaColumns
        LaunchedEffect(related.size, illustColumns, mangaColumns) {
            Log.d(
                "PikuDiag",
                "pixivRelated total=$illustCount+$mangaCount rows=$totalRows " +
                    "columns=$illustColumns/$mangaColumns",
            )
        }
        LaunchedEffect(listState, totalRows) {
            snapshotFlow {
                listState.layoutInfo.visibleItemsInfo.count {
                    (it.key as? String)?.startsWith("related-row-") == true
                }
            }
                .distinctUntilChanged()
                .collect { visibleRows ->
                    Log.d("PikuDiag", "pixivRelated visibleRows=$visibleRows totalRows=$totalRows")
                }
        }
        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(bottom = 96.dp),
        ) {
            item(key = "image", contentType = "image") {
                // 图通栏：左右到边、顶到顶栏下面，不钻到状态栏底下。
                // 共享元素 Box 只包图区本体：topInset 留在外面，hero 形变落点不含状态栏空档
                Column(Modifier.padding(top = topInset)) {
                    Box(
                        Modifier
                            .sharedWorkBounds(sharedKey)
                            .fillMaxWidth()
                            .animateContentSize(),
                    ) {
                        ImagePager(
                            detail = detail,
                            dark = dark,
                            sourceThumbnailUrl = sourceThumbnailUrl,
                            initialImagePage = initialImagePage,
                            knownAspect = knownAspect,
                            prefetchEnabled = prefetchEnabled,
                            fullBleed = true,
                            onImageClick = onImageClick,
                            onImageLongPress = onImageLongPress,
                            onImageShown = onImageShown,
                            onImageLoaded = onImageLoaded,
                            onImageError = onImageError,
                            // pixiv 没有密码、小说与访问门，这几路回调留空
                            onWorkClick = { _, _, _ -> },
                            password = "",
                            onPasswordChange = {},
                            onPasswordSubmit = {},
                            passwordLoading = false,
                            onOpenNovelReader = {},
                            imageTranslated = imageTranslated,
                            imageTranslatingPage = imageTranslatingPage,
                            translatedImages = translatedImages,
                            onPageChanged = onPageChanged,
                        )
                    }
                }
            }
            item(key = "overview", contentType = "overview") {
                Box(
                    Modifier
                        .onGloballyPositioned { loc -> cardBottomPx = loc.boundsInRoot().bottom }
                        .padding(
                            start = PIXIV_CONTENT_PADDING,
                            end = PIXIV_CONTENT_PADDING,
                            top = 14.dp,
                        ),
                ) {
                    OverviewCard(
                        detail = detail,
                        stats = stats,
                        dark = dark,
                        language = language,
                        onAuthorClick = onAuthorClick,
                        authorClickable = authorClickable,
                        onTagClick = onTagClick,
                        customTags = customTags,
                        onToggleCustomTag = onToggleCustomTag,
                        showTranslation = showTranslation,
                        translating = translating,
                        onToggleTranslation = onToggleTranslation,
                        onRetranslate = onRetranslate,
                        showTranslatedTags = showTranslatedTags,
                        tagsTranslating = tagsTranslating,
                        onToggleTagsTranslation = onToggleTagsTranslation,
                        followed = followed,
                        showFollow = showFollow,
                        followSending = followSending,
                        followQuiet = followQuiet,
                        onFollowClick = onFollowClick,
                    )
                }
            }
            relatedItems(
                works = related,
                loading = relatedLoading,
                seedIsManga = detail.isManga,
                illustTitle = illustTitle,
                mangaTitle = mangaTitle,
                illustColumns = illustColumns,
                mangaColumns = mangaColumns,
                horizontalPadding = PIXIV_CONTENT_PADDING,
                onClick = onRelatedClick,
            )
        }
    }
}

/** 概览卡：标题、作者、简介、元信息、标签 */
@Composable
private fun OverviewCard(
    detail: WorkDetail,
    stats: WorkStats?,
    dark: Boolean,
    language: AppLanguage,
    onAuthorClick: () -> Unit,
    authorClickable: Boolean,
    onTagClick: (String) -> Unit,
    customTags: Set<String>,
    onToggleCustomTag: (String) -> Unit,
    showTranslation: Boolean,
    translating: Boolean,
    onToggleTranslation: () -> Unit,
    onRetranslate: () -> Unit,
    showTranslatedTags: Boolean,
    tagsTranslating: Boolean,
    onToggleTagsTranslation: () -> Unit,
    followed: Boolean,
    showFollow: Boolean,
    followSending: Boolean,
    followQuiet: Boolean = false,
    onFollowClick: () -> Unit,
) {
    val shape = RoundedCornerShape(16.dp)
    Column(
        Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(PikuColors.surface)
            .border(BorderStroke(0.5.dp, PikuColors.border), shape)
            .padding(14.dp),
    ) {
        TitleLine(
            detail = detail,
            showTranslation = showTranslation,
            translating = translating,
            onToggleTranslation = onToggleTranslation,
            onRetranslate = onRetranslate,
        )
        Spacer(Modifier.height(10.dp))
        AuthorLine(
            detail = detail,
            stats = stats,
            onAuthorClick = onAuthorClick,
            dark = dark,
            followed = followed,
            showFollow = showFollow,
            followSending = followSending,
            followQuiet = followQuiet,
            onFollowClick = onFollowClick,
            authorClickable = authorClickable,
        )
        DescriptionBlock(
            detail = detail,
            dark = dark,
            showTranslation = showTranslation,
        )
        IllustMetaLine(stats = stats, language = language)
        TagsBlock(
            detail = detail,
            customTags = customTags,
            dark = dark,
            showTranslation = showTranslatedTags,
            tagsTranslating = tagsTranslating,
            onTagClick = onTagClick,
            onToggleCustomTag = onToggleCustomTag,
            onToggleTranslation = onToggleTagsTranslation,
        )
    }
}

@Composable
private fun TitleLine(
    detail: WorkDetail,
    showTranslation: Boolean,
    translating: Boolean,
    onToggleTranslation: () -> Unit,
    onRetranslate: () -> Unit,
) {
    if (detail.title.isBlank()) return
    val titleText = detail.translated?.title
        ?.takeIf { showTranslation && it.isNotBlank() }
        ?: detail.title
    Row(verticalAlignment = Alignment.Top) {
        Text(
            text = titleText,
            color = PikuColors.textPrimary,
            fontSize = 17.sp,
            fontWeight = FontWeight.SemiBold,
            lineHeight = 24.sp,
            modifier = Modifier.weight(1f),
        )
        // 恒显：没有译文时它是「点了去翻」的入口，不能等译文出现才给
        HeadlineTranslateChip(
            shown = showTranslation,
            translating = translating,
            onClick = onToggleTranslation,
            onLongClick = onRetranslate,
            modifier = Modifier.padding(start = 6.dp, top = 2.dp),
        )
    }
}

@Composable
internal fun AuthorLine(
    detail: WorkDetail,
    stats: WorkStats?,
    onAuthorClick: () -> Unit,
    dark: Boolean,
    followed: Boolean,
    showFollow: Boolean,
    followSending: Boolean,
    followQuiet: Boolean = false,
    onFollowClick: () -> Unit,
    authorClickable: Boolean = true,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .clickable(enabled = authorClickable, onClick = onAuthorClick)
            .padding(vertical = 4.dp),
    ) {
        if (!detail.authorAvatarUrl.isNullOrBlank()) {
            AsyncImage(
                model = detail.authorAvatarUrl,
                contentDescription = detail.authorName,
                modifier = Modifier
                    .size(34.dp)
                    .clip(CircleShape)
                    .background(PikuColors.surfaceMuted),
                contentScale = ContentScale.Crop,
            )
            Spacer(Modifier.width(10.dp))
        }
        Column(Modifier.weight(1f)) {
            Text(
                text = detail.authorName,
                color = PikuColors.textPrimary,
                fontSize = 14.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            val account = stats?.authorAccount.orEmpty()
            if (account.isNotBlank()) {
                Text(
                    text = "@$account",
                    color = PikuColors.textSecondary,
                    fontSize = 11.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        // 可进主页的提示：只有名字带箭头，右侧的关注仍是它自己的按钮
        if (authorClickable) {
            Icon(
                imageVector = Icons.AutoMirrored.Outlined.KeyboardArrowRight,
                contentDescription = null,
                tint = PikuColors.textFaint,
                modifier = Modifier.size(16.dp),
            )
        }
        // 关注按钮：与 pixiv 本家同位（作者行右侧）；未登录时整颗不出现
        if (showFollow) {
            Spacer(Modifier.width(10.dp))
            FollowPill(
                followed = followed,
                enabled = !followSending,
                dark = dark,
                quiet = followQuiet,
                onClick = onFollowClick,
            )
        }
    }
}

@Composable
internal fun FollowPill(
    followed: Boolean,
    enabled: Boolean,
    dark: Boolean,
    quiet: Boolean = false,
    onClick: () -> Unit,
) {
    val shape = RoundedCornerShape(13.dp)
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .then(
                if (!followed) {
                    Modifier.shadow(6.dp, shape, ambientColor = ShadowAmbient, spotColor = ShadowSpot)
                } else {
                    Modifier
                },
            )
            .clip(shape)
            .background(
                if (followed) Color.Transparent else if (dark) GlassBarBgDark else GlassBarBgLight,
            )
            .border(
                BorderStroke(
                    0.5.dp,
                    if (followed) PikuColors.border else if (dark) SoftBorderDark else SoftBorderLight,
                ),
                shape,
            )
            .clickable(enabled = enabled, onClick = onClick)
            .padding(start = 12.dp, end = if (quiet && followed) 9.dp else 12.dp, top = 5.dp, bottom = 5.dp),
    ) {
        Text(
            text = stringResource(if (followed) R.string.detail_followed else R.string.detail_follow),
            color = if (followed) PikuColors.textSecondary else PikuColors.textPrimary,
            fontSize = 12.sp,
            fontWeight = FontWeight.Medium,
        )
        if (quiet && followed) {
            Spacer(Modifier.width(3.dp))
            Icon(
                imageVector = Icons.Outlined.Lock,
                contentDescription = stringResource(R.string.detail_follow_quiet_state),
                tint = PikuColors.textSecondary,
                modifier = Modifier.size(10.dp),
            )
        }
    }
}

@Composable
private fun IllustMetaLine(stats: WorkStats?, language: AppLanguage) {
    val source = stats ?: return
    val posted = source.postedAt.takeIf { it.length >= 10 }?.substring(0, 10).orEmpty()
    val size = if (source.width > 0 && source.height > 0) {
        "${source.width}×${source.height}"
    } else {
        ""
    }
    val pages = if (source.pageCount > 1) stringResource(R.string.pixiv_meta_pages, source.pageCount) else ""
    val views = if (source.views > 0) stringResource(R.string.pixiv_meta_views, compactCount(source.views, language)) else ""
    val bookmarks = if (source.bookmarks > 0) stringResource(R.string.pixiv_meta_bookmarks, compactCount(source.bookmarks, language)) else ""
    val postedLabel = if (posted.isNotBlank()) stringResource(R.string.pixiv_meta_posted, posted) else ""
    val parts = listOf(postedLabel, size, pages, views, bookmarks).filter { it.isNotBlank() }
    if (parts.isEmpty()) return
    Spacer(Modifier.height(10.dp))
    Text(
        text = parts.joinToString(" · "),
        color = PikuColors.textSecondary,
        fontSize = 11.sp,
    )
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun BoxScope.BookmarkHeartFab(
    hidden: Boolean,
    favorited: Boolean,
    dark: Boolean,
    onToggle: () -> Unit,
    onLongPress: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val heart = if (dark) HeartDark else HeartLight
    val heartScale = remember { Animatable(1f) }
    LaunchedEffect(favorited) {
        if (favorited) {
            heartScale.snapTo(1.35f)
            heartScale.animateTo(
                1f,
                spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = Spring.StiffnessMedium),
            )
        }
    }
    AnimatedVisibility(
        visible = !hidden,
        modifier = modifier
            .navigationBarsPadding()
            .padding(end = PikuLayout.ScreenInset, bottom = 12.dp),
        enter = fadeIn() + scaleIn(initialScale = 0.8f),
        exit = fadeOut() + scaleOut(targetScale = 0.8f),
    ) {
        val shape = RoundedCornerShape(28.dp)
        Box(
            Modifier
                .size(56.dp)
                .shadow(10.dp, shape, ambientColor = ShadowAmbient, spotColor = ShadowSpot)
                .clip(shape)
                .background(if (dark) GlassBarBgDark else GlassBarBgLight)
                .border(
                    BorderStroke(0.5.dp, if (dark) SoftBorderDark else SoftBorderLight),
                    shape,
                )
                .combinedClickable(onClick = onToggle, onLongClick = onLongPress),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = if (favorited) Icons.Filled.Favorite else Icons.Outlined.FavoriteBorder,
                contentDescription = stringResource(R.string.detail_favorite),
                tint = if (favorited) heart else PikuColors.textSecondary,
                modifier = Modifier
                    .size(24.dp)
                    .graphicsLayer {
                        scaleX = heartScale.value
                        scaleY = heartScale.value
                    },
            )
        }
    }
}

internal val HeartFabBackToTopGap = 64.dp

/**
 * 一格计数：图标 + 数字，不写「浏览/点赞/收藏」这类小字——眼睛、心、书签已经自解释，
 * 写出来只是把一行撑成两行。[label] 只留给无障碍朗读。
 */
@Composable
internal fun StatCell(icon: ImageVector, value: String, label: String, modifier: Modifier) {
    Row(
        modifier,
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = label,
            tint = PikuColors.textSecondary,
            modifier = Modifier.size(15.dp),
        )
        Spacer(Modifier.width(5.dp))
        Text(
            text = value,
            color = PikuColors.textPrimary,
            fontSize = 13.sp,
            fontWeight = FontWeight.SemiBold,
        )
    }
}

/** 投稿时间 · 尺寸 · 张数；三项都没有时整行不出现 */
@Composable
internal fun MetaLine(stats: WorkStats?) {
    val source = stats ?: return
    val posted = source.postedAt.takeIf { it.length >= 10 }?.substring(0, 10).orEmpty()
    val size = if (source.width > 0 && source.height > 0) {
        "${source.width}×${source.height}"
    } else {
        ""
    }
    // 小说按章、插画按张：同一个位置两种量词，章数只有提供它的源会填
    val pages = when {
        source.chapters > 0 -> stringResource(R.string.work_chapter_count, source.chapters)
        source.pageCount > 1 -> stringResource(R.string.pixiv_meta_pages, source.pageCount)
        else -> ""
    }
    val postedLabel = if (posted.isNotBlank()) stringResource(R.string.pixiv_meta_posted, posted) else ""
    val parts = listOf(postedLabel, size, pages).filter { it.isNotBlank() }
    if (parts.isEmpty()) return
    Spacer(Modifier.height(10.dp))
    Text(
        text = parts.joinToString(" · "),
        color = PikuColors.textSecondary,
        fontSize = 11.sp,
    )
}

/** 简介：超过三行折叠出「展开/收起」；原/译由标题行那颗 chip 统一切 */
@Composable
internal fun DescriptionBlock(
    detail: WorkDetail,
    dark: Boolean,
    showTranslation: Boolean,
) {
    if (detail.description.isBlank()) return
    val text = detail.translated?.description
        ?.takeIf { showTranslation && it.isNotBlank() }
        ?: detail.description
    var expanded by remember { mutableStateOf(false) }
    // 折叠态才量溢出：展开后 hasVisualOverflow 恒为 false，会误判成"没有更多"
    var overflowing by remember { mutableStateOf(false) }
    Spacer(Modifier.height(10.dp))
    Text(
        text = linkify(text, dark) { _, _, _ -> },
        color = PikuColors.textSecondary,
        fontSize = 13.sp,
        lineHeight = 20.sp,
        maxLines = if (expanded) Int.MAX_VALUE else 3,
        overflow = TextOverflow.Ellipsis,
        onTextLayout = { result -> if (!expanded) overflowing = result.hasVisualOverflow },
    )
    if (!overflowing && !expanded) return
    Text(
        text = stringResource(
            if (expanded) R.string.detail_show_less else R.string.detail_show_more,
        ),
        color = PikuColors.textPrimary,
        fontSize = 13.sp,
        fontWeight = FontWeight.Medium,
        modifier = Modifier
            .padding(top = 4.dp)
            .clip(RoundedCornerShape(8.dp))
            .clickable { expanded = !expanded }
            .padding(vertical = 2.dp),
    )
}

/**
 * 标签：点一个去搜这个标签，右侧「+」加入个人标签（存进 PIXIV 那一份）。
 * 与 poipiku 详情页共用 [TagFlow]，差异只在归档到哪个源。
 * 「原/译」独立于正文统一切换：chip 常驻（有文本模型才出），默认态由「自动翻译标签」设置决定。
 */
@Composable
internal fun TagsBlock(
    detail: WorkDetail,
    customTags: Set<String>,
    dark: Boolean,
    showTranslation: Boolean,
    tagsTranslating: Boolean,
    onTagClick: (String) -> Unit,
    onToggleCustomTag: (String) -> Unit,
    onToggleTranslation: () -> Unit,
) {
    if (detail.tags.isEmpty()) return
    Spacer(Modifier.height(12.dp))
    val shown = tagsTranslationShown(showTranslation, detail.tags, detail.translated?.tags)
    TagFlow(
        tags = detail.tags,
        customTags = customTags,
        dark = dark,
        onTagClick = onTagClick,
        onToggleCustomTag = onToggleCustomTag,
        displayTags = detail.translated?.tags?.takeIf { shown } ?: detail.tags,
        trailing = {
            TagsTranslateChip(
                shown = shown,
                translating = tagsTranslating,
                onClick = onToggleTranslation,
            )
        },
    )
}

private fun LazyListScope.relatedItems(
    works: List<Work>,
    loading: Boolean,
    seedIsManga: Boolean,
    illustTitle: String,
    mangaTitle: String,
    illustColumns: Int,
    mangaColumns: Int,
    horizontalPadding: Dp,
    onClick: (Work) -> Unit,
) {
    if (works.isEmpty() && !loading) return
    val illusts = works.filterNot { it.isManga }
    val mangas = works.filter { it.isManga }
    if (seedIsManga) {
        if (mangas.isNotEmpty()) {
            relatedSection(
                label = "manga",
                title = mangaTitle,
                works = mangas,
                columns = mangaColumns,
                mangaCard = true,
                showPlaceholder = false,
                horizontalPadding = horizontalPadding,
                onClick = onClick,
            )
        }
        if (illusts.isNotEmpty() || loading) {
            relatedSection(
                label = "illust",
                title = illustTitle,
                works = illusts,
                columns = illustColumns,
                mangaCard = false,
                showPlaceholder = true,
                horizontalPadding = horizontalPadding,
                onClick = onClick,
            )
        }
    } else {
        if (illusts.isNotEmpty() || loading) {
            relatedSection(
                label = "illust",
                title = illustTitle,
                works = illusts,
                columns = illustColumns,
                mangaCard = false,
                showPlaceholder = true,
                horizontalPadding = horizontalPadding,
                onClick = onClick,
            )
        }
        if (mangas.isNotEmpty()) {
            relatedSection(
                label = "manga",
                title = mangaTitle,
                works = mangas,
                columns = mangaColumns,
                mangaCard = true,
                showPlaceholder = false,
                horizontalPadding = horizontalPadding,
                onClick = onClick,
            )
        }
    }
}

private fun LazyListScope.relatedSection(
    label: String,
    title: String,
    works: List<Work>,
    columns: Int,
    mangaCard: Boolean,
    showPlaceholder: Boolean,
    horizontalPadding: Dp,
    onClick: (Work) -> Unit,
) {
    item(key = "related-header-$label", contentType = "related-header") {
        Box(Modifier.padding(horizontal = horizontalPadding)) {
            RelatedHeader(title)
        }
    }
    if (works.isEmpty()) {
        if (showPlaceholder) {
            item(key = "related-placeholder-$label", contentType = "related-placeholder") {
                Box(Modifier.padding(horizontal = horizontalPadding)) {
                    RelatedPlaceholderRow()
                }
            }
        }
        return
    }
    val rows = works.chunked(columns)
    items(
        count = rows.size,
        key = { index -> "related-row-$label-${rows[index].first().id}" },
        contentType = { "related-row" },
    ) { index ->
        val row = rows[index]
        Row(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = horizontalPadding),
        ) {
            row.forEach { work ->
                val cardModifier = Modifier.weight(1f)
                if (mangaCard) {
                    RelatedMangaCard(work, onClick, cardModifier)
                } else {
                    RelatedThumbCard(work, onClick, cardModifier)
                }
            }
            repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
        }
    }
}

@Composable
private fun RelatedHeader(text: String) {
    Spacer(Modifier.height(18.dp))
    Text(
        text = text,
        color = PikuColors.textPrimary,
        fontSize = 14.sp,
        fontWeight = FontWeight.SemiBold,
    )
    Spacer(Modifier.height(10.dp))
}

@Composable
private fun RelatedPlaceholderRow() {
    val pulse by rememberSkeletonPulse("relatedWorks")
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val columns = (maxWidth / RELATED_THUMB_COLUMN_WIDTH).toInt().coerceIn(2, 4)
        Row {
            repeat(columns) {
                SkeletonBlock(
                    pulse = pulse,
                    modifier = Modifier
                        .weight(1f)
                        .aspectRatio(1f),
                    shape = RectangleShape,
                )
            }
        }
    }
}

@Composable
private fun RelatedThumbCard(
    work: Work,
    onClick: (Work) -> Unit,
    modifier: Modifier,
) {
    Box(
        modifier
            .background(PikuColors.surfaceSoft)
            .aspectRatio(1f)
            .clickable { onClick(work) },
    ) {
        AsyncImage(
            model = work.thumbnailUrl,
            contentDescription = work.title,
            modifier = Modifier
                .fillMaxSize()
                .imageTone(PikuColors.thumbnailImageTone),
            contentScale = ContentScale.Crop,
        )
        if (work.imageCount > 1) {
            WorkImageCountBadge(
                count = work.imageCount,
                modifier = Modifier.align(Alignment.TopEnd).padding(6.dp),
            )
        }
    }
}

@Composable
private fun RelatedMangaCard(
    work: Work,
    onClick: (Work) -> Unit,
    modifier: Modifier,
) {
    Column(
        modifier.clickable { onClick(work) },
    ) {
        Box(
            Modifier
                .fillMaxWidth()
                .aspectRatio(1f)
                .background(PikuColors.surfaceSoft),
        ) {
            AsyncImage(
                model = work.thumbnailUrl,
                contentDescription = work.title,
                modifier = Modifier
                    .fillMaxSize()
                    .imageTone(PikuColors.thumbnailImageTone),
                contentScale = ContentScale.Crop,
            )
            if (work.imageCount > 1) {
                WorkImageCountBadge(
                    count = work.imageCount,
                    modifier = Modifier.align(Alignment.TopEnd).padding(6.dp),
                )
            }
        }
        Column(Modifier.padding(horizontal = 8.dp, vertical = 7.dp)) {
            Text(
                text = work.title,
                color = PikuColors.textPrimary,
                fontSize = 11.sp,
                lineHeight = 14.sp,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(3.dp))
            Text(
                text = work.authorName,
                color = PikuColors.textSecondary,
                fontSize = 10.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/**
 * 计数缩写：中日按万/亿，英文按 K/M。
 * 固定用 US locale 格式化小数，避免系统语言把「21.8万」写成「21,8万」。
 */
internal fun compactCount(value: Int, language: AppLanguage): String {
    if (value < 10_000) return value.toString()
    return if (language == AppLanguage.EN) {
        when {
            value >= 1_000_000 -> "%.1fM".format(Locale.US, value / 1_000_000f)
            else -> "%.1fK".format(Locale.US, value / 1_000f)
        }
    } else {
        when {
            value >= 100_000_000 -> "%.1f亿".format(Locale.US, value / 100_000_000f)
            else -> "%.1f万".format(Locale.US, value / 10_000f)
        }
    }
}
