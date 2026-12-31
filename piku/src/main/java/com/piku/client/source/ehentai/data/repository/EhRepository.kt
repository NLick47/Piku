package com.piku.client.source.ehentai.data.repository

import com.piku.client.core.model.AppError
import com.piku.client.core.model.Work
import com.piku.client.core.model.WorkKind
import com.piku.client.core.model.WorkSource
import com.piku.client.core.network.http.RequestPacer
import com.piku.client.core.source.ArchiveExportError
import com.piku.client.core.source.SourceArchiveOption
import com.piku.client.core.source.SourceArchiveOptions
import com.piku.client.core.source.SourceArchiveRequest
import com.piku.client.core.source.SourceLazyPages
import com.piku.client.core.source.SourcePage
import com.piku.client.core.source.SourceWorkPage
import com.piku.client.source.ehentai.data.auth.EhSessionStore
import com.piku.client.source.ehentai.data.remote.EhApi
import com.piku.client.source.ehentai.data.remote.EhArchiveParser
import com.piku.client.source.ehentai.data.remote.EhConfig
import com.piku.client.source.ehentai.data.remote.EhCookieJar
import com.piku.client.source.ehentai.data.remote.EhDetail
import com.piku.client.source.ehentai.data.remote.EhDetailParser
import com.piku.client.source.ehentai.data.remote.EhGalleryMeta
import com.piku.client.source.ehentai.data.remote.EhHtml
import com.piku.client.source.ehentai.data.remote.EhListParser
import com.piku.client.source.ehentai.data.remote.EhListItem
import com.piku.client.source.ehentai.data.remote.EhPageData
import com.piku.client.source.ehentai.data.remote.EhPageParser
import com.piku.client.source.ehentai.data.remote.EhSite
import com.piku.client.source.ehentai.data.remote.EhUrl
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.FormBody
import okhttp3.Request
import okhttp3.Response
import java.io.IOException
import javax.inject.Inject
import javax.inject.Named
import javax.inject.Singleton

@Singleton
class EhRepository @Inject constructor(
    @Named(EhConfig.CLIENT_NAME) private val client: OkHttpClient,
    private val api: EhApi,
    private val pacer: RequestPacer,
    private val session: EhSessionStore,
    private val cookieJar: EhCookieJar,
) : SourceLazyPages {

    private data class CachedDetail(val detail: EhDetail, val at: Long)
    private data class CachedPage(val url: String, val width: Int, val height: Int, val at: Long)
    private class CursorState {
        val cursors: MutableMap<Int, String?> = mutableMapOf(0 to null)
    }

    private val cacheLock = Any()
    private val detailLock = Mutex()
    private val resolveLock = Mutex()
    private val tokenLock = Mutex()
    private val cursorLock = Mutex()

    private var cacheSite: EhSite? = null
    private val detailCache = HashMap<Long, CachedDetail>()
    private val previewCache = HashMap<Long, MutableMap<Int, String>>()
    private val previewChunks = HashMap<Long, MutableSet<Int>>()
    private val showKeyCache = HashMap<Long, String>()
    private val nlCache = HashMap<Pair<Long, Int>, String>()
    private val pageCache = HashMap<Pair<Long, Int>, CachedPage>()
    private val tokenCache = HashMap<Long, String>()

    private val cursorStates = object : LinkedHashMap<String, CursorState>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, CursorState>?): Boolean =
            size > MAX_CURSOR_STATES
    }

    private fun activeSite(): EhSite {
        val site = session.site.value
        synchronized(cacheLock) {
            if (cacheSite != site) {
                cacheSite = site
                detailCache.clear()
                previewCache.clear()
                previewChunks.clear()
                showKeyCache.clear()
                nlCache.clear()
                pageCache.clear()
                tokenCache.clear()
                cursorStates.clear()
            }
        }
        return site
    }

    suspend fun loadLatest(
        categoryMask: Int,
        languageTag: String?,
        minRating: Int,
        page: Int,
    ): Result<SourcePage> {
        val site = activeSite()
        return loadCursorList(
            site = site,
            key = "${site.key}:latest:$categoryMask:${languageTag.orEmpty()}:$minRating",
            page = page,
        ) { next ->
            EhUrl.search(
                site = site,
                query = "",
                categoryMask = categoryMask,
                languageTag = languageTag,
                minRating = minRating,
                next = next,
            )
        }
    }

    suspend fun search(
        query: String,
        categoryMask: Int,
        languageTag: String?,
        minRating: Int,
        page: Int,
    ): Result<SourcePage> {
        val site = activeSite()
        return loadCursorList(
            site = site,
            key = "${site.key}:search:${query.trim()}:$categoryMask:${languageTag.orEmpty()}:$minRating",
            page = page,
        ) { next ->
            EhUrl.search(
                site = site,
                query = query,
                categoryMask = categoryMask,
                languageTag = languageTag,
                minRating = minRating,
                next = next,
            )
        }
    }

    suspend fun searchTag(tag: String, page: Int): Result<SourcePage> {
        val site = activeSite()
        return loadCursorList(
            site = site,
            key = "${site.key}:tag:$tag",
            page = page,
        ) { next -> EhUrl.tag(site, tag, next) }
    }

    suspend fun loadPopular(): Result<SourcePage> {
        val site = activeSite()
        return ehResult {
            val html = executeGet(EhUrl.popular(site), site.rootUrl, site)
            val parsed = EhListParser.parse(html)
            SourcePage(items = fetchWorks(parsed.items, site), hasNext = false)
        }
    }

    suspend fun loadToplist(page: Int): Result<SourcePage> {
        val site = activeSite()
        return ehResult {
            val html = executeGet(EhUrl.toplist(site, page), site.rootUrl, site)
            val parsed = EhListParser.parse(html)
            val works = fetchWorks(parsed.items, site)
            SourcePage(
                items = works,
                hasNext = works.isNotEmpty() && page < EhConfig.TOPLIST_MAX_PAGES - 1,
            )
        }
    }

    private suspend fun loadCursorList(
        site: EhSite,
        key: String,
        page: Int,
        buildUrl: (String?) -> String,
    ): Result<SourcePage> = ehResult {
        cursorLock.withLock {
            val state = synchronized(cacheLock) {
                if (page == 0) {
                    CursorState().also { cursorStates[key] = it }
                } else {
                    cursorStates.getOrPut(key) { CursorState() }
                }
            }
            val cursor: String? = if (page == 0) {
                null
            } else {
                synchronized(cacheLock) { state.cursors[page] } ?: throw AppError.Parse
            }
            val html = executeGet(buildUrl(cursor), site.rootUrl, site)
            val parsed = EhListParser.parse(html)
            val works = fetchWorks(parsed.items, site)
            val next = parsed.nextCursor?.takeIf { parsed.items.isNotEmpty() && it.isNotBlank() }
            synchronized(cacheLock) {
                if (next != null) state.cursors[page + 1] = next else state.cursors.remove(page + 1)
            }
            SourcePage(
                items = works,
                hasNext = next != null && works.isNotEmpty(),
                nextCursor = next,
            )
        }
    }

    private suspend fun fetchWorks(items: List<EhListItem>, site: EhSite): List<Work> {
        if (items.isEmpty()) return emptyList()
        val metas = try {
            api.gdata(items.map { it.gid to it.token }, site)
        } catch (e: CancellationException) {
            throw e
        } catch (e: AppError) {
            if (e is AppError.ChallengeRequired || e is AppError.IpBanned || e is AppError.LoginRequired) throw e
            emptyList()
        }
        val byGid = metas.associateBy { it.gid }
        return items.map { item -> toWork(item, byGid[item.gid]) }
    }

    private fun toWork(item: EhListItem, meta: EhGalleryMeta?): Work {
        val gid = item.gid
        val token = meta?.token?.takeIf { GALLERY_TOKEN.matches(it) } ?: item.token
        val category = meta?.category?.takeIf { it.isNotBlank() } ?: item.category
        val title = meta?.title?.takeIf { it.isNotBlank() } ?: item.title.ifBlank { "#$gid" }
        val thumb = EhListParser.normalizeThumb(
            meta?.thumb?.takeIf { it.isNotBlank() } ?: item.thumb,
        )
        val uploader = meta?.uploader?.takeIf { it.isNotBlank() } ?: item.uploader
        val pages = meta?.pages?.takeIf { it > 0 } ?: item.pages
        return Work(
            id = gid,
            authorId = 0L,
            authorName = uploader,
            authorAvatarUrl = null,
            categoryCd = if (category.isBlank()) 0 else EhConfig.categoryBit(category),
            categoryName = category,
            title = title,
            thumbnailUrl = thumb,
            imageCount = pages,
            r18 = if (category.isBlank()) true else EhConfig.isAdultCategory(category),
            source = WorkSource.EHENTAI,
            kind = WorkKind.ILLUST,
            isManga = EhConfig.isMangaCategory(category),
            authorUser = uploader,
            sourceKey = token,
        )
    }

    suspend fun detail(work: Work): Result<EhDetail> {
        val site = activeSite()
        return ehResult { requireDetail(work, site) }
    }

    suspend fun archiveOptions(work: Work): Result<SourceArchiveOptions> = archiveResult {
        if (!cookieJar.hasIdentity()) throw AppError.LoginRequired
        val site = activeSite()
        val detail = requireDetail(work, site)
        val token = galleryToken(work, site)
        val referer = EhUrl.gallery(site, work.id, token)
        val archiveUrl = if (detail.archiveUrl.isBlank()) {
            EhUrl.archive(site, work.id, token)
        } else {
            EhUrl.absolute(site, detail.archiveUrl)
        }
        val html = executeGet(archiveUrl, referer, site)
        EhArchiveParser.parseList(html)
    }

    suspend fun requestArchive(
        work: Work,
        option: SourceArchiveOption,
    ): Result<SourceArchiveRequest> = archiveResult {
        if (!cookieJar.hasIdentity()) throw AppError.LoginRequired
        val site = activeSite()
        val token = galleryToken(work, site)
        val referer = EhUrl.gallery(site, work.id, token)
        val url = EhUrl.archive(site, work.id, token)
        fun form(): FormBody = FormBody.Builder().apply {
            if (option.isHAtH) {
                add("hathdl_xres", option.id)
            } else {
                add("dltype", option.id)
                add(
                    "dlcheck",
                    if (option.id == "org") "Download Original Archive" else "Download Resample Archive",
                )
            }
        }.build()
        var html = executePostForm(url, form(), referer, site)
        EhArchiveParser.checkArchiveErrors(html)
        var link = EhArchiveParser.parseDownloadUrl(html, site)
        if (link == null && !option.isHAtH) {
            delay(1000)
            html = executePostForm(url, form(), referer, site)
            EhArchiveParser.checkArchiveErrors(html)
            link = EhArchiveParser.parseDownloadUrl(html, site)
        }
        when {
            link != null -> SourceArchiveRequest.Download(link)
            option.isHAtH -> SourceArchiveRequest.Requested
            else -> throw ArchiveExportError.Unavailable
        }
    }

    override suspend fun pageTable(work: Work): Result<List<SourceWorkPage>> {
        val site = activeSite()
        return ehResult {
            val detail = requireDetail(work, site)
            val total = detail.pages.takeIf { it > 0 } ?: throw AppError.Unavailable
            List(total) { index ->
                if (index == 0 && work.thumbnailUrl.isNotBlank()) {
                    SourceWorkPage(url = work.thumbnailUrl)
                } else {
                    SourceWorkPage(url = "")
                }
            }
        }
    }

    private suspend fun requireDetail(work: Work, site: EhSite): EhDetail = detailLock.withLock {
        val now = System.currentTimeMillis()
        synchronized(cacheLock) {
            detailCache[work.id]?.takeIf { now - it.at < EhConfig.DETAIL_TTL_MS }
        }?.let { return@withLock it.detail }
        val token = galleryToken(work, site)
        val html = executeGet(EhUrl.gallery(site, work.id, token), site.rootUrl, site)
        val detail = EhDetailParser.parse(html, work.id)
        synchronized(cacheLock) {
            detailCache[work.id] = CachedDetail(detail, now)
            while (detailCache.size > MAX_DETAIL_CACHE) {
                detailCache.remove(detailCache.keys.first())
            }
            val map = previewCache.getOrPut(work.id) { HashMap() }
            detail.previews.forEach { map[it.position] = it.pageToken }
            previewChunks.getOrPut(work.id) { mutableSetOf() }.add(0)
        }
        detail
    }

    private suspend fun ensurePreviewChunk(work: Work, token: String, chunk: Int, site: EhSite) {
        val already = synchronized(cacheLock) {
            previewChunks[work.id]?.contains(chunk) == true
        }
        if (already) return
        detailLock.withLock {
            val fetched = synchronized(cacheLock) {
                previewChunks[work.id]?.contains(chunk) == true
            }
            if (fetched) return@withLock
            val url = EhUrl.gallery(site, work.id, token, previewChunk = chunk)
            val html = executeGet(url, EhUrl.gallery(site, work.id, token), site)
            val previews = EhDetailParser.parsePreviews(html, work.id)
            synchronized(cacheLock) {
                val map = previewCache.getOrPut(work.id) { HashMap() }
                previews.forEach { map[it.position] = it.pageToken }
                previewChunks.getOrPut(work.id) { mutableSetOf() }.add(chunk)
            }
        }
    }

    private suspend fun pageTokenFor(work: Work, token: String, index: Int, site: EhSite): String {
        synchronized(cacheLock) { previewCache[work.id]?.get(index) }?.let { return it }
        val chunk = index / EhConfig.PREVIEW_PAGE_SIZE
        ensurePreviewChunk(work, token, chunk, site)
        return synchronized(cacheLock) { previewCache[work.id]?.get(index) } ?: throw AppError.Parse
    }

    override suspend fun resolvePage(work: Work, index: Int, force: Boolean): Result<SourceWorkPage> {
        val site = activeSite()
        return ehResult {
            if (index < 0) throw AppError.Parse
            resolveLock.withLock {
                val key = work.id to index
                val now = System.currentTimeMillis()
                if (!force) {
                    synchronized(cacheLock) {
                        pageCache[key]?.takeIf { now - it.at < EhConfig.PAGE_URL_TTL_MS }
                    }?.let { cached ->
                        return@withLock SourceWorkPage(
                            url = cached.url,
                            fullUrl = cached.url,
                            originalUrl = "",
                            width = cached.width,
                            height = cached.height,
                        )
                    }
                }
                val token = galleryToken(work, site)
                val pToken = pageTokenFor(work, token, index, site)
                val showKey = synchronized(cacheLock) { showKeyCache[work.id] }
                val userAgent = EhConfig.USER_AGENT
                val previousUrl = if (force) {
                    synchronized(cacheLock) { pageCache[key]?.url }
                } else {
                    null
                }
                var data = fetchFreshPage(work, token, index, pToken, showKey, site, userAgent)
                if (force && data != null && previousUrl != null && sameImageNode(data.imageUrl, previousUrl)) {
                    switchImageNode(work, token, index, pToken, site, userAgent, previousUrl)?.let { data = it }
                }
                val pageData = data ?: throw AppError.Parse
                if (EhPageParser.isQuotaUrl(pageData.imageUrl)) throw AppError.QuotaExceeded
                pageData.showKey?.takeIf { it.isNotBlank() }?.let {
                    synchronized(cacheLock) { showKeyCache[work.id] = it }
                }
                pageData.nlToken?.takeIf { it.isNotBlank() }?.let {
                    synchronized(cacheLock) { nlCache[key] = it }
                }
                synchronized(cacheLock) {
                    pageCache[key] = CachedPage(
                        url = pageData.imageUrl,
                        width = pageData.width,
                        height = pageData.height,
                        at = now,
                    )
                    while (pageCache.size > MAX_PAGE_CACHE) {
                        pageCache.remove(pageCache.keys.first())
                    }
                }
                SourceWorkPage(
                    url = pageData.imageUrl,
                    fullUrl = pageData.imageUrl,
                    originalUrl = "",
                    width = pageData.width,
                    height = pageData.height,
                )
            }
        }
    }

    private fun sameImageNode(url: String?, previousUrl: String?): Boolean {
        if (url.isNullOrBlank() || previousUrl.isNullOrBlank()) return false
        return imageNode(url) == imageNode(previousUrl)
    }

    private fun imageNode(url: String): String? =
        url.toHttpUrlOrNull()?.let { "${it.host}:${it.port}" }

    private suspend fun switchImageNode(
        work: Work,
        token: String,
        index: Int,
        pToken: String,
        site: EhSite,
        userAgent: String,
        previousUrl: String,
    ): EhPageData? {
        val key = work.id to index
        val previousNode = imageNode(previousUrl)
        fun changed(data: EhPageData?): EhPageData? =
            data?.takeIf { imageNode(it.imageUrl) != previousNode }
        val cachedNl = synchronized(cacheLock) { nlCache[key] }
        if (!cachedNl.isNullOrBlank()) {
            changed(tryFetchPageHtml(work, token, index, pToken, cachedNl, site, userAgent))?.let { return it }
        }
        val htmlData = tryFetchPageHtml(work, token, index, pToken, null, site, userAgent) ?: return null
        changed(htmlData)?.let { return it }
        val freshNl = htmlData.nlToken?.takeIf { it.isNotBlank() } ?: return null
        synchronized(cacheLock) { nlCache[key] = freshNl }
        return changed(tryFetchPageHtml(work, token, index, pToken, freshNl, site, userAgent))
    }

    private suspend fun tryFetchPageHtml(
        work: Work,
        token: String,
        index: Int,
        pToken: String,
        nlToken: String?,
        site: EhSite,
        userAgent: String,
    ): EhPageData? = try {
        fetchPageHtml(work, token, index, pToken, nlToken, site, userAgent)
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        null
    }

    private suspend fun fetchFreshPage(
        work: Work,
        token: String,
        index: Int,
        pToken: String,
        showKey: String?,
        site: EhSite,
        userAgent: String,
    ): EhPageData? {
        if (!showKey.isNullOrBlank()) {
            try {
                api.showpage(work.id, index, pToken, showKey, site, userAgent)?.let { return it }
            } catch (e: CancellationException) {
                throw e
            } catch (e: AppError) {
                if (e is AppError.ChallengeRequired || e is AppError.IpBanned || e is AppError.LoginRequired) throw e
            } catch (_: Exception) {
            }
        }
        return fetchPageHtml(work, token, index, pToken, null, site, userAgent)
    }

    private suspend fun fetchPageHtml(
        work: Work,
        token: String,
        index: Int,
        pToken: String,
        nlToken: String?,
        site: EhSite,
        userAgent: String,
    ): EhPageData {
        val url = EhUrl.page(site, work.id, index, pToken, nlToken)
        val html = executeGet(url, EhUrl.gallery(site, work.id, token), site, userAgent)
        val data = EhPageParser.parseHtml(html)
        if (EhPageParser.isQuotaUrl(data.imageUrl)) throw AppError.QuotaExceeded
        return data
    }

    private suspend fun executeGet(
        url: String,
        referer: String,
        site: EhSite,
        userAgent: String? = null,
    ): String {
        pacer.await(WorkSource.EHENTAI, EhConfig.REQUEST_GAP_MS)
        val request = Request.Builder()
            .url(url)
            .header(EhConfig.REFERER_HEADER, referer)
            .header("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8")
            .apply { if (userAgent != null) header(EhConfig.USER_AGENT_HEADER, userAgent) }
            .build()
        client.newCall(request).execute().use { response ->
            return readResponse(response, site)
        }
    }

    private suspend fun executePostForm(
        url: String,
        form: FormBody,
        referer: String,
        site: EhSite,
    ): String {
        pacer.await(WorkSource.EHENTAI, EhConfig.REQUEST_GAP_MS)
        val request = Request.Builder()
            .url(url)
            .post(form)
            .header(EhConfig.REFERER_HEADER, referer)
            .header("Origin", site.origin)
            .header("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8")
            .build()
        client.newCall(request).execute().use { response ->
            return readResponse(response, site)
        }
    }

    private fun readResponse(response: Response, site: EhSite): String {
        if (response.header("cf-mitigated") == "challenge") throw AppError.ChallengeRequired
        val finalUrl = response.request.url.toString()
        val body = response.body?.string().orEmpty()
        if (finalUrl.contains("bounce_login.php")) throw AppError.LoginRequired
        EhHtml.checkErrors(body, finalUrl)
        if (!response.isSuccessful) {
            if (response.code == 404) throw AppError.Unavailable
            if (body.isBlank() && response.code in setOf(403, 503)) {
                throw if (site == EhSite.EXHENTAI) AppError.LoginRequired else AppError.IpBanned
            }
            throw AppError.Http(response.code)
        }
        if (body.isBlank()) {
            throw if (site == EhSite.EXHENTAI) AppError.LoginRequired else AppError.IpBanned
        }
        return body
    }

    private suspend fun galleryToken(work: Work, site: EhSite): String {
        val key = work.sourceKey.trim().lowercase()
        if (GALLERY_TOKEN.matches(key)) return key
        val match = PAGE_SOURCE_KEY.matchEntire(key) ?: throw AppError.Parse
        synchronized(cacheLock) { tokenCache[work.id] }?.let { return it }
        return tokenLock.withLock {
            synchronized(cacheLock) { tokenCache[work.id] } ?: run {
                val pageToken = match.groupValues[1]
                val page = match.groupValues[2].toIntOrNull() ?: throw AppError.Parse
                val token = api.gtoken(work.id, pageToken, page, site) ?: throw AppError.Parse
                synchronized(cacheLock) { tokenCache[work.id] = token }
                token
            }
        }
    }

    fun webUrl(work: Work): String {
        val site = activeSite()
        val key = work.sourceKey.trim().lowercase()
        return when {
            GALLERY_TOKEN.matches(key) -> EhUrl.gallery(site, work.id, key)
            else -> PAGE_SOURCE_KEY.matchEntire(key)?.let { m ->
                EhUrl.pageFromUrlParts(
                    site,
                    work.id,
                    m.groupValues[2].toIntOrNull() ?: 1,
                    m.groupValues[1],
                )
            } ?: (site.rootUrl + "g/${work.id}/")
        }
    }

    fun uploaderUrl(name: String): String = EhUrl.uploader(activeSite(), name)

    private suspend fun <T> ehResult(block: suspend () -> T): Result<T> = try {
        Result.success(withContext(Dispatchers.IO) { block() })
    } catch (e: CancellationException) {
        throw e
    } catch (e: AppError) {
        Result.failure(e)
    } catch (e: IOException) {
        Result.failure(AppError.Network)
    } catch (e: Exception) {
        Result.failure(AppError.Parse)
    }

    private suspend fun <T> archiveResult(block: suspend () -> T): Result<T> = try {
        Result.success(withContext(Dispatchers.IO) { block() })
    } catch (e: CancellationException) {
        throw e
    } catch (e: AppError) {
        Result.failure(e)
    } catch (e: ArchiveExportError) {
        Result.failure(e)
    } catch (e: IOException) {
        Result.failure(AppError.Network)
    } catch (e: Exception) {
        Result.failure(AppError.Parse)
    }

    private companion object {
        val GALLERY_TOKEN = Regex("^[0-9a-f]{10}$")
        val PAGE_SOURCE_KEY = Regex("^s:([0-9a-f]{10}):(\\d+)$")
        const val MAX_DETAIL_CACHE = 8
        const val MAX_PAGE_CACHE = 300
        const val MAX_CURSOR_STATES = 24
    }
}
