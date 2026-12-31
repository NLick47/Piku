package com.piku.client.source.pixiv.data.repository

import android.util.Log
import com.piku.client.core.network.http.apiCall
import com.piku.client.source.pixiv.data.auth.PixivAuthEndpoints
import com.piku.client.source.pixiv.data.auth.PixivAuthRepository
import com.piku.client.source.pixiv.data.auth.PixivAuthRuntime
import com.piku.client.core.network.image.ImageRouteController
import com.piku.client.core.network.image.ImageUpstream
import com.piku.client.source.pixiv.data.local.QuietFollowStore
import com.piku.client.source.pixiv.data.source.PixivSearchSource
import com.piku.client.core.model.AppError
import com.piku.client.source.pixiv.data.remote.PixivAppActionResponse
import com.piku.client.source.pixiv.data.remote.PixivApi
import com.piku.client.source.pixiv.data.remote.PixivApiConfig
import com.piku.client.source.pixiv.data.remote.PixivAppApi
import com.piku.client.source.pixiv.data.remote.PixivAppConfig
import com.piku.client.source.pixiv.data.remote.PixivAppIllust
import com.piku.client.source.pixiv.data.remote.PixivAppIllustFull
import com.piku.client.source.pixiv.data.remote.PixivIllustBody
import com.piku.client.source.pixiv.data.remote.PixivNovelAjaxBody
import com.piku.client.source.pixiv.data.remote.PixivNovelEmbeddedImage
import com.piku.client.source.pixiv.data.remote.PixivWorkCard
import com.piku.client.source.pixiv.data.remote.PixivPageUrls
import com.piku.client.source.pixiv.data.remote.PixivRankingItem
import com.piku.client.source.pixiv.data.remote.PixivSearchItem
import com.piku.client.source.pixiv.data.remote.PixivUserPreview
import com.piku.client.source.pixiv.data.remote.PixivUserDetailResponse
import com.piku.client.source.pixiv.data.remote.PixivTrendTag
import com.piku.client.core.model.AuthorProfile
import com.piku.client.core.model.FollowUser
import com.piku.client.core.model.FollowUserPage
import com.piku.client.core.network.http.PikuJson
import com.piku.client.source.pixiv.data.remote.PixivNovel
import com.piku.client.source.pixiv.data.remote.PixivWebviewNovel
import com.piku.client.core.model.Work
import com.piku.client.core.model.WorkKind
import com.piku.client.core.model.WorkSource
import com.piku.client.core.model.WorkStats
import com.piku.client.core.source.SourcePage
import com.piku.client.core.source.SourceSearch
import com.piku.client.core.source.SourceSuggestion
import com.piku.client.core.source.SourceTrendingTag
import com.piku.client.core.source.SourceWorkPage
import com.piku.client.core.source.SourceWorkText
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import retrofit2.HttpException
import java.time.Instant
import java.time.ZoneId
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class PixivRepository @Inject constructor(
    private val api: PixivApi,
    // 登录后个性化数据在 app-api 域 令牌只对该域生效
    private val appApi: PixivAppApi,
    private val endpoints: PixivAuthEndpoints,
    private val runtime: PixivAuthRuntime,
    // 会话判定决定详情走哪条链路
    private val pixivAuth: PixivAuthRepository,
    // 卡片取哪档缩略图由图片线路实测速率决定（速度优先，够快才升未裁切档）
    private val imageRoute: ImageRouteController,
    private val quietFollowStore: QuietFollowStore,
) {

    // 在途详情请求的合并表与它自己的作用域：调用方被取消不该把另一路的请求一起带走。
    // 刻意用 IO 而不是 runtime.dispatcher——那是令牌刷新专用的单线程，别拿它跑详情
    private val inFlightDetailMutex = Mutex()
    private val inFlightDetails = mutableMapOf<Long, Deferred<PixivAppIllustFull>>()
    private val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())

    /**
     * 看图页列表。有会话走 app-api 全量详情（登录限定作品网页端 404，只有这条路拿得到）；
     * 未登录走网页端详情取页接口（每页 URL 由 pixiv 给，不再从缩略图猜）。
     */
    suspend fun workPages(illustId: Long): Result<List<SourceWorkPage>> = apiCall {
        if (pixivAuth.hasSession()) {
            appIllustDetail(illustId).toSourceWorkPages().filter { it.url.isNotBlank() }
        } else {
            webIllustPages(illustId)
        }
    }

    private suspend fun webIllustPages(illustId: Long): List<SourceWorkPage> {
        val response = try {
            api.illustPages(illustId)
        } catch (_: HttpException) {
            // 404 与「不存在/已删除」同形，借详情接口分清
            throw classifyWebWall(illustId)
        }
        if (response.error) {
            // R-18 等登录墙：HTTP 200 但 error=true，重试无意义
            throw classifyWebWall(illustId)
        }
        return response.body
            .map { page -> page.urls.toSourceWorkPage(page.width, page.height) }
            .filter { it.url.isNotBlank() }
    }

    /**
     * 网页端分页被墙时判明性质：详情接口还认得这件作品 = 仅登录可见（引导登录），
     * 详情同样拿不到 = 真不存在或已删除。探测本身失败时按不存在处理，与旧表现一致。
     */
    private suspend fun classifyWebWall(illustId: Long): AppError =
        webWallError(runCatching { api.illustDetail(illustId) }.map { !it.error }.getOrDefault(false))

    /**
     * app-api 全量详情：会话失效给引导登录，受限作品与 404 给终态。
     * 同一作品的在途请求合并成一个——详情页把取页与取文本并行发出来，两次问的是同一发
     * `v1/illust/detail` 且参数相同，各打一发只是白烧一次限流额度。请求落地即摘掉表项，
     * 不留缓存，重新进详情页照旧拿新数据。
     */
    private suspend fun appIllustDetail(illustId: Long): PixivAppIllustFull {
        val shared = inFlightDetailMutex.withLock {
            inFlightDetails[illustId] ?: scope.async { fetchAppIllustDetail(illustId) }
                .also { inFlightDetails[illustId] = it }
        }
        return try {
            shared.await()
        } finally {
            inFlightDetailMutex.withLock {
                if (inFlightDetails[illustId] === shared) inFlightDetails.remove(illustId)
            }
        }
    }

    private suspend fun fetchAppIllustDetail(illustId: Long): PixivAppIllustFull {
        val signature = endpoints.clientSignature(runtime.now())
        val response = try {
            appApi.illustDetail(
                clientTime = signature.time,
                clientHash = signature.hash,
                illustId = illustId,
            )
        } catch (e: HttpException) {
            throw when (e.code()) {
                401 -> AppError.LoginRequired
                404 -> AppError.NotFound
                else -> e
            }
        }
        if (response.error != null || !response.illust.visible) throw AppError.NotFound
        return response.illust
    }

    suspend fun ranking(mode: String, content: String, page: Int): Result<SourcePage> =
        apiCall {
            val response = api.ranking(mode = mode, content = content, page = page)
            SourcePage(
                items = response.contents.map { it.toWork() },
                totalPages = pixivTotalPages(response.rankTotal),
            )
        }

    // 个性化推荐 按 offset 翻页 签名头须同一时间串算出 故在此算一对再传下
    suspend fun recommendedFeed(
        offset: Int,
        contentType: String = PixivAppConfig.TYPE_ILLUST,
    ): Result<List<Work>> = apiCall {
        val signature = endpoints.clientSignature(runtime.now())
        val response = appApi.recommended(
            clientTime = signature.time,
            clientHash = signature.hash,
            contentType = contentType,
            offset = offset,
        )
        response.illusts.mapNotNull { it.toWork() }
    }

    /**
     * 搜作品。有会话走 app-api（登录限定/R-18 只有这条路拿得到，参数全量生效）；
     * 未登录或会话失效（自动重登恢复前的窗口期）回落网页端匿名搜索——详情页登录墙
     * 同款分链路，别让未登录的搜索卡在错误墙上。
     *
     * 缩略图档位按图片线路实测速率定：速度优先取方裁小图（与主页同速），
     * 线路够快（预算内落得了地）才升未裁切档。详情页看图器的升档判断同一套。
     */
    suspend fun searchWorks(
        word: String,
        searchTarget: String?,
        sort: String?,
        duration: String?,
        startDate: String?,
        endDate: String?,
        minBookmarks: Int?,
        hideAi: Boolean,
        illustType: String?,
        page: Int,
    ): Result<SourcePage> {
        val hdThumb = imageRoute.worthFullImageInline(ImageUpstream.PIXIV)
        val range = webDateRange(duration, runtime.now())
        val from = startDate ?: range?.first
        val to = endDate ?: range?.second
        val loggedIn = pixivAuth.hasSession()
        Log.d(
            TAG,
            "repo.searchWorks word=$word loggedIn=$loggedIn duration=$duration startDate=$startDate " +
                "endDate=$endDate from=$from to=$to minBookmarks=$minBookmarks hideAi=$hideAi",
        )
        if (loggedIn) {
            val appResult = apiCall {
                val signature = endpoints.clientSignature(runtime.now())
                val response = try {
                    appApi.searchIllust(
                        clientTime = signature.time,
                        clientHash = signature.hash,
                        word = word,
                        searchTarget = searchTarget,
                        sort = sort,
                        duration = null,
                        startDate = from,
                        endDate = to,
                        minBookmarks = minBookmarks,
                        searchAiType = null,
                        offset = page * PixivAppConfig.PAGE_SIZE,
                    )
                } catch (e: HttpException) {
                    throw when (e.code()) {
                        401 -> AppError.LoginRequired
                        else -> e
                    }
                }
                // 接口不分插画/漫画（也没有 type 参数），AI 过滤的服务端参数语义也不稳，
                // 两者都在这里按返回项筛
                val filtered = response.illusts.filter {
                    it.matchesKind(illustType) && (!hideAi || it.illustAiType != 2)
                }
                SourcePage(
                    items = filtered.mapNotNull { it.toWork(hdThumb) },
                    // 客户端筛掉一半时本页可能变短，到底与否只认站点的 next_url
                    hasNext = response.nextUrl != null,
                )
            }
            val error = appResult.exceptionOrNull()
            if (error == null || error !is AppError.LoginRequired) return appResult
        }
        return webSearchWorks(word, searchTarget, sort, from, to, hideAi, illustType, page, hdThumb)
    }

    /**
     * 网页端匿名搜索。参数能力与 app-api 不同，插件契约不变、在这里翻译：
     * - 类型：网页端的 `type`/`mode` 是死参数，只能换端点（漫画→manga，插画→illustrations）
     * - 期间：`duration` 已失效，改用投稿日区间 `scd`/`ecd`
     * - 隐藏 AI：`ai_type=1` 生效
     * - 人気順：会员功能，匿名请求被静默忽略 → 回落新着（插件层已对未登录藏掉该项）
     * 匿名翻页钳在 lastPage，越界请求返回的数据与末页相同，这里直接判空让 UI 落到尽头。
     */
    private suspend fun webSearchWorks(
        word: String,
        searchTarget: String?,
        sort: String?,
        startDate: String?,
        endDate: String?,
        hideAi: Boolean,
        illustType: String?,
        page: Int,
        hdThumb: Boolean,
    ): Result<SourcePage> = apiCall {
        val sMode = when (searchTarget) {
            PixivSearchSource.TARGET_EXACT -> WEB_S_MODE_TAG_EXACT
            PixivSearchSource.TARGET_TITLE -> WEB_S_MODE_TC
            else -> WEB_S_MODE_TAG
        }
        val order = if (sort == PixivSearchSource.SORT_OLD) WEB_ORDER_OLD else WEB_ORDER_NEW
        val range = if (startDate != null || endDate != null) startDate to endDate else null
        Log.d(
            TAG,
            "repo.webSearch word=$word page=$page endpoint=$illustType sMode=$sMode order=$order " +
                "scd=${range?.first} ecd=${range?.second} aiType=${if (hideAi) WEB_AI_TYPE_EXCLUDE else null}",
        )
        val response = when (illustType) {
            SourceSearch.KIND_MANGA -> api.searchManga(
                word = word,
                page = page + 1,
                sMode = sMode,
                order = order,
                startDate = range?.first,
                endDate = range?.second,
                aiType = if (hideAi) WEB_AI_TYPE_EXCLUDE else null,
            )
            SourceSearch.KIND_ILLUST -> api.searchIllustrations(
                word = word,
                page = page + 1,
                sMode = sMode,
                order = order,
                startDate = range?.first,
                endDate = range?.second,
                aiType = if (hideAi) WEB_AI_TYPE_EXCLUDE else null,
            )
            else -> api.searchArtworks(
                word = word,
                page = page + 1,
                sMode = sMode,
                order = order,
                startDate = range?.first,
                endDate = range?.second,
                aiType = if (hideAi) WEB_AI_TYPE_EXCLUDE else null,
            )
        }
        // 网页端信封 error=true 时 body 为空壳：不查标志会把失败静默渲染成"无结果"
        if (response.error) throw AppError.Unknown
        val result = response.body.works
        val inRange = result.lastPage <= 0 || page + 1 <= result.lastPage
        SourcePage(
            items = if (inRange) result.data.mapNotNull { it.toWork(hdThumb) } else emptyList(),
            totalPages = result.lastPage.takeIf { it > 0 },
        )
    }

    /** 搜小说：与搜作品同构，参数只有排序与 AI 过滤（对象/期间组外壳在小说档不展示） */
    suspend fun searchNovels(
        word: String,
        sort: String?,
        hideAi: Boolean,
        offset: Int,
    ): Result<SourcePage> = apiCall {
        val signature = endpoints.clientSignature(runtime.now())
        // 小说检索没有网页端匿名链路，401 归类成 LoginRequired 让外壳弹登录引导
        val response = try {
            appApi.searchNovel(
                clientTime = signature.time,
                clientHash = signature.hash,
                word = word,
                sort = sort,
                searchAiType = if (hideAi) SEARCH_AI_TYPE_HIDE else null,
                offset = offset,
            )
        } catch (e: HttpException) {
            throw when (e.code()) {
                401 -> AppError.LoginRequired
                else -> e
            }
        }
        SourcePage(items = response.novels.mapNotNull { it.toWork() })
    }

    suspend fun userById(userId: Long): Result<FollowUser> {
        if (pixivAuth.hasSession()) {
            val viaApp = apiCall {
                val signature = endpoints.clientSignature(runtime.now())
                val response = appApi.userDetail(
                    clientTime = signature.time,
                    clientHash = signature.hash,
                    userId = userId,
                )
                val user = response.user
                if (user.userId <= 0L) throw AppError.NotFound
                FollowUser(
                    userId = user.userId,
                    name = user.name,
                    avatarUrl = user.profileImageUrls.medium.takeIf { it.isNotBlank() },
                    followed = user.isFollowed,
                )
            }
            if (viaApp.isSuccess || viaApp.exceptionOrNull() is AppError.NotFound) return viaApp
        }
        return apiCall {
            val response = api.userById(userId)
            if (response.error) throw AppError.NotFound
            val body = response.body
            val id = body.userIdLong
            if (id <= 0L) throw AppError.NotFound
            FollowUser(
                userId = id,
                name = body.name,
                avatarUrl = body.imageBig.ifBlank { body.image }.takeIf { it.isNotBlank() },
                followed = body.isFollowed,
            )
        }
    }

    suspend fun searchUsers(word: String, offset: Int): Result<List<FollowUser>> = apiCall {        val signature = endpoints.clientSignature(runtime.now())
        val response = appApi.searchUser(
            clientTime = signature.time,
            clientHash = signature.hash,
            word = word,
            offset = offset,
        )
        response.userPreviews.mapNotNull { it.toFollowUser() }
    }

    /**
     * 我的关注列表。user_id 是**自己**的数字 id（调用方从登录令牌里取）；
     * offset 翻页，total 接口不保证给（null = 未知，翻页以空页为准）。
     */
    suspend fun userFollowing(
        userId: Long,
        offset: Int,
        restrict: String = PixivAppConfig.RESTRICT_PUBLIC,
    ): Result<FollowUserPage> = apiCall {
        val signature = endpoints.clientSignature(runtime.now())
        val response = appApi.userFollowing(
            clientTime = signature.time,
            clientHash = signature.hash,
            userId = userId,
            offset = offset.takeIf { it > 0 },
            restrict = restrict,
        )
        FollowUserPage(
            users = response.userPreviews.mapNotNull { it.toFollowUser() },
            total = response.total,
        )
    }

    suspend fun suggest(word: String): Result<List<SourceSuggestion>> = apiCall {
        val signature = endpoints.clientSignature(runtime.now())
        val response = appApi.autocomplete(
            clientTime = signature.time,
            clientHash = signature.hash,
            word = word,
        )
        response.tags
            .filter { it.name.isNotBlank() }
            .map { SourceSuggestion(name = it.name, translatedName = it.translatedName) }
    }

    suspend fun suggestTags(word: String): Result<List<SourceSuggestion>> = apiCall {
        val signature = endpoints.clientSignature(runtime.now())
        coroutineScope {
            val tagsAsync = async {
                appApi.autocomplete(
                    clientTime = signature.time,
                    clientHash = signature.hash,
                    word = word,
                )
            }
            val thumbsAsync = async {
                runCatching {
                    appApi.searchPopularPreview(
                        clientTime = signature.time,
                        clientHash = signature.hash,
                        word = word,
                    )
                }.onFailure { error ->
                    // 取消不算"配图失败"：页面离开时整条链路都在取消，吞掉会假报错误日志（与 apiCall 同语义）
                    if (error is CancellationException) throw error
                    Log.d(
                        "PikuDiag",
                        "pixiv tag thumbs load fail word=$word " +
                            "error=${error::class.simpleName}: ${error.message}",
                        error,
                    )
                }.getOrNull()?.illusts.orEmpty()
            }
            val thumbs = tagThumbnails(thumbsAsync.await())
            tagsAsync.await().tags
                .filter { it.name.isNotBlank() }
                .map {
                    SourceSuggestion(
                        name = it.name,
                        translatedName = it.translatedName,
                        thumbnailUrl = thumbs[it.name],
                    )
                }
        }
    }

    suspend fun trendingTags(): Result<List<SourceTrendingTag>> = apiCall {
        val signature = endpoints.clientSignature(runtime.now())
        val response = appApi.trendingTags(
            clientTime = signature.time,
            clientHash = signature.hash,
        )
        response.trendTags.mapNotNull { it.toTrendingTag() }
    }

    /** 关注流：已关注画师的新作，时间倒序，与推荐同为 offset 翻页。[restrict] 决定公开/悄悄关注的范围。需登录，未登录时调用方不该发起 */
    suspend fun followFeed(offset: Int, restrict: String): Result<List<Work>> = apiCall {
        val signature = endpoints.clientSignature(runtime.now())
        val response = appApi.followFeed(
            clientTime = signature.time,
            clientHash = signature.hash,
            offset = offset,
            restrict = restrict,
        )
        response.illusts.mapNotNull { it.toWork() }
    }

    suspend fun newFeed(contentType: String, cursor: Long?): Result<SourcePage> = apiCall {
        val signature = endpoints.clientSignature(runtime.now())
        val response = appApi.illustNew(
            clientTime = signature.time,
            clientHash = signature.hash,
            contentType = contentType,
            maxIllustId = cursor,
        )
        SourcePage(
            items = response.illusts.mapNotNull { it.toWork() },
            nextCursor = pixivNewFeedCursor(response.nextUrl)?.toString(),
        )
    }

    /**
     * 详情补充文本与统计。**登录态只走 app-api，绝不碰网页端**：登录限定与 R-18 只有这条路
     * 拿得到文本，混进匿名视图的统计只会让同一页数据的来源说不清。未登录走网页端，简介要洗掉 HTML。
     * 计数与元信息随详情接口一起回来，不再多打一次请求。
     */
    suspend fun workText(illustId: Long): Result<SourceWorkText?> =
        if (pixivAuth.hasSession()) {
            apiCall { appIllustDetail(illustId).toSourceWorkText() }
        } else {
            webWorkText(illustId)
        }

    private suspend fun webWorkText(illustId: Long): Result<SourceWorkText?> = apiCall {
        val response = api.illustDetail(illustId)
        if (response.error) return@apiCall null
        SourceWorkText(
            description = cleanPixivDescription(response.body.description),
            tags = response.body.tags.tags.map { it.tag }.filter { it.isNotBlank() },
            stats = response.body.toWorkStats(),
        )
    }

/** 相关作品的一页：条目 + 取下一页的游标，游标为 null 就是没有下页 */
    private class RelatedPage(val works: List<Work>, val cursor: RelatedCursor?)

    private sealed interface RelatedCursor {
        class WebIds(val ids: List<String>) : RelatedCursor
        class AppUrl(val url: String) : RelatedCursor
    }

    suspend fun recommend(
        illustId: Long,
        onPage: suspend (List<Work>) -> Unit = {},
    ): Result<List<Work>> = apiCall { relatedWorks(illustId, onPage) }


    private suspend fun relatedWorks(illustId: Long, onPage: suspend (List<Work>) -> Unit): List<Work> {
        val works = LinkedHashMap<Long, Work>()
        val startedAt = System.currentTimeMillis()
        var page = relatedPageOrNull { firstRelatedPage(illustId) }
        var taken = 0
        while (page != null && taken < PixivApiConfig.RELATED_MAX_PAGES) {
            taken++
            val before = works.size
            page.works.forEach { works.putIfAbsent(it.id, it) }
            if (works.size > before) {
                Log.d(
                    TAG,
                    "related work=$illustId page=$taken size=${works.size} " +
                        "ms=${System.currentTimeMillis() - startedAt}",
                )
                onPage(works.values.toList())
            }
            val cursor = page.cursor ?: break
            if (works.size == before) break
            // 页数用满就别再问下一页：现在问出来也只会被循环条件丢掉，白烧一发
            if (taken >= PixivApiConfig.RELATED_MAX_PAGES) break
            page = relatedPageOrNull { nextRelatedPage(cursor) }
        }
        return works.values.toList()
    }

    private suspend fun firstRelatedPage(illustId: Long): RelatedPage? =
        if (pixivAuth.hasSession()) {
            val signature = endpoints.clientSignature(runtime.now())
            val response = appApi.relatedIllusts(
                clientTime = signature.time,
                clientHash = signature.hash,
                illustId = illustId,
            )
            RelatedPage(response.illusts.mapNotNull { it.toWork(hdThumb = false) }, appCursor(response.nextUrl))
        } else {
            val response = api.recommend(illustId)
            if (response.error) return null
            RelatedPage(
                works = response.body.illusts.mapNotNull { it.toWork() },
                cursor = response.body.nextIds.takeIf { it.isNotEmpty() }?.let { RelatedCursor.WebIds(it) },
            )
        }

    private suspend fun nextRelatedPage(cursor: RelatedCursor): RelatedPage? = when (cursor) {
        is RelatedCursor.AppUrl -> {
            val signature = endpoints.clientSignature(runtime.now())
            val response = appApi.relatedIllustsNext(cursor.url, signature.time, signature.hash)
            RelatedPage(response.illusts.mapNotNull { it.toWork(hdThumb = false) }, appCursor(response.nextUrl))
        }
        is RelatedCursor.WebIds -> {
            val response = api.recommendByIds(cursor.ids)
            if (response.error) null
            else RelatedPage(response.body.illusts.mapNotNull { it.toWork() }, cursor = null)
        }
    }

    private fun appCursor(nextUrl: String?): RelatedCursor.AppUrl? =
        nextUrl?.takeIf { it.startsWith(PixivAppConfig.BASE_URL) }?.let { RelatedCursor.AppUrl(it) }

    private suspend fun <T> relatedPageOrNull(block: suspend () -> T): T? = try {
        block()
    } catch (e: CancellationException) {
        throw e
    } catch (_: Throwable) {
        null
    }

    suspend fun novelRecommended(offset: Int): Result<List<Work>> = apiCall {
        val signature = endpoints.clientSignature(runtime.now())
        val response = appApi.novelRecommended(
            clientTime = signature.time,
            clientHash = signature.hash,
            offset = offset,
        )
        response.novels.mapNotNull { it.toWork() }
    }

    suspend fun novelFollowFeed(offset: Int, restrict: String): Result<List<Work>> = apiCall {
        val signature = endpoints.clientSignature(runtime.now())
        val response = appApi.novelFollow(
            clientTime = signature.time,
            clientHash = signature.hash,
            offset = offset,
            restrict = restrict,
        )
        response.novels.mapNotNull { it.toWork() }
    }

    suspend fun novelNew(cursor: Long?): Result<SourcePage> = apiCall {
        val signature = endpoints.clientSignature(runtime.now())
        val response = appApi.novelNew(
            clientTime = signature.time,
            clientHash = signature.hash,
            maxNovelId = cursor,
        )
        SourcePage(
            items = response.novels.mapNotNull { it.toWork() },
            nextCursor = pixivNovelCursor(response.nextUrl)?.toString(),
        )
    }

    /** 小说详情页补充（简介/标签/统计）。登录走 app-api；未登录走网页端匿名载荷（R-18/登录限定 error → 登录墙） */
    suspend fun novelText(novelId: Long): Result<SourceWorkText?> = apiCall {
        if (pixivAuth.hasSession()) {
            val signature = endpoints.clientSignature(runtime.now())
            val response = appApi.novelDetail(
                clientTime = signature.time,
                clientHash = signature.hash,
                novelId = novelId,
            )
            val novel = response.novel
            if (!novel.visible) return@apiCall null
            SourceWorkText(
                description = cleanPixivDescription(novel.caption),
                tags = novel.tags.map { it.name }.filter { it.isNotBlank() },
                stats = novel.toWorkStats(),
            )
        } else {
            val meta = webNovelMeta(novelId)
            SourceWorkText(
                description = cleanPixivDescription(meta.description),
                tags = meta.tags.tags.map { it.tag }.filter { it.isNotBlank() },
                stats = WorkStats(
                    views = meta.viewCount,
                    likes = meta.likeCount,
                    bookmarks = meta.bookmarkCount,
                    postedAt = meta.createDate,
                    pageCount = 1,
                ),
            )
        }
    }

    /**
     * 小说正文。官方的 /v1/novel/text 已下线（2026-10 真机实测 404）。登录走 webview：
     * 回的是 HTML，正文藏在页面里 `novel: {...}` 这个对象里，取出来再按 JSON 解析；
     * 未登录走网页端匿名载荷的 content 字段。内嵌图标记解析成 `[nimg:URL]` token 留位
     * （阅读器切块渲染），解析不出的清掉。
     */
    suspend fun novelBody(novelId: Long): Result<String> = apiCall {
        val (text, embedded) = if (pixivAuth.hasSession()) {
            val signature = endpoints.clientSignature(runtime.now())
            val html = withContext(Dispatchers.IO) {
                appApi.novelWebview(
                    clientTime = signature.time,
                    clientHash = signature.hash,
                    novelId = novelId,
                ).string()
            }
            val json = WEBVIEW_NOVEL_JSON.find(html)?.groupValues[1] ?: throw AppError.NotFound
            val novel = PikuJson.decodeFromString<PixivWebviewNovel>(json)
            // webview 载荷在正文外给的 images 是内嵌上传图；空时回网页载荷补一次
            novel.text to novel.images.ifEmpty {
                if (NOVEL_UPLOADED_IMAGE.containsMatchIn(novel.text)) fetchNovelEmbeddedImages(novelId) else emptyMap()
            }
        } else {
            val meta = webNovelMeta(novelId)
            meta.content to meta.textEmbeddedImages
        }
        cleanPixivNovelText(applyUploadedImages(pixivImageTokens(text), embedded))
    }

    /**
     * pixivimage 标记 → `[nimg:URL]` token：按作品 id 去重并行走看图链路，页码 1 起。
     * webview 载荷里的 illusts 恒为空数组，拿不到直链，所以登录与匿名都走这条。
     */
    private suspend fun pixivImageTokens(text: String): String {
        val pageLists = coroutineScope {
            NOVEL_PIXIV_IMAGE.findAll(text).groupBy { it.groupValues[1] }.keys
                .associateWith { id -> async { workPages(id.toLong()).getOrNull() } }
                .mapValues { it.value.await() }
        }
        return NOVEL_PIXIV_IMAGE.replace(text) { m ->
            val index = (m.groupValues[2].toIntOrNull() ?: 1) - 1
            val page = pageLists[m.groupValues[1]]?.getOrNull(index.coerceAtLeast(0))
            val url = page?.fullUrl?.ifBlank { null } ?: page?.url
            if (url.isNullOrBlank()) m.value else "\n[nimg:$url]\n"
        }
    }

    /** 网页端小说载荷（详情/正文未登录共用）：匿名可达；R-18/登录限定 error=true → 登录墙（已删除同形，从简） */
    private suspend fun webNovelMeta(novelId: Long): PixivNovelAjaxBody {
        val response = api.novelMeta(novelId)
        if (response.error) throw AppError.LoginRequired
        return response.body
    }

    /** 网页端补内嵌上传图的 URL 表：匿名链路，任何失败按没有处理 */
    private suspend fun fetchNovelEmbeddedImages(novelId: Long): Map<String, PixivNovelEmbeddedImage> =
        runCatching { api.novelMeta(novelId) }
            .map { if (it.error) emptyMap() else it.body.textEmbeddedImages }
            .getOrDefault(emptyMap())

    // ---------------- 关注与云端收藏（app-api；Bearer 由传输层按主机补） ----------------

    /** 登录用户视角的作品状态：是否已收藏（云端）、是否已关注作者。未登录时调用方不该发起 */
    suspend fun illustState(illustId: Long): Result<PixivIllustState> = apiCall {
        val signature = endpoints.clientSignature(runtime.now())
        val response = appApi.illustState(
            clientTime = signature.time,
            clientHash = signature.hash,
            illustId = illustId,
        )
        if (!response.illust.visible) throw AppError.NotFound
        PixivIllustState(
            isBookmarked = response.illust.isBookmarked,
            isFollowed = response.illust.user.isFollowed,
        )
    }

    /**
     * 关注/取消关注作者。关注带可见性（默认公开），取关不需要；
     * restrict=private 即悄悄关注，悄悄/公开互转直接换 restrict 重发 add，不用先取关。
     */
    suspend fun followUser(
        userId: Long,
        follow: Boolean,
        restrict: String = PixivAppConfig.RESTRICT_PUBLIC,
    ): Result<Unit> = apiCall {
        val signature = endpoints.clientSignature(runtime.now())
        val response = if (follow) {
            appApi.followAdd(
                clientTime = signature.time,
                clientHash = signature.hash,
                userId = userId,
                restrict = restrict,
            )
        } else {
            appApi.followDelete(
                clientTime = signature.time,
                clientHash = signature.hash,
                userId = userId,
            )
        }
        requireNoActionError(response)
    }.onSuccess {
        // 悄悄关注态只有本 App 自己记账（接口分不出公开/私密）：动作成功即落账，
        // 关注列表页拉到私密/公开两路名单时再校准网页端那边的转档
        when {
            !follow -> quietFollowStore.unmark(userId)
            restrict == PixivAppConfig.RESTRICT_PRIVATE -> quietFollowStore.mark(userId)
            else -> quietFollowStore.unmark(userId)
        }
    }

    /**
     * 加入/取消云端收藏。[restrict] 传 private 即非公开收藏；
     * 带标签的精细管理交给 pixiv 本家。取消收藏不受 restrict 影响。
     */
    suspend fun bookmarkIllust(
        illustId: Long,
        add: Boolean,
        restrict: String = PixivAppConfig.RESTRICT_PUBLIC,
    ): Result<Unit> = apiCall {
        val signature = endpoints.clientSignature(runtime.now())
        val response = if (add) {
            appApi.bookmarkAdd(
                clientTime = signature.time,
                clientHash = signature.hash,
                illustId = illustId,
                restrict = restrict,
            )
        } else {
            appApi.bookmarkDelete(
                clientTime = signature.time,
                clientHash = signature.hash,
                illustId = illustId,
            )
        }
        requireNoActionError(response)
    }

    suspend fun bookmarkNovel(
        novelId: Long,
        add: Boolean,
        restrict: String = PixivAppConfig.RESTRICT_PUBLIC,
    ): Result<Unit> = apiCall {
        val signature = endpoints.clientSignature(runtime.now())
        val response = if (add) {
            appApi.novelBookmarkAdd(
                clientTime = signature.time,
                clientHash = signature.hash,
                novelId = novelId,
                restrict = restrict,
            )
        } else {
            appApi.novelBookmarkDelete(
                clientTime = signature.time,
                clientHash = signature.hash,
                novelId = novelId,
            )
        }
        requireNoActionError(response)
    }

    suspend fun ownNovelBookmarks(
        cursor: Long?,
        restrict: String = PixivAppConfig.RESTRICT_PUBLIC,
    ): Result<SourcePage> = apiCall {
        val userId = pixivAuth.currentUserId() ?: throw AppError.LoginRequired
        val signature = endpoints.clientSignature(runtime.now())
        val response = appApi.userBookmarkNovels(
            clientTime = signature.time,
            clientHash = signature.hash,
            userId = userId,
            restrict = restrict,
            maxBookmarkId = cursor,
        )
        SourcePage(
            items = response.novels.mapNotNull { it.toWork() },
            nextCursor = pixivBookmarkCursor(response.nextUrl)?.toString(),
        )
    }

    /** 200 但带 error 块的拒绝（如校验不过）：不能当成成功吞掉 */
    private fun requireNoActionError(response: PixivAppActionResponse) {
        val error = response.error ?: return
        Log.d(
            TAG,
            "pixiv action rejected: reason=${error.reason} message=${error.message} " +
                "userMessage=${error.userMessage}",
        )
        throw AppError.Unknown
    }

    // ---------------- 画师主页（app-api；都要登录） ----------------

    suspend fun authorProfile(userId: Long): Result<AuthorProfile> = apiCall {
        val signature = endpoints.clientSignature(runtime.now())
        val response = appApi.userDetail(
            clientTime = signature.time,
            clientHash = signature.hash,
            userId = userId,
        )
        response.toAuthorProfile(userId)
    }

    /** 画师作品：type 传 illust / manga，两池各自 offset 翻页 */
    suspend fun authorIllusts(userId: Long, type: String, offset: Int): Result<SourcePage> = apiCall {
        val signature = endpoints.clientSignature(runtime.now())
        val response = appApi.userIllusts(
            clientTime = signature.time,
            clientHash = signature.hash,
            userId = userId,
            type = type,
            offset = offset.takeIf { it > 0 },
        )
        SourcePage(
            items = response.illusts.mapNotNull { it.toWork() },
            // 令牌只表「还有下一页」；到底与否以接口的 next_url 为准——
            // 条目会被 mapNotNull 丢掉（无图/无 id 的占位），按数量猜会提前判定到底
            nextCursor = response.nextUrl?.takeIf { it.isNotBlank() },
        )
    }

    /** 画师的小说：offset 翻页，下一页看 next_url，与 authorIllusts 同型 */
    suspend fun authorNovels(userId: Long, offset: Int): Result<SourcePage> = apiCall {
        val signature = endpoints.clientSignature(runtime.now())
        val response = appApi.userNovels(
            clientTime = signature.time,
            clientHash = signature.hash,
            userId = userId,
            offset = offset.takeIf { it > 0 },
        )
        SourcePage(
            items = response.novels.mapNotNull { it.toWork() },
            nextCursor = response.nextUrl?.takeIf { it.isNotBlank() },
        )
    }

    /**
     * 画师的收藏；翻页靠响应里的 max_bookmark_id 游标，不是 offset。
     * [restrict] 传 private 才能看非公开池，但只有 user_id 是登录者本人时服务端才认——
     * 看别人的主页恒走 public。
     */
    suspend fun authorBookmarks(
        userId: Long,
        cursor: Long?,
        restrict: String = PixivAppConfig.RESTRICT_PUBLIC,
    ): Result<SourcePage> = apiCall {
        val signature = endpoints.clientSignature(runtime.now())
        val response = appApi.userBookmarks(
            clientTime = signature.time,
            clientHash = signature.hash,
            userId = userId,
            restrict = restrict,
            maxBookmarkId = cursor,
        )
        SourcePage(
            items = response.illusts.mapNotNull { it.toWork() },
            nextCursor = pixivBookmarkCursor(response.nextUrl)?.toString(),
        )
    }

    suspend fun ownBookmarks(
        cursor: Long?,
        restrict: String = PixivAppConfig.RESTRICT_PUBLIC,
    ): Result<SourcePage> {
        val userId = pixivAuth.currentUserId() ?: return Result.failure(AppError.LoginRequired)
        return authorBookmarks(userId, cursor, restrict)
    }
}

/** 作品的登录态快照，供详情页回显按钮状态 */
data class PixivIllustState(
    val isBookmarked: Boolean,
    val isFollowed: Boolean,
)

private const val TAG = "PikuDiag"

private const val WEB_S_MODE_TAG = "s_tag"
private const val WEB_S_MODE_TAG_EXACT = "s_tag_full"
private const val WEB_S_MODE_TC = "s_tc"
private const val WEB_ORDER_NEW = "date_d"
private const val WEB_ORDER_OLD = "date"

/** 网页端 ai_type：1 = 排除 AI 生成（0/缺省 = 不过滤，2 直接 400） */
private const val WEB_AI_TYPE_EXCLUDE = "1"

/**
 */
internal fun webDateRange(
    duration: String?,
    nowMillis: Long,
    zone: ZoneId = PIXIV_SEARCH_ZONE,
): Pair<String, String>? {
    val days = when (duration) {
        PixivSearchSource.DURATION_DAY -> 0L
        PixivSearchSource.DURATION_WEEK -> 6L
        PixivSearchSource.DURATION_MONTH -> 29L
        PixivSearchSource.DURATION_HALF_YEAR -> 182L
        PixivSearchSource.DURATION_YEAR -> 364L
        else -> return null
    }
    val today = Instant.ofEpochMilli(nowMillis).atZone(zone).toLocalDate()
    return today.minusDays(days).toString() to today.toString()
}

/** pixiv 的投稿日按日本时间算，跨时区时不能拿本地时区凑 */
private val PIXIV_SEARCH_ZONE: ZoneId = ZoneId.of("Asia/Tokyo")

/**
 * search_ai_type 按 pixivpy 注释 0 = 过滤 AI，但实测该值不生效；作品搜索已改为按返回项
 * 的 illust_ai_type 本地筛，这里只留给小说接口兜底
 */
private const val SEARCH_AI_TYPE_HIDE = 0

/**
 * app-api 全量详情 → 详情文本与统计。标签对象字段是 name（与网页端的 tag 不同名，
 * 字段名对不上时标签区会整块消失），total_view/total_bookmarks 蛇形直映。
 */
internal fun PixivAppIllustFull.toSourceWorkText(): SourceWorkText = SourceWorkText(
    description = cleanPixivDescription(caption),
    tags = tags.map { it.name }.filter { it.isNotBlank() },
    isManga = type == "manga",
    stats = WorkStats(
        views = totalView,
        likes = null,
        bookmarks = totalBookmarks,
        postedAt = createDate,
        width = width,
        height = height,
        pageCount = pageCount,
        authorAccount = user.account,
    ),
)

private val WEB_CROPPED_THUMB_SUFFIX = Regex("_(square|custom)1200\\.jpg$")

private val WEB_SQUARE_THUMB_SUFFIX = Regex("_square1200\\.jpg$")

/**
 * 速度档缩略图：网页接口给的是 250 方裁小图。img-master 路径改写成详情首图同款
 * `c/540x540_70/` + master1200 文件（实测 200）——更清晰一档，且与详情首图同名同文件，
 * 详情页低清垫底（fileKey 比对）与共享转场得以命中；custom-thumb 路径实测不吃 540 前缀
 * （404），保持接口原样。HD 档的升级见 [pixivProportionalThumb]。
 */
internal fun pixivSpeedTierThumb(url: String): String {
    if (!url.startsWith("https://i.pximg.net/c/")) return url
    if (!url.contains("/img-master/") || !WEB_SQUARE_THUMB_SUFFIX.containsMatchIn(url)) return url
    val path = url.removePrefix("https://i.pximg.net/c/").substringAfter('/')
    return "https://i.pximg.net/c/540x540_70/" + WEB_SQUARE_THUMB_SUFFIX.replace(path, "_master1200.jpg")
}

internal fun pixivProportionalThumb(url: String): String {
    if (!url.startsWith("https://i.pximg.net/c/")) return url
    if (!WEB_CROPPED_THUMB_SUFFIX.containsMatchIn(url)) return url
    val path = url.removePrefix("https://i.pximg.net/c/").substringAfter('/')
    return if (path.startsWith("custom-thumb/")) {
        "https://i.pximg.net/c/540x540_70/$path"
    } else {
        "https://i.pximg.net/" + WEB_CROPPED_THUMB_SUFFIX.replace(path, "_master1200.jpg")
    }
}

internal fun pixivRelatedThumb(url: String): String {
    if (!url.startsWith("https://i.pximg.net/c/")) return url
    if (!url.contains("/img-master/") || !url.endsWith("_master1200.jpg")) return url
    val path = url.removePrefix("https://i.pximg.net/c/").substringAfter('/')
    return "https://i.pximg.net/c/250x250_80_a2/" +
        path.removeSuffix("_master1200.jpg") + "_square1200.jpg"
}

internal fun PixivSearchItem.toWork(hdThumb: Boolean): Work? {
    val illustId = id.toLongOrNull() ?: return null
    if (illustId <= 0 || url.isBlank()) return null
    return Work(
        id = illustId,
        authorId = userId.toLongOrNull() ?: 0,
        authorName = userName,
        authorAvatarUrl = profileImageUrl.ifBlank { null },
        categoryCd = -1,
        categoryName = "",
        title = title,
        // 速度优先按线路取小图（见 searchWorks 的档位决策），够快才换未裁切 master1200
        thumbnailUrl = if (hdThumb) pixivProportionalThumb(url) else pixivSpeedTierThumb(url),
        thumbWidth = width,
        thumbHeight = height,
        imageCount = pageCount,
        r18 = xRestrict > 0,
        ai = aiType == 2,
        source = WorkSource.PIXIV,
    )
}

/** 相关作品卡片只需要 id/标题/缩略图/作者/页数；id 解析不出来的是占位条目，直接丢掉 */
internal fun PixivWorkCard.toWork(): Work? {
    val illustId = illustId
    if (illustId <= 0 || url.isBlank()) return null
    return Work(
        id = illustId,
        authorId = authorIdLong,
        authorName = userName,
        authorAvatarUrl = null,
        categoryCd = -1,
        categoryName = "",
        title = title,
        thumbnailUrl = url,
        thumbWidth = width,
        thumbHeight = height,
        imageCount = pageCount,
        r18 = xRestrict > 0,
        source = WorkSource.PIXIV,
    )
}

/** 动图在 pixiv 的搜索口径里算插画，只有 manga 单独一类 */
private fun PixivAppIllust.matchesKind(kind: String?): Boolean = when (kind) {
    SourceSearch.KIND_MANGA -> type == "manga"
    SourceSearch.KIND_ILLUST -> type != "manga"
    else -> true
}

internal fun PixivAppIllust.toWork(hdThumb: Boolean = true): Work? {
    val illustId = illustId
    val thumb = if (hdThumb) {
        imageUrls.large.ifBlank { imageUrls.medium }.ifBlank { imageUrls.squareMedium }
    } else {
        imageUrls.medium.ifBlank { imageUrls.squareMedium }.ifBlank { imageUrls.large }
    }
    if (illustId <= 0 || thumb.isBlank()) return null
    return Work(
        id = illustId,
        authorId = user.userId,
        authorName = user.name,
        authorAvatarUrl = user.profileImageUrls.medium.ifBlank { null },
        categoryCd = -1,
        categoryName = "",
        title = title,
        thumbnailUrl = if (hdThumb) thumb else pixivRelatedThumb(thumb),
        thumbWidth = width,
        thumbHeight = height,
        imageCount = pageCount,
        r18 = xRestrict > 0,
        ai = illustAiType == 2,
        isManga = type == "manga",
        source = WorkSource.PIXIV,
    )
}

internal fun PixivIllustBody.toWorkStats(): WorkStats = WorkStats(
    views = viewCount,
    bookmarks = bookmarkCount,
    postedAt = uploadDate.ifBlank { createDate },
    width = width,
    height = height,
    pageCount = pageCount,
    authorAccount = userAccount,
)

/**
 * 尺寸档映射：**打底用 small（540px，几十 KB）**——一开详情页就拉 master1200 是 1 MB 起步，
 * 这条线上直连还得几十秒；**清晰档用 regular（1200px）**，查看器覆盖、图片翻译、分享都用它；
 * **原图只在保存时取**。任何一档缺失都往下一档退，保证至少有一张能显示。
 */
internal fun PixivPageUrls.toSourceWorkPage(width: Int, height: Int): SourceWorkPage = SourceWorkPage(
    url = small.ifBlank { regular }.ifBlank { original },
    fullUrl = regular.ifBlank { original },
    originalUrl = original,
    width = width,
    height = height,
)

/** 网页端被墙后的定性：详情接口认得作品 = 仅登录可见，否则按不存在 */
internal fun webWallError(detailVisible: Boolean): AppError =
    if (detailVisible) AppError.LoginRequired else AppError.NotFound

/**
 * app-api 分页映射：medium 540px 打底、large 1200px 清晰档，原图 meta 单给。
 * 多页在 meta_pages 逐页给；单页原图在 meta_single_page（此时 meta_pages 为空）。
 * app-api 不带逐页尺寸，只有作品本体尺寸（= 首页），其余页留 0 由 UI 按图自适应。
 */
internal fun PixivAppIllustFull.toSourceWorkPages(): List<SourceWorkPage> = when {
    metaPages.isNotEmpty() -> metaPages.mapIndexed { index, page ->
        SourceWorkPage(
            url = page.imageUrls.medium.ifBlank { page.imageUrls.large },
            fullUrl = page.imageUrls.large.ifBlank { page.imageUrls.original },
            originalUrl = page.imageUrls.original.ifBlank { page.originalImageUrl },
            width = if (index == 0) width else 0,
            height = if (index == 0) height else 0,
        )
    }
    else -> listOf(
        SourceWorkPage(
            url = imageUrls.medium.ifBlank { imageUrls.large },
            fullUrl = imageUrls.large.ifBlank { imageUrls.original },
            originalUrl = metaSinglePage.originalImageUrl.ifBlank { imageUrls.original },
            width = width,
            height = height,
        )
    )
}

internal fun cleanPixivDescription(raw: String): String = raw
    .replace(Regex("<br\\s*/?>", RegexOption.IGNORE_CASE), "\n")
    .replace(Regex("<[^>]+>"), "")
    .let(::decodePixivEntities)
    .trim()

private val PIXIV_NAMED_ENTITY = Regex("&(amp|lt|gt|quot|#39|apos|nbsp);")
private val PIXIV_NUMERIC_ENTITY = Regex("&#(\\d+);")

/** 简介里的实体按网页同款语义解码；单次扫描保证不二次解码（"&amp;lt;" 解成字面 "&lt;"） */
private fun decodePixivEntities(text: String): String = text
    .replace(PIXIV_NUMERIC_ENTITY) { m ->
        m.groupValues[1].toIntOrNull()?.let { String(Character.toChars(it)) } ?: m.value
    }
    .replace(PIXIV_NAMED_ENTITY) { m ->
        when (m.groupValues[1]) {
            "amp" -> "&"
            "lt" -> "<"
            "gt" -> ">"
            "quot" -> "\""
            "#39", "apos" -> "'"
            "nbsp" -> " "
            else -> m.value
        }
    }

/** rank_total 换算总页数；0/负数表示未知（匿名接口偶尔返回 0），交由引擎翻到空页为止 */
internal fun pixivTotalPages(rankTotal: Int): Int? =
    if (rankTotal <= 0) null else (rankTotal + PixivApiConfig.PAGE_SIZE - 1) / PixivApiConfig.PAGE_SIZE

/** 从新着流的 next_url 里解析下一页游标 max_illust_id；末页无 next_url，解析不出也按 null（首页）处理 */
internal fun pixivNewFeedCursor(nextUrl: String?): Long? {
    if (nextUrl.isNullOrBlank()) return null
    return nextUrl.substringAfter('?', "")
        .split('&')
        .firstOrNull { it.substringBefore('=') == "max_illust_id" }
        ?.substringAfter('=')
        ?.toLongOrNull()
}

internal fun PixivRankingItem.toWork(): Work = Work(
    id = illustId,
    authorId = userId,
    authorName = userName,
    authorAvatarUrl = profileImg,
    // pixiv 没有 poipiku 的分类体系，按既有约定留空：WorkCard 在 categoryName 为空时不渲染该栏
    categoryCd = -1,
    categoryName = "",
    title = title,
    thumbnailUrl = url,
    thumbWidth = width,
    thumbHeight = height,
    imageCount = pageCount,
    r18 = contentType.sexual > 0,
    source = WorkSource.PIXIV,
)

/** 用户搜索条目 → 用户行；id 解析不出的丢掉 */
internal fun PixivUserPreview.toFollowUser(): FollowUser? {
    val id = user.userId
    if (id <= 0L) return null
    return FollowUser(
        userId = id,
        name = user.name,
        avatarUrl = user.profileImageUrls.medium.ifBlank { null },
        followed = user.isFollowed,
    )
}

/**
 * 画师主页资料。id 以接口回传的为准；回不来用请求参数兜底（名字/头像是页面必有项，
 * 但两者都可能为空，界面自己决定退到什么）。
 */
internal fun PixivUserDetailResponse.toAuthorProfile(requestedId: Long): AuthorProfile = AuthorProfile(
    userId = user.userId.takeIf { it > 0 } ?: requestedId,
    name = user.name,
    account = user.account,
    // 没设头像时 pixiv 回 /common/images/no_profile.png 这张占位图（在 s.pximg.net，不受管上游）。
    // 当成空，界面用自带的兜底图标，不替 pixiv 展示它的默认头像
    avatarUrl = user.profileImageUrls.medium
        .takeIf { it.isNotBlank() && !it.contains("/common/images/no_profile") },
    bannerUrl = profile.backgroundImageUrl?.takeIf { it.isNotBlank() },
    comment = cleanPixivDescription(user.comment),
    illustCount = profile.totalIllusts,
    mangaCount = profile.totalManga,
    novelCount = profile.totalNovels,
    bookmarkCount = profile.totalIllustBookmarksPublic,
    followCount = profile.totalFollowUsers,
    twitterUrl = profile.twitterUrl?.takeIf { it.isNotBlank() },
    webpage = profile.webpage?.takeIf { it.isNotBlank() },
    premium = profile.isPremium,
    followed = user.isFollowed,
)

/** 收藏列表的下一页游标：max_bookmark_id，与其它列表的 offset 不同型 */
internal fun pixivBookmarkCursor(nextUrl: String?): Long? {
    if (nextUrl.isNullOrBlank()) return null
    return nextUrl.substringAfter('?', "")
        .split('&')
        .firstOrNull { it.substringBefore('=') == "max_bookmark_id" }
        ?.substringAfter('=')
        ?.toLongOrNull()
}

internal fun PixivNovel.toWork(): Work? {
    val novelId = novelId
    val thumb = imageUrls.large.ifBlank { imageUrls.medium }.ifBlank { imageUrls.squareMedium }
    if (novelId <= 0 || thumb.isBlank()) return null
    return Work(
        id = novelId,
        authorId = user.userId,
        authorName = user.name,
        authorAvatarUrl = user.profileImageUrls.medium.ifBlank { null },
        categoryCd = -1,
        categoryName = "",
        title = title,
        thumbnailUrl = thumb,
        textLength = textLength,
        imageCount = 1,
        r18 = xRestrict > 0,
        source = WorkSource.PIXIV,
        kind = WorkKind.NOVEL,
    )
}

internal fun PixivNovel.toWorkStats(): WorkStats = WorkStats(
    views = totalView ?: 0,
    bookmarks = totalBookmarks ?: 0,
    postedAt = createDate,
    pageCount = 1,
    authorAccount = user.account,
)

/** 新着小说的下一页游标：max_novel_id */
internal fun pixivNovelCursor(nextUrl: String?): Long? {
    if (nextUrl.isNullOrBlank()) return null
    return nextUrl.substringAfter('?', "")
        .split('&')
        .firstOrNull { it.substringBefore('=') == "max_novel_id" }
        ?.substringAfter('=')
        ?.toLongOrNull()
}

/** webview 页面里内嵌的小说对象：正文在 text 字段，页面结构变了就解析不出来 */
private val WEBVIEW_NOVEL_JSON = Regex("""novel:\s+(\{.+?\}),\s+isOwnWork""", RegexOption.DOT_MATCHES_ALL)

private val NOVEL_CHAPTER = Regex("""\[chapter:([^\]]*)\]""")
private val NOVEL_JUMPURI = Regex("""\[\[jumpuri:([^>\]]*)>[^\]]*\]\]""")
private val NOVEL_RUBY = Regex("""\[\[rb:([^>\]]*)>([^\]]*)\]\]""")

/** 内嵌图的两类标记：pixivimage 引站内作品（可带 1 起的页码后缀），uploadedimage 是随文上传 */
private val NOVEL_PIXIV_IMAGE = Regex("""\[pixivimage:(\d+)(?:-(\d+))?\]""")
private val NOVEL_UPLOADED_IMAGE = Regex("""\[uploadedimage:([^\]]+)\]""")

private val NOVEL_JUMP = Regex("""\[jump:[^\]]*\]""")

/** uploadedimage 标记换 token：档位 1200x1200 → 480mw → original，解析不出留给清扫 */
internal fun applyUploadedImages(text: String, embedded: Map<String, PixivNovelEmbeddedImage>): String =
    NOVEL_UPLOADED_IMAGE.replace(text) { m ->
        val urls = embedded[m.groupValues[1]]?.urls.orEmpty()
        // 原图档放最后：内嵌图是阅读器里顺带看的，为了它解码几千像素的原图会拖垮滚动
        val url = urls["1200x1200"] ?: urls["480mw"] ?: urls["original"] ?: ""
        if (url.isBlank()) m.value else "\n[nimg:$url]\n"
    }

/**
 * 正文的 pixiv 私有标记换成纯文本：注音挂括号、超链接留标题、图片与跳转标记丢弃。
 * 内嵌图在 [novelBodyWithInlineImages] 里已换成 [nimg:URL] token（解析不出的到这一步
 * 还是原标记，这里清掉——图丢了不能让正文里留噪音）。[newpage] 转成空行保留段落感。
 */
internal fun cleanPixivNovelText(raw: String): String = raw
    .replace(NOVEL_RUBY) { m -> "${m.groupValues[1]}（${m.groupValues[2]}）" }
    .replace(NOVEL_JUMPURI) { m -> m.groupValues[1] }
    .replace(NOVEL_CHAPTER) { m -> "\n${m.groupValues[1]}\n" }
    .replace("[newpage]", "\n\n")
    .replace(NOVEL_PIXIV_IMAGE, "")
    .replace(NOVEL_UPLOADED_IMAGE, "")
    .replace(NOVEL_JUMP, "")
    .replace(Regex("\n{3,}"), "\n\n")
    .trim()

internal fun PixivTrendTag.toTrendingTag(): SourceTrendingTag? {
    val thumb = illust.imageUrls.large.ifBlank { illust.imageUrls.medium }.ifBlank { illust.imageUrls.squareMedium }
    if (tag.isBlank() || thumb.isBlank()) return null
    return SourceTrendingTag(
        name = tag,
        translatedName = translatedName,
        thumbnailUrl = thumb,
        width = illust.width,
        height = illust.height,
    )
}

/**
 * 人气预览作品 → 标签代表图。响应按人气序，先出现的标签先占图（人气最高的作品当代表）。
 * 查不到的作品（tags 全空）不参与。
 */
internal fun tagThumbnails(illusts: List<PixivAppIllust>): Map<String, String> {
    val thumbs = LinkedHashMap<String, String>()
    for (illust in illusts) {
        val thumb = pixivTagThumb(illust.imageUrls.squareMedium, illust.imageUrls.medium)
        if (thumb.isBlank()) continue
        for (tag in illust.tags) {
            if (tag.name.isNotBlank()) thumbs.putIfAbsent(tag.name, thumb)
        }
    }
    return thumbs
}

private const val SQUARE_THUMB_170 = "https://i.pximg.net/c/170x170_90_a2/"
private const val SQUARE_THUMB_540 = "https://i.pximg.net/c/540x540_70/"

/**
 * 标签卡缩略图档位：接口给的 square_medium 是 170 方裁，卡片槽位 ~500px 会糊——
 * 前缀改写成 540 方裁（同文件 _square1200，实测 200，pixiv 给 pixpedia 标签图即此形态）。
 * 形态不认识退 medium（540 档，比例图由卡片方裁），再退原样——宁可糊不可裂。
 */
internal fun pixivTagThumb(square: String, medium: String): String = when {
    square.startsWith(SQUARE_THUMB_170) -> SQUARE_THUMB_540 + square.removePrefix(SQUARE_THUMB_170)
    medium.isNotBlank() -> medium
    else -> square
}
