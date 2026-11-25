package com.piku.client.source.poipiku.ui.home
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.piku.client.BuildConfig
import com.piku.client.R
import com.piku.client.core.data.GitHubRelease
import com.piku.client.core.data.SyncResult
import com.piku.client.core.data.SyncState
import com.piku.client.core.data.TestConnectionState
import com.piku.client.core.data.ThumbnailResolver
import com.piku.client.core.data.WebDavSyncRepository
import com.piku.client.core.diag.CrashLogStore
import com.piku.client.core.diag.buildDiagnosticsReport
import com.piku.client.core.diag.deviceInfo
import com.piku.client.core.diag.reportStamp
import com.piku.client.core.model.AppLanguage
import com.piku.client.core.model.AuthStatus
import com.piku.client.core.model.ImageRouteMode
import com.piku.client.core.model.PixivBookmarkMirror
import com.piku.client.core.model.ThemeMode
import com.piku.client.core.model.UserProfile
import com.piku.client.core.model.Work
import com.piku.client.core.model.WorkKey
import com.piku.client.core.model.WorkSource
import com.piku.client.core.network.diag.NetworkDiagnosis
import com.piku.client.core.network.diag.NetworkDiagnostics
import com.piku.client.core.network.http.NetworkEnvironmentReader
import com.piku.client.core.source.SourceRegistry
import com.piku.client.core.storage.media.ImageSaver
import com.piku.client.core.storage.prefs.BackgroundStore
import com.piku.client.core.storage.prefs.CatalogSource
import com.piku.client.core.storage.prefs.CatalogSourceCodec
import com.piku.client.core.storage.prefs.SampledImage
import com.piku.client.core.storage.prefs.SettingsRepository
import com.piku.client.core.storage.prefs.newCatalogSourceId
import com.piku.client.core.translation.CatalogRefreshResult
import com.piku.client.core.translation.LlmConnectionTester
import com.piku.client.core.translation.ManualProvider
import com.piku.client.core.translation.ManualProviderRepository
import com.piku.client.core.translation.ModelCatalog
import com.piku.client.core.translation.ModelCatalogRepository
import com.piku.client.core.translation.ModelEntry
import com.piku.client.core.translation.PromptOverrides
import com.piku.client.core.translation.Role
import com.piku.client.core.translation.RoleDefaultIds
import com.piku.client.core.translation.TranslationPrompts
import com.piku.client.core.translation.TranslationRepository
import com.piku.client.core.ui.common.toFeedErrorRes
import com.piku.client.core.ui.drawer.SourceDrawerPlugin
import com.piku.client.core.ui.drawer.SourceDrawerRegistry
import com.piku.client.core.ui.shell.FetchedPage
import com.piku.client.core.ui.shell.FeedKey
import com.piku.client.core.ui.shell.FeedLoader
import com.piku.client.core.ui.shell.FeedSnapshot
import com.piku.client.core.ui.shell.FeedTab
import com.piku.client.core.ui.shell.backfillThumbnail
import com.piku.client.core.ui.shell.sourceId
import com.piku.client.core.usecase.CheckForUpdateUseCase
import com.piku.client.core.usecase.ObserveAdultContentUseCase
import com.piku.client.core.usecase.ObserveAutoCheckEnabledUseCase
import com.piku.client.core.usecase.ObserveBackgroundDimUseCase
import com.piku.client.core.usecase.ObserveCustomBackgroundUseCase
import com.piku.client.core.usecase.ObserveFavoriteIdsUseCase
import com.piku.client.core.usecase.ObserveHistoryRetentionUseCase
import com.piku.client.core.usecase.ObserveHomeSourceUseCase
import com.piku.client.core.usecase.ObserveImageRouteModeUseCase
import com.piku.client.core.usecase.ObserveLanguageUseCase
import com.piku.client.core.usecase.ObserveThemeModeUseCase
import com.piku.client.core.usecase.RestoreAdultContentUseCase
import com.piku.client.core.usecase.SelectTranslateImageModelUseCase
import com.piku.client.core.usecase.SelectTranslateModelUseCase
import com.piku.client.core.usecase.SelectTranslateNovelModelUseCase
import com.piku.client.core.usecase.SetAdultContentUseCase
import com.piku.client.core.usecase.SetAiTranslateEnabledUseCase
import com.piku.client.core.usecase.SetAutoCheckEnabledUseCase
import com.piku.client.core.usecase.SetBackgroundDimUseCase
import com.piku.client.core.usecase.SetCustomBackgroundUseCase
import com.piku.client.core.usecase.SetHistoryRetentionUseCase
import com.piku.client.core.usecase.SetHomeSourceUseCase
import com.piku.client.core.usecase.SetImageRouteModeUseCase
import com.piku.client.core.usecase.SetLanguageUseCase
import com.piku.client.core.usecase.SetThemeModeUseCase
import com.piku.client.core.usecase.ToggleFavoriteUseCase
import com.piku.client.source.poipiku.data.model.PoipikuCategory
import com.piku.client.source.poipiku.data.repository.AuthRepository
import com.piku.client.source.poipiku.data.repository.BlockListRepository
import com.piku.client.source.poipiku.data.repository.ProfileRepository
import com.piku.client.source.poipiku.data.repository.reloadOnSessionChange
import com.piku.client.source.poipiku.data.source.PoipikuContentSource
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private const val DEBUG_FORCE_SOURCE_ONBOARDING = false

/** 检查更新状态机：弹层内结果区据此渲染 */
sealed interface UpdateCheckState {
    data object Idle : UpdateCheckState
    data object Checking : UpdateCheckState
    data object Latest : UpdateCheckState
    data class Available(val release: GitHubRelease) : UpdateCheckState
    data object Failed : UpdateCheckState
}

/** 远程模型列表刷新状态：列表来源弹层的结果区据此渲染 */
sealed interface CatalogRefreshState {
    data object Idle : CatalogRefreshState
    data object Loading : CatalogRefreshState
    data class Success(val modelCount: Int) : CatalogRefreshState

    /** 源可达但版本没变：沿用缓存，不是失败 */
    data object UpToDate : CatalogRefreshState
    data object Failed : CatalogRefreshState
}

/** 同时驻留的 FeedLoader 上限：每个 loader 兼作该 feed 的内存缓存 */
private const val MAX_LOADERS = 12

/**
 * 手动 API 的“测试连接”状态。key 为 provider id；编辑器草稿用
 * [ProviderTestState.DRAFT_TEST_KEY]，避免把未保存的地址写进 provider 列表。
 */
sealed interface ProviderTestState {
    data object Idle : ProviderTestState
    data object Testing : ProviderTestState
    data class Success(val latencyMs: Long) : ProviderTestState

    /** message 为空表示缺 API Key，由 UI 映射成可本地化的提示 */
    data class Failed(val message: String? = null) : ProviderTestState

    companion object {
        const val DRAFT_TEST_KEY = "draft"
    }
}

sealed interface ModelFetchState {
    data object Idle : ModelFetchState
    data object Loading : ModelFetchState
    data class Success(val models: List<String>) : ModelFetchState
    data class Failed(val message: String? = null) : ModelFetchState
}

data class HomeUiState(
    val feedTab: FeedTab = FeedTab.LATEST,
    val category: PoipikuCategory = PoipikuCategory.ALL,
    /** 内容换血计数：tab/分类切换、缓存恢复、重载、洗牌时 +1，UI 据此回顶 */
    val feedEpoch: Int = 0,
    val works: List<Work> = emptyList(),
    val favoriteIds: Set<WorkKey> = emptySet(),
    val adultEnabled: Boolean = false,
    val appLockEnabled: Boolean = false,
    val incognitoEnabled: Boolean = false,
    val imageCacheEnabled: Boolean = true,
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    val imageRouteMode: ImageRouteMode = ImageRouteMode.AUTO,
    val pixivBookmarkMirror: PixivBookmarkMirror = PixivBookmarkMirror.PUBLIC,
    val homeSource: WorkSource = WorkSource.POIPIKU,
    val historyRetentionDays: Int = 0,
    val language: AppLanguage = AppLanguage.SYSTEM,
    val userProfile: UserProfile? = null,
    val userAvatarUrl: String? = null,
    val loggedIn: Boolean = false,
    val loading: Boolean = false,
    val loadingMore: Boolean = false,
    val errorRes: Int? = null,
    val loadMoreErrorRes: Int? = null,
    val endReached: Boolean = false,
    val refreshNotice: Int? = null,
    /** 关注页未登录：不发请求，直接展示登录引导 */
    val needLogin: Boolean = false,
    val autoCheckEnabled: Boolean = true,
    /** 发现的新版本（首页横幅展示），null 表示无 */
    val updateBanner: GitHubRelease? = null,
    /** 检查更新状态（弹层结果区渲染） */
    val updateCheckState: UpdateCheckState = UpdateCheckState.Idle,
    val customBackgroundPath: String? = null,
    val backgroundDim: Float = SettingsRepository.BACKGROUND_DIM_DEFAULT,
    val backgroundErrorRes: Int? = null,
    val backgroundScrimDark: Int? = null,
    val backgroundScrimLight: Int? = null,
    val backgroundOffsetX: Float = 0f,
    val backgroundOffsetY: Float = 0f,
    val backgroundScale: Float = SettingsRepository.BACKGROUND_SCALE_DEFAULT,
    val backgroundBlur: Float = SettingsRepository.BACKGROUND_BLUR_DEFAULT,
    val backgroundHeroFraction: Float = SettingsRepository.BACKGROUND_HERO_DEFAULT,
    val backgroundImgWidth: Int? = null,
    val backgroundImgHeight: Int? = null,
    /** 独立背景层图片路径，null 表示跟随头部图（背景层复用头部图与头部取景） */
    val backdropPath: String? = null,
    val heroOffsetX: Float = 0f,
    val heroOffsetY: Float = 0f,
    val heroScale: Float = SettingsRepository.HERO_SCALE_DEFAULT,
    /** 独立背景图原始宽度（像素），null 表示未分离或未知 */
    val backdropImgWidth: Int? = null,
    /** 独立背景图原始高度（像素），null 表示未分离或未知 */
    val backdropImgHeight: Int? = null,
    // ---------------- AI 翻译 ----------------
    val aiTranslateEnabled: Boolean = false,
    /** 标签是否随正文一起自动翻；关 = 正文翻得快，标签在详情页用「译」按需翻 */
    val autoTranslateTags: Boolean = false,
    val llmBaseUrl: String = SettingsRepository.LLM_BASE_URL_DEFAULT,
    val llmModel: String = SettingsRepository.LLM_MODEL_DEFAULT,
    /** 小说正文专用模型（空串表示跟随文本翻译模型） */
    val llmNovelBaseUrl: String = "",
    val llmNovelModel: String = "",
    /** 图片翻译专用模型，空串走目录默认 */
    val llmImageBaseUrl: String = "",
    val llmImageModel: String = "",
    /** 用户手动填写的 API（密钥不在此结构中） */
    val manualProviders: List<ManualProvider> = emptyList(),
    /** 手动 API 的连通性测试状态，key 为 provider id 或草稿键 */
    val providerTestStates: Map<String, ProviderTestState> = emptyMap(),
    val modelFetchState: ModelFetchState = ModelFetchState.Idle,
    val promptLangKey: String = "zh",
    val builtinTextPrompt: String = "",
    val builtinTextFromCatalog: Boolean = false,
    val builtinNovelPrompt: String = "",
    val builtinNovelFromCatalog: Boolean = false,
    /** 可选模型列表（内置目录 + 手动 API，手动条目标记 isManual） */
    val translateModels: List<ModelEntry> = emptyList(),
    /** 各场景当前生效的默认模型 id，选择器据此高亮"未手动选择的默认项" */
    val roleDefaultIds: RoleDefaultIds = RoleDefaultIds(),
    /** 远程模型目录地址（官方默认或用户自定义，见 SettingsRepository.CATALOG_URL_DEFAULT） */
    val catalogUrl: String = SettingsRepository.CATALOG_URL_DEFAULT,
    /** 自定义加密目录的解密密钥（空串 = 用编译期内置密钥，官方列表即此） */
    val catalogEncKey: String = "",
    /** 已保存的自定义目录源（官方默认不入库，UI 固定首行渲染） */
    val catalogSources: List<CatalogSource> = emptyList(),
    /** 列表来源弹层的刷新结果状态 */
    val catalogRefreshState: CatalogRefreshState = CatalogRefreshState.Idle,
    /** 当前生效目录声明的来源标识（目录里的 sourceId），标明"这是谁的列表"；空串=没声明 */
    val catalogSourceId: String = "",
    // ---------------- WebDAV 同步 ----------------
    val webDavEnabled: Boolean = false,
    val webDavUrl: String = "",
    val webDavUsername: String = "",
    val webDavPassword: String = "",
    val lastSyncAt: Long = 0L,
    val syncState: SyncState = SyncState.IDLE,
    val syncResult: SyncResult? = null,
    val testConnectionState: TestConnectionState = TestConnectionState.IDLE,
) {
    /** 当前是否为自定义目录地址：入口行副文案与二级弹层据此区分展示 */
    val catalogIsCustom: Boolean
        get() = catalogUrl != SettingsRepository.CATALOG_URL_DEFAULT
}

@HiltViewModel
class HomeViewModel @Inject constructor(
    /** 内容源注册表：取页与流声明都经它，首页外壳不认识具体源 */
    private val sourceRegistry: SourceRegistry,
    private val observeFavoriteIdsUseCase: ObserveFavoriteIdsUseCase,
    private val toggleFavoriteUseCase: ToggleFavoriteUseCase,
    private val observeAdultContentUseCase: ObserveAdultContentUseCase,
    private val restoreAdultContentUseCase: RestoreAdultContentUseCase,
    private val setAdultContentUseCase: SetAdultContentUseCase,
    private val observeThemeModeUseCase: ObserveThemeModeUseCase,
    private val setThemeModeUseCase: SetThemeModeUseCase,
    private val observeImageRouteModeUseCase: ObserveImageRouteModeUseCase,
    private val setImageRouteModeUseCase: SetImageRouteModeUseCase,
    private val observeHomeSourceUseCase: ObserveHomeSourceUseCase,
    private val setHomeSourceUseCase: SetHomeSourceUseCase,
    private val observeHistoryRetentionUseCase: ObserveHistoryRetentionUseCase,
    private val setHistoryRetentionUseCase: SetHistoryRetentionUseCase,
    private val observeLanguageUseCase: ObserveLanguageUseCase,
    private val setLanguageUseCase: SetLanguageUseCase,
    private val checkForUpdateUseCase: CheckForUpdateUseCase,
    private val observeAutoCheckEnabledUseCase: ObserveAutoCheckEnabledUseCase,
    private val setAutoCheckEnabledUseCase: SetAutoCheckEnabledUseCase,
    private val observeCustomBackgroundUseCase: ObserveCustomBackgroundUseCase,
    private val setCustomBackgroundUseCase: SetCustomBackgroundUseCase,
    private val observeBackgroundDimUseCase: ObserveBackgroundDimUseCase,
    private val setBackgroundDimUseCase: SetBackgroundDimUseCase,
    private val settingsRepository: SettingsRepository,
    private val backgroundStore: BackgroundStore,
    private val modelCatalogRepository: ModelCatalogRepository,
    private val manualProviderRepository: ManualProviderRepository,
    private val llmConnectionTester: LlmConnectionTester,
    private val translationRepository: TranslationRepository,
    private val selectTranslateModelUseCase: SelectTranslateModelUseCase,
    private val selectTranslateNovelModelUseCase: SelectTranslateNovelModelUseCase,
    private val selectTranslateImageModelUseCase: SelectTranslateImageModelUseCase,
    private val setAiTranslateEnabledUseCase: SetAiTranslateEnabledUseCase,
    private val authRepository: AuthRepository,
    private val profileRepository: ProfileRepository,
    private val thumbnailResolver: ThumbnailResolver,
    private val webDavSyncRepository: WebDavSyncRepository,
    private val imageSaver: ImageSaver,
    private val blockListRepository: BlockListRepository,
    private val networkDiagnostics: NetworkDiagnostics,
    private val networkDiagnosis: NetworkDiagnosis,
    private val environmentReader: NetworkEnvironmentReader,
    private val crashLogStore: CrashLogStore,
    /** 抽屉插件注册表：外壳按当前源取插件交给抽屉渲染，宿主不解释插件条目 */
    private val drawerPlugins: SourceDrawerRegistry,
) : ViewModel() {

    /** 诊断弹窗的内容与忙碌状态（忙碌只管网络段：异常段是本地文件直读） */
    data class DiagnosticsReportState(val text: String = "", val loading: Boolean = false)

    /** 当前源的抽屉插件；查不到 = 该源没有独有功能 */
    fun drawerPlugin(source: WorkSource): SourceDrawerPlugin? = drawerPlugins.byIdOrNull(source)

    private val _uiState = MutableStateFlow(HomeUiState())
    val uiState: StateFlow<HomeUiState> = _uiState.asStateFlow()

    /**
     * 各 tab/分类的自治加载器（兼内存缓存）：LRU 限容，逐出非当前项并停其后台任务。
     * 切换 tab 只换渲染的 loader，不取消在途请求——刷新后台飞完自动落位。
     */
    private val loaders = object : LinkedHashMap<FeedKey, FeedLoader<FeedKey, Work>>(16, 0.75f, true) {
        override fun removeEldestEntry(
            eldest: MutableMap.MutableEntry<FeedKey, FeedLoader<FeedKey, Work>>,
        ): Boolean {
            if (size <= MAX_LOADERS || eldest.key == currentKey) return false
            eldest.value.dispose()
            return true
        }
    }
    private var currentKey: FeedKey? = null
    private var currentCollectJob: Job? = null

    init {
        viewModelScope.launch {
            observeFavoriteIdsUseCase().collect { ids ->
                _uiState.update { it.copy(favoriteIds = ids) }
            }
        }
        viewModelScope.launch {
            restoreAdultContentUseCase()
            observeAdultContentUseCase().collect { enabled ->
                _uiState.update { it.copy(adultEnabled = enabled) }
            }
        }
        viewModelScope.launch {
            observeThemeModeUseCase().collect { mode ->
                _uiState.update { it.copy(themeMode = mode) }
            }
        }
        viewModelScope.launch {
            observeImageRouteModeUseCase().collect { mode ->
                _uiState.update { it.copy(imageRouteMode = mode) }
            }
        }
        viewModelScope.launch {
            settingsRepository.pixivBookmarkMirror.collect { mode ->
                _uiState.update { it.copy(pixivBookmarkMirror = mode) }
            }
        }
        viewModelScope.launch {
            settingsRepository.appLockEnabled.collect { enabled ->
                _uiState.update { it.copy(appLockEnabled = enabled) }
            }
        }
        viewModelScope.launch {
            settingsRepository.incognitoEnabled.collect { enabled ->
                _uiState.update { it.copy(incognitoEnabled = enabled) }
            }
        }
        viewModelScope.launch {
            settingsRepository.imageCacheEnabled.collect { enabled ->
                _uiState.update { it.copy(imageCacheEnabled = enabled) }
            }
        }
        viewModelScope.launch {
            observeHomeSourceUseCase().collect { source ->
                _uiState.update { it.copy(homeSource = source) }
            }
        }
        viewModelScope.launch {
            observeHistoryRetentionUseCase().collect { days ->
                _uiState.update { it.copy(historyRetentionDays = days) }
            }
        }
        viewModelScope.launch {
            observeLanguageUseCase().collect { language ->
                _uiState.update { it.copy(language = language) }
                refreshPromptState()
            }
        }
        viewModelScope.launch {
            // 每次启动自动检查一次；手动打开开关时也会触发一次
            observeAutoCheckEnabledUseCase().collect { enabled ->
                _uiState.update { it.copy(autoCheckEnabled = enabled) }
                if (enabled && _uiState.value.updateBanner == null) checkForUpdate(silent = true)
            }
        }
        viewModelScope.launch {
            observeCustomBackgroundUseCase().collect { path ->
                _uiState.update { it.copy(customBackgroundPath = path) }
            }
        }
        viewModelScope.launch {
            observeBackgroundDimUseCase().collect { dim ->
                _uiState.update { it.copy(backgroundDim = dim) }
            }
        }
        viewModelScope.launch {
            settingsRepository.backgroundScrimDark.collect { scrim ->
                _uiState.update { it.copy(backgroundScrimDark = scrim) }
            }
        }
        viewModelScope.launch {
            settingsRepository.backgroundScrimLight.collect { scrim ->
                _uiState.update { it.copy(backgroundScrimLight = scrim) }
            }
        }
        viewModelScope.launch {
            settingsRepository.backgroundOffsetX.collect { offset ->
                _uiState.update { it.copy(backgroundOffsetX = offset) }
            }
        }
        viewModelScope.launch {
            settingsRepository.backgroundOffsetY.collect { offset ->
                _uiState.update { it.copy(backgroundOffsetY = offset) }
            }
        }
        viewModelScope.launch {
            settingsRepository.backgroundScale.collect { scale ->
                _uiState.update { it.copy(backgroundScale = scale) }
            }
        }
        viewModelScope.launch {
            settingsRepository.backgroundBlur.collect { blur ->
                _uiState.update { it.copy(backgroundBlur = blur) }
            }
        }
        viewModelScope.launch {
            settingsRepository.backgroundHeroFraction.collect { fraction ->
                _uiState.update { it.copy(backgroundHeroFraction = fraction) }
            }
        }
        viewModelScope.launch {
            settingsRepository.backgroundImgWidth.collect { width ->
                _uiState.update { it.copy(backgroundImgWidth = width) }
            }
        }
        viewModelScope.launch {
            settingsRepository.backgroundImgHeight.collect { height ->
                _uiState.update { it.copy(backgroundImgHeight = height) }
            }
        }
        viewModelScope.launch {
            settingsRepository.backdropPath.collect { path ->
                _uiState.update { it.copy(backdropPath = path) }
            }
        }
        viewModelScope.launch {
            settingsRepository.heroOffsetX.collect { offset ->
                _uiState.update { it.copy(heroOffsetX = offset) }
            }
        }
        viewModelScope.launch {
            settingsRepository.heroOffsetY.collect { offset ->
                _uiState.update { it.copy(heroOffsetY = offset) }
            }
        }
        viewModelScope.launch {
            settingsRepository.heroScale.collect { scale ->
                _uiState.update { it.copy(heroScale = scale) }
            }
        }
        viewModelScope.launch {
            settingsRepository.backdropImgWidth.collect { width ->
                _uiState.update { it.copy(backdropImgWidth = width) }
            }
        }
        viewModelScope.launch {
            settingsRepository.backdropImgHeight.collect { height ->
                _uiState.update { it.copy(backdropImgHeight = height) }
            }
        }
        viewModelScope.launch {
            settingsRepository.aiTranslateEnabled.collect { enabled ->
                _uiState.update { it.copy(aiTranslateEnabled = enabled) }
            }
        }
        viewModelScope.launch {
            settingsRepository.autoTranslateTags.collect { enabled ->
                _uiState.update { it.copy(autoTranslateTags = enabled) }
            }
        }
        viewModelScope.launch {
            settingsRepository.llmBaseUrl.collect { url ->
                _uiState.update { it.copy(llmBaseUrl = url) }
            }
        }
        viewModelScope.launch {
            settingsRepository.llmModel.collect { model ->
                _uiState.update { it.copy(llmModel = model) }
            }
        }
        viewModelScope.launch {
            settingsRepository.llmNovelBaseUrl.collect { url ->
                _uiState.update { it.copy(llmNovelBaseUrl = url) }
            }
        }
        viewModelScope.launch {
            settingsRepository.llmNovelModel.collect { model ->
                _uiState.update { it.copy(llmNovelModel = model) }
            }
        }
        viewModelScope.launch {
            settingsRepository.llmImageBaseUrl.collect { url ->
                _uiState.update { it.copy(llmImageBaseUrl = url) }
            }
        }
        viewModelScope.launch {
            settingsRepository.llmImageModel.collect { model ->
                _uiState.update { it.copy(llmImageModel = model) }
            }
        }
        viewModelScope.launch {
            manualProviderRepository.providers.collect { providers ->
                _uiState.update { it.copy(manualProviders = providers) }
            }
        }
        viewModelScope.launch {
            modelCatalogRepository.catalogDefaults.collect { refreshPromptState() }
        }
        viewModelScope.launch {
            modelCatalogRepository.models.collect { models ->
                _uiState.update { it.copy(translateModels = models) }
                // 失效选中值清空，回退到角色默认
                val textOk = _uiState.value.llmModel.isBlank() ||
                    ModelCatalog.resolveStoredSelection(_uiState.value.llmModel, models, Role.TEXT) != null
                if (!textOk) settingsRepository.setLlmModel("")
                val novelOk = _uiState.value.llmNovelModel.isBlank() ||
                    ModelCatalog.resolveStoredSelection(_uiState.value.llmNovelModel, models, Role.NOVEL) != null
                if (!novelOk) settingsRepository.setLlmNovelModel("")
                val imageOk = _uiState.value.llmImageModel.isBlank() ||
                    ModelCatalog.resolveStoredSelection(_uiState.value.llmImageModel, models, Role.IMAGE) != null
                if (!imageOk) settingsRepository.setLlmImageModel("")
            }
        }
        viewModelScope.launch {
            translationRepository.roleDefaultIds.collect { ids ->
                _uiState.update { it.copy(roleDefaultIds = ids) }
            }
        }
        viewModelScope.launch {
            settingsRepository.catalogRemoteUrl.collect { url ->
                _uiState.update { it.copy(catalogUrl = url) }
            }
        }
        viewModelScope.launch {
            settingsRepository.catalogEncKey.collect { key ->
                _uiState.update { it.copy(catalogEncKey = key) }
            }
        }
        viewModelScope.launch {
            settingsRepository.catalogSources.collect { sources ->
                _uiState.update { it.copy(catalogSources = sources) }
            }
        }
        viewModelScope.launch {
            modelCatalogRepository.sourceId.collect { id ->
                _uiState.update { it.copy(catalogSourceId = id) }
            }
        }
        // 登录、登出、自动重登成功都算会话变化：统一在这里重载
        viewModelScope.reloadOnSessionChange(authRepository.sessionVersion) {
            android.util.Log.d("PikuDiag", "session changed, reloading feed")
            reloadAllFeeds()
        }
        viewModelScope.launch {
            // 屏蔽名单变化（如详情页/用户主页屏蔽后返回）：loader 快照不会重新请求，
            // 必须用最新名单重放一次当前快照，被屏蔽作者的作品才会立即消失。
            // drop(1)：跳过订阅时的初始值，避免与首屏加载竞争。
            blockListRepository.blockedIds.drop(1).collect {
                android.util.Log.d("PikuDiag", "blocklist changed, re-filter feed")
                currentLoader()?.let { loader -> applySnapshot(loader.state.value) }
            }
        }
        viewModelScope.launch {
            // 只替换缩略图字段：事件里的 work 可能是详情页传入的瘦对象（title 等为空），
            // 整体替换会把卡片标题/作者等字段清空（历史 bug：密码作品解锁后回退，标题消失）
            thumbnailResolver.thumbUpdated.collect { updated ->
                // 与 loader 同一判定（见 ThumbnailResolver.needsThumbnailBackfill）：只有占位图/
                // 空图卡片接受回填。深链/正文链接进来的详情页拿不到列表缩略图，兜底在这里
                fun isBackfillTarget(work: Work): Boolean =
                    work.id == updated.id &&
                        work.thumbnailUrl != updated.thumbnailUrl &&
                        ThumbnailResolver.needsThumbnailBackfill(work.thumbnailUrl)
                _uiState.update { s ->
                    if (s.works.none(::isBackfillTarget)) {
                        s
                    } else {
                        s.copy(works = s.works.map {
                            if (isBackfillTarget(it)) {
                                it.copy(thumbnailUrl = updated.thumbnailUrl)
                            } else {
                                it
                            }
                        })
                    }
                }
                // 所有 loader 的快照同步替换缩略图（loader 即缓存，无需另套同步逻辑）
                for (loader in loaders.values.toList()) {
                    loader.backfillThumbnail(updated.id, updated.thumbnailUrl)
                }
            }
        }
        viewModelScope.launch {
            authRepository.authStatus.collect { status ->
                android.util.Log.d("PikuDiag", "authStatus=$status")
                val loggedIn = status == AuthStatus.LOGGED_IN
                _uiState.update {
                    it.copy(
                        loggedIn = loggedIn,
                        userAvatarUrl = if (loggedIn) {
                            profileRepository.userProfile.value?.avatarUrl
                        } else null,
                    )
                }
            }
        }
        viewModelScope.launch {
            profileRepository.userProfile.collect { profile ->
                android.util.Log.d("PikuDiag", "userProfile=$profile")
                _uiState.update {
                    it.copy(userProfile = profile, userAvatarUrl = profile?.avatarUrl)
                }
            }
        }
        // WebDAV 同步状态
        viewModelScope.launch {
            settingsRepository.webDavEnabled.collect { enabled ->
                _uiState.update { it.copy(webDavEnabled = enabled) }
            }
        }
        viewModelScope.launch {
            settingsRepository.webDavUrl.collect { url ->
                _uiState.update { it.copy(webDavUrl = url) }
            }
        }
        viewModelScope.launch {
            settingsRepository.webDavUsername.collect { username ->
                _uiState.update { it.copy(webDavUsername = username) }
            }
        }
        viewModelScope.launch {
            settingsRepository.webDavPassword.collect { password ->
                _uiState.update { it.copy(webDavPassword = password) }
            }
        }
        viewModelScope.launch {
            settingsRepository.lastSyncAt.collect { at ->
                _uiState.update { it.copy(lastSyncAt = at) }
            }
        }
        viewModelScope.launch {
            settingsRepository.lastSyncResult.collect { result ->
                _uiState.update { it.copy(syncResult = result) }
            }
        }
        viewModelScope.launch {
            webDavSyncRepository.syncState.collect { state ->
                _uiState.update { it.copy(syncState = state) }
            }
        }
        viewModelScope.launch {
            webDavSyncRepository.testConnectionState.collect { state ->
                _uiState.update { it.copy(testConnectionState = state) }
            }
        }
        select(FeedKey(FeedTab.LATEST, PoipikuCategory.ALL))
    }

    fun selectFeedTab(tab: FeedTab) {
        val key = resolveKey(targetTab = tab, targetCategory = null)
        if (key == currentKey) return
        select(key)
    }

    fun selectCategory(category: PoipikuCategory) {
        if (category == _uiState.value.category) return
        select(resolveKey(targetTab = null, targetCategory = category))
    }

    /** 解析目标 FeedKey：未显式指定时沿用当前值；非 LATEST tab 分类强制回 ALL */
    private fun resolveKey(
        targetTab: FeedTab?,
        targetCategory: PoipikuCategory?,
    ): FeedKey {
        val cur = _uiState.value
        val tab = targetTab ?: cur.feedTab
        val category = when {
            targetCategory != null -> targetCategory
            tab == FeedTab.LATEST -> cur.category
            else -> PoipikuCategory.ALL
        }
        return FeedKey(tab, category)
    }

    /** 切换当前渲染的 loader：同步合并一次快照（零帧延迟），再持续收集后续更新 */
    private fun select(key: FeedKey) {
        currentKey = key
        val loader = obtainLoader(key)
        currentCollectJob?.cancel()
        // 提示条是一次性事件，不跨切换存活（历史 bug：随快照持久化导致每次切回都复现）
        loader.clearNotice()
        applySnapshot(loader.state.value)
        _uiState.update { it.copy(feedEpoch = it.feedEpoch + 1) }
        currentCollectJob = viewModelScope.launch {
            // 守卫：已派发的旧回调可能在切换后才执行，只允许渲染订阅时的这份 feed
            loader.state.collect { if (currentKey == key) applySnapshot(it) }
        }
    }

    private fun obtainLoader(key: FeedKey): FeedLoader<FeedKey, Work> =
        loaders.getOrPut(key) { createLoader(key) }

    private val _diagnosticsReport = MutableStateFlow(DiagnosticsReportState())
    val diagnosticsReport: StateFlow<DiagnosticsReportState> = _diagnosticsReport.asStateFlow()

    /**
     * 生成诊断报告＝异常记录 + 网络两段。[live] 会强制重新解析并对候选逐个做 TCP/TLS
     * 探测，有真实网络开销，所以跑在 IO 上、由用户点「重新诊断」触发；打开弹窗时只出静态快照。
     */
    fun refreshDiagnosticsReport(live: Boolean) {
        _diagnosticsReport.value = _diagnosticsReport.value.copy(loading = true)
        viewModelScope.launch {
            val report = withContext(Dispatchers.IO) {
                runCatching {
                    buildDiagnosticsReport(
                        device = deviceInfo(displayVersionName()),
                        stamp = reportStamp(System.currentTimeMillis()),
                        crashSection = crashLogStore.sectionText(),
                        networkSection = networkDiagnosis.report(environmentReader.read(), live),
                    )
                }.getOrElse { error ->
                    "诊断生成失败：${error.javaClass.simpleName}: ${error.message}"
                }
            }
            _diagnosticsReport.value = DiagnosticsReportState(text = report, loading = false)
        }
    }

    /** 清空记录：异常记录与网络事件缓冲一起清，随后重出报告（不重新探测） */
    fun clearDiagnosticsRecords() {
        crashLogStore.clear()
        networkDiagnostics.clear()
        refreshDiagnosticsReport(live = false)
    }

    private fun createLoader(key: FeedKey): FeedLoader<FeedKey, Work> {
        val loader = FeedLoader(
            key = key,
            feed = sourceRegistry.byId(WorkSource.POIPIKU).feed(key.tab.sourceId),
            scope = viewModelScope,
            fetchPage = { page -> fetchPageFor(key, page) },
            isLoggedIn = authRepository::isLoggedIn,
            idOf = { it.id },
        )
        // 新建即加载首屏（等价旧版“缓存未命中走网络”路径）
        loader.refresh(countNotice = false)
        return loader
    }

    private suspend fun fetchPageFor(key: FeedKey, page: Int): Result<FetchedPage<Work>> =
        sourceRegistry.byId(WorkSource.POIPIKU)
            .page(
                feedId = key.tab.sourceId,
                facets = mapOf(PoipikuContentSource.FACET_CATEGORY to key.category.cd.toString()),
                page = page,
            )
            .map { result -> FetchedPage(items = result.items, hasNext = result.hasNext) }

    /**
     * 把当前 loader 的快照合并进对外 UI 状态（错误在此处映射成文案资源）。
     *
     * 已屏蔽作者在此处过滤而非 fetch 处：loader 快照是内存缓存，从详情页屏蔽后返回时
     * 不会重新请求，只有渲染这一层能保证被屏蔽作品立即消失（同时覆盖所有分页与来源）。
     */
    private fun applySnapshot(snap: FeedSnapshot<Work>) {
        val key = currentKey ?: return
        val blocked = blockListRepository.blockedIds.value
        _uiState.update {
            it.copy(
                feedTab = key.tab,
                category = key.category,
                works = if (blocked.isEmpty()) snap.items else snap.items.filterNot { w -> w.authorId in blocked },
                loading = snap.loading,
                loadingMore = snap.loadingMore,
                endReached = snap.endReached,
                errorRes = snap.error?.toFeedErrorRes(),
                loadMoreErrorRes = snap.loadMoreError?.toFeedErrorRes(),
                needLogin = snap.needLogin,
                refreshNotice = snap.refreshNotice,
            )
        }
    }

    fun retry() {
        val loader = currentLoader() ?: return
        android.util.Log.d("PikuDiag", "retry tab=${loader.key.tab}")
        // 下拉刷新：按当前首条 id 计算新增提示；刷新归属 loader 本身，
        // 切走不取消，回来数据已就位
        loader.refresh(countNotice = true)
    }

    fun dismissRefreshNotice() {
        currentLoader()?.clearNotice()
    }

    fun loadMore() {
        currentLoader()?.loadMore()
    }

    fun retryLoadMore() {
        currentLoader()?.retryLoadMore()
    }

    fun shuffleRandom() {
        if (_uiState.value.feedTab != FeedTab.RANDOM) return
        // 随机流重新洗牌：loader 复用（切走再回仍保留上次内容），仅显式洗牌才重拉
        _uiState.update { it.copy(feedEpoch = it.feedEpoch + 1) }
        currentLoader()?.refresh(countNotice = false)
    }

    fun toggleFavorite(work: Work) {
        viewModelScope.launch { toggleFavoriteUseCase(work) }
    }

    suspend fun saveAvatar(url: String?): Boolean {
        if (url.isNullOrBlank()) return false
        return runCatching { imageSaver.save(url, "Piku_avatar") }.isSuccess
    }

    /** 已登录但资料缺失（如启动时离线）时，打开抽屉触发重试 */
    fun retryUserProfile() {
        if (_uiState.value.loggedIn && _uiState.value.userProfile == null) {
            viewModelScope.launch { profileRepository.refresh() }
        }
    }

    fun toggleAdultContent() {
        val target = !_uiState.value.adultEnabled
        val old = _uiState.value.adultEnabled
        viewModelScope.launch {
            val changed = setAdultContentUseCase(target)
            if (changed && old != target) reloadAllFeeds()
        }
    }

    fun toggleAppLock() {
        settingsRepository.setAppLockEnabled(!_uiState.value.appLockEnabled)
    }

    fun toggleIncognito() {
        settingsRepository.setIncognitoEnabled(!_uiState.value.incognitoEnabled)
    }

    fun toggleImageCache() {
        settingsRepository.setImageCacheEnabled(!_uiState.value.imageCacheEnabled)
    }

    fun setThemeMode(mode: ThemeMode) {
        viewModelScope.launch { setThemeModeUseCase(mode) }
    }

    fun setImageRouteMode(mode: ImageRouteMode) {
        viewModelScope.launch { setImageRouteModeUseCase(mode) }
    }

    fun setPixivBookmarkMirror(mode: PixivBookmarkMirror) {
        settingsRepository.setPixivBookmarkMirror(mode)
    }

    fun setHomeSource(value: WorkSource) {
        viewModelScope.launch { setHomeSourceUseCase(value) }
    }

    val needsSourceOnboarding: Boolean
        get() = (BuildConfig.DEBUG && DEBUG_FORCE_SOURCE_ONBOARDING) ||
            !settingsRepository.sourceOnboardingDone.value

    fun markSourceOnboardingDone() {
        if (BuildConfig.DEBUG && DEBUG_FORCE_SOURCE_ONBOARDING) return
        settingsRepository.setSourceOnboardingDone()
    }

    /** 换源控件的可选项，按 WorkSource 声明序稳定输出 */
    val sourceOptions: List<WorkSource> get() = sourceRegistry.all.sortedBy { it.id.ordinal }.map { it.id }

    fun homeSourceLabelRes(id: WorkSource): Int = sourceRegistry.byId(id).labelRes

    fun setCustomBackground(uri: android.net.Uri) {
        viewModelScope.launch {
            // 先清掉上一次的失败提示，避免旧错误残留让人误判"这次也没生效"
            _uiState.update { it.copy(backgroundErrorRes = null) }
            val ok = setCustomBackgroundUseCase(uri)
            if (!ok) {
                _uiState.update { it.copy(backgroundErrorRes = R.string.background_read_failed) }
            }
        }
    }

    fun clearCustomBackground() {
        viewModelScope.launch { setCustomBackgroundUseCase.clear() }
    }

    fun setBackgroundDim(value: Float, persist: Boolean = false) {
        setBackgroundDimUseCase(value, persist)
    }

    fun setBackgroundScale(value: Float, persist: Boolean = false) {
        settingsRepository.setBackgroundScale(value, persist)
    }

    fun setBackgroundBlur(value: Float, persist: Boolean = false) {
        settingsRepository.setBackgroundBlur(value, persist)
    }

    fun setBackgroundHeroFraction(value: Float, persist: Boolean = false) {
        settingsRepository.setBackgroundHeroFraction(value, persist)
    }

    fun setBackgroundOffset(x: Float, y: Float, persist: Boolean = false) {
        settingsRepository.setBackgroundOffset(x, y, persist)
    }

    fun setHeroScale(value: Float, persist: Boolean = false) {
        settingsRepository.setHeroScale(value, persist)
    }

    fun setHeroOffset(x: Float, y: Float, persist: Boolean = false) {
        settingsRepository.setHeroOffset(x, y, persist)
    }

    fun persistHeroOffset() {
        settingsRepository.persistHeroOffset()
    }

    /** 保存相册图片为独立背景层；失败时置错误提示（弹层内展示） */
    fun setCustomBackdrop(uri: android.net.Uri) {
        viewModelScope.launch {
            _uiState.update { it.copy(backgroundErrorRes = null) }
            val ok = setCustomBackgroundUseCase.saveBackdrop(uri)
            if (!ok) {
                _uiState.update { it.copy(backgroundErrorRes = R.string.background_read_failed) }
            }
        }
    }

    /** 清除独立背景层，回到跟随头部模式（无缝过渡） */
    fun restoreFollowBackground() {
        viewModelScope.launch { setCustomBackgroundUseCase.clearBackdrop() }
    }

    fun consumeBackgroundError() {
        _uiState.update { it.copy(backgroundErrorRes = null) }
    }

    /**
     * 读背景图的小图（128px 缩略图，按路径缓存）：标签行判深浅底用。
     * 取样区域由 UI 层按当前取景反算（见 [tabBandSample]），这里只负责取像素。
     */
    suspend fun sampleBackgroundImage(path: String): SampledImage? = backgroundStore.sampleOf(path)

    fun setHistoryRetentionDays(days: Int) {
        viewModelScope.launch { setHistoryRetentionUseCase(days) }
    }

    fun setLanguage(language: AppLanguage) {
        setLanguageUseCase(language)
    }

    // ---------------- AI 翻译设置 ----------------

    fun setAiTranslateEnabled(enabled: Boolean) {
        setAiTranslateEnabledUseCase(enabled)
    }

    /** 标签是否随正文一起自动翻；关 = 正文翻得快，标签在详情页用「译」按需翻 */
    fun setAutoTranslateTags(enabled: Boolean) {
        settingsRepository.setAutoTranslateTags(enabled)
    }

    fun selectTranslateModel(entry: ModelEntry) {
        selectTranslateModelUseCase(entry)
    }

    /** 小说正文模型：传 null 表示清空显式选择，回落到目录的小说默认 */
    fun selectTranslateNovelModel(entry: ModelEntry?) {
        selectTranslateNovelModelUseCase(entry)
    }

    /** 图片翻译模型，null 走目录默认 */
    fun selectTranslateImageModel(entry: ModelEntry?) {
        selectTranslateImageModelUseCase(entry)
    }

    /** 统一的角色选择入口：内置目录和手动 API 走同一套 use case。 */
    fun selectLlmEntry(role: String, entry: ModelEntry) {
        if (role !in entry.roles) return
        when (role) {
            Role.TEXT -> selectTranslateModel(entry)
            Role.NOVEL -> selectTranslateNovelModel(entry)
            Role.IMAGE -> selectTranslateImageModel(entry)
        }
    }

    /** 清空显式选择，回到目录默认。 */
    fun clearLlmSelection(role: String) {
        when (role) {
            Role.TEXT -> settingsRepository.setLlmModel("")
            Role.NOVEL -> selectTranslateNovelModel(null)
            Role.IMAGE -> selectTranslateImageModel(null)
        }
    }

    /** 手动 API 卡片上的角色 chip：按角色绑定该 provider。 */
    fun bindManualProvider(role: String, providerId: String) {
        val provider = manualProviderRepository.find(providerId) ?: return
        if (role !in provider.roles) return
        selectLlmEntry(role, provider.toModelEntry(manualProviderRepository.apiKey(providerId)))
    }

    /**
     * 保存手动 API。新建时仅在角色仍跟随目录默认时绑定，不覆盖用户显式选过的模型；
     * 编辑时保持已有绑定，因为选中值存的是 provider id，模型名/地址变化会自动跟随。
     */
    fun saveManualProvider(provider: ManualProvider, newKey: String?, clearKey: Boolean) {
        val isNew = provider.id.isBlank()
        val saved = manualProviderRepository.upsert(
            provider = provider,
            newKey = when {
                clearKey -> ""
                !newKey.isNullOrBlank() -> newKey
                else -> null
            },
        )
        modelCatalogRepository.reloadManualModels()
        if (isNew) {
            val current = _uiState.value
            saved.roles.forEach { role ->
                val followingDefault = when (role) {
                    Role.TEXT -> current.llmModel.isBlank()
                    Role.NOVEL -> current.llmNovelModel.isBlank()
                    Role.IMAGE -> current.llmImageModel.isBlank()
                    else -> false
                }
                if (followingDefault) bindManualProvider(role, saved.id)
            }
        }
        _uiState.update {
            it.copy(
                providerTestStates = it.providerTestStates -
                    saved.id - ProviderTestState.DRAFT_TEST_KEY,
                modelFetchState = ModelFetchState.Idle,
            )
        }
    }

    fun deleteManualProvider(providerId: String) {
        manualProviderRepository.delete(providerId)
        modelCatalogRepository.reloadManualModels()
        _uiState.update {
            it.copy(
                providerTestStates = it.providerTestStates -
                    providerId - ProviderTestState.DRAFT_TEST_KEY,
                modelFetchState = ModelFetchState.Idle,
            )
        }
    }

    fun testManualProvider(providerId: String) {
        val provider = manualProviderRepository.find(providerId) ?: return
        startProviderTest(providerId, provider, manualProviderRepository.apiKey(providerId))
    }

    /** 编辑器“测试连接”：provider 可能尚未保存，key 取输入框或已保存值。 */
    fun testDraftProvider(provider: ManualProvider, key: String?) {
        startProviderTest(ProviderTestState.DRAFT_TEST_KEY, provider, draftApiKey(provider, key))
    }

    fun fetchDraftModels(provider: ManualProvider, key: String?) {
        if (_uiState.value.modelFetchState == ModelFetchState.Loading) return
        viewModelScope.launch {
            _uiState.update { it.copy(modelFetchState = ModelFetchState.Loading) }
            val result = llmConnectionTester.listModels(provider, draftApiKey(provider, key))
            _uiState.update {
                it.copy(
                    modelFetchState = result.fold(
                        onSuccess = { models -> ModelFetchState.Success(models) },
                        onFailure = { e ->
                            ModelFetchState.Failed(
                                e.message?.takeIf {
                                    it.isNotBlank() && it != LlmConnectionTester.MISSING_KEY
                                },
                            )
                        },
                    ),
                )
            }
        }
    }

    fun clearDraftModelFetch() {
        _uiState.update { it.copy(modelFetchState = ModelFetchState.Idle) }
    }

    private fun draftApiKey(provider: ManualProvider, key: String?): String? =
        key?.takeIf { it.isNotBlank() }
            ?: provider.id.takeIf { it.isNotBlank() }?.let(manualProviderRepository::apiKey)

    fun clearDraftProviderTest() {
        _uiState.update {
            it.copy(providerTestStates = it.providerTestStates - ProviderTestState.DRAFT_TEST_KEY)
        }
    }

    private fun refreshPromptState() {
        val langKey = PromptOverrides.langKey(_uiState.value.language)
        val target = PromptOverrides.targetLang(langKey)
        val prompts = modelCatalogRepository.catalogDefaults.value?.prompts
        val catalogSingle = prompts?.single?.get(langKey).orEmpty()
        val catalogNovel = prompts?.novel?.get(langKey).orEmpty()
        _uiState.update {
            it.copy(
                promptLangKey = langKey,
                builtinTextPrompt = catalogSingle.ifBlank {
                    TranslationPrompts.singleSystemPrompt(target)
                },
                builtinTextFromCatalog = catalogSingle.isNotBlank(),
                builtinNovelPrompt = catalogNovel.ifBlank {
                    TranslationPrompts.novelSystemPrompt(target)
                },
                builtinNovelFromCatalog = catalogNovel.isNotBlank(),
            )
        }
    }

    private val providerTestJobs = mutableMapOf<String, Job>()

    fun cancelProviderTest(testKey: String) {
        providerTestJobs.remove(testKey)?.cancel()
        _uiState.update {
            it.copy(providerTestStates = it.providerTestStates - testKey)
        }
    }

    private fun startProviderTest(testKey: String, provider: ManualProvider, apiKey: String?) {
        providerTestJobs.remove(testKey)?.cancel()
        providerTestJobs[testKey] = viewModelScope.launch {
            _uiState.update {
                it.copy(providerTestStates = it.providerTestStates + (testKey to ProviderTestState.Testing))
            }
            val result = llmConnectionTester.test(provider, apiKey)
            val state = result.fold(
                onSuccess = { ProviderTestState.Success(it) },
                onFailure = { e ->
                    ProviderTestState.Failed(
                        e.message?.takeIf { it.isNotBlank() && it != LlmConnectionTester.MISSING_KEY },
                    )
                },
            )
            _uiState.update {
                it.copy(providerTestStates = it.providerTestStates + (testKey to state))
            }
            providerTestJobs.remove(testKey)
        }
    }

    /**
     * 保存远程目录地址与解密密钥并立即刷新（地址空白 = 恢复官方默认，密钥空白 = 用内置解密）。
     * 第三方加密目录需成对填入作者分发的地址 + 密钥；明文 JSON 只填地址即可。
     * 拉取成功后 models StateFlow 整体替换，两个模型选择器自动跟随。
     */
    fun saveCatalog(url: String, encKey: String) {
        val normalizedUrl = url.trim().ifBlank { SettingsRepository.CATALOG_URL_DEFAULT }
        settingsRepository.setCatalogRemoteUrl(normalizedUrl)
        settingsRepository.setCatalogEncKey(encKey)
        refreshCatalog()
    }

    /** 恢复官方默认列表并立即刷新 */
    fun resetCatalogUrl() = saveCatalog(SettingsRepository.CATALOG_URL_DEFAULT, "")

    /** 切换到某个已保存的源：写入激活两键并立即刷新 */
    fun activateCatalogSource(source: CatalogSource) = saveCatalog(source.url, source.encKey)

    /**
     * 把弹层当前编辑内容（地址+密钥）存为一个新源并立即激活。
     * 名称留空时从 URL 自动推导；同 id 不存在即追加。
     */
    fun saveCatalogAsSource(name: String?, url: String, encKey: String) {
        val trimmedUrl = url.trim()
        if (trimmedUrl.isEmpty()) return
        val source = CatalogSource(
            id = newCatalogSourceId(),
            name = name?.trim()?.ifEmpty { null }
                ?: CatalogSourceCodec.autoName(trimmedUrl),
            url = trimmedUrl,
            encKey = encKey.trim(),
        )
        settingsRepository.saveCatalogSource(source)
        activateCatalogSource(source)
    }

    fun renameCatalogSource(id: String, name: String) {
        val trimmed = name.trim()
        if (trimmed.isNotEmpty()) settingsRepository.renameCatalogSource(id, trimmed)
    }

    /** 删除已存源；若删除的是当前激活的自定义源，回退官方默认避免悬空激活态 */
    fun deleteCatalogSource(id: String) {
        val target = _uiState.value.catalogSources.firstOrNull { it.id == id } ?: return
        settingsRepository.deleteCatalogSource(id)
        val active = _uiState.value
        if (target.url == active.catalogUrl && target.encKey == active.catalogEncKey) {
            resetCatalogUrl()
        }
    }

    private fun refreshCatalog() {
        _uiState.update { it.copy(catalogRefreshState = CatalogRefreshState.Loading) }
        viewModelScope.launch {
            val result = modelCatalogRepository.refresh()
            _uiState.update {
                it.copy(
                    catalogRefreshState = when (result) {
                        CatalogRefreshResult.UPDATED ->
                            CatalogRefreshState.Success(modelCatalogRepository.models.value.size)
                        CatalogRefreshResult.UP_TO_DATE -> CatalogRefreshState.UpToDate
                        CatalogRefreshResult.FAILED -> CatalogRefreshState.Failed
                    },
                )
            }
        }
    }

    /** 弹层内手动检查更新（含失败重试） */
    fun checkForUpdateManual() = checkForUpdate(silent = false)

    fun dismissUpdateBanner() {
        _uiState.update { it.copy(updateBanner = null) }
    }

    fun setAutoCheckEnabled(enabled: Boolean) {
        setAutoCheckEnabledUseCase(enabled)
    }

    // ---------------- WebDAV 同步 ----------------

    fun setWebDavUrl(url: String) {
        settingsRepository.setWebDavUrl(url)
    }

    fun setWebDavUsername(username: String) {
        settingsRepository.setWebDavUsername(username)
    }

    fun setWebDavPassword(password: String) {
        settingsRepository.setWebDavPassword(password)
    }

    fun setWebDavEnabled(enabled: Boolean) {
        settingsRepository.setWebDavEnabled(enabled)
    }

    fun testWebDavConnection() {
        viewModelScope.launch {
            // 测试通过说明服务器与凭据可用，顺手清掉残留的同步失败态，
            // 避免总览卡"连接成功"与"同步失败"同时出现的矛盾
            if (webDavSyncRepository.testConnection() == TestConnectionState.SUCCESS) {
                webDavSyncRepository.clearSyncFailure()
            }
        }
    }

    fun clearTestConnectionState() {
        webDavSyncRepository.clearTestConnectionState()
    }

    fun syncNow() {
        viewModelScope.launch {
            webDavSyncRepository.sync()
        }
    }

    fun clearSyncResult() {
        settingsRepository.clearSyncResult()
    }

    private fun checkForUpdate(silent: Boolean) {
        viewModelScope.launch {
            if (!silent) _uiState.update { it.copy(updateCheckState = UpdateCheckState.Checking) }
            checkForUpdateUseCase().onSuccess { release ->
                if (release != null) {
                    // 手动检查发现新版：弹层内展示 + 关弹层后首页横幅常驻入口
                    _uiState.update {
                        it.copy(
                            updateCheckState = UpdateCheckState.Available(release),
                            updateBanner = release,
                        )
                    }
                } else {
                    _uiState.update { it.copy(updateCheckState = UpdateCheckState.Latest) }
                }
            }.onFailure {
                // 自动检查失败静默，不打扰用户（GitHub 限流等场景）
                _uiState.update {
                    it.copy(
                        updateCheckState = if (silent) UpdateCheckState.Idle else UpdateCheckState.Failed,
                    )
                }
            }
        }
    }

    private fun currentLoader(): FeedLoader<FeedKey, Work>? = currentKey?.let { loaders[it] }

    /**
     * 全量失效：登录态变化 / adult 开关 / session 刷新都会改变所有 feed 的过滤条件。
     * 逐个停掉后台任务再清表，重建当前 loader 立即加载——不存在守卫吞加载的窗口。
     */
    private fun reloadAllFeeds() {
        currentCollectJob?.cancel()
        for (loader in loaders.values.toList()) loader.dispose()
        loaders.clear()
        val key = currentKey
            ?: resolveKey(targetTab = null, targetCategory = null)
        currentKey = null
        select(key)
    }
}
