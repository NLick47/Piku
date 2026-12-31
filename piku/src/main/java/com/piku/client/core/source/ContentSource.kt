package com.piku.client.core.source

import androidx.annotation.StringRes
import com.piku.client.R
import com.piku.client.core.model.AppError
import com.piku.client.core.model.NovelChapter
import com.piku.client.core.model.Work
import com.piku.client.core.model.WorkSource
import com.piku.client.core.model.WorkStats
import kotlinx.coroutines.flow.Flow

interface ContentSource {

    val id: WorkSource

    /** 源显示名，换源控件用 */
    @get:StringRes val labelRes: Int

    /** 登录门文案：requiresLogin 流未登录时门屏显示。默认沿用 poipiku 关注门的老文案，pixiv 覆写点名自家账号 */
    @get:StringRes val loginPromptRes: Int
        get() = R.string.home_follow_login

    /** 第一维：流。外壳按声明顺序渲染成 tab 行 */
    val feeds: List<SourceFeed>

    /** 列表页版式；纯文字源覆写成 [SourceListLayout.List] */
    val listLayout: SourceListLayout get() = SourceListLayout.Grid

    /**
     * 资料库池：同池的源在收藏/历史里混排，异池互相看不见。默认自成一池——
     * 新源天然与既有源隔离；图文源（poipiku + pixiv）声明同一个 [LIBRARY_POOL_MEDIA] 共池。
     */
    val libraryPool: String get() = id.name

    /**
     * 打开成人作品前是否拦一道 R-18 门（跟随全局"成人内容显示"开关）。
     * 默认拦；站点本身对访客全开放、卡片徽标已足够的源（AO3）声明 false，
     * 否则热门列表里大半作品点不开。
     */
    val gatesAdultContent: Boolean get() = true

    /**
     * 排序与筛选的承载：true = 收进列表首行的一颗摘要控件（点开面板改），头部只留圈层行；
     * false = 常驻 tab 行与维度行。排序/筛选是"设定"不是"状态"，圈层式首页不为此常驻两行。
     */
    val compactControls: Boolean get() = false

    /** 第二维：流之上的收窄（pixiv 的周期/内容类型、poipiku 的分类）。空 = 该源没有这一维 */
    val facets: List<SourceFacetGroup>

    /**
     * 取一页。[facets] 是各维度组的当前选项 id，外壳只负责透传。
     * [scope] 是圈层式首页（[SourceScopes]）当前的圈层；不声明圈层的源恒为 null。
     */
    suspend fun page(
        feedId: String,
        facets: Map<String, String>,
        page: Int,
        scope: SourceScope? = null,
    ): Result<SourcePage>

    /** 按 id 取流声明。行为标志（分页/登录/时间序）只声明一份，引擎与 UI 都从这里拿 */
    fun feed(feedId: String): SourceFeed = feeds.first { it.id == feedId }

    /** 点开一个作品的去向，外壳只执行不解释 */
    fun open(work: Work): SourceWorkOpen

    fun webUrl(work: Work): String? = null

    /**
     * 点作者的去向；null = 本源在 App 里没有作者页，外壳把作者区做成不可点。
     * 不声明就只能按别的源的作者页开：拿本源的作者 id 去查另一站，看到的是别人的作品。
     */
    fun authorPage(work: Work): SourceAuthorOpen? = null

    /** 声明 [SourceAuthorOpen.NativeDetail] / [SourceAuthorOpen.NativeProfile] 时，外壳按它挑作者页组件 */
    val authorPageStyle: AuthorPageStyle get() = AuthorPageStyle.Works

    val lazyPages: SourceLazyPages? get() = null

    /** 是否支持整部图文作品离线下载；需要源能从作品解析出逐页图片地址 */
    val supportsImageDownload: Boolean get() = false

    val detailActionDock: Boolean get() = false

    /** 源提供的整部作品归档/压缩包导出能力；null = 不支持 */
    val archiveExport: SourceArchiveExport? get() = null

    /** 该源收藏是否参与 WebDAV 同步（元数据与内容备份）；false = 仅保存在本机 */
    val webDavFavoriteSync: Boolean get() = true

    val contentInvalidation: Flow<Unit>? get() = null

    /** 应用内看图的作品页列表；只有声明 [SourceWorkOpen.InAppViewer] 的源会被调到 */
    suspend fun workPages(work: Work): Result<List<SourceWorkPage>>

    /** 详情页要展示的补充文本（简介/标签）；null = 该源没有，详情壳不显示这两块 */
    suspend fun workDetailText(work: Work): Result<SourceWorkText?> = Result.success(null)

    /**
     * 详情页底部的相关作品。默认没有（poipiku 的相关投稿走它自己那条链路）；
     * 这一路是异步的，取不到就整块不显示，不影响详情本身。
     * [onPage] 每取到一页回调一次累积结果：相关作品要翻好几页，先到的先上屏，
     * 别让用户对着空底部等末页回来。
     */
    suspend fun relatedWorks(
        work: Work,
        onPage: suspend (List<Work>) -> Unit = {},
    ): Result<List<Work>> = Result.success(emptyList())

    /**
     * 小说正文。只有 [Work.kind] 是小说的作品会调到：正文体量大，单独一路取，
     * 不跟详情一起拉。没有小说的源维持默认，调用方据此判定该作品不可读。
     */
    suspend fun novelBody(work: Work): Result<String> = Result.failure(AppError.NotFound)

    /**
     * 分章正文：源能分章时（AO3）返回每章的标题与正文，阅读器按章渲染并给章节导航；
     * null = 本源不分章，阅读器走 [novelBody] 的单篇路径。默认 null，
     * 已接的分章源之外零影响。
     */
    suspend fun novelChapters(work: Work): Result<List<NovelChapter>?> = Result.success(null)
}

/** 详情页的源补充文本 */
data class SourceWorkText(
    /** 标题/作者：深链进来时列表没带，详情页用它补全（列表点击时以已上屏的为准） */
    val title: String = "",
    val authorName: String = "",
    val authorUser: String = "",
    val description: String = "",
    val tags: List<String> = emptyList(),
    /**
     * 计数与元信息；只有 pixiv 这类接口给得出来的源会填，
     * poipiku 的作品页没有这些数据，恒为 null（详情 UI 据此跳过整块）。
     */
    val stats: WorkStats? = null,
    /**
     * 作品状态徽标（AO3：已完结/连载中），详情页展示成一枚 chip；
     * 0 = 该源没有这个状态，UI 不渲染。
     */
    @StringRes val statusRes: Int = 0,
    val isManga: Boolean = false,
)

data class SourceWorkPage(
    /** 首屏打底：能立刻显示的那档（pixiv 给 540px small，几十 KB） */
    val url: String,
    /** 清晰档：查看器稳定后显示、图片翻译与分享取它（pixiv 给 master1200，约 1 MB） */
    val fullUrl: String = "",
    /** 原图：只有保存原图才取（pixiv 给 img-original，几 MB）；不填表示与 [fullUrl] 同档 */
    val originalUrl: String = "",
    val width: Int = 0,
    val height: Int = 0,
)

interface SourceLazyPages {

    suspend fun pageTable(work: Work): Result<List<SourceWorkPage>>

    suspend fun resolvePage(work: Work, index: Int, force: Boolean = false): Result<SourceWorkPage>
}

sealed interface SourceWorkOpen {
    /**
     * 主壳的专属详情页承载这一源的作品（poipiku 的登录门/R-18 门/密码门/小说阅读器都在里面）。
     * 外壳据此把点击交给自家详情路由，不去碰 [External] 那个兜底地址。
     */
    data object NativeDetail : SourceWorkOpen

    data object InAppViewer : SourceWorkOpen
    data class External(val url: String) : SourceWorkOpen
}

/** 作者的页面的去向：只有「主壳自己的作者页」和「出站到源的作者页」两种，点作者没有第三方可能 */
sealed interface SourceAuthorOpen {
    /** 主壳的「用户作品」页承载这一源的作者 */
    data object NativeDetail : SourceAuthorOpen

    /**
     * 主壳的「画师主页」承载这一源的作者：资料区（简介/统计/外链）+ 分类 Tab + 作品墙。
     * 接口给不出资料的源不该声明它——页面会因为没有任何资料可填而只剩作品墙。
     */
    data object NativeProfile : SourceAuthorOpen

    data class External(val url: String) : SourceAuthorOpen
}

/**
 * 作者页形态：外壳据此挑作者页组件，不穷举站点名。与 [SourceFeed.ranked] 是同一套做法——
 * 差异是声明出来的，新增一种形态 = 加一个枚举值 + 一个组件。
 */
enum class AuthorPageStyle {
    /** 页头 + 作品墙（poipiku 的作者页，页头图片来自主页 HTML） */
    Works,

    /** 资料页：横幅 + 头像 + 简介 + 统计 + 外链 + 分类 Tab + 作品墙（pixiv） */
    Profile,
}

data class SourceFeed(
    val id: String,
    @StringRes val labelRes: Int,
    val paginated: Boolean = true,
    val requiresLogin: Boolean = false,
    val chronological: Boolean = true,
    /** 条目按名次排列：外壳给前三名 hero 位，其余在卡片上挂名次角标 */
    val ranked: Boolean = false,
    /** 条目带原作宽高：外壳按原图比例排版卡片，而不是裁成方图 */
    val proportional: Boolean = false,
    /** 占位流：能力未到（如 pixiv 登录后的推荐），壳显示"即将上线"且不发请求 */
    val comingSoon: Boolean = false,
    val pendingAfterLogin: Boolean = false,
)

data class SourceFacet(
    val id: String,
    @StringRes val labelRes: Int,
    val selectedByDefault: Boolean = false,
    /** 菜单里在本项后画分隔线：同一下拉里语义不同的选项分段（榜单下拉的综合族 | 独立榜） */
    val dividerAfter: Boolean = false,
)

/** 一组收窄维度。一个源可声明多组（pixiv：周期=片选 + 内容类型=下拉） */
data class SourceFacetGroup(
    val id: String,
    val style: SourceFacetStyle,
    val options: List<SourceFacet>,
    /** 面板里的分组标题；null = 不显示（头部常驻的维度自带上下文，不需要标题） */
    @StringRes val labelRes: Int? = null,
    /** 只在指定流显示（pixiv 的周期/内容只属于榜单）；null = 该源所有流共用 */
    val feedId: String? = null,
    /** 显示条件：条件组的选中项不在允许集内时整组隐藏（榜单周期 chips 只在综合族显示）；null = 恒显示 */
    val visibleOnlyWhen: SourceFacetVisibleWhen? = null,
)

/** 维度组的显示条件：另一组（[groupId]）的当前选中选项 ∈ [optionIds] 才显示 */
data class SourceFacetVisibleWhen(
    val groupId: String,
    val optionIds: Set<String>,
)

/** 组的展示形态：常显片选（高频切换）或 tab 行尾下拉（低频筛选） */
enum class SourceFacetStyle { Chips, Dropdown }
