package com.piku.client.core.download

import com.piku.client.core.model.AppError
import com.piku.client.core.model.Work
import com.piku.client.core.model.WorkKind
import com.piku.client.core.model.WorkKey
import com.piku.client.core.model.WorkSource
import com.piku.client.core.model.key
import com.piku.client.core.network.image.ImageRelayInterceptor
import com.piku.client.core.source.ContentSource
import com.piku.client.core.source.SourceFacetGroup
import com.piku.client.core.source.SourceFeed
import com.piku.client.core.source.SourceLazyPages
import com.piku.client.core.source.SourcePage
import com.piku.client.core.source.SourceRegistry
import com.piku.client.core.source.SourceScope
import com.piku.client.core.source.SourceWorkOpen
import com.piku.client.core.source.SourceWorkPage
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.asResponseBody
import okio.Buffer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.IOException
import java.util.concurrent.atomic.AtomicInteger

class DownloadRepositoryTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private fun work(id: Long = 100L, source: WorkSource = WorkSource.EHENTAI): Work = Work(
        id = id,
        authorId = 0L,
        authorName = "uploader",
        authorAvatarUrl = null,
        categoryCd = 0,
        categoryName = "",
        title = "gallery-$id",
        thumbnailUrl = "https://example.test/thumb/$id.jpg",
        imageCount = 3,
        r18 = false,
        source = source,
        kind = WorkKind.ILLUST,
        sourceKey = "abcdef0123",
    )

    private fun response(request: Request, code: Int = 200, body: ByteArray, contentType: String): Response =
        Response.Builder()
            .request(request)
            .protocol(Protocol.HTTP_1_1)
            .code(code)
            .message(if (code == 200) "OK" else "ERR")
            .body(Buffer().write(body).asResponseBody(contentType.toMediaType()))
            .build()

    private fun repository(
        store: FakeDownloadStore,
        source: ContentSource,
        client: OkHttpClient,
        storage: DownloadStorage = DownloadStorage(tempFolder.newFolder()),
        now: () -> Long = { 1_000L },
    ): DownloadRepository = DownloadRepository(
        store = store,
        sourceRegistry = SourceRegistry(setOf(source)),
        imageClient = client,
        storage = storage,
        serviceLauncher = DownloadServiceLauncher {},
        clock = DownloadClock { now() },
    )

    private suspend fun awaitStatus(
        repository: DownloadRepository,
        key: WorkKey,
        status: DownloadStatus,
    ): DownloadItem = withTimeout(5_000L) {
        repository.observe(key).first { it?.status == status }!!
    }

    @Test
    fun `download stores every page and skips work when already completed`() = runBlocking {
        val pages = List(3) { index ->
            SourceWorkPage(url = "https://img.test/page-$index.jpg")
        }
        val calls = mutableListOf<String>()
        val directHeaders = mutableListOf<String?>()
        val source = FakeSource(
            table = { Result.success(pages) },
            resolve = { _, index, _ -> Result.success(pages[index]) },
        )
        val client = OkHttpClient.Builder().addInterceptor { chain ->
            val url = chain.request().url.toString()
            calls += url
            directHeaders += chain.request().header(ImageRelayInterceptor.BYPASS_HEADER)
            response(chain.request(), body = url.toByteArray(), contentType = "image/jpeg")
        }.build()
        val store = FakeDownloadStore()
        val storage = DownloadStorage(tempFolder.newFolder())
        val repository = repository(store, source, client, storage)
        val work = work()

        repository.enqueue(work)
        val done = awaitStatus(repository, work.key, DownloadStatus.COMPLETED)

        assertEquals(3, done.pageCount)
        assertEquals(3, done.donePages)
        assertEquals(3, calls.size)
        assertTrue(directHeaders.all { it == "1" })
        val rows = store.pages(work.key)
        assertEquals(listOf(0, 1, 2), rows.map { it.ordinal })
        assertTrue(rows.all { storage.file(work.key, it.fileName).isFile })
        assertTrue(done.bytes > 0)
        assertNotNull(done.coverUri)

        repository.enqueue(work)
        Thread.sleep(100)
        assertEquals(3, calls.size)
        assertEquals(DownloadStatus.COMPLETED, store.get(work.key)?.status?.let(DownloadStatus::valueOf))
    }

    @Test
    fun `failed page is retried on resume without redownloading completed pages`() = runBlocking {
        val pages = List(3) { index ->
            SourceWorkPage(url = "https://img.test/page-$index.jpg")
        }
        val failingPage = AtomicInteger(1)
        val failPageTwo = MutableStateFlow(true)
        val requests = mutableListOf<String>()
        val source = FakeSource(
            table = { Result.success(pages) },
            resolve = { _, index, _ ->
                val i = index
                if (i == failingPage.get() && failPageTwo.value) {
                    Result.failure(AppError.Network)
                } else {
                    Result.success(pages[i])
                }
            },
        )
        val client = OkHttpClient.Builder().addInterceptor { chain ->
            val url = chain.request().url.toString()
            requests += url
            if (url.contains("page-1") && failPageTwo.value) {
                response(chain.request(), code = 500, body = ByteArray(0), contentType = "text/plain")
            } else {
                response(chain.request(), body = url.toByteArray(), contentType = "image/jpeg")
            }
        }.build()
        val store = FakeDownloadStore()
        val repository = repository(store, source, client)
        val work = work()

        repository.enqueue(work)
        val failed = awaitStatus(repository, work.key, DownloadStatus.FAILED)
        assertEquals(2, failed.donePages)
        assertEquals(1, failed.failedPages)
        assertEquals(listOf(0, 2), store.pages(work.key).map { it.ordinal })
        val firstRunRequests = requests.toList()
        assertEquals(2, firstRunRequests.size)

        failPageTwo.value = false
        repository.enqueue(work)
        val completed = awaitStatus(repository, work.key, DownloadStatus.COMPLETED)
        assertEquals(3, completed.donePages)
        assertEquals(0, completed.failedPages)
        assertEquals(3, store.pages(work.key).size)
        val secondRunRequests = requests.drop(firstRunRequests.size)
        assertEquals(listOf("https://img.test/page-1.jpg"), secondRunRequests)
    }

    @Test
    fun `fatal resolve error stops the whole work`() = runBlocking {
        val pages = List(3) { index ->
            SourceWorkPage(url = "https://img.test/page-$index.jpg")
        }
        val resolveCalls = AtomicInteger(0)
        val source = FakeSource(
            table = { Result.success(pages) },
            resolve = { _, _, _ ->
                resolveCalls.incrementAndGet()
                Result.failure(AppError.LoginRequired)
            },
        )
        val client = OkHttpClient.Builder().addInterceptor { chain ->
            response(chain.request(), body = "x".toByteArray(), contentType = "image/jpeg")
        }.build()
        val store = FakeDownloadStore()
        val repository = repository(store, source, client)
        val work = work()

        repository.enqueue(work)
        val failed = awaitStatus(repository, work.key, DownloadStatus.FAILED)

        assertEquals(0, failed.donePages)
        assertEquals(3, failed.failedPages)
        assertEquals(1, resolveCalls.get())
        assertTrue(store.pages(work.key).isEmpty())
    }

    @Test
    fun `non image response is rejected and leaves no page`() = runBlocking {
        val page = SourceWorkPage(url = "https://img.test/blocked.jpg")
        val source = FakeSource(
            table = { Result.success(listOf(page)) },
            resolve = { _, _, _ -> Result.success(page) },
        )
        val client = OkHttpClient.Builder().addInterceptor { chain ->
            response(chain.request(), body = "<html>blocked</html>".toByteArray(), contentType = "text/html")
        }.build()
        val store = FakeDownloadStore()
        val repository = repository(store, source, client)
        val work = work()

        repository.enqueue(work)
        val failed = awaitStatus(repository, work.key, DownloadStatus.FAILED)

        assertEquals(1, failed.failedPages)
        assertTrue(store.pages(work.key).isEmpty())
        assertNull(store.get(work.key)?.coverFileName)
        val dir = DownloadStorage(tempFolder.root).workDir(work.key)
        assertFalse(dir.walkTopDown().any { it.isFile && it.name.endsWith(".part") })
    }

    @Test
    fun `delete removes metadata and downloaded files`() = runBlocking {
        val page = SourceWorkPage(url = "https://img.test/page.jpg")
        val source = FakeSource(
            table = { Result.success(listOf(page)) },
            resolve = { _, _, _ -> Result.success(page) },
        )
        val client = OkHttpClient.Builder().addInterceptor { chain ->
            response(chain.request(), body = "image".toByteArray(), contentType = "image/jpeg")
        }.build()
        val store = FakeDownloadStore()
        val storageRoot = tempFolder.newFolder()
        val storage = DownloadStorage(storageRoot)
        val repository = DownloadRepository(
            store = store,
            sourceRegistry = SourceRegistry(setOf(source)),
            imageClient = client,
            storage = storage,
            serviceLauncher = DownloadServiceLauncher {},
            clock = DownloadClock { 1_000L },
        )
        val work = work()
        repository.enqueue(work)
        awaitStatus(repository, work.key, DownloadStatus.COMPLETED)
        assertTrue(storage.workDir(work.key).exists())

        repository.delete(work.key)

        assertNull(store.get(work.key))
        assertTrue(store.pages(work.key).isEmpty())
        assertFalse(storage.workDir(work.key).exists())
    }

    private class FakeSource(
        private val table: suspend (Work) -> Result<List<SourceWorkPage>>,
        private val resolve: suspend (Work, Int, Boolean) -> Result<SourceWorkPage> = { _, _, _ ->
            Result.failure(IOException("unused"))
        },
    ) : ContentSource {

        override val id: WorkSource = WorkSource.EHENTAI

        override val labelRes: Int = 0

        override val feeds: List<SourceFeed> = emptyList()

        override val facets: List<SourceFacetGroup> = emptyList()

        override val supportsImageDownload = true

        override val lazyPages: SourceLazyPages = object : SourceLazyPages {
            override suspend fun pageTable(work: Work): Result<List<SourceWorkPage>> = table(work)

            override suspend fun resolvePage(work: Work, index: Int, force: Boolean): Result<SourceWorkPage> =
                resolve(work, index, force)
        }

        override suspend fun page(
            feedId: String,
            facets: Map<String, String>,
            page: Int,
            scope: SourceScope?,
        ): Result<SourcePage> = Result.failure(AppError.NotFound)

        override fun open(work: Work): SourceWorkOpen = SourceWorkOpen.InAppViewer

        override suspend fun workPages(work: Work): Result<List<SourceWorkPage>> = table(work)
    }
}

private class FakeDownloadStore : DownloadStore {
    private val works = MutableStateFlow<List<DownloadEntity>>(emptyList())
    private val pageMap = MutableStateFlow<Map<String, List<DownloadPageEntity>>>(emptyMap())

    override fun observeAll(): Flow<List<DownloadEntity>> = works

    override fun observe(key: WorkKey): Flow<DownloadEntity?> =
        works.map { rows -> rows.firstOrNull { it.source == key.source.name && it.workId == key.workId } }

    override suspend fun all(): List<DownloadEntity> = works.value

    override suspend fun get(key: WorkKey): DownloadEntity? =
        works.value.firstOrNull { it.source == key.source.name && it.workId == key.workId }

    override suspend fun firstQueued(): DownloadEntity? =
        works.value.filter { it.status == DownloadStatus.QUEUED.name }
            .minByOrNull { it.createdAt }

    override suspend fun upsert(entity: DownloadEntity) {
        works.update { rows ->
            rows.filterNot { it.source == entity.source && it.workId == entity.workId } + entity
        }
    }

    override suspend fun delete(key: WorkKey) {
        val id = key.toString()
        works.update { rows -> rows.filterNot { it.source == key.source.name && it.workId == key.workId } }
        pageMap.update { it - id }
    }

    override suspend fun pages(key: WorkKey): List<DownloadPageEntity> =
        pageMap.value[key.toString()].orEmpty()

    override suspend fun savePage(work: DownloadEntity, page: DownloadPageEntity) {
        upsert(work)
        val id = WorkKey(WorkSource.valueOf(work.source), work.workId).toString()
        pageMap.update { current ->
            val list = current[id].orEmpty().filterNot { it.ordinal == page.ordinal } + page
            current + (id to list.sortedBy { it.ordinal })
        }
    }

    override suspend fun deletePage(key: WorkKey, ordinal: Int) {
        val id = key.toString()
        pageMap.update { current ->
            current + (id to current[id].orEmpty().filterNot { it.ordinal == ordinal })
        }
    }
}
