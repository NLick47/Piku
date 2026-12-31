package com.piku.client.core.ui.shell
import com.piku.client.source.pixiv.ui.detail.BookmarkHeartFab
import com.piku.client.source.pixiv.ui.detail.HeartFabBackToTopGap
import com.piku.client.source.pixiv.ui.detail.PixivDetailContent
import com.piku.client.source.pixiv.ui.novel.NovelDetailContent
import com.piku.client.core.ui.novelcache.novelCacheReaderStatus

import android.Manifest
import android.content.ClipData
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Environment
import android.util.Log
import android.net.Uri
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Article
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.OpenInBrowser
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.piku.client.R
import com.piku.client.core.storage.media.ShareTargets
import com.piku.client.core.download.DownloadStatus
import com.piku.client.core.model.Work
import com.piku.client.core.model.WorkKind
import com.piku.client.core.model.WorkSource
import com.piku.client.core.model.key
import com.piku.client.core.ui.detail.ArchiveExportSheet
import com.piku.client.core.ui.detail.ArchiveExportEvent
import com.piku.client.core.ui.detail.DETAIL_TOP_BAR_HEIGHT
import com.piku.client.core.ui.detail.DetailActionDock
import com.piku.client.source.poipiku.ui.detail.DetailSkeleton
import com.piku.client.core.ui.detail.DetailTopBar
import com.piku.client.core.ui.common.FeedbackHost
import com.piku.client.core.ui.common.MoreMenuAction
import com.piku.client.core.ui.common.quietFollowMenuActions
import com.piku.client.core.ui.shell.BackToTopFab
import com.piku.client.core.ui.shell.scrollToTopSmart
import com.piku.client.core.ui.detail.FavoriteSheet
import com.piku.client.core.ui.detail.PixivMirrorActions
import com.piku.client.core.reader.ViewerOverlay
import com.piku.client.core.reader.FullNovelViewer
import com.piku.client.core.reader.ImageActionSheet
import com.piku.client.core.reader.ReaderImageActionSheet
import com.piku.client.app.navigation.workSharedKey
import com.piku.client.core.ui.theme.BlobPinkDark
import com.piku.client.core.ui.theme.BlobPinkLight
import com.piku.client.core.ui.theme.BlobPurpleDark
import com.piku.client.core.ui.theme.BlobPurpleLight
import com.piku.client.core.ui.theme.BlobWarmDark
import com.piku.client.core.ui.theme.BlobWarmLight
import com.piku.client.core.ui.theme.HomeBgBottomDark
import com.piku.client.core.ui.theme.HomeBgBottomLight
import com.piku.client.core.ui.theme.HomeBgTopDark
import com.piku.client.core.ui.theme.HomeBgTopLight
import com.piku.client.core.ui.theme.LocalDarkTheme
import com.piku.client.core.ui.theme.PikuColors
import kotlinx.coroutines.launch

/** 滚过这个距离（约半屏）显示回顶悬浮按钮；直跳阈值走首页同款语义（HomeContent.scrollToTopSmart） */
private val DETAIL_BACK_TO_TOP_AFTER = 300.dp
private val DETAIL_DOCK_BACK_TO_TOP_GAP = 64.dp
private val DETAIL_DOCK_SNACKBAR_CLEARANCE = 76.dp
private const val DETAIL_GO_TOP_ANIMATE_MAX_INDEX = 6

@Composable
internal fun SourceWorkDetailScreen(
    work: Work,
    onBack: () -> Unit,
    /** 顶栏「回首页」：弹回首页（跨过中间的收藏/历史等页面），与 poipiku 详情同语义 */
    onHomeClick: () -> Unit,
    onOpenAuthor: (Work) -> Unit,
    authorClickable: Boolean = true,
    /** 点相关作品：压栈进新详情；栈深上限由导航层统一把关 */
    onRelatedClick: (Work) -> Unit,
    onOpenDownload: (Work) -> Unit = {},
    onOpenDownloads: () -> Unit = {},
    onPoipikuWorkClick: (Long, Long) -> Unit,
    onTagClick: (String) -> Unit,
    /** 登录墙的「去登录」：进 pixiv 登录页；登录成功弹回本页后 VM 自动重拉 */
    onLoginClick: () -> Unit,
    viewModel: SourceWorkDetailViewModel = hiltViewModel(key = "source-detail-${work.key}"),
) {
    val dark = LocalDarkTheme.current
    LaunchedEffect(work.id) { viewModel.load(work) }
    // VM 随返回栈条目驻留：退出时释放图片翻译位图等重体量状态（见 release 注释）
    DisposableEffect(work.id) {
        onDispose { viewModel.release() }
    }

    val state by viewModel.ui.collectAsState()
    val mangaSettings by viewModel.mangaReaderSettings.collectAsStateWithLifecycle()
    var viewerPage by remember(work.id) { mutableStateOf(-1) }
    var imageActionPage by remember(work.id) { mutableStateOf(-1) }
    var favoriteSheetVisible by remember(work.id) { mutableStateOf(false) }
    var heartFabHidden by remember(work.id) { mutableStateOf(false) }
    // 图区已上屏的图：看图器拿它当零延迟垫底，不依赖任何缓存命中
    val shownPainters = remember(work.id) { mutableStateMapOf<Int, Painter>() }
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }
    val savePermissionMessage = stringResource(R.string.detail_save_permission_denied)
    val clipboard = LocalClipboardManager.current
    val linkCopiedMessage = stringResource(R.string.detail_link_copied)
    val descriptionCopiedMessage = stringResource(R.string.detail_description_copied)
    val workUrl = remember(work) { viewModel.webUrlFor(work) }

    // 保存权限（Q 以下）：与 poipiku 详情同一套 launcher + 待办标记
    var pendingSavePage by remember { mutableStateOf(-1) }
    var pendingSaveAll by remember { mutableStateOf(false) }
    var pendingArchiveOpen by remember { mutableStateOf(false) }
    fun hasSavePermission(): Boolean =
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q ||
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.WRITE_EXTERNAL_STORAGE,
            ) == PackageManager.PERMISSION_GRANTED
    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted ->
        val page = pendingSavePage
        val openArchive = pendingArchiveOpen
        when {
            granted && openArchive -> viewModel.openArchiveSheet()
            granted && pendingSaveAll -> viewModel.saveAllImages()
            granted && page >= 0 -> viewModel.saveImage(page)
            !granted && (page >= 0 || pendingSaveAll || openArchive) ->
                scope.launch { snackbarHostState.showSnackbar(savePermissionMessage) }
        }
        pendingSavePage = -1
        pendingSaveAll = false
        pendingArchiveOpen = false
    }
    fun requestSaveImage(page: Int) {
        if (hasSavePermission()) {
            viewModel.saveImage(page)
        } else {
            pendingSavePage = page
            permissionLauncher.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE)
        }
    }
    fun requestSaveAllImages() {
        if (hasSavePermission()) {
            viewModel.saveAllImages()
        } else {
            pendingSaveAll = true
            permissionLauncher.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE)
        }
    }
    fun requestOpenArchive() {
        if (hasSavePermission()) {
            viewModel.openArchiveSheet()
        } else {
            pendingArchiveOpen = true
            permissionLauncher.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE)
        }
    }

    LaunchedEffect(work.id) {
        viewModel.shareSheetDismiss.collect { imageActionPage = -1 }
    }

    LaunchedEffect(work.id) {
        viewModel.archiveEvents.collect { event ->
            when (event) {
                is ArchiveExportEvent.Download -> {
                    val started = enqueueArchiveDownload(context, work, event.url)
                    scope.launch {
                        snackbarHostState.showSnackbar(
                            context.getString(
                                if (started) R.string.archive_started else R.string.archive_download_failed,
                            ),
                        )
                    }
                }
            }
        }
    }

    // 分享准备完成 → 拉起分享（定向不可解析静静回落系统面板；只有确认未安装才提示）——与 poipiku 同逻辑
    val shareRequest by viewModel.shareRequest.collectAsState()
    LaunchedEffect(shareRequest) {
        val request = shareRequest ?: return@LaunchedEffect
        val target = request.targetPackage
        fun baseIntent(): Intent = Intent(Intent.ACTION_SEND).apply {
            type = "image/*"
            putExtra(Intent.EXTRA_STREAM, request.uri)
            if (request.shareText.isNotBlank()) putExtra(Intent.EXTRA_TEXT, request.shareText)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            clipData = ClipData.newUri(context.contentResolver, "shared_image", request.uri)
        }
        fun openChooser(): Boolean = runCatching {
            context.startActivity(Intent.createChooser(baseIntent(), null))
            true
        }.getOrDefault(false)
        try {
            if (target != null) {
                val targeted = baseIntent().apply { setPackage(target) }
                val launched = if (ShareTargets.isResolvable(context, targeted)) {
                    runCatching {
                        context.startActivity(targeted)
                        true
                    }.getOrDefault(false)
                } else {
                    false
                }
                if (!launched) {
                    if (!ShareTargets.isInstalled(context, target)) {
                        val appName = when (target) {
                            ShareTargets.WECHAT -> context.getString(R.string.detail_share_wechat)
                            ShareTargets.QQ -> context.getString(R.string.detail_share_qq)
                            else -> target
                        }
                        scope.launch {
                            snackbarHostState.showSnackbar(
                                context.getString(R.string.detail_share_target_missing, appName),
                            )
                        }
                    }
                    if (!openChooser()) {
                        scope.launch {
                            snackbarHostState.showSnackbar(context.getString(R.string.detail_share_failed))
                        }
                    }
                }
            } else {
                if (!openChooser()) {
                    scope.launch {
                        snackbarHostState.showSnackbar(context.getString(R.string.detail_share_failed))
                    }
                }
            }
        } finally {
            imageActionPage = -1
            viewModel.clearShareRequest()
        }
    }

    // 与 poipiku 详情页同款背景：渐变 + 三团装饰光斑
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
        Canvas(Modifier.fillMaxSize()) {
            val blobPurple = if (dark) BlobPurpleDark else BlobPurpleLight
            val blobWarm = if (dark) BlobWarmDark else BlobWarmLight
            val blobPink = if (dark) BlobPinkDark else BlobPinkLight
            fun blob(color: Color, cx: Float, cy: Float, radius: Float) {
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(color, Color.Transparent),
                        center = Offset(cx, cy),
                        radius = radius,
                    ),
                    radius = radius,
                    center = Offset(cx, cy),
                )
            }
            blob(blobPurple, size.width + 10.dp.toPx(), 210.dp.toPx(), 130.dp.toPx())
            blob(blobWarm, 0f, 400.dp.toPx(), 100.dp.toPx())
            blob(blobPink, size.width, 620.dp.toPx(), 90.dp.toPx())
        }

        val detail = state.detail
        // 顶栏是浮层，所有状态下常驻（与 poipiku 详情同构）；内容顶部按顶栏高度让位
        val scrollState = rememberScrollState()
        val listState = rememberLazyListState()
        val lazyDetail = work.kind != WorkKind.NOVEL
        LaunchedEffect(lazyDetail, work.kind, work.source) {
            Log.d(
                "PikuDiag",
                "detail scroll mode=${if (lazyDetail) "lazy" else "scroll"} " +
                    "kind=${work.kind} source=${work.source}",
            )
        }
        val scrolled by remember(lazyDetail) {
            derivedStateOf {
                if (lazyDetail) {
                    listState.firstVisibleItemIndex > 0 || listState.firstVisibleItemScrollOffset > 0
                } else {
                    scrollState.value > 0
                }
            }
        }
        // 回顶 FAB：滚过约半屏出现、滚动进行中隐藏（与首页同款），看图器/阅读器盖过它
        val isScrolling = remember { mutableStateOf(false) }
        LaunchedEffect(scrollState, listState, lazyDetail) {
            snapshotFlow {
                if (lazyDetail) listState.isScrollInProgress else scrollState.isScrollInProgress
            }.collect { isScrolling.value = it }
        }
        val backToTopAfterPx = with(LocalDensity.current) { DETAIL_BACK_TO_TOP_AFTER.toPx() }
        val showBackToTop = remember(backToTopAfterPx, lazyDetail) {
            derivedStateOf {
                if (lazyDetail) {
                    listState.firstVisibleItemIndex > 0 ||
                        listState.firstVisibleItemScrollOffset > backToTopAfterPx
                } else {
                    scrollState.value > backToTopAfterPx
                }
            }
        }
        val topInset = WindowInsets.statusBars.asPaddingValues().calculateTopPadding() +
            DETAIL_TOP_BAR_HEIGHT + 12.dp
        val showDock = detail != null &&
            state.detailActionDock &&
            (state.downloadSupported || state.archiveSupported)
        val showHeartFab = detail != null &&
            work.source == WorkSource.PIXIV &&
            work.kind != WorkKind.NOVEL

        when {
            state.loading && detail == null -> DetailSkeleton(topInset = topInset)
            state.failed || detail == null -> Column(
                Modifier.align(Alignment.Center),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                if (state.loginRequired) {
                    // 登录墙：登录限定作品未登录打开 / 会话失效。文案与 poipiku 登录门同源
                    Text(
                        text = stringResource(R.string.detail_gate_login_title),
                        color = PikuColors.textSecondary,
                        fontSize = 13.sp,
                    )
                    Text(
                        text = stringResource(R.string.detail_gate_login_action),
                        color = PikuColors.accent,
                        fontSize = 13.sp,
                        modifier = Modifier
                            .padding(top = 10.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .clickable(onClick = onLoginClick)
                            .padding(horizontal = 12.dp, vertical = 6.dp),
                    )
                } else {
                    Text(
                        text = stringResource(state.errorRes ?: R.string.home_error_network),
                        color = PikuColors.textSecondary,
                        fontSize = 13.sp,
                    )
                    Text(
                        text = stringResource(R.string.common_retry),
                        color = PikuColors.accent,
                        fontSize = 13.sp,
                        modifier = Modifier
                            .padding(top = 10.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .clickable { viewModel.load(work, force = true) }
                            .padding(horizontal = 12.dp, vertical = 6.dp),
                    )
                }
            }
            // 小说与插画是两套版式：小说没有图区，正文交给阅读器
            else -> if (work.kind == WorkKind.NOVEL) {
                NovelDetailContent(
                    work = work,
                    detail = detail,
                    stats = state.stats,
                    dark = dark,
                    language = state.language,
                    topInset = topInset,
                    scrollState = scrollState,
                    sharedKey = workSharedKey(work.authorId, work.id),
                    customTags = state.customTags.toSet(),
                    novelBodyLoading = state.novelBodyLoading,
                    onReadClick = viewModel::openNovelReader,
                    onTagClick = onTagClick,
                    onToggleCustomTag = viewModel::toggleCustomTag,
                    onAuthorClick = {
                        onOpenAuthor(work.copy(authorUser = detail.authorUser.ifBlank { work.authorUser }))
                    },
                    authorClickable = work.source != WorkSource.AO3 || detail.authorUser.isNotBlank(),
                    isFavorite = state.isFavorite,
                    cloudSynced = state.cloudSynced,
                    onBookmarkToggle = { viewModel.toggleFavorite() },
                    onBookmarkLongPress = { favoriteSheetVisible = true },
                    followed = state.followed,
                    showFollow = state.loggedIn && work.source == WorkSource.PIXIV && work.authorId > 0,
                    followSending = state.followSending,
                    followQuiet = state.followQuiet,
                    onFollowClick = viewModel::toggleFollow,
                    showTranslation = state.showTranslationAll,
                    translating = state.translating,
                    onToggleTranslation = viewModel::onTopBarTranslateClick,
                    onRetranslate = viewModel::onRetranslate,
                    showTranslatedTags = state.showTranslatedTags,
                    tagsTranslating = state.tagsTranslating,
                    onToggleTagsTranslation = viewModel::onToggleTagsTranslation,
                    statusRes = state.novelStatusRes,
                    cacheState = state.cache,
                    onCacheAction = viewModel::onCacheAction,
                )
            } else {
                // pixiv 走自己的版面：图通栏置顶 + 概览卡（计数/元信息），与 poipiku 互不干涉
                PixivDetailContent(
                    detail = detail,
                    stats = state.stats,
                    dark = dark,
                    sharedKey = workSharedKey(work.authorId, work.id),
                    language = state.language,
                    listState = listState,
                    topInset = topInset,
                    sourceThumbnailUrl = work.thumbnailUrl,
                    initialImagePage = state.imageProgressPage,
                    // 列表卡带了作品真实宽高：图区首帧就按真比例摆，别按方裁缩略图的比例摆
                    knownAspect = work.thumbAspectOrNull(),
                    prefetchEnabled = viewerPage < 0,
                    onImageShown = { page, painter -> shownPainters[page] = painter },
                    onImageLoaded = viewModel::onImageLoaded,
                    onImageError = viewModel::onImageError,
                    // 点击随时放行：viewerImages 在页表没回来时用屏上打底图兜底，页表到了自动补全
                    onImageClick = { page ->
                        val images = viewModel.viewerImages
                        if (images.isNotEmpty()) {
                            val item = images.getOrNull(page)
                            Log.d(
                                "PikuDiag",
                                "viewer open page=$page pagesReady=${state.pages.isNotEmpty()} " +
                                    "underlay=${item?.thumbnailUrl} full=${item?.fullUrl}",
                            )
                            viewModel.requestLazyPage(page)
                            viewerPage = page
                        }
                    },
                    // 长按给保存/分享用，要等页表
                    onImageLongPress = { page -> if (state.pages.isNotEmpty()) imageActionPage = page },
                    onTagClick = onTagClick,
                    customTags = state.customTags.toSet(),
                    onToggleCustomTag = viewModel::toggleCustomTag,
                    onAuthorClick = {
                        onOpenAuthor(work.copy(authorUser = detail.authorUser.ifBlank { work.authorUser }))
                    },
                    authorClickable = authorClickable,
                    imageTranslated = state.showTranslatedImage,
                    imageTranslatingPage = state.imageTranslatingPage,
                    translatedImages = state.translatedImages,
                    onPageChanged = viewModel::onImagePageChanged,
                    showTranslation = state.showTranslationAll,
                    translating = state.translating,
                    onToggleTranslation = viewModel::onTopBarTranslateClick,
                    onRetranslate = viewModel::onRetranslate,
                    showTranslatedTags = state.showTranslatedTags,
                    tagsTranslating = state.tagsTranslating,
                    onToggleTagsTranslation = viewModel::onToggleTagsTranslation,
                    related = state.related,
                    relatedLoading = state.relatedLoading,
                    onRelatedClick = onRelatedClick,
                    isFavorite = state.isFavorite,
                    followed = state.followed,
                    showFollow = state.loggedIn && work.source == WorkSource.PIXIV && work.authorId > 0,
                    followSending = state.followSending,
                    followQuiet = state.followQuiet,
                    onBookmarkToggle = viewModel::toggleFavorite,
                    onBookmarkLongPress = { favoriteSheetVisible = true },
                    onFollowClick = viewModel::toggleFollow,
                    onHeartFabHiddenChange = { heartFabHidden = it },
                )
            }
        }

        if (imageActionPage >= 0) {
            val wechatInstalled = remember(context) { ShareTargets.isInstalled(context, ShareTargets.WECHAT) }
            val qqInstalled = remember(context) { ShareTargets.isInstalled(context, ShareTargets.QQ) }
            val wechatIcon = remember(context) { ShareTargets.appIcon(context, ShareTargets.WECHAT) }
            val qqIcon = remember(context) { ShareTargets.appIcon(context, ShareTargets.QQ) }
            // 用户中途划掉面板 = 取消分享：中断下载，避免关了面板分享面板又弹出来
            val dismissAction = {
                if (state.sharingImage) viewModel.cancelShare()
                imageActionPage = -1
            }
            val saveAction = {
                val page = imageActionPage
                imageActionPage = -1
                requestSaveImage(page)
            }
            val saveAllAction = {
                imageActionPage = -1
                requestSaveAllImages()
            }
            val shareWechat = {
                if (imageActionPage >= 0) viewModel.shareImage(imageActionPage, ShareTargets.WECHAT)
            }
            val shareQq = {
                if (imageActionPage >= 0) viewModel.shareImage(imageActionPage, ShareTargets.QQ)
            }
            val shareMore = {
                if (imageActionPage >= 0) viewModel.shareImage(imageActionPage, null)
            }
            val translateAction = {
                val page = imageActionPage
                imageActionPage = -1
                if (page >= 0) viewModel.onImageTranslateClick(page)
            }
            val translateLoading = state.imageTranslatingPage == imageActionPage
            val translateEnabled = state.imageTranslatingPage == null
            val translateTranslated = state.translatedImages.containsKey(imageActionPage)
            val translateShowing = state.showTranslatedImage
            if (viewerPage >= 0) {
                ReaderImageActionSheet(
                    imageCount = state.pages.size,
                    sharingImage = state.sharingImage,
                    sharingTargetPackage = state.sharingTargetPackage,
                    wechatInstalled = wechatInstalled,
                    qqInstalled = qqInstalled,
                    wechatIcon = wechatIcon,
                    qqIcon = qqIcon,
                    translateAvailable = state.hasImageModel,
                    translateLoading = translateLoading,
                    translateEnabled = translateEnabled,
                    translateTranslated = translateTranslated,
                    translateShowingTranslation = translateShowing,
                    onDismiss = dismissAction,
                    onSave = saveAction,
                    onTranslate = translateAction,
                    onSaveAll = saveAllAction,
                    onShareToWechat = shareWechat,
                    onShareToQQ = shareQq,
                    onShareMore = shareMore,
                )
            } else {
                ImageActionSheet(
                    dark = dark,
                    imageCount = state.pages.size,
                    sharingImage = state.sharingImage,
                    sharingTargetPackage = state.sharingTargetPackage,
                    wechatInstalled = wechatInstalled,
                    qqInstalled = qqInstalled,
                    wechatIcon = wechatIcon,
                    qqIcon = qqIcon,
                    translateAvailable = state.hasImageModel,
                    translateLoading = translateLoading,
                    translateEnabled = translateEnabled,
                    translateTranslated = translateTranslated,
                    translateShowingTranslation = translateShowing,
                    onDismiss = dismissAction,
                    onSave = saveAction,
                    onTranslate = translateAction,
                    onShareToWechat = shareWechat,
                    onShareToQQ = shareQq,
                    onShareMore = shareMore,
                    onSaveAll = saveAllAction,
                )
            }
        }

        // 相关作品点开 = 导航层压栈新的 SOURCE_DETAIL（每层独立 VM），本层不再自己叠浮层

        // 层级与 poipiku 详情一致：顶栏先渲染，看图器盖过它，Snackbar 盖过看图器
        if (showDock) {
            DetailActionDock(
                download = state.download,
                downloadSupported = state.downloadSupported,
                archiveSupported = state.archiveSupported,
                favorited = state.isFavorite,
                dark = dark,
                showGuideHint = state.dockGuideVisible,
                onPrimaryClick = {
                    when (state.download?.status) {
                        DownloadStatus.QUEUED, DownloadStatus.DOWNLOADING -> onOpenDownloads()
                        DownloadStatus.COMPLETED -> onOpenDownload(work)
                        else -> viewModel.onDownloadAction()
                    }
                },
                onPauseClick = viewModel::onDownloadAction,
                onArchive = ::requestOpenArchive,
                onFavoriteClick = viewModel::toggleFavorite,
                onFavoriteLongClick = { favoriteSheetVisible = true },
                onDismissGuide = viewModel::dismissDockGuide,
                modifier = Modifier.align(Alignment.BottomCenter),
            )
        }
        if (showHeartFab) {
            BookmarkHeartFab(
                hidden = heartFabHidden,
                favorited = state.isFavorite,
                dark = dark,
                onToggle = viewModel::toggleFavorite,
                onLongPress = { favoriteSheetVisible = true },
                modifier = Modifier.align(Alignment.BottomEnd),
            )
        }
        BackToTopFab(
            showFab = showBackToTop,
            isScrolling = isScrolling,
            onGoTop = {
                if (lazyDetail) {
                    scope.launch {
                        if (listState.firstVisibleItemIndex > DETAIL_GO_TOP_ANIMATE_MAX_INDEX) {
                            listState.scrollToItem(0)
                        } else {
                            listState.animateScrollToItem(0)
                        }
                    }
                } else {
                    scrollState.scrollToTopSmart(scope)
                }
            },
            dark = dark,
            bottomExtra = when {
                showDock -> DETAIL_DOCK_BACK_TO_TOP_GAP
                showHeartFab && !heartFabHidden -> HeartFabBackToTopGap
                else -> 0.dp
            },
        )
        DetailTopBar(
            onBack = onBack,
            onHomeClick = onHomeClick,
            dark = dark,
            modifier = Modifier.align(Alignment.TopCenter),
            scrolled = scrolled,
            title = detail?.translated?.title
                ?.takeIf { state.showTranslationAll }
                ?: detail?.title.orEmpty(),
            titleVisible = scrolled,
            menuGroups = buildList {
                val description = detail?.description.orEmpty()
                add(
                    buildList {
                        add(
                            MoreMenuAction(
                                label = stringResource(R.string.detail_copy_link),
                                icon = Icons.Outlined.ContentCopy,
                            ) {
                                clipboard.setText(AnnotatedString(workUrl))
                                scope.launch { snackbarHostState.showSnackbar(linkCopiedMessage) }
                            },
                        )
                        if (description.isNotBlank()) {
                            add(
                                MoreMenuAction(
                                    label = stringResource(R.string.detail_copy_description),
                                    icon = Icons.AutoMirrored.Outlined.Article,
                                ) {
                                    clipboard.setText(AnnotatedString(description))
                                    scope.launch {
                                        snackbarHostState.showSnackbar(descriptionCopiedMessage)
                                    }
                                },
                            )
                        }
                        add(
                            MoreMenuAction(
                                label = stringResource(R.string.detail_open_browser),
                                icon = Icons.Outlined.OpenInBrowser,
                            ) {
                                runCatching {
                                    context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(workUrl)))
                                }
                            },
                        )
                    },
                )
                if (state.loggedIn && work.source == WorkSource.PIXIV && work.authorId > 0) {
                    add(
                        quietFollowMenuActions(
                            followed = state.followed,
                            followQuiet = state.followQuiet,
                            followSending = state.followSending,
                            onQuietFollow = { viewModel.setFollowQuiet(true) },
                            onMakePublic = { viewModel.setFollowQuiet(false) },
                            onUnfollow = viewModel::toggleFollow,
                        ),
                    )
                }
            },
        )
        ViewerOverlay(
            page = viewerPage.takeIf { it >= 0 },
            images = viewModel.viewerImages,
            title = work.title,
            settings = mangaSettings,
            onSettingsChange = viewModel::setMangaReaderSettings,
            previews = shownPainters,
            onClose = { viewerPage = -1 },
            onLongPressImage = { page -> imageActionPage = page },
            hasImageModel = state.hasImageModel,
            imageTranslating = state.imageTranslatingPage != null,
            imageTranslated = state.showTranslatedImage,
            translatedImages = state.translatedImages,
            onImageTranslateClick = viewModel::onImageTranslateClick,
            onPageChanged = viewModel::onImagePageChanged,
            hdPages = state.hdPages,
            onHdToggle = viewModel::onHdToggle,
            hintSeen = viewModel::mangaHintSeen,
            markHintSeen = viewModel::markMangaHintSeen,
            onReplayHints = viewModel::resetMangaHints,
            onImageError = viewModel::onImageError,
            onImageLoaded = viewModel::onImageLoaded,
        )
        // 阅读器盖在顶栏与详情之上，与 poipiku 详情页同级
        // 分章源（AO3）的正文在 chapters 里、novelText 为空：两者有一个就够开阅读器
        if (state.novelReaderOpen && (state.novelText.isNotBlank() || state.novelChapters.isNotEmpty())) {
            val chaptered = state.novelChapters.size > 1
            val chapterIndex = state.novelChapterIndex
            val activeSource = if (chaptered) {
                state.novelChapters.getOrNull(chapterIndex)?.text.orEmpty()
            } else {
                state.novelText
            }
            val cachedNovel = detail?.translated?.novelText
            val translationBody = state.novelChapterTranslations[chapterIndex]
                ?: if (!chaptered) cachedNovel else null
            val showingTranslation = state.novelTranslationShowing(chapterIndex)
            FullNovelViewer(
                text = if (chaptered || !showingTranslation) {
                    state.novelText
                } else {
                    translationBody ?: state.novelText
                },
                title = detail?.translated?.title
                    ?.takeIf { state.showTranslationAll && it.isNotBlank() }
                    ?: detail?.title.orEmpty(),
                settings = state.novelReaderSettings,
                initialPercent = state.novelProgressPercent,
                onProgressSave = viewModel::saveNovelProgress,
                onSettingsChange = viewModel::setNovelReaderSettings,
                onClose = viewModel::closeNovelReader,
                onWorkClick = { authorId, workId, _ -> onPoipikuWorkClick(authorId, workId) },
                chapters = state.novelChapters,
                chapterTranslations = if (chaptered && state.novelTranslationShown) {
                    state.novelChapters.indices.map { state.novelChapterTranslations[it] }
                } else {
                    emptyList()
                },
                translationAvailable = activeSource.isNotBlank() &&
                    (state.hasNovelModel || cachedNovel != null),
                novelStale = cachedNovel != null && !state.hasNovelModel,
                showTranslation = showingTranslation,
                novelStreamProgress = state.novelStreamProgress,
                onToggleTranslation = viewModel::onReaderTranslateToggle,
                onChapterChanged = viewModel::onNovelChapterChanged,
                cacheStatus = novelCacheReaderStatus(state.cache),
            )
        }
        FeedbackHost(channel = viewModel.feedback, snackbarHostState = snackbarHostState)
        SnackbarHost(
            hostState = snackbarHostState,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = if (showDock) DETAIL_DOCK_SNACKBAR_CLEARANCE else 0.dp),
        )
        if (favoriteSheetVisible && state.detail != null) {
            FavoriteSheet(
                folders = state.favoriteFolders,
                selectedFolderIds = state.workFavoriteFolderIds,
                dark = dark,
                onToggleFolder = viewModel::toggleFavoriteFolder,
                onCreateFolder = viewModel::createFavoriteFolder,
                onDismiss = { favoriteSheetVisible = false },
                pixivMirror = if (work.source == WorkSource.PIXIV && state.loggedIn) {
                    PixivMirrorActions(
                        favorited = state.isFavorite,
                        cloudSynced = state.cloudSynced,
                        pending = state.mirrorPending,
                        onSyncFavorite = viewModel::favoriteToPixiv,
                        onLocalFavorite = viewModel::favoriteLocalOnly,
                        onResync = viewModel::resyncToPixiv,
                        onUnsync = viewModel::unsyncKeepLocal,
                    )
                } else {
                    null
                },
            )
        }
        if (state.archiveSheet.visible) {
            ArchiveExportSheet(
                state = state.archiveSheet,
                dark = dark,
                onDismiss = viewModel::dismissArchiveSheet,
                onSelect = viewModel::downloadArchive,
                onLoginClick = {
                    viewModel.dismissArchiveSheet()
                    onLoginClick()
                },
                onRetry = viewModel::openArchiveSheet,
            )
        }
    }
}

private fun enqueueArchiveDownload(context: android.content.Context, work: Work, url: String): Boolean =
    runCatching {
        val manager = context.getSystemService(android.content.Context.DOWNLOAD_SERVICE) as? android.app.DownloadManager
            ?: return false
        val title = work.title.ifBlank { "gallery-${work.id}" }
        val safeTitle = title.replace(Regex("""[\\/:*?\"<>|]"""), "_").trim().take(80).ifBlank { "gallery" }
        val fileName = "${work.id}-$safeTitle.zip"
        val request = android.app.DownloadManager.Request(Uri.parse(url))
            .setMimeType("application/zip")
            .setTitle(title)
            .setDescription(fileName)
            .setNotificationVisibility(
                android.app.DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED,
            )
            .setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, fileName)
        manager.enqueue(request)
        true
    }.getOrDefault(false)
