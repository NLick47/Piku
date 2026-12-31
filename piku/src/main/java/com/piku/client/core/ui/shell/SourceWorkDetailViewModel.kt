package com.piku.client.core.ui.shell

import android.graphics.Bitmap
import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.piku.client.R
import com.piku.client.core.data.BookmarkMirrorRepository
import com.piku.client.core.data.FavoriteRepository
import com.piku.client.core.data.ThumbnailResolver
import com.piku.client.core.download.DownloadItem
import com.piku.client.core.download.DownloadRepository
import com.piku.client.core.download.DownloadStatus
import com.piku.client.core.model.AppError
import com.piku.client.core.model.AppLanguage
import com.piku.client.core.model.AuthStatus
import com.piku.client.core.model.BookmarkVisibility
import com.piku.client.core.model.FavoriteFolder
import com.piku.client.core.model.NovelChapter
import com.piku.client.core.model.PixivBookmarkMirror
import com.piku.client.core.model.Work
import com.piku.client.core.model.WorkDetail
import com.piku.client.core.model.WorkKind
import com.piku.client.core.model.WorkSource
import com.piku.client.core.model.WorkStats
import com.piku.client.core.model.key
import com.piku.client.core.novelcache.NovelCacheRepository
import com.piku.client.core.novelcache.fetchNovelChapters
import com.piku.client.core.ui.novelcache.NovelCacheAction
import com.piku.client.core.ui.novelcache.NovelCacheUiState
import com.piku.client.core.ui.novelcache.toUiState
import com.piku.client.core.network.image.ImageRouteController
import com.piku.client.core.network.image.ImageUpstream
import com.piku.client.core.reader.ImageShareRequest
import com.piku.client.core.reader.ViewerImage
import com.piku.client.core.source.ArchiveExportError
import com.piku.client.core.source.ContentSource
import com.piku.client.core.source.SourceArchiveOption
import com.piku.client.core.source.SourceArchiveRequest
import com.piku.client.core.source.SourceAuthRegistry
import com.piku.client.core.source.SourceLazyPages
import com.piku.client.core.source.SourceRegistry
import com.piku.client.core.source.SourceWorkPage
import com.piku.client.core.storage.prefs.MangaReaderSettings
import com.piku.client.core.storage.prefs.NovelReaderSettings
import com.piku.client.core.storage.prefs.SettingsRepository
import com.piku.client.core.translation.DetailTranslationController
import com.piku.client.core.translation.DetailTranslationController.Origin.AUTO
import com.piku.client.core.translation.DetailTranslationController.Origin.MANUAL
import com.piku.client.core.translation.DetailTranslationController.Request as DetailRequest
import com.piku.client.core.translation.ImageTranslateEngine
import com.piku.client.core.translation.ImageTranslateResult
import com.piku.client.core.translation.ImageTranslationPrompts
import com.piku.client.core.translation.toMessageRes
import com.piku.client.core.translation.LlmTranslateEngine
import com.piku.client.core.translation.ModelCatalogRepository
import com.piku.client.core.translation.NovelTranslationController
import com.piku.client.core.translation.TagsTranslationController
import com.piku.client.core.translation.TranslationRepository
import com.piku.client.core.ui.common.toFeedErrorRes
import com.piku.client.core.ui.detail.ArchiveExportEvent
import com.piku.client.core.ui.detail.ArchiveSheetState
import com.piku.client.core.ui.detail.diagImageUrl
import com.piku.client.core.usecase.AddCustomTagUseCase
import com.piku.client.core.usecase.ObserveCustomTagsUseCase
import com.piku.client.core.usecase.ObserveLanguageUseCase
import com.piku.client.core.usecase.RecordHistoryUseCase
import com.piku.client.core.usecase.RemoveCustomTagUseCase
import com.piku.client.source.pixiv.data.local.QuietFollowStore
import com.piku.client.source.pixiv.data.remote.PixivAppConfig
import com.piku.client.source.pixiv.data.repository.PixivRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import javax.inject.Named
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request

@HiltViewModel
class SourceWorkDetailViewModel @Inject constructor(
    private val sourceRegistry: SourceRegistry,
    private val recordHistoryUseCase: RecordHistoryUseCase,
    private val translationRepository: TranslationRepository,
    private val imageTranslateEngine: ImageTranslateEngine,
    private val modelCatalogRepository: ModelCatalogRepository,
    private val settingsRepository: SettingsRepository,
    private val observeLanguageUseCase: ObserveLanguageUseCase,
    private val imageSaver: com.piku.client.core.storage.media.ImageSaver,
    private val imageShareHelper: com.piku.client.core.storage.media.ImageShareHelper,
    @Named("image") private val imageClient: OkHttpClient,
    private val imageRouteController: ImageRouteController,
    private val pixivRepository: PixivRepository,
    private val quietFollowStore: QuietFollowStore,
    private val favoriteRepository: FavoriteRepository,
    private val bookmarkMirrorRepository: BookmarkMirrorRepository,
    private val sourceAuthRegistry: SourceAuthRegistry,
    private val observeCustomTagsUseCase: ObserveCustomTagsUseCase,
    private val addCustomTagUseCase: AddCustomTagUseCase,
    private val removeCustomTagUseCase: RemoveCustomTagUseCase,
    private val novelCache: NovelCacheRepository,
    private val downloadRepository: DownloadRepository,
) : ViewModel() {

    /** 保存/分享结果的就地提示，由宿主 SnackbarHost 呈现（与 poipiku 详情同款通道） */
    val feedback = com.piku.client.core.ui.common.FeedbackChannel()

    data class UiState(
        val loading: Boolean = true,
        val failed: Boolean = false,
        /** 失败原因是登录墙（登录限定作品 / 会话失效）：失败态改出「去登录」而不是重试 */
        val loginRequired: Boolean = false,
        val errorRes: Int? = null,
        val detail: WorkDetail? = null,
        val translating: Boolean = false,
        val showTranslationAll: Boolean = false,
        /** 标签默认显示态：「自动翻译标签」设置，VM 内 collect 保持同步 */
        val autoTranslateTags: Boolean = true,
        /** 用户点过标签 chip 后的显式选择；null = 跟随设置，仅浏览内有效 */
        val tagsOverride: Boolean? = null,
        /** 标签懒翻译进行中：chip 半透明防连点 */
        val tagsTranslating: Boolean = false,
        val hasTextModel: Boolean = false,
        val hasImageModel: Boolean = false,
        val translatedImages: Map<Int, Bitmap> = emptyMap(),
        val imageTranslatingPage: Int? = null,
        val showTranslatedImage: Boolean = false,
        val hdPages: Set<Int> = emptySet(),
        val savingImage: Boolean = false,
        val sharingImage: Boolean = false,
        val sharingTargetPackage: String? = null,
        /** 看图页（regular 展示 + original 原图）：查看器与保存/分享都从这里取 */
        val pages: List<SourceWorkPage> = emptyList(),
        /** 作品统计与元信息；poipiku 无此数据，pixiv 详情页据此渲染数据条 */
        val stats: WorkStats? = null,
        /** 底部相关作品；pixiv 才有，随详情一起回来，没有就不显示这一块 */
        val related: List<Work> = emptyList(),
        /** 相关作品在途：底部先摆骨架占位，别让空底部被看成「没有相关作品」 */
        val relatedLoading: Boolean = false,
        /** 计数缩写按语言分档（中日「万」/ 英文「K」） */
        val language: AppLanguage = AppLanguage.SYSTEM,
        /** pixiv 源登录态：关注按钮的显隐与云端收藏镜像都看它 */
        val loggedIn: Boolean = false,
        /** 本地收藏（任一收藏夹）：星标回显 */
        val isFavorite: Boolean = false,
        /** 本地收藏已镜像到 pixiv 云端：星标角标与面板「取消同步」的依据 */
        val cloudSynced: Boolean = false,
        val cloudBookmarked: Boolean = false,
        /** 云端镜像请求在途：面板动作防连点，行尾转圈 */
        val mirrorPending: Boolean = false,
        /** 本地收藏夹与当前作品的归属：长按星标的选择面板用 */
        val favoriteFolders: List<FavoriteFolder> = emptyList(),
        val workFavoriteFolderIds: Set<Long> = emptySet(),
        /** 已关注作者（pixiv 云端状态）；状态没回来前维持 false，add 幂等不产生误副作用 */
        val followed: Boolean = false,
        /** 当前关注是否为悄悄关注（restrict=private）；接口只回布尔，以本地记账判定 */
        val followQuiet: Boolean = false,
        /** 关注请求在途：防连点，与 poipiku 详情同语义 */
        val followSending: Boolean = false,
        /** 已加入个人标签的标签名（作品所属源那一份） */
        val customTags: List<String> = emptyList(),
        /** 小说正文：点阅读才拉（体量大，不跟详情一起取） */
        val novelText: String = "",
        /** 分章正文（AO3 这类分章源）：非空时阅读器按章渲染，[novelText] 留空 */
        val novelChapters: List<NovelChapter> = emptyList(),
        /** 作品状态徽标（AO3：已完结/连载中）；0 = 不显示 */
        @androidx.annotation.StringRes val novelStatusRes: Int = 0,
        val novelBodyLoading: Boolean = false,
        val novelReaderOpen: Boolean = false,
        /** 详情页缓存按钮的状态；图片作品恒为 Hidden */
        val cache: NovelCacheUiState =
            NovelCacheUiState.Hidden,
        val novelReaderSettings: NovelReaderSettings = NovelReaderSettings(),
        val novelProgressPercent: Int = 0,
        /** 阅读器里的当前章；单篇恒 0 */
        val novelChapterIndex: Int = 0,
        /** 阅读器是否显示译文 */
        val novelTranslationShown: Boolean = false,
        /** 各章展示正文（已译前缀 + 未译剩余），只含有译文的章 */
        val novelChapterTranslations: Map<Int, String> = emptyMap(),
        /** 正文流式翻译进度百分比；null = 空闲 */
        val novelStreamProgress: Int? = null,
        /** 是否有可用的正文模型，宁缺毋滥：无则阅读器不给翻译入口 */
        val hasNovelModel: Boolean = false,
        val imageProgressPage: Int = 0,
        val download: DownloadItem? = null,
        val downloadSupported: Boolean = false,
        val detailActionDock: Boolean = false,
        val dockGuideVisible: Boolean = false,
        val archiveSheet: ArchiveSheetState = ArchiveSheetState(),
        val archiveSupported: Boolean = false,
    ) {
        val hasTranslation: Boolean get() = detail?.translated?.hasAny == true

        /** 标签当前显示态：用户点过 chip 用覆盖值，否则跟随设置 */
        val showTranslatedTags: Boolean get() = tagsOverride ?: autoTranslateTags

        /** 阅读器当前是否真在显示译文：与 chip 显示判据同源，别在两处各写一遍 */
        fun novelTranslationShowing(index: Int): Boolean =
            novelTranslationShown &&
                (
                    novelChapterTranslations.containsKey(index) ||
                        (novelChapters.size <= 1 && detail?.translated?.novelText != null) ||
                        novelStreamProgress != null
                    )
    }

    /** 查看器图片对：页 0 垫图区那张缓存必中的打底图，清晰图作为第二层后台盖上；HD 档给原图 */
    val viewerImages: List<ViewerImage>
        get() {
            val s = _ui.value
            val displayed = s.detail?.imageUrls.orEmpty()
            // 页表没回来先用屏上那张开图器，页表到了自动补全页数与原图
            if (s.pages.isEmpty()) {
                return displayed.map { ViewerImage(thumbnailUrl = it, fullUrl = null) }
            }
            val listThumb = currentWork?.thumbnailUrl.orEmpty()
            return s.pages.mapIndexed { index, page ->
                ViewerImage(
                    thumbnailUrl = viewerUnderlayUrl(listThumb, displayed, s.pages, index),
                    fullUrl = page.fullUrl.takeIf { it.isNotBlank() },
                    hdUrl = page.originalUrl.takeIf { it.isNotBlank() },
                )
            }
        }

    private val _ui = MutableStateFlow(UiState())
    val ui: StateFlow<UiState> = _ui.asStateFlow()

    private var loadedWorkKey: String = ""
    /** 当前作品的站内 id；保存/分享的命名与日志用它（小说不走这几条路） */
    private val workId: Long get() = currentWork?.id ?: 0L
    /** 收藏/关注操作的对象；VM 按作品驻留，只在页表回来补张数时替换一次 */
    private var currentWork: Work? = null
    private var currentLazyPages: SourceLazyPages? = null
    private val lazyPageLock = Mutex()
    private val lazyPageRequests = mutableMapOf<Int, kotlinx.coroutines.Deferred<Result<SourceWorkPage>>>()
    private val lazyResolvedPages = mutableSetOf<Int>()
    private val lazyImageRecovery = LazyPageImageRecovery()
    private var lazyGeneration = 0

    /** 个人标签记在作品自己所属的源名下：AO3 的标签不写进 pixiv 那份，[load] 时落定 */
    private var tagSource = WorkSource.PIXIV
    private var tagSourceJob: Job? = null
    private var favoriteCollectorsWired = false
    private var downloadJob: Job? = null
    private var pixivStateLoadedForWork: Long = -1
    private val _shareRequest = MutableStateFlow<ImageShareRequest?>(null)
    val shareRequest: StateFlow<ImageShareRequest?> = _shareRequest.asStateFlow()
    private val _archiveEvents = MutableSharedFlow<ArchiveExportEvent>(extraBufferCapacity = 1)
    val archiveEvents = _archiveEvents.asSharedFlow()
    private var archiveJob: Job? = null
    /** 失败时收起面板的一次性事件。replay=0：依赖「面板打开期间 collector 必在」——失败只发生在点击后的下载流程里 */
    private val _shareSheetDismiss = kotlinx.coroutines.flow.MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    val shareSheetDismiss: kotlinx.coroutines.flow.SharedFlow<Unit> = _shareSheetDismiss.asSharedFlow()
    private var shareJob: Job? = null
    private val translatedImages = mutableMapOf<Int, Bitmap>()
    private var imageTranslateJob: Job? = null

    /** 标签翻译编排（与 poipiku 详情页共用） */
    private val tagsTranslation = TagsTranslationController(
        repository = translationRepository,
        scope = viewModelScope,
        read = {
            val s = _ui.value
            TagsTranslationController.TagsTranslationState(
                detail = s.detail,
                showTranslated = s.showTranslatedTags,
                translating = s.tagsTranslating,
                override = s.tagsOverride,
            )
        },
        write = { transform ->
            _ui.update { s ->
                val next = transform(
                    TagsTranslationController.TagsTranslationState(
                        detail = s.detail,
                        showTranslated = s.showTranslatedTags,
                        translating = s.tagsTranslating,
                        override = s.tagsOverride,
                    )
                )
                s.copy(
                    detail = next.detail,
                    tagsTranslating = next.translating,
                    tagsOverride = next.override,
                )
            }
        },
        language = { observeLanguageUseCase().value },
        onFailed = { feedback.show(R.string.detail_translate_failed) },
    )

    /** 短字段翻译编排（与 poipiku 详情页共用）：本类只提供状态读写与请求执行 */
    private val detailTranslation = DetailTranslationController(
        translate = { detail, request ->
            translationRepository.translate(
                detail,
                observeLanguageUseCase().value,
                request.includeLongNovel,
                request.forcedEntry,
                force = request.origin == MANUAL,
            )
        },
        config = {
            DetailTranslationController.Config(
                autoEnabled = settingsRepository.aiTranslateEnabled.value,
                hasKey = translationRepository.hasKey(),
            )
        },
        scope = viewModelScope,
        read = {
            val s = _ui.value
            DetailTranslationController.State(
                detail = s.detail,
                translating = s.translating,
                showTranslationAll = s.showTranslationAll,
            )
        },
        write = { transform ->
            _ui.update { s ->
                val next = transform(
                    DetailTranslationController.State(
                        detail = s.detail,
                        translating = s.translating,
                        showTranslationAll = s.showTranslationAll,
                    )
                )
                s.copy(
                    detail = next.detail,
                    translating = next.translating,
                    showTranslationAll = next.showTranslationAll,
                )
            }
        },
        onFailed = { failure ->
            feedback.show(
                when (failure) {
                    DetailTranslationController.Failure.NO_MODEL -> R.string.detail_translate_no_model
                    DetailTranslationController.Failure.REQUEST -> R.string.detail_translate_failed
                }
            )
        },
        autoEnabled = settingsRepository.aiTranslateEnabled,
        modelAvailability = translationRepository.roleModelAvailability,
    )

    /** 正文分块流式翻译（与 poipiku 详情页共用）：单篇 key 0，分章用章号 */
    private val novelTranslation = NovelTranslationController(
        hasModel = { translationRepository.hasNovelModel() },
        stream = { detail, source ->
            translationRepository.translateNovelStreaming(
                detail,
                observeLanguageUseCase().value,
                force = true,
                source = source,
            )
        },
        scope = viewModelScope,
    )

    init {
        viewModelScope.launch {
            translationRepository.roleModelAvailability.collect { avail ->
                _ui.update {
                    it.copy(
                        hasTextModel = avail.text,
                        hasImageModel = avail.image,
                        hasNovelModel = avail.novel,
                    )
                }
            }
        }
        viewModelScope.launch {
            // 标签默认显示态跟随「自动翻译标签」；用户点过 chip 后的覆盖值不受设置变化影响
            settingsRepository.autoTranslateTags.collect { enabled ->
                _ui.update { it.copy(autoTranslateTags = enabled) }
            }
        }
        viewModelScope.launch {
            novelTranslation.state.collect { publishNovelTranslation() }
        }
        viewModelScope.launch {
            novelTranslation.failed.collect { allFailed ->
                Log.d("PikuDiag", "reader failed collected allFailed=$allFailed")
                feedback.show(
                    if (allFailed) R.string.detail_translate_failed else R.string.detail_novel_partial_failed,
                )
            }
        }
        // pixiv 登录态：登录/登出实时改关注按钮显隐；刚登录时补拉一次关注状态回显
        sourceAuthRegistry.byId(WorkSource.PIXIV)?.let { pixivAuth ->
            viewModelScope.launch {
                pixivAuth.status.collect { status ->
                    val loggedIn = status == AuthStatus.LOGGED_IN
                    _ui.update { it.copy(loggedIn = loggedIn) }
                    if (loggedIn) refreshPixivSocialState()
                    // 登录墙页面上完成登录：回来即重拉（未登录时被墙的作品此刻已可见）
                    if (loggedIn && _ui.value.loginRequired) {
                        currentWork?.let { load(it, force = true) }
                    }
                }
            }
        }
        // 收藏夹列表：长按星标的选择面板用，与 poipiku 详情同一份数据源
        viewModelScope.launch {
            favoriteRepository.observeFolders().collect { folders ->
                _ui.update { it.copy(favoriteFolders = folders) }
            }
        }
        viewModelScope.launch {
            settingsRepository.novelReaderSettings.collect { settings ->
                _ui.update { it.copy(novelReaderSettings = settings) }
            }
        }
    }

    /** 订阅作品所属源的标签池；同源重复 load 不重开流 */
    private fun observeCustomTagsOf(source: WorkSource) {
        if (tagSource == source && tagSourceJob != null) return
        tagSource = source
        tagSourceJob?.cancel()
        tagSourceJob = viewModelScope.launch {
            observeCustomTagsUseCase(source).collect { tags ->
                _ui.update { it.copy(customTags = tags) }
            }
        }
    }

    /** 打开作品时加载一次；[force] 供失败重试强制重拉 */
    fun load(work: Work, force: Boolean = false) {
        val sameWork = loadedWorkKey == work.key.toString()
        if (!force && sameWork && _ui.value.detail != null) return
        // 失败重试会整表重建 UiState：同作品的云端收藏态要带回去，
        // 否则 is_bookmarked 探测被按作品去重跳过，下一次镜像 add 会把认领误当新增 +1
        val cloudBookmarkedCarried = if (sameWork) _ui.value.cloudBookmarked else false
        loadedWorkKey = work.key.toString()
        currentWork = work
        lazyGeneration++
        currentLazyPages = null
        lazyPageRequests.values.forEach { it.cancel() }
        lazyPageRequests.clear()
        lazyResolvedPages.clear()
        lazyImageRecovery.clear()
        observeCustomTagsOf(work.source)
        translatedImages.clear()
        imageTranslateJob?.cancel()
        wireFavoriteCollectors(work)
        refreshPixivSocialState()
        archiveJob?.cancel()
        archiveJob = null
        val source = sourceRegistry.byIdOrNull(work.source)
        val downloadSupported = work.kind != WorkKind.NOVEL && source?.supportsImageDownload == true
        val archiveSupported = source?.archiveExport != null
        val detailActionDock = work.kind != WorkKind.NOVEL && source?.detailActionDock == true
        val showDockGuide = detailActionDock &&
            (downloadSupported || archiveSupported) &&
            !settingsRepository.detailDockGuideSeen()
        if (showDockGuide) settingsRepository.markDetailDockGuideSeen()
        // 秒进：列表里自带的标题/作者/缩略图先上屏打底，接口回来再补全简介/统计/清晰图。
        // 只重置本次要重新拉的字段；init 期 collect 写入的运行时开关、阅读器设置、
        // 收藏夹与自定义标签一律保留——整表 new 一个 UiState 就会把它们悄悄清零
        _ui.update {
            it.copy(
                language = observeLanguageUseCase().value,
                loading = true,
                failed = false,
                loginRequired = false,
                errorRes = null,
                translating = false,
                showTranslationAll = false,
                tagsOverride = null,
                tagsTranslating = false,
                translatedImages = emptyMap(),
                imageTranslatingPage = null,
                showTranslatedImage = false,
                hdPages = emptySet(),
                savingImage = false,
                sharingImage = false,
                sharingTargetPackage = null,
                pages = emptyList(),
                stats = null,
                related = emptyList(),
                relatedLoading = false,
                isFavorite = false,
                cloudSynced = false,
                cloudBookmarked = cloudBookmarkedCarried,
                mirrorPending = false,
                workFavoriteFolderIds = emptySet(),
                followed = false,
                followQuiet = false,
                followSending = false,
                novelText = "",
                novelChapters = emptyList(),
                novelStatusRes = 0,
                novelBodyLoading = false,
                novelReaderOpen = false,
                cache = NovelCacheUiState.Hidden,
                novelProgressPercent = 0,
                imageProgressPage = settingsRepository.getImageProgress(work.key),
                download = null,
                downloadSupported = downloadSupported,
                detailActionDock = detailActionDock,
                dockGuideVisible = showDockGuide,
                archiveSheet = ArchiveSheetState(),
                archiveSupported = archiveSupported,
                detail = WorkDetail(
                    title = work.title,
                    authorName = work.authorName,
                    authorAvatarUrl = work.authorAvatarUrl.orEmpty(),
                    categoryCd = -1,
                    categoryName = "",
                    imageUrls = listOf(work.thumbnailUrl),
                    tags = emptyList(),
                    r18 = work.r18,
                    isManga = work.isManga,
                ),
            )
        }
        wireDownload(work, downloadSupported)
        viewModelScope.launch {
            try {
                // 按作品自己的源取页：跨源列表（收藏/历史）点进来的作品不必等于当前首页源
                val source = sourceRegistry.byId(work.source)
                if (work.kind == WorkKind.NOVEL) loadNovel(work, source) else loadIllust(work, source)
            } finally {
                // 正文换了（解锁/重登）要按新原文重新校验已有译文
                publishNovelTranslation()
            }
        }
    }

    /** 小说没有页表：详情只取简介/标签/统计，正文等点阅读再拉 */
    private suspend fun loadNovel(work: Work, source: ContentSource) {
        val text = source.workDetailText(work).getOrNull()
        if (text == null) {
            _ui.update { it.copy(loading = false, failed = true, detail = null) }
            return
        }
        _ui.update {
            val base = it.detail
            it.copy(
                loading = false,
                detail = base?.copy(
                    // 深链进来件只有 id（列表没带标题/作者）：只补空位，不覆盖已上屏的值
                    title = base.title.ifBlank { text.title },
                    authorName = base.authorName.ifBlank { text.authorName },
                    authorUser = text.authorUser,
                    description = text.description,
                    tags = text.tags,
                ),
                stats = text.stats,
                novelStatusRes = text.statusRes,
            )
        }
        refreshCacheState(work)
        recordHistoryUseCase(work)
        detailTranslation.request(DetailRequest(AUTO))
    }

    private suspend fun loadIllust(work: Work, source: ContentSource) {
        val lazy = source.lazyPages
        currentLazyPages = lazy
        coroutineScope {
            // 相关作品与详情同时起跑：它自己按页续，先到的页先补在底部
            val relatedJob = launch { loadRelated(work, source) }
            // 取页与取文本并行：总耗时从两次相加变成取最慢的一个
            val pagesDeferred = async { lazy?.pageTable(work) ?: source.workPages(work) }
            val textDeferred = async { source.workDetailText(work) }
            val pages = pagesDeferred.await()
            val text = textDeferred.await().getOrNull()
            pages.fold(
                onSuccess = { list ->
                    if (list.isEmpty()) {
                        relatedJob.cancel()
                        _ui.update { it.copy(loading = false, failed = true, detail = null) }
                        return@fold
                    }
                    val upgrade = worthUpgradingInline(list, imageRouteController)
                    val inline = inlineImageUrls(
                        list,
                        upgradeToFull = upgrade,
                        sourceThumbnailUrl = work.thumbnailUrl,
                    )
                    // 图区这一条链路的诊断：内联选了哪一档、列表卡是哪一档、尺寸有没有带上
                    Log.d(
                        "PikuDiag",
                        "pixivImage inline work=${work.id} pages=${list.size} upgrade=$upgrade " +
                            "size=${work.thumbWidth}x${work.thumbHeight} " +
                            "card=${diagImageUrl(work.thumbnailUrl)} " +
                            "first=${diagImageUrl(inline.firstOrNull())} " +
                            "full=${diagImageUrl(list.firstOrNull()?.fullUrl)}",
                    )
                    val loadedWork = work.copy(
                        title = work.title.ifBlank { text?.title.orEmpty() },
                        authorName = work.authorName.ifBlank { text?.authorName.orEmpty() },
                        authorUser = work.authorUser.ifBlank { text?.authorUser.orEmpty() },
                        imageCount = maxOf(work.imageCount, list.size),
                    )
                    val detail = WorkDetail(
                        title = loadedWork.title,
                        description = text?.description.orEmpty(),
                        authorName = loadedWork.authorName,
                        authorUser = loadedWork.authorUser,
                        authorAvatarUrl = work.authorAvatarUrl.orEmpty(),
                        categoryCd = -1,
                        categoryName = "",
                        imageUrls = inline,
                        tags = text?.tags.orEmpty(),
                        r18 = work.r18,
                        isManga = text?.isManga == true,
                    )
                    _ui.update {
                        it.copy(loading = false, detail = detail, pages = list, stats = text?.stats)
                    }
                    // 与 poipiku 详情一致：打开即记历史（upsert 去重）。
                    // 路由里的张数可能缺失（旧记录、深链）：页表回来按实际页数补齐，
                    // 收藏行也一起回填——收藏只在加收藏那一刻写，不补就永远停在 0
                    if (loadedWork != work) {
                        currentWork = loadedWork
                        if (loadedWork.imageCount > work.imageCount) {
                            favoriteRepository.refreshImageCount(loadedWork)
                        }
                    }
                    recordHistoryUseCase(loadedWork)
                    // 与 poipiku 详情一致：开页面就试一次自动翻译（失败静默）
                    detailTranslation.request(DetailRequest(AUTO))
                    if (lazy != null) {
                        val start = (_ui.value.imageProgressPage - 1).coerceIn(0, list.lastIndex)
                        requestLazyPage(start)
                    }
                },
                onFailure = { error ->
                    // 详情没出来这一页就是失败态：相关作品跟着撤，别在错误页上补网格
                    relatedJob.cancel()
                    // 打底的预览一并撤掉：重进时「detail != null」守卫才会放行自动重拉
                    _ui.update {
                        it.copy(
                            loading = false,
                            failed = true,
                            detail = null,
                            loginRequired = error is AppError.LoginRequired,
                            errorRes = (error as? AppError)?.toFeedErrorRes(),
                        )
                    }
                },
            )
        }
    }

    /**
     * 相关作品单独一路：每页先到先补在底部，取不到就整块不显示，不影响详情本身。
     * 与详情同时起跑——它要翻好几页，串在详情后面等于把两段耗时相加。
     */
    private suspend fun loadRelated(work: Work, source: ContentSource) {
        _ui.update { it.copy(relatedLoading = true) }
        // 成人门跟源走：pixiv 由账号侧服务端管控不再过滤，poipiku 沿用成人开关
        val hideAdult = work.source != WorkSource.PIXIV && !settingsRepository.showAdultContent.first()
        try {
            source.relatedWorks(work) { page ->
                _ui.update { it.copy(related = page.filter { w -> !hideAdult || !w.r18 }) }
            }
        } finally {
            // 详情失败会取消这一路，占位也得跟着撤
            _ui.update { it.copy(relatedLoading = false) }
        }
    }

    fun openNovelReader() {
        val work = currentWork ?: return
        if (_ui.value.novelText.isNotBlank() || _ui.value.novelChapters.isNotEmpty()) {
            seedNovelTranslation()
            // 正文可能刚换过：按当前原文把编排层已有的译文重新铺到 UI
            publishNovelTranslation()
            _ui.update {
                it.copy(
                    novelReaderOpen = true,
                    novelProgressPercent = settingsRepository.getNovelProgress(work.key),
                )
            }
            return
        }
        viewModelScope.launch {
            _ui.update { it.copy(novelBodyLoading = true) }
            val source = sourceRegistry.byId(work.source)
            // 有缓存且没落后就直接读缓存；落后或没有才走网络，但都不写缓存
            val remote = _ui.value.stats?.chapters?.takeIf { it > 0 }
            val load = novelCache.read(work, remote) { fetchNovel(source, work) }.getOrNull()
            if (load == null) {
                _ui.update { it.copy(novelBodyLoading = false) }
                feedback.show(R.string.home_error_network)
                refreshCacheState(work)
                return@launch
            }
            val progress = settingsRepository.getNovelProgress(work.key)
            if (load.chapters.size > 1) {
                _ui.update {
                    it.copy(
                        novelBodyLoading = false,
                        novelChapters = load.chapters,
                        novelText = "",
                        novelReaderOpen = true,
                        novelProgressPercent = progress,
                    )
                }
            } else {
                _ui.update {
                    it.copy(
                        novelBodyLoading = false,
                        novelChapters = emptyList(),
                        novelText = load.chapters.first().text,
                        novelReaderOpen = true,
                        novelProgressPercent = progress,
                    )
                }
            }
            if (load.fallback) feedback.show(R.string.novel_cache_offline_toast)
            seedNovelTranslation()
            // 正文到手后再铺一次：重载期间清空的译文映射由编排层按新原文重新校验
            publishNovelTranslation()
            refreshCacheState(work)
        }
    }

    /** 阅读器「译/原」切换：逐章按需起流，已翻完的章直接切显示，半译的章续翻 */
    fun onReaderTranslateToggle() {
        val state = _ui.value
        val index = state.novelChapterIndex
        val source = state.sourceAt(index)
        Log.d(
            "PikuDiag",
            "reader toggle index=$index shown=${state.novelTranslationShown} " +
                "showing=${state.novelTranslationShowing(index)} hasModel=${state.hasNovelModel} " +
                "src=${source?.length ?: -1} text=${novelTranslation.hasText(index, source.orEmpty())} " +
                "complete=${novelTranslation.isComplete(index, source.orEmpty())} " +
                "detail=${state.detail != null}",
        )
        if (state.novelTranslationShowing(index)) {
            _ui.update { it.copy(novelTranslationShown = false) }
            return
        }
        if (source == null) {
            Log.d("PikuDiag", "reader toggle: no source, ignored")
            return
        }
        val hasText = novelTranslation.hasText(index, source)
        if (!hasText && !state.hasNovelModel) {
            Log.d("PikuDiag", "reader toggle: no model, feedback")
            feedback.show(R.string.detail_novel_model_unavailable)
            return
        }
        _ui.update { it.copy(novelTranslationShown = true) }
        if (!novelTranslation.isComplete(index, source) && state.hasNovelModel) {
            Log.d("PikuDiag", "reader toggle: start stream key=$index")
            state.detail?.let { novelTranslation.start(it, index, source) }
        } else {
            Log.d("PikuDiag", "reader toggle: nothing to start (complete or no model)")
        }
    }

    /** 阅读器换章：译文模式跟着翻当前章，半译的章从断点续 */
    fun onNovelChapterChanged(index: Int) {
        if (_ui.value.novelChapterIndex == index) return
        _ui.update { it.copy(novelChapterIndex = index) }
        val state = _ui.value
        if (!state.novelTranslationShown) return
        val source = state.sourceAt(index) ?: return
        if (novelTranslation.isComplete(index, source)) return
        state.detail?.let { novelTranslation.start(it, index, source) }
    }

    private fun UiState.sourceAt(index: Int): String? =
        if (novelChapters.size > 1) {
            novelChapters.getOrNull(index)?.text?.takeIf { it.isNotBlank() }
        } else {
            novelText.takeIf { it.isNotBlank() }
        }

    /** 详情页已翻好的短正文当作现成译文，进阅读器不再重跑；页面在译文视图时阅读器跟着显示译文 */
    private fun seedNovelTranslation() {
        val state = _ui.value
        if (state.novelChapters.size <= 1) {
            novelTranslation.seed(0, state.detail?.translated?.novelText, state.novelText)
        }
        if (state.showTranslationAll && state.detail?.translated?.novelText != null) {
            _ui.update { it.copy(novelTranslationShown = true) }
        }
    }

    /** 把编排层的译文按当前正文校验后写进 UI；正文换了旧译文自动失效 */
    private fun publishNovelTranslation() {
        val streaming = novelTranslation.state.value
        _ui.update { state ->
            val sources = if (state.novelChapters.size > 1) {
                state.novelChapters.map { it.text }
            } else {
                listOf(state.novelText)
            }
            val displayed = streaming.parts.keys.mapNotNull { key ->
                val source = sources.getOrNull(key) ?: return@mapNotNull null
                novelTranslation.displayText(key, source)?.let { key to it }
            }.toMap()
            Log.d(
                "PikuDiag",
                "publish keys=${displayed.keys.sorted()} shown=${state.novelTranslationShown} " +
                    "running=${streaming.running} body=${displayed.values.firstOrNull()?.length ?: 0}",
            )
            state.copy(
                novelChapterTranslations = displayed,
                novelStreamProgress = streaming.running?.let { streaming.parts[it]?.progress ?: 0 },
            )
        }
    }

    /** 缓存行上的四种动作：缓存、更新、固定/取消、删除 */
    fun onCacheAction(action: NovelCacheAction) {
        val work = currentWork ?: return
        if (work.kind != WorkKind.NOVEL) return
        viewModelScope.launch {
            when (action) {
                NovelCacheAction.Cache,
                NovelCacheAction.Update,
                -> downloadNovel(work)

                NovelCacheAction.Delete -> {
                    novelCache.delete(work)
                    _ui.update { it.copy(cache = NovelCacheUiState.NotCached) }
                    feedback.show(R.string.novel_cache_deleted)
                }
            }
        }
    }

    private suspend fun downloadNovel(work: Work) {
        if (_ui.value.cache is NovelCacheUiState.Caching) return
        _ui.update { it.copy(cache = NovelCacheUiState.Caching) }
        val source = sourceRegistry.byId(work.source)
        val result = novelCache.download(work) { fetchNovel(source, work) }
        if (result.isSuccess) {
            refreshCacheState(work, allowDuringCaching = true)
            feedback.show(R.string.novel_cache_saved)
        } else {
            _ui.update { it.copy(cache = NovelCacheUiState.Failed) }
            feedback.show(R.string.home_error_network)
        }
    }

    /** 分章源返回章节；单篇源连同 novelBody 一起包成一条，缓存与阅读器共用一个形状 */
    private suspend fun fetchNovel(
        source: ContentSource,
        work: Work,
    ): Result<List<NovelChapter>> = fetchNovelChapters(source, work)

    private fun refreshCacheState(
        work: Work? = currentWork,
        /** 下载路径自己把状态置成了 Caching，收尾时必须允许覆盖 */
        allowDuringCaching: Boolean = false,
    ) {
        val target = work ?: return
        if (target.kind != WorkKind.NOVEL) return
        if (!allowDuringCaching &&
            _ui.value.cache is NovelCacheUiState.Caching
        ) {
            return
        }
        viewModelScope.launch {
            val remote = _ui.value.stats?.chapters?.takeIf { it > 0 }
            val snapshot = novelCache.snapshot(target, remote)
            _ui.update {
                val caching = it.cache is NovelCacheUiState.Caching
                if (caching && !allowDuringCaching) it
                else it.copy(
                    cache = snapshot?.toUiState()
                        ?: NovelCacheUiState.NotCached,
                )
            }
        }
    }

    fun closeNovelReader() {
        _ui.update { it.copy(novelReaderOpen = false) }
        refreshCacheState()
    }

    fun saveNovelProgress(percent: Int) {
        currentWork?.let { settingsRepository.setNovelProgress(it.key, percent) }
    }

    /** 阅读器显示设置；[persist] 为 false 时只更新内存（拖动预览） */
    fun setNovelReaderSettings(settings: NovelReaderSettings, persist: Boolean) =
        settingsRepository.setNovelReaderSettings(settings, persist)

    /** 漫画阅读器显示设置：形态、方向、适配、间隙、亮度、常亮、音量键翻页 */
    val mangaReaderSettings: StateFlow<MangaReaderSettings> =
        settingsRepository.mangaReaderSettings

    fun setMangaReaderSettings(settings: MangaReaderSettings, persist: Boolean) =
        settingsRepository.setMangaReaderSettings(settings, persist)

    /** 漫画阅读器操作提示的已看标记；重播只在调试入口用 */
    fun mangaHintSeen(scrollMode: Boolean): Boolean = settingsRepository.mangaHintSeen(scrollMode)

    fun markMangaHintSeen(scrollMode: Boolean) = settingsRepository.markMangaHintSeen(scrollMode)

    fun resetMangaHints() = settingsRepository.resetMangaHints()

    /**
     * 标题行 chip 短按：已有译文 = 整页原/译切换（不含标签）；没有 = 立即翻短字段。
     * 原顶栏翻译图标的职责，图标去掉后由页内这颗 chip 承担。
     */
    fun onTopBarTranslateClick() {
        val state = _ui.value
        if (state.detail?.translated?.hasAny == true) {
            _ui.update { it.copy(showTranslationAll = !it.showTranslationAll) }
            return
        }
        detailTranslation.request(DetailRequest(MANUAL))
    }

    /** chip 长按：换模型重翻（pixiv 详情页没有模型选择器，直接按当前模型重翻一次） */
    fun onRetranslate() {
        detailTranslation.request(DetailRequest(MANUAL, forceShow = true))
    }

    /**
     * 标签区「译」：显示态与正文分离（正文那颗统一切换不碰标签）。
     * 编排在 [tagsTranslation]，两个源的详情页共用同一份。
     */
    fun onToggleTagsTranslation() = tagsTranslation.toggle()

    /** 把作品标签加入/移出个人标签，池子按作品所属源走 */
    fun toggleCustomTag(tag: String) {
        val added = tag in _ui.value.customTags
        viewModelScope.launch {
            if (added) {
                removeCustomTagUseCase(tagSource, tag)
                feedback.show(R.string.detail_tag_removed)
            } else {
                addCustomTagUseCase(tagSource, tag)
                feedback.show(R.string.detail_tag_added)
            }
        }
    }

    // ---------------- 保存与分享（与 poipiku 详情同款语义，数据换成源的作品页） ----------------

    fun webUrlFor(work: Work): String =
        sourceRegistry.byIdOrNull(work.source)?.webUrl(work).orEmpty()

    fun saveImage(page: Int) {
        val initial = _ui.value.pages.getOrNull(page) ?: return
        if (_ui.value.savingImage) return
        viewModelScope.launch {
            _ui.update { it.copy(savingImage = true) }
            val item = ensureLazyPageResolved(page) ?: initial
            val url = item.originalUrl.ifBlank { item.fullUrl }.ifBlank { item.url }
            val result = if (url.isBlank()) {
                Result.failure(IllegalStateException("empty image url"))
            } else {
                runCatching { imageSaver.save(url, "Piku_${workId}_${page + 1}") }
            }
            _ui.update { it.copy(savingImage = false) }
            feedback.show(
                if (result.isSuccess) R.string.detail_save_saved else R.string.detail_save_failed,
            )
        }
    }

    private var saveAllRunning = false

    /** 保存全部：逐页保存，结果按成功/失败数报（与 poipiku 同文案）；带重入保护防重复入库 */
    fun saveAllImages() {
        val pages = _ui.value.pages
        if (pages.isEmpty() || saveAllRunning) return
        saveAllRunning = true
        viewModelScope.launch {
            try {
                var ok = 0
                pages.indices.forEach { index ->
                    val item = ensureLazyPageResolved(index) ?: pages[index]
                    val url = item.originalUrl.ifBlank { item.fullUrl }.ifBlank { item.url }
                    if (url.isBlank()) return@forEach
                    val result = runCatching { imageSaver.save(url, "Piku_${workId}_${index + 1}") }
                    if (result.isSuccess) ok += 1
                }
                val failed = pages.size - ok
                when {
                    failed == 0 -> feedback.show(R.string.detail_save_all_success, pages.size)
                    ok == 0 -> feedback.show(R.string.detail_save_failed)
                    else -> feedback.show(R.string.detail_save_all_partial, ok, failed)
                }
            } finally {
                saveAllRunning = false
            }
        }
    }

    /**
     * 分享第 [page] 张：用页面上当前展示的 regular（与 poipiku 同策略——不等原图）。
     * [targetPackage] 为 null 走系统分享面板；定向不可解析时由 UI 回落系统面板。
     */
    fun shareImage(page: Int, targetPackage: String? = null) {
        if (_ui.value.pages.getOrNull(page) == null) return
        if (_ui.value.sharingImage) return
        shareJob?.cancel()
        shareJob = viewModelScope.launch {
            _ui.update { it.copy(sharingImage = true, sharingTargetPackage = targetPackage) }
            try {
                val item = ensureLazyPageResolved(page) ?: _ui.value.pages.getOrNull(page)
                val url = item?.let { it.fullUrl.ifBlank { it.url } }.orEmpty()
                check(url.isNotBlank()) { "empty image url" }
                val uri = imageShareHelper.getImageUri(url, workId, page)
                _ui.update { it.copy(sharingImage = false, sharingTargetPackage = null) }
                _shareRequest.value = ImageShareRequest(
                    uri = uri,
                    targetPackage = targetPackage,
                    shareText = currentWork?.let(::webUrlFor).orEmpty(),
                )
            } catch (e: kotlinx.coroutines.CancellationException) {
                _ui.update { it.copy(sharingImage = false, sharingTargetPackage = null) }
                throw e
            } catch (e: Exception) {
                Log.d("SourceDetailTranslate", "share fail work=$workId page=$page: ${e.message}")
                _ui.update { it.copy(sharingImage = false, sharingTargetPackage = null) }
                // 失败时面板仍开着，先让 UI 收起（否则 snackbar 被面板盖住），与 poipiku 同
                _shareSheetDismiss.tryEmit(Unit)
                feedback.show(R.string.detail_share_failed)
            }
        }
    }

    /** 用户划掉面板时中断分享下载，避免关了面板分享面板又弹出来 */
    fun cancelShare() {
        shareJob?.cancel()
        shareJob = null
        if (_ui.value.sharingImage) {
            _ui.update { it.copy(sharingImage = false, sharingTargetPackage = null) }
        }
    }

    fun clearShareRequest() {
        _shareRequest.value = null
    }

    // ---------------- 收藏（本地为准，登录时镜像云端）与关注 ----------------

    /** 星标回显接线：收藏键集合与当前作品的夹归属按 work 常驻订阅；VM 按作品驻留，接一次就够 */
    private fun wireFavoriteCollectors(work: Work) {
        if (favoriteCollectorsWired) return
        favoriteCollectorsWired = true
        viewModelScope.launch {
            favoriteRepository.observeFavoriteIds().collect { ids ->
                _ui.update { it.copy(isFavorite = work.key in ids) }
            }
        }
        viewModelScope.launch {
            val account = bookmarkMirrorRepository.accountKey(WorkSource.PIXIV) ?: return@launch
            bookmarkMirrorRepository.observe(WorkSource.PIXIV, account).collect { keys ->
                _ui.update { it.copy(cloudSynced = work.key in keys) }
            }
        }
        viewModelScope.launch {
            favoriteRepository.observeWorkFolderIds(work.key).collect { folderIds ->
                _ui.update { it.copy(workFavoriteFolderIds = folderIds) }
            }
        }
    }

    private fun wireDownload(work: Work, supported: Boolean) {
        downloadJob?.cancel()
        downloadJob = null
        if (!supported) return
        downloadJob = viewModelScope.launch {
            downloadRepository.observe(work.key).collect { item ->
                _ui.update { it.copy(download = item) }
            }
        }
    }

    fun onDownloadAction() {
        val work = currentWork ?: return
        if (!_ui.value.downloadSupported) return
        val status = _ui.value.download?.status
        viewModelScope.launch {
            when (status) {
                null, DownloadStatus.PAUSED, DownloadStatus.FAILED -> {
                    downloadRepository.enqueue(work)
                    feedback.show(R.string.download_started)
                }
                DownloadStatus.QUEUED, DownloadStatus.DOWNLOADING -> {
                    downloadRepository.pause(work.key)
                    feedback.show(R.string.download_paused_toast)
                }
                DownloadStatus.COMPLETED -> Unit
            }
        }
    }

    fun dismissDockGuide() {
        if (!_ui.value.dockGuideVisible) return
        _ui.update { it.copy(dockGuideVisible = false) }
    }

    fun openArchiveSheet() {
        val work = currentWork ?: return
        val exporter = sourceRegistry.byIdOrNull(work.source)?.archiveExport ?: return
        archiveJob?.cancel()
        archiveJob = null
        if (!sourceAuthRegistry.isLoggedIn(work.source)) {
            _ui.update {
                it.copy(archiveSheet = ArchiveSheetState(visible = true, loginRequired = true))
            }
            return
        }
        _ui.update {
            it.copy(archiveSheet = ArchiveSheetState(visible = true, loading = true))
        }
        archiveJob = viewModelScope.launch {
            exporter.list(work).fold(
                onSuccess = { result ->
                    _ui.update { state ->
                        if (!state.archiveSheet.visible) {
                            state
                        } else {
                            state.copy(
                                archiveSheet = state.archiveSheet.copy(
                                    loading = false,
                                    options = result.options,
                                    funds = result.funds,
                                    errorRes = null,
                                    loginRequired = false,
                                ),
                            )
                        }
                    }
                },
                onFailure = { error ->
                    _ui.update { state ->
                        if (!state.archiveSheet.visible) {
                            state
                        } else {
                            state.copy(
                                archiveSheet = state.archiveSheet.copy(
                                    loading = false,
                                    errorRes = archiveErrorRes(error),
                                    loginRequired = error is AppError.LoginRequired,
                                ),
                            )
                        }
                    }
                },
            )
        }
    }

    fun dismissArchiveSheet() {
        archiveJob?.cancel()
        archiveJob = null
        _ui.update {
            if (it.archiveSheet == ArchiveSheetState()) it else it.copy(archiveSheet = ArchiveSheetState())
        }
    }

    fun downloadArchive(option: SourceArchiveOption) {
        val work = currentWork ?: return
        val exporter = sourceRegistry.byIdOrNull(work.source)?.archiveExport ?: return
        if (_ui.value.archiveSheet.requesting != null) return
        archiveJob?.cancel()
        _ui.update {
            it.copy(archiveSheet = it.archiveSheet.copy(requesting = option, errorRes = null))
        }
        archiveJob = viewModelScope.launch {
            exporter.request(work, option).fold(
                onSuccess = { request ->
                    when (request) {
                        is SourceArchiveRequest.Download -> {
                            _ui.update { it.copy(archiveSheet = ArchiveSheetState()) }
                            _archiveEvents.tryEmit(ArchiveExportEvent.Download(request.url))
                        }
                        SourceArchiveRequest.Requested -> {
                            _ui.update { it.copy(archiveSheet = ArchiveSheetState()) }
                            feedback.show(R.string.archive_requested)
                        }
                    }
                },
                onFailure = { error ->
                    _ui.update { state ->
                        state.copy(
                            archiveSheet = state.archiveSheet.copy(
                                requesting = null,
                                errorRes = archiveErrorRes(error),
                                loginRequired = error is AppError.LoginRequired,
                            ),
                        )
                    }
                },
            )
        }
    }

    private fun archiveErrorRes(error: Throwable): Int = when (error) {
        is ArchiveExportError.InsufficientFunds -> R.string.archive_error_funds
        is ArchiveExportError.NoHAtHClient -> R.string.archive_error_hath
        is ArchiveExportError.Unavailable -> R.string.archive_error_unavailable
        is AppError.LoginRequired -> R.string.archive_login_required
        is AppError.ChallengeRequired -> R.string.ehentai_error_challenge
        is AppError.IpBanned -> R.string.ehentai_error_banned
        is AppError.Network -> R.string.home_error_network
        else -> R.string.archive_error_failed
    }

    /**
     * 关注状态回显：登录后从 app-api 拉一次「是否已关注」。失败静默（详情页主体不受影响），
     * 状态维持未关注——关注操作幂等，即便状态错了点一下也能归位。
     */
    private fun refreshPixivSocialState() {
        val work = currentWork ?: return
        if (work.source != WorkSource.PIXIV || !_ui.value.loggedIn) return
        if (pixivStateLoadedForWork == work.id) return
        pixivStateLoadedForWork = work.id
        viewModelScope.launch {
            pixivRepository.illustState(work.id)
                .onSuccess { state ->
                    _ui.update {
                        it.copy(
                            followed = state.isFollowed,
                            // 云端是否已藏（本家藏过/旧会话同步过都算）：镜像 add 成功时只有从无到有才 +1
                            cloudBookmarked = state.isBookmarked,
                            followQuiet = state.isFollowed && quietFollowStore.contains(work.authorId),
                        )
                    }
                }
                .onFailure { error ->
                    Log.d("PikuDiag", "pixiv illustState work=${work.id}: ${error::class.simpleName}")
                    pixivStateLoadedForWork = -1
                }
        }
    }

    fun toggleFavorite() {
        val work = currentWork ?: return
        viewModelScope.launch {
            val added = favoriteRepository.toggleFavorite(work)
            feedback.show(
                if (added) R.string.detail_favorite_added else R.string.detail_favorite_removed,
            )
        }
    }

    /** 收藏夹面板：把作品加进/移出收藏夹。只管本地组织，云端收藏没有夹的概念 */
    fun toggleFavoriteFolder(folderId: Long) {
        val work = currentWork ?: return
        viewModelScope.launch {
            favoriteRepository.toggleFolder(work, folderId)
        }
    }

    fun favoriteToPixiv() {
        val work = currentWork ?: return
        viewModelScope.launch {
            favoriteRepository.ensureFavorite(work)
            mirrorCloudBookmark(
                work,
                add = true,
                visibility = panelVisibility(),
                onSuccess = { feedback.show(R.string.detail_favorite_synced) },
            )
        }
    }

    fun favoriteLocalOnly() {
        val work = currentWork ?: return
        viewModelScope.launch {
            favoriteRepository.ensureFavorite(work)
            feedback.show(R.string.detail_favorite_added)
        }
    }

    fun resyncToPixiv() {
        val work = currentWork ?: return
        viewModelScope.launch {
            mirrorCloudBookmark(
                work,
                add = true,
                visibility = panelVisibility(),
                onSuccess = { feedback.show(R.string.detail_mirror_synced) },
            )
        }
    }

    private fun panelVisibility(): BookmarkVisibility = when (settingsRepository.pixivBookmarkMirror.value) {
        PixivBookmarkMirror.PRIVATE -> BookmarkVisibility.PRIVATE
        else -> BookmarkVisibility.PUBLIC
    }

    /** 面板「取消同步，保留本地」：只删云端那条，本地收藏与夹归属原样不动 */
    fun unsyncKeepLocal() {
        val work = currentWork ?: return
        viewModelScope.launch {
            mirrorCloudBookmark(
                work,
                add = false,
                onSuccess = { feedback.show(R.string.detail_mirror_unsynced) },
            )
        }
    }

    fun createFavoriteFolder(name: String) {
        val work = currentWork ?: return
        viewModelScope.launch {
            // 重名会被数据层拒掉（同步按名字认收藏夹），要说清为什么没建成
            if (favoriteRepository.createFolder(name, work) == null) {
                feedback.show(R.string.collection_folder_name_taken)
            }
        }
    }

    private fun mirrorCloudBookmark(
        work: Work,
        add: Boolean,
        visibility: BookmarkVisibility? = null,
        onSuccess: suspend () -> Unit = {},
    ) {
        if (work.source != WorkSource.PIXIV || !_ui.value.loggedIn) return
        val previous = _ui.value.cloudSynced
        viewModelScope.launch {
            _ui.update { it.copy(mirrorPending = true, cloudSynced = if (add) true else previous) }
            val result = if (add) {
                bookmarkMirrorRepository.syncOne(work, favorited = true, visibility = visibility)
            } else {
                bookmarkMirrorRepository.syncOne(work, favorited = false)
            }
            result.fold(
                onSuccess = {
                    onSuccess()
                    _ui.update { s -> s.withBookmarkCount(add).copy(mirrorPending = false) }
                },
                onFailure = { error ->
                    Log.d(
                        "PikuDiag",
                        "pixiv bookmark mirror work=${work.id} add=$add: ${error::class.simpleName}",
                    )
                    _ui.update { s -> s.copy(mirrorPending = false, cloudSynced = previous) }
                    feedback.show(R.string.detail_cloud_bookmark_failed)
                },
            )
        }
    }

    private fun UiState.withBookmarkCount(add: Boolean): UiState {
        val had = cloudBookmarked
        val next = copy(cloudBookmarked = add)
        if (had == add) return next
        val stats = stats ?: return next
        if (!stats.hasCounts) return next
        val delta = if (add) 1 else -1
        return next.copy(
            stats = stats.copy(bookmarks = (stats.bookmarks + delta).coerceAtLeast(0)),
        )
    }

    /** 关注/取消关注。乐观翻转 + 失败回滚，与 poipiku 详情同语义 */
    fun toggleFollow() {
        val work = currentWork ?: return
        val state = _ui.value
        if (state.followSending) return
        if (!state.loggedIn) {
            feedback.show(R.string.detail_follow_login_hint)
            return
        }
        if (work.authorId <= 0) return
        val target = !state.followed
        val previousQuiet = state.followQuiet
        viewModelScope.launch {
            _ui.update { it.copy(followSending = true, followed = target, followQuiet = false) }
            pixivRepository.followUser(work.authorId, follow = target).fold(
                onSuccess = {
                    _ui.update { it.copy(followSending = false) }
                    feedback.show(if (target) R.string.detail_follow_sent else R.string.detail_unfollow_sent)
                },
                onFailure = { error ->
                    Log.d(
                        "PikuDiag",
                        "pixiv follow user=${work.authorId} follow=$target: ${error::class.simpleName}",
                    )
                    _ui.update { it.copy(followSending = false, followed = !target, followQuiet = previousQuiet) }
                    feedback.show(R.string.detail_follow_failed)
                },
            )
        }
    }

    fun setFollowQuiet(quiet: Boolean) {
        val work = currentWork ?: return
        val state = _ui.value
        if (state.followSending) return
        if (!state.loggedIn) {
            feedback.show(R.string.detail_follow_login_hint)
            return
        }
        if (work.authorId <= 0) return
        val previousFollowed = state.followed
        val previousQuiet = state.followQuiet
        viewModelScope.launch {
            _ui.update { it.copy(followSending = true, followed = true, followQuiet = quiet) }
            pixivRepository.followUser(
                work.authorId,
                follow = true,
                restrict = if (quiet) PixivAppConfig.RESTRICT_PRIVATE else PixivAppConfig.RESTRICT_PUBLIC,
            ).fold(
                onSuccess = {
                    _ui.update { it.copy(followSending = false) }
                    feedback.show(
                        if (quiet) R.string.detail_follow_quiet_sent else R.string.detail_follow_public_sent,
                    )
                },
                onFailure = { error ->
                    Log.d(
                        "PikuDiag",
                        "pixiv quiet follow user=${work.authorId} quiet=$quiet: ${error::class.simpleName}",
                    )
                    _ui.update {
                        it.copy(
                            followSending = false,
                            followed = previousFollowed,
                            followQuiet = previousQuiet,
                        )
                    }
                    feedback.show(R.string.detail_follow_failed)
                },
            )
        }
    }

    /**
     * 退出详情页时释放重体量状态：图片翻译位图与在途任务。VM 本身按作品驻留在导航栈里，
     * 不释放的话浏览多个作品会累积位图（poipiku 详情对应 clearImageTranslations 的职责）。
     */
    fun release() {
        imageTranslateJob?.cancel()
        shareJob?.cancel()
        lazyGeneration++
        lazyPageRequests.values.forEach { it.cancel() }
        lazyPageRequests.clear()
        lazyResolvedPages.clear()
        lazyImageRecovery.clear()
        translatedImages.clear()
        _ui.update {
            it.copy(
                translatedImages = emptyMap(),
                imageTranslatingPage = null,
                showTranslatedImage = false,
                sharingImage = false,
                sharingTargetPackage = null,
            )
        }
        _shareRequest.value = null
    }

    // ---------------- 图片翻译（与 poipiku 详情同款：点按钮翻译，再点切原/译） ----------------

    fun onImagePageChanged(page: Int) {
        if (_ui.value.pages.isEmpty()) return
        _ui.update {
            it.copy(
                showTranslatedImage = translatedImages.containsKey(page),
                imageProgressPage = page + 1,
            )
        }
        // 页码 1 起存一份：收藏卡进度条读它（此前这里只切翻译态，图片进度根本没记）
        currentWork?.let { settingsRepository.setImageProgress(it.key, page + 1) }
        if (currentLazyPages != null) requestLazyPage(page)
    }

    fun requestLazyPage(page: Int, preloadNext: Boolean = true) {
        if (currentLazyPages == null) return
        viewModelScope.launch {
            ensureLazyPageResolved(page)
            if (preloadNext) ensureLazyPageResolved(page + 1)
        }
    }

    fun onImageError(page: Int, url: String) {
        viewModelScope.launch {
            if (currentLazyPages == null || page !in lazyResolvedPages) return@launch
            if (!lazyImageRecovery.shouldRefresh(page, url, currentLazyPageUrls(page))) return@launch
            try {
                ensureLazyPageResolved(page, force = true)
            } finally {
                lazyImageRecovery.refreshFinished(page)
            }
        }
    }

    fun onImageLoaded(page: Int, url: String) {
        viewModelScope.launch {
            if (currentLazyPages == null) return@launch
            lazyImageRecovery.onImageLoaded(page, url, currentLazyPageUrls(page))
        }
    }

    private fun currentLazyPageUrls(page: Int): Set<String> {
        val state = _ui.value
        val workPage = state.pages.getOrNull(page) ?: return emptySet()
        return buildSet {
            if (workPage.url.isNotBlank()) add(workPage.url)
            if (workPage.fullUrl.isNotBlank()) add(workPage.fullUrl)
            state.detail?.imageUrls?.getOrNull(page)?.takeIf { it.isNotBlank() }?.let(::add)
        }
    }

    private suspend fun ensureLazyPageResolved(index: Int, force: Boolean = false): SourceWorkPage? {
        val work = currentWork ?: return null
        val lazy = currentLazyPages ?: return null
        val generation = lazyGeneration
        if (index !in _ui.value.pages.indices) return null
        if (!force && index in lazyResolvedPages) return _ui.value.pages.getOrNull(index)
        val deferred = lazyPageLock.withLock {
            if (!force && index in lazyResolvedPages) {
                null
            } else {
                val existing = lazyPageRequests[index]
                if (existing != null && !force) {
                    existing
                } else {
                    existing?.cancel()
                    viewModelScope.async {
                        lazy.resolvePage(work, index, force)
                    }.also { lazyPageRequests[index] = it }
                }
            }
        } ?: return _ui.value.pages.getOrNull(index)
        val result = deferred.await()
        lazyPageLock.withLock {
            if (lazyPageRequests[index] === deferred) lazyPageRequests.remove(index)
        }
        if (generation != lazyGeneration) return null
        return result.fold(
            onSuccess = { page ->
                applyLazyPage(index, page)
                _ui.value.pages.getOrNull(index) ?: page
            },
            onFailure = { error ->
                (error as? AppError)?.let { feedback.show(it.toFeedErrorRes()) }
                null
            },
        )
    }

    private fun applyLazyPage(index: Int, page: SourceWorkPage) {
        lazyResolvedPages.add(index)
        _ui.update { state ->
            if (index !in state.pages.indices) return@update state
            val pages = state.pages.toMutableList()
            pages[index] = page
            val detail = state.detail
            val urls = detail?.imageUrls?.toMutableList()
            val resolvedUrl = page.url.ifBlank { page.fullUrl }
            if (detail != null && urls != null && index in urls.indices && resolvedUrl.isNotBlank()) {
                urls[index] = resolvedUrl
            }
            state.copy(
                pages = pages,
                detail = if (detail != null && urls != null) detail.copy(imageUrls = urls) else detail,
            )
        }
    }

    /** HD 开关：当前页在原图档与清晰档间切换 */
    fun onHdToggle(page: Int) {
        _ui.update {
            it.copy(hdPages = if (page in it.hdPages) it.hdPages - page else it.hdPages + page)
        }
    }

    fun onImageTranslateClick(page: Int) {
        if (_ui.value.imageTranslatingPage != null) return
        if (translatedImages.containsKey(page)) {
            _ui.update { it.copy(showTranslatedImage = !it.showTranslatedImage) }
            return
        }
        _ui.update { it.copy(imageTranslatingPage = page) }
        imageTranslateJob?.cancel()
        imageTranslateJob = viewModelScope.launch {
            val resolved = ensureLazyPageResolved(page)
            val imageUrl = resolved?.let { it.fullUrl.ifBlank { it.url } }?.takeIf { it.isNotBlank() }
                ?: _ui.value.detail?.imageUrls?.getOrNull(page)?.takeIf { it.isNotBlank() }
            if (imageUrl == null) {
                _ui.update { it.copy(imageTranslatingPage = null) }
                feedback.show(R.string.home_error_network)
                return@launch
            }
            val result = translateImageOnce(imageUrl)
            when (result) {
                is ImageTranslateResult.Success -> {
                    translatedImages[page] = result.bitmap
                    _ui.update {
                        it.copy(
                            translatedImages = HashMap(translatedImages),
                            imageTranslatingPage = null,
                            showTranslatedImage = true,
                        )
                    }
                }
                is ImageTranslateResult.Failure -> {
                    // 与 poipiku 的失败重试语义一致：复位按钮，用户再点一次即重试。
                    Log.e(
                        "SourceDetailTranslate",
                        "page=$page failed: ${result.error::class.simpleName}: ${result.error.message}",
                    )
                    _ui.update { it.copy(imageTranslatingPage = null) }
                    feedback.show(result.error.toMessageRes())
                }
            }
        }
    }

    private suspend fun translateImageOnce(imageUrl: String): ImageTranslateResult {
        val bytes = downloadImage(imageUrl)
            ?: return ImageTranslateResult.Failure(
                com.piku.client.core.translation.ImageTranslateError.DownloadFailed(),
            )
        val language = observeLanguageUseCase().value
        val targetLang = TranslationRepository.targetLangName(language)
        val config = translationRepository.imageTranslateConfig()
            ?: return ImageTranslateResult.Failure(
                com.piku.client.core.translation.ImageTranslateError.NoModel(),
            )
        return imageTranslateEngine.translate(
            imageBytes = bytes,
            prompt = imagePrompt(targetLang),
            targetLang = targetLang,
            baseUrl = config.baseUrl,
            model = config.model,
            apiKey = config.apiKey,
            authMode = config.authMode,
            authHeader = config.authHeader,
            extraHeaders = config.extraHeaders,
            params = config.params,
            apiMode = config.apiMode,
        )
    }

    /** 走 App 的图片客户端取字节：i.pximg.net 需要它带的 DoH/SNI 与 pixiv Referer */
    private suspend fun downloadImage(url: String): ByteArray? = withContext(Dispatchers.IO) {
        try {
            val request = Request.Builder().url(url).build()
            imageClient.newCall(request).execute().use { response ->
                if (response.isSuccessful) response.body?.bytes() else null
            }
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e("SourceDetailTranslate", "download failed: ${e.message}")
            null
        }
    }

    /** 提示词来源与 poipiku 详情同序：目录默认 → 模型自带 → 内置兜底 */
    private fun imagePrompt(targetLang: String): String {
        val key = when (targetLang) {
            LlmTranslateEngine.TARGET_ZH -> "zh"
            LlmTranslateEngine.TARGET_JA -> "ja"
            else -> "en"
        }
        val catalogPrompt = modelCatalogRepository.catalogDefaults.value?.prompts?.image?.get(key)
        if (!catalogPrompt.isNullOrBlank()) return catalogPrompt
        val modelPrompt = translationRepository.effectiveImageEntry()?.prompts?.image?.get(key)
        if (!modelPrompt.isNullOrBlank()) return modelPrompt
        return ImageTranslationPrompts.prompt(targetLang)
    }
}

/**
 * 内联图区按档取图：默认打底档，实测放行才升清晰档；档位缺失逐级退，原图只留给保存。
 * 首图与列表缩略图同文件且列表档不低于所选档时沿用列表那张——本地图、更清晰、零额外流量，
 * 降档替换只会让 Coil 重载、图区白一下；列表档更低如排行榜 240x480 照旧换
 */
internal fun inlineImageUrls(
    pages: List<SourceWorkPage>,
    upgradeToFull: Boolean,
    sourceThumbnailUrl: String = "",
): List<String> {
    val urls = pages.map { page ->
        val first = if (upgradeToFull) page.fullUrl else page.url
        val second = if (upgradeToFull) page.url else page.fullUrl
        first.ifBlank { second }.ifBlank { "" }
    }
    val first = urls.firstOrNull()?.takeIf { it.isNotBlank() } ?: return urls
    val kept = ThumbnailResolver.detailUnderlayUrl(sourceThumbnailUrl, first) ?: return urls
    // 打底期显示的是缩略图原文：kept 必须是同一个串 Coil 模型才不变
    if (kept != sourceThumbnailUrl) return urls
    return if (imageBoxArea(kept) >= imageBoxArea(first)) listOf(kept) + urls.drop(1) else urls
}

private fun imageBoxArea(url: String): Long =
    BOX_AREA.find(url)?.let { it.groupValues[1].toLong() * it.groupValues[2].toLong() } ?: Long.MAX_VALUE

private val BOX_AREA = Regex("/c/(\\d+)x(\\d+)")

/**
 * 查看器第 [index] 页的打底图：必须是一张「已经在缓存里」的图，否则开图器要现下载就是黑屏。
 * 页 0 优先垫列表卡那张——它与图区首图打底是同一张，列表页与图区都渲染过，缓存必中；
 * 没有可垫的（深链进来的空缩略图、与首图不同文件）退页表 small；其余页一律 small。
 * 不能垫页表 regular：图区主图还没下载完时它要走网络
 */
internal fun viewerUnderlayUrl(
    listThumbnailUrl: String,
    displayed: List<String>,
    pages: List<SourceWorkPage>,
    index: Int,
): String {
    val page = pages.getOrNull(index) ?: return displayed.getOrNull(index).orEmpty()
    if (index == 0) {
        val shown = displayed.firstOrNull { it.isNotBlank() } ?: page.fullUrl
        ThumbnailResolver.detailUnderlayUrl(listThumbnailUrl, shown)?.let { return it }
    }
    return page.url.ifBlank { displayed.getOrNull(index).orEmpty() }
}

/** 升不升清晰档由各图自己上游的实测说了算：认不出主机或没读数都停在打底档 */
internal fun worthUpgradingInline(pages: List<SourceWorkPage>, controller: ImageRouteController): Boolean =
    pages.isNotEmpty() && pages.all { page ->
        val upstream = page.fullUrl.toHttpUrlOrNull()?.host?.let(ImageUpstream::of)
        upstream != null && controller.worthFullImageInline(upstream)
    }
