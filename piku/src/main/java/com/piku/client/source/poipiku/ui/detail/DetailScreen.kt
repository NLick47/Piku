package com.piku.client.source.poipiku.ui.detail
import com.piku.client.core.reader.FullNovelViewer
import com.piku.client.core.reader.ImageActionSheet
import com.piku.client.core.reader.ReaderImageActionSheet
import com.piku.client.core.reader.ViewerOverlay
import com.piku.client.core.reader.rememberFullImagePrefetch
import com.piku.client.core.ui.detail.CONTENT_PADDING_DP
import com.piku.client.core.ui.detail.DETAIL_TOP_BAR_HEIGHT
import com.piku.client.core.ui.detail.DetailContent
import com.piku.client.core.ui.detail.DetailLayout
import com.piku.client.core.ui.detail.DetailTopBar
import com.piku.client.core.ui.detail.FavoriteSheet
import com.piku.client.core.ui.detail.IMAGE_HEIGHT_MAX_DP
import com.piku.client.core.ui.detail.ModelPickerRow
import com.piku.client.core.ui.detail.fullBleedMaxHeightDp
import com.piku.client.core.ui.detail.imageHeightForAspect
import com.piku.client.core.ui.detail.retranslatePickableModels
import com.piku.client.core.ui.novelcache.novelCacheReaderStatus

import android.Manifest
import android.content.ClipData
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import com.piku.client.core.ui.common.FeedbackHost
import com.piku.client.core.ui.common.PikuAsyncImage
import com.piku.client.core.ui.common.PikuLoadingOverlay
import com.piku.client.core.ui.common.PikuBottomSheet
import com.piku.client.core.ui.common.PikuSheetTitle
import com.piku.client.app.navigation.SHARED_TRANSITION_MS
import com.piku.client.app.navigation.workSharedKey
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import com.piku.client.R
import com.piku.client.core.storage.media.ShareTargets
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
import com.piku.client.core.ui.theme.imageTone
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** 顶栏标题淡入所需的滚动距离：大致等于滚过图区上沿 */
private const val TITLE_REVEAL_SCROLL_DP = 180

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DetailScreen(
    onBack: () -> Unit,
    onHomeClick: () -> Unit,
    onTagClick: (String) -> Unit,
    onRelatedWorkClick: (Long, Long, String) -> Unit,
    onAuthorClick: (Long, String) -> Unit,
    /** 受限门卡「去登录」：跳登录页（本页留在返回栈，登录成功自动重载） */
    onNavigateToLogin: () -> Unit = {},
) {
    val viewModel: DetailViewModel = hiltViewModel()
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val mangaSettings by viewModel.mangaReaderSettings.collectAsStateWithLifecycle()
    // 首张原图预热：URL 一就绪就下（只写磁盘），点开查看器时通常已经是原图
    rememberFullImagePrefetch(state.fullImageUrls.firstOrNull())
    val catalogModels by viewModel.catalogModels.collectAsStateWithLifecycle()
    // 换模型重翻可选模型，同时决定弹层内容与入口显隐，列表为空则入口不出现
    val pickableModels = remember(catalogModels) { retranslatePickableModels(catalogModels) }
    val shareRequest by viewModel.shareRequest.collectAsStateWithLifecycle()
    val dark = LocalDarkTheme.current
    val scrollState = rememberScrollState()
    // poipiku 图区不在页首、要等详情返回：进场不参与共享元素（退化 fade），返回时才缩回卡片。
    // 跳过窗口 = 转场时长 + 余量：图区若在转场内就上屏（缓存命中），窗口收口后才注册，
    // 不会在进场中途凑出一对残缺的 morph；窗口一过即常驻注册，返回动画不受影响。
    var skipEnterMorph by remember { mutableStateOf(true) }
    LaunchedEffect(Unit) {
        delay(SHARED_TRANSITION_MS + 50L)
        skipEnterMorph = false
    }
    val density = LocalDensity.current
    // 下滑越过图区上沿后，顶栏淡入作品标题，避免长内容页面滚着滚着失去上下文
    val titleVisible by remember(density) {
        derivedStateOf { scrollState.value > with(density) { TITLE_REVEAL_SCROLL_DP.dp.toPx() } }
    }
    val scrolled by remember { derivedStateOf { scrollState.value > 0 } }
    // 标题跟随原/译状态，与正文里的标题保持同一份文案
    val detailTitle = state.detail?.let { detail ->
        detail.translated?.title
            ?.takeIf { state.showTranslationAll && it.isNotBlank() }
            ?: detail.title
    }.orEmpty()
    var viewerPage by rememberSaveable { mutableIntStateOf(-1) }
    var reactionSheetVisible by rememberSaveable { mutableStateOf(false) }
    var favoriteSheetVisible by rememberSaveable { mutableStateOf(false) }
    // 屏蔽作者前的二次确认：屏蔽会连带解除关注，误触有代价，故比其他菜单项多一步
    var blockConfirmVisible by rememberSaveable { mutableStateOf(false) }
    // 长按命中的页码：分享期间面板保持打开（loading 转圈），成功/失败后才关闭；
    // 必须声明在分享 LaunchedEffect 之前，effect 内要把它置 -1 关面板
    var imageActionPage by rememberSaveable { mutableIntStateOf(-1) }
    // 图区已上屏的图：看图器拿它当零延迟垫底，与 pixiv 详情同一条路径
    val shownPainters = remember { mutableStateMapOf<Int, Painter>() }
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val linkCopiedMessage = stringResource(R.string.detail_link_copied)
    val descriptionCopiedMessage = stringResource(R.string.detail_description_copied)

    // 分享图片：面板在下载期间保持打开（loading 转圈在被点的那一行），
    // 下载完成后才拉起分享；定向先查可解析（微信常不接通用 ACTION_SEND），
    // 不可解析时静静回落系统面板——只有确认未安装才提示，避免装了也误报。
    // 成功/失败（含 chooser 都打不开）一律 finally 关面板清请求，不卡死。
    LaunchedEffect(shareRequest) {
        val request = shareRequest ?: return@LaunchedEffect
        val target = request.targetPackage
        fun baseIntent(): Intent = Intent(Intent.ACTION_SEND).apply {
            type = "image/*"
            putExtra(Intent.EXTRA_STREAM, request.uri)
            // 部分应用（比如微信）带图分享时会吞掉 EXTRA_TEXT，链接可能发不过去；
            // 先带上（能接的则接），不做强保证
            if (request.shareText.isNotBlank()) putExtra(Intent.EXTRA_TEXT, request.shareText)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            clipData = ClipData.newUri(context.contentResolver, "shared_image", request.uri)
        }
        // ClipData + FLAG 授权已足够定向目标读取，不再手动 grantUriPermission（免泄漏）
        fun openChooser(): Boolean = runCatching {
            context.startActivity(Intent.createChooser(baseIntent(), null))
            true
        }.getOrDefault(false)
        fun failedMessage(): String = context.getString(R.string.detail_share_failed)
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
                        scope.launch { snackbarHostState.showSnackbar(failedMessage()) }
                    }
                }
            } else {
                if (!openChooser()) {
                    scope.launch { snackbarHostState.showSnackbar(failedMessage()) }
                }
            }
        } finally {
            imageActionPage = -1
            viewModel.clearShareRequest()
        }
    }

    FeedbackHost(channel = viewModel.feedback, snackbarHostState = snackbarHostState)
    // 分享准备失败：面板仍开着（loading 刚结束），先收起面板，否则 snackbar 被 BottomSheet 盖住
    LaunchedEffect(Unit) {
        viewModel.shareSheetDismiss.collect { imageActionPage = -1 }
    }
    // 门卡/软提示「去登录」：跳登录页，详情页留在返回栈，登录成功自动重载
    LaunchedEffect(Unit) {
        viewModel.loginRequest.collect {
            onNavigateToLogin()
        }
    }
    // 关注门「在浏览器打开」：解锁动作（关注作者 Twitter）只能在网页端完成
    LaunchedEffect(Unit) {
        viewModel.openInBrowser.collect {
            runCatching {
                context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(state.shareUrl)))
            }
        }
    }

    // 长按图片 → 弹出操作面板；面板中保存/分享时处理权限
    val savePermissionMessage = stringResource(R.string.detail_save_permission_denied)
    var pendingSavePage by rememberSaveable { mutableIntStateOf(-1) }
    var pendingSaveAll by rememberSaveable { mutableStateOf(false) }
    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted ->
        when {
            granted && pendingSavePage >= 0 -> viewModel.saveImage(pendingSavePage)
            granted && pendingSaveAll -> viewModel.saveAllImages()
            !granted && (pendingSavePage >= 0 || pendingSaveAll) ->
                scope.launch { snackbarHostState.showSnackbar(savePermissionMessage) }
        }
        pendingSavePage = -1
        pendingSaveAll = false
    }
    fun hasSavePermission(): Boolean =
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q ||
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.WRITE_EXTERNAL_STORAGE,
            ) == PackageManager.PERMISSION_GRANTED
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
        // 顶栏是浮层：内容从它下面滑过，所以顶部内边距要按顶栏高度让位
        val topInset = WindowInsets.statusBars.asPaddingValues().calculateTopPadding() +
            DETAIL_TOP_BAR_HEIGHT + 12.dp
        when {
            state.loading && state.detail == null -> {
                DetailSkeleton(topInset = topInset)
            }
            state.errorRes != null && state.detail == null -> {
                DetailError(
                    errorRes = state.errorRes!!,
                    hintRes = state.errorHintRes,
                    retryable = state.errorRetryable,
                    onRetry = viewModel::retry,
                    dark = dark,
                )
            }
            state.detail != null -> {
                DetailContent(
                    detail = state.detail!!,
                    dark = dark,
                    sharedKey = workSharedKey(viewModel.authorId, viewModel.workId),
                    skipEnterMorph = skipEnterMorph,
                    scrollState = scrollState,
                    topInset = topInset,
                    sourceThumbnailUrl = viewModel.sourceThumbnailUrl,
                    initialImagePage = state.imageProgressPage,
                    prefetchEnabled = viewerPage < 0,
                    onImageShown = { page, painter -> shownPainters[page] = painter },
                    loadingMore = state.detailLoadingMore,
                    onFirstImageLoaded = viewModel::ensureFullImages,
                    // 加载失败但屏上已有内容：图区角落给常驻重试
                    loadFailed = state.errorRes != null && state.errorRetryable,
                    onRetry = viewModel::retry,
                    onImageClick = { page ->
                        viewModel.ensureFullImages()
                        viewerPage = page
                    },
                    onImageLongPress = { page -> imageActionPage = page },
                    password = state.password,
                    onPasswordChange = viewModel::updatePassword,
                    onPasswordSubmit = viewModel::submitPassword,
                    passwordLoading = state.passwordLoading,
                    onTagClick = onTagClick,
                    onRelatedWorkClick = onRelatedWorkClick,
                    onAuthorClick = {
                        onAuthorClick(viewModel.authorId, state.detail!!.authorName)
                    },
                    customTags = state.customTags.toSet(),
                    onToggleCustomTag = viewModel::toggleCustomTag,
                    onOpenNovelReader = { viewModel.setNovelReaderOpen(true) },
                    imageTranslated = state.showTranslatedImage,
                    imageTranslatingPage = state.imageTranslatingPage,
                    translatedImages = state.translatedImages,
                    onPageChanged = { page -> viewModel.onImagePageChanged(page) },
                    showTranslation = state.showTranslationAll,
                    translating = state.translating,
                    onToggleTranslation = viewModel::onTopBarTranslateClick,
                    onRetranslate = viewModel::openModelPicker,
                    showTranslatedTags = state.showTranslatedTags,
                    tagsTranslating = state.tagsTranslating,
                    onToggleTagsTranslation = viewModel::onToggleTagsTranslation,
                    onGateAction = viewModel::onUnlockRestriction,
                    gateLoading = state.enablingAdultContent || state.followSending,
                    restrictionReason = state.restrictionReason,
                    cacheState = state.cache,
                    onCacheAction = viewModel::onCacheAction,
                )
            }
        }
        DetailTopBar(
            onBack = onBack,
            onHomeClick = onHomeClick,
            dark = dark,
            modifier = Modifier.align(Alignment.TopCenter),
            scrolled = scrolled,
            title = detailTitle,
            titleVisible = titleVisible,
        )
        DetailBottomBar(
            isFavorite = state.isFavorite,
            reactionCount = state.detail?.reactionCount ?: 0,
            reacted = state.hasReacted,
            followed = state.detail?.followed == true,
            onFavoriteClick = { if (state.detail != null) viewModel.quickFavorite() },
            onFavoriteLongPress = { if (state.detail != null) favoriteSheetVisible = true },
            onReactionClick = { if (state.detail != null) reactionSheetVisible = true },
            onFollowClick = viewModel::toggleFollow,
            dark = dark,
            onCopyLink = {
                clipboard.setText(AnnotatedString(state.shareUrl))
                scope.launch {
                    snackbarHostState.showSnackbar(linkCopiedMessage)
                }
            },
            onCopyDescription = {
                state.detail?.description?.takeIf { it.isNotBlank() }?.let { description ->
                    clipboard.setText(AnnotatedString(description))
                    scope.launch {
                        snackbarHostState.showSnackbar(descriptionCopiedMessage)
                    }
                }
            },
            onOpenBrowser = {
                context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(state.shareUrl)))
            },
            onOpenModelPicker = if (pickableModels.isNotEmpty()) viewModel::openModelPicker else null,
            blocked = state.detail?.blocked == true,
            onToggleBlock = if (state.isSelf) {
                null
            } else {
                {
                    // 屏蔽有连带解除关注的副作用，先确认；解除屏蔽可直接执行
                    if (state.detail?.blocked == true) viewModel.toggleBlock() else blockConfirmVisible = true
                }
            },
            modifier = Modifier.align(Alignment.BottomCenter),
        )
        // 屏蔽作者确认：屏蔽会连带解除关注，误触有代价；解除屏蔽可恢复，不弹确认
        if (blockConfirmVisible) {
            AlertDialog(
                onDismissRequest = { blockConfirmVisible = false },
                containerColor = PikuColors.surface,
                title = {
                    Text(
                        text = stringResource(R.string.detail_block_confirm_title),
                        color = PikuColors.textPrimary,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                },
                text = {
                    Text(
                        text = stringResource(R.string.detail_block_confirm_message),
                        color = PikuColors.textSecondary,
                        fontSize = 13.sp,
                    )
                },
                confirmButton = {
                    TextButton(onClick = {
                        blockConfirmVisible = false
                        viewModel.toggleBlock()
                    }) {
                        Text(
                            text = stringResource(R.string.detail_block_confirm_ok),
                            color = PikuColors.error,
                        )
                    }
                },
                dismissButton = {
                    TextButton(onClick = { blockConfirmVisible = false }) {
                        Text(
                            text = stringResource(R.string.detail_favorite_cancel),
                            color = PikuColors.textSecondary,
                        )
                    }
                },
            )
        }
        if (state.guideVisible && state.detail != null) {
            BottomBarGuideHint(
                dark = dark,
                onDismiss = viewModel::dismissGuide,
                modifier = Modifier.align(Alignment.BottomCenter),
            )
        }
        // 全屏查看器放在 SnackbarHost 之前，保证保存结果的 snackbar 能盖在全屏黑底上
        state.detail?.let {
            ViewerOverlay(
                page = viewerPage.takeIf { it >= 0 },
                images = state.viewerImages,
                title = detailTitle,
                settings = mangaSettings,
                onSettingsChange = viewModel::setMangaReaderSettings,
                onClose = { viewerPage = -1 },
                onLongPressImage = { page -> imageActionPage = page },
                hasImageModel = state.hasImageModel,
                imageTranslating = state.imageTranslatingPage != null,
                imageTranslated = state.showTranslatedImage,
                translatedImages = state.translatedImages,
                onImageTranslateClick = viewModel::onImageTranslateClick,
                // 进度存储语义是页码 1 起，壳的回调是 0 基
                onPageChanged = { page -> viewModel.saveImageProgress(page + 1) },
                previews = shownPainters,
                hintSeen = viewModel::mangaHintSeen,
                markHintSeen = viewModel::markMangaHintSeen,
                onReplayHints = viewModel::resetMangaHints,
            )
            if (state.novelReaderOpen && it.novelText.isNotBlank()) {
                val novelTranslated = state.showTranslation(TranslateField.NOVEL)
                val titleTranslated = state.showTranslation(TranslateField.TITLE)
                val translatedNovel = it.translated?.novelText
                // 边翻边读：流式进行中把未译剩余原文拼接在已译前缀之后，分隔符已含在前缀里
                val novelBody = if (
                    novelTranslated &&
                    state.novelStreamProgress != null &&
                    translatedNovel != null &&
                    !state.novelRemainder.isNullOrEmpty()
                ) {
                    translatedNovel + state.novelRemainder
                } else {
                    translatedNovel
                        ?.takeIf { text -> novelTranslated && text.isNotBlank() }
                        ?: it.novelText
                }
                val showingTranslation = novelTranslated && (
                    translatedNovel?.isNotBlank() == true || state.novelStreamProgress != null
                )
                FullNovelViewer(
                    text = novelBody,
                    title = it.translated?.title
                        ?.takeIf { t -> titleTranslated && t.isNotBlank() }
                        ?: it.title,
                    settings = state.novelReaderSettings,
                    initialPercent = state.novelProgressPercent,
                    onProgressSave = viewModel::saveNovelProgress,
                    onSettingsChange = viewModel::setNovelReaderSettings,
                    onClose = { viewModel.setNovelReaderOpen(false) },
                    onWorkClick = onRelatedWorkClick,
                    // 原/译切换出现条件：有可用正文模型或本地已有缓存译文，
                    // 皆无时不渲染，避免幽灵入口
                    translationAvailable = !it.novelText.isNullOrBlank() &&
                        (state.hasNovelModel || it.translated?.novelText != null),
                    novelStale = state.novelTranslationStale,
                    showTranslation = showingTranslation,
                    // 只有本轮真的在拉正文才显示加载态，元数据拉取不误标
                    translating = state.fetchingNovelText,
                    cacheStatus = novelCacheReaderStatus(state.cache),
                    novelStreamProgress = state.novelStreamProgress,
                    onToggleTranslation = viewModel::onReaderTranslateToggle,
                )
            }
        }
        if (state.showModelPicker) {
            PikuBottomSheet(
                onDismissRequest = viewModel::dismissModelPicker,
                dark = dark,
            ) {
                Column(Modifier.fillMaxWidth()) {
                    PikuSheetTitle(text = stringResource(R.string.detail_retry_with_model_title))
                    Spacer(Modifier.height(8.dp))
                    LazyColumn(
                        Modifier.fillMaxWidth().heightIn(max = 360.dp),
                    ) {
                        items(pickableModels, key = { it.id }) { entry ->
                            ModelPickerRow(
                                entry = entry,
                                onClick = { viewModel.reTranslateWith(entry) },
                            )
                        }
                    }
                }
            }
        }
        SnackbarHost(
            hostState = snackbarHostState,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = 72.dp),
        )
        if (favoriteSheetVisible && state.detail != null) {
            FavoriteSheet(
                folders = state.favoriteFolders,
                selectedFolderIds = state.workFavoriteFolderIds,
                dark = dark,
                onToggleFolder = viewModel::toggleFavoriteFolder,
                onCreateFolder = viewModel::createFavoriteFolder,
                onDismiss = { favoriteSheetVisible = false },
            )
        }
        if (reactionSheetVisible && state.detail != null) {
            ReactionSheet(
                detail = state.detail!!,
                dark = dark,
                loggedIn = state.loggedIn,
                sending = state.reactionSending,
                onSend = viewModel::sendReaction,
                onDismiss = { reactionSheetVisible = false },
            )
        }
        if (imageActionPage >= 0) {
            val imageCount = state.detail?.imageUrls?.size ?: 0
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
                    imageCount = imageCount,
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
                    imageCount = imageCount,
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
                    // 分享行不预关面板：保持打开显示 loading，LaunchedEffect 拉起分享后才关
                    onShareToWechat = shareWechat,
                    onShareToQQ = shareQq,
                    onShareMore = shareMore,
                    onSaveAll = saveAllAction,
                )
            }
        }
    }
}

@Composable
internal fun DetailSkeleton(
    topInset: Dp = 12.dp,
    imageUrl: String? = null,
    layout: DetailLayout = DetailLayout.AuthorFirst,
) {
    val pulse = rememberSkeletonPulse()
    val block = PikuColors.textFaint.copy(alpha = 0.22f + 0.34f * pulse.value)
    val configuration = LocalConfiguration.current
    val imageFirst = layout == DetailLayout.ImageFirst
    var aspect by remember(imageUrl) { mutableStateOf(0f) }
    val imageHeightDp = imageHeightForAspect(
        aspect = aspect,
        availableWidthDp = if (imageFirst) {
            configuration.screenWidthDp
        } else {
            configuration.screenWidthDp - CONTENT_PADDING_DP * 2
        },
        maxHeightDp = if (imageFirst) {
            fullBleedMaxHeightDp(configuration.screenHeightDp)
        } else {
            IMAGE_HEIGHT_MAX_DP
        },
    )
    val seedThumbSize: (androidx.compose.ui.geometry.Size) -> Unit = { size ->
        if (size.width > 0f && size.height > 0f) aspect = size.width / size.height
    }
    val imageBlock: @Composable () -> Unit = {
        Box(
            Modifier
                .fillMaxWidth()
                .animateContentSize()
                .height(imageHeightDp.dp)
                .then(if (imageFirst) Modifier else Modifier.clip(RoundedCornerShape(12.dp)))
                .background(if (imageUrl != null) PikuColors.surfaceSoft else block),
        ) {
            if (!imageUrl.isNullOrBlank()) {
                PikuAsyncImage(
                    model = imageUrl,
                    contentDescription = null,
                    contentScale = ContentScale.Fit,
                    loadingColor = PikuColors.accent,
                    loadingSize = 26.dp,
                    onSuccess = { state -> seedThumbSize(state.painter.intrinsicSize) },
                    modifier = Modifier
                        .fillMaxSize()
                        .imageTone(PikuColors.contentImageTone),
                )
            } else {
                PikuLoadingOverlay(color = PikuColors.accent, size = 26.dp)
            }
        }
    }
    // 作者行：头像 + 昵称 + 右侧分类位
    val authorBlock: @Composable () -> Unit = {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier
                    .size(36.dp)
                    .clip(CircleShape)
                    .background(block),
            )
            Spacer(Modifier.width(10.dp))
            Box(
                Modifier
                    .width(132.dp)
                    .height(12.dp)
                    .clip(RoundedCornerShape(6.dp))
                    .background(block),
            )
            Spacer(Modifier.weight(1f))
            Box(
                Modifier
                    .width(52.dp)
                    .height(11.dp)
                    .clip(RoundedCornerShape(5.dp))
                    .background(block),
            )
        }
    }
    val titleBlock: @Composable () -> Unit = {
        Box(
            Modifier
                .fillMaxWidth(0.62f)
                .height(16.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(block),
        )
    }
    Column(
        Modifier
            .fillMaxSize()
            .padding(top = topInset),
    ) {
        if (imageFirst) imageBlock()
        Column(Modifier.padding(start = 20.dp, end = 20.dp, top = if (imageFirst) 14.dp else 0.dp)) {
            if (!imageFirst) {
                authorBlock()
                Spacer(Modifier.height(14.dp))
                imageBlock()
                Spacer(Modifier.height(16.dp))
            }
            titleBlock()
            if (imageFirst) {
                Spacer(Modifier.height(12.dp))
                authorBlock()
            }
            Spacer(Modifier.height(12.dp))
            SkeletonLine(block, Modifier.fillMaxWidth())
            Spacer(Modifier.height(6.dp))
            SkeletonLine(block, Modifier.fillMaxWidth(0.94f))
            Spacer(Modifier.height(6.dp))
            SkeletonLine(block, Modifier.fillMaxWidth(0.52f))
            Spacer(Modifier.height(16.dp))
            // 标签两行
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                SkeletonTag(block, 68.dp)
                SkeletonTag(block, 96.dp)
                SkeletonTag(block, 72.dp)
            }
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                SkeletonTag(block, 56.dp)
                SkeletonTag(block, 84.dp)
            }
        }
    }
}

@Composable
private fun SkeletonLine(block: Color, modifier: Modifier = Modifier) {
    Box(
        modifier
            .height(10.dp)
            .clip(RoundedCornerShape(5.dp))
            .background(block),
    )
}

@Composable
private fun SkeletonTag(block: Color, width: Dp) {
    Box(
        Modifier
            .width(width)
            .height(28.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(block),
    )
}

/** 骨架占位的呼吸动画（与抽屉头部骨架同款时序） */
@Composable
private fun rememberSkeletonPulse(): State<Float> {
    val transition = rememberInfiniteTransition(label = "detailSkeleton")
    return transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(900, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "detailSkeletonPulse",
    )
}

/**
 * 详情页加载失败占位。
 *
 * 终态错误（作品被删除/不存在）连「重试」都不给——重试必然再次失败，只会让用户
 * 以为是自己网络不好。返回走顶栏，不再单独放按钮：
 * 曾放过「在浏览器打开」，但作品 404 时浏览器打开的还是同一个 404 页，纯属多余。
 */
@Composable
private fun DetailError(
    errorRes: Int,
    hintRes: Int?,
    retryable: Boolean,
    onRetry: () -> Unit,
    dark: Boolean,
) {
    Column(
        modifier = Modifier.fillMaxSize().padding(horizontal = 32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Text(
            text = stringResource(errorRes),
            color = PikuColors.textPrimary,
            fontSize = 14.sp,
            fontWeight = FontWeight.Medium,
        )
        if (hintRes != null) {
            Spacer(Modifier.height(8.dp))
            Text(
                text = stringResource(hintRes),
                color = PikuColors.textSecondary,
                fontSize = 12.sp,
            )
        }
        if (retryable) {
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
                )
            }
        }
    }
}
