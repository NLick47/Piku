package com.piku.client.core.download

import com.piku.client.core.model.AppError
import com.piku.client.core.model.Work
import com.piku.client.core.model.WorkKey
import com.piku.client.core.model.WorkKind
import com.piku.client.core.model.WorkSource
import com.piku.client.core.model.decodeWorkId
import com.piku.client.core.model.key
import com.piku.client.core.network.image.ImageRelayInterceptor
import com.piku.client.core.source.ContentSource
import com.piku.client.core.source.SourceRegistry
import com.piku.client.core.source.SourceWorkPage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.Callback
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Named
import javax.inject.Singleton
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.suspendCancellableCoroutine

fun interface DownloadClock {
    fun now(): Long
}

fun interface DownloadServiceLauncher {
    fun ensureRunning()
}

@Singleton
class DownloadRepository @Inject constructor(
    private val store: DownloadStore,
    private val sourceRegistry: SourceRegistry,
    @Named("image") private val imageClient: OkHttpClient,
    private val storage: DownloadStorage,
    private val serviceLauncher: DownloadServiceLauncher,
    private val clock: DownloadClock,
) {

    private data class FetchedImage(val bytes: Long, val extension: String)

    private data class SavedPage(
        val fileName: String,
        val bytes: Long,
        val width: Int,
        val height: Int,
    )

    private data class Progress(
        val donePages: Int,
        val bytes: Long,
        val coverFileName: String?,
    )

    private val downloadClient: OkHttpClient = imageClient.newBuilder()
        .callTimeout(DOWNLOAD_CALL_TIMEOUT_MS, TimeUnit.MILLISECONDS)
        .build()

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val wakeups = Channel<Unit>(Channel.CONFLATED)
    private val stateMutex = Mutex()
    private val initialized = CompletableDeferred<Unit>()
    private var activeKey: WorkKey? = null
    private var activeTask: Job? = null

    init {
        scope.launch {
            try {
                stateMutex.withLock {
                    val active = store.all().filter { it.isActive() }
                    active.forEach {
                        store.upsert(it.copy(status = DownloadStatus.PAUSED.name, updatedAt = clock.now()))
                    }
                }
                initialized.complete(Unit)
            } catch (e: Throwable) {
                initialized.completeExceptionally(e)
            }
            for (ignored in wakeups) {
                drainQueue()
            }
        }
    }

    fun observeAll(): Flow<List<DownloadItem>> =
        store.observeAll().map { rows -> rows.mapNotNull { it.toItemOrNull() } }

    fun observe(key: WorkKey): Flow<DownloadItem?> =
        store.observe(key).map { it?.toItemOrNull() }

    suspend fun enqueue(work: Work) = withContext(Dispatchers.IO) {
        initialized.await()
        val key = work.key
        var queued = false
        stateMutex.withLock {
            val existing = store.get(key)
            if (existing == null) {
                store.upsert(work.toEntity(DownloadStatus.QUEUED, clock.now()))
                queued = true
            } else if (existing.status.resumableOrNew()) {
                store.upsert(
                    existing.mergeFrom(work).copy(
                        status = DownloadStatus.QUEUED.name,
                        failedPages = 0,
                        error = null,
                        updatedAt = clock.now(),
                    ),
                )
                queued = true
            }
        }
        if (queued) {
            serviceLauncher.ensureRunning()
            wakeups.trySend(Unit)
        }
    }

    suspend fun pause(key: WorkKey) = withContext(Dispatchers.IO) {
        initialized.await()
        val task = stateMutex.withLock {
            val existing = store.get(key) ?: return@withLock null
            if (!existing.status.isActiveName()) return@withLock null
            store.upsert(
                existing.copy(
                    status = DownloadStatus.PAUSED.name,
                    updatedAt = clock.now(),
                ),
            )
            if (activeKey == key) activeTask else null
        }
        if (task != null) {
            task.cancel()
            task.join()
        }
    }

    suspend fun pauseAll() = withContext(Dispatchers.IO) {
        initialized.await()
        val task = stateMutex.withLock {
            val active = store.all().filter { it.status.isActiveName() }
            active.forEach {
                store.upsert(
                    it.copy(status = DownloadStatus.PAUSED.name, updatedAt = clock.now()),
                )
            }
            if (activeKey != null) activeTask else null
        }
        if (task != null) {
            task.cancel()
            task.join()
        }
    }

    suspend fun resumeAll() = withContext(Dispatchers.IO) {
        initialized.await()
        var queued = false
        stateMutex.withLock {
            val resumable = store.all().filter { it.status.isResumableName() }
            resumable.forEach {
                store.upsert(
                    it.copy(
                        status = DownloadStatus.QUEUED.name,
                        failedPages = 0,
                        error = null,
                        updatedAt = clock.now(),
                    ),
                )
                queued = true
            }
        }
        if (queued) {
            serviceLauncher.ensureRunning()
            wakeups.trySend(Unit)
        }
    }

    suspend fun delete(key: WorkKey) = withContext(Dispatchers.IO) {
        initialized.await()
        val task = stateMutex.withLock {
            store.delete(key)
            if (activeKey == key) activeTask else null
        }
        if (task != null) {
            task.cancel()
            task.join()
        }
        storage.deleteWork(key)
    }

    suspend fun readerData(key: WorkKey): DownloadReaderData? = withContext(Dispatchers.IO) {
        initialized.await()
        val entity = store.get(key) ?: return@withContext null
        if (entity.status != DownloadStatus.COMPLETED.name) return@withContext null
        val pages = store.pages(key)
            .sortedBy { it.ordinal }
            .mapNotNull { page ->
                val file = storage.file(key, page.fileName)
                if (!file.isFile || file.length() <= 0L) return@mapNotNull null
                DownloadedPage(
                    ordinal = page.ordinal,
                    uri = storage.uri(file),
                    width = page.width,
                    height = page.height,
                    bytes = page.bytes,
                )
            }
        if (pages.isEmpty() || pages.size != entity.pageCount) return@withContext null
        DownloadReaderData(
            work = entity.toWork(),
            pages = pages,
        )
    }

    private suspend fun drainQueue() {
        while (true) {
            val launched: Pair<WorkKey, Job> = stateMutex.withLock<Pair<WorkKey, Job>?> {
                var result: Pair<WorkKey, Job>? = null
                while (result == null) {
                    val candidate = store.firstQueued() ?: break
                    val key = candidate.key()
                    val fresh = store.get(key) ?: continue
                    if (fresh.status != DownloadStatus.QUEUED.name) continue
                    val updated = fresh.copy(
                        status = DownloadStatus.DOWNLOADING.name,
                        failedPages = 0,
                        error = null,
                        updatedAt = clock.now(),
                    )
                    store.upsert(updated)
                    val task = scope.launch { runWork(key) }
                    activeKey = key
                    activeTask = task
                    result = key to task
                }
                result
            } ?: return
            val (key, task) = launched
            task.join()
            stateMutex.withLock {
                if (activeKey == key && activeTask === task) {
                    activeKey = null
                    activeTask = null
                }
            }
        }
    }

    private suspend fun runWork(key: WorkKey) {
        try {
            val entity = store.get(key) ?: return
            val work = entity.toWork()
            val source = sourceRegistry.byIdOrNull(work.source)
                ?: throw IOException("source unavailable")
            if (!source.supportsImageDownload) throw IOException("source does not support downloads")
            val table = source.workPages(work).getOrElse { throw it }
            if (table.isEmpty()) throw IOException("empty page table")

            val existing = store.pages(key)
            val existingByOrdinal = mutableMapOf<Int, DownloadPageEntity>()
            var done = 0
            var bytes = 0L
            var cover: String? = null
            existing.forEach { page ->
                val file = storage.file(key, page.fileName)
                if (page.ordinal in table.indices && file.isFile && file.length() > 0L) {
                    existingByOrdinal[page.ordinal] = page
                    done += 1
                    bytes += page.bytes
                    if (page.ordinal == 0) cover = page.fileName
                } else {
                    store.deletePage(key, page.ordinal)
                    if (page.ordinal !in table.indices) file.delete()
                }
            }

            val readyToDownload = stateMutex.withLock {
                val latest = store.get(key) ?: return@withLock false
                if (latest.status != DownloadStatus.DOWNLOADING.name) return@withLock false
                store.upsert(
                    latest.copy(
                        pageCount = table.size,
                        donePages = done,
                        bytes = bytes,
                        coverFileName = cover,
                        updatedAt = clock.now(),
                    ),
                )
                true
            }
            if (!readyToDownload) return

            var lastError: Throwable? = null
            var failedThisRun = 0
            var consecutiveFailures = 0
            var aborted = false

            for (index in table.indices) {
                currentCoroutineContext().ensureActive()
                if (index in existingByOrdinal) continue
                val downloaded = downloadPage(source, work, key, table, index)
                downloaded.fold(
                    onSuccess = { file ->
                        val progress = stateMutex.withLock {
                            val latest = store.get(key)
                            if (latest == null || latest.status != DownloadStatus.DOWNLOADING.name) {
                                null
                            } else {
                                val updated = latest.copy(
                                    donePages = latest.donePages + 1,
                                    bytes = latest.bytes + file.bytes,
                                    coverFileName = if (index == 0) {
                                        file.fileName
                                    } else {
                                        latest.coverFileName
                                    },
                                    updatedAt = clock.now(),
                                )
                                store.savePage(
                                    updated,
                                    DownloadPageEntity(
                                        source = key.source.name,
                                        workId = key.workId,
                                        ordinal = index,
                                        fileName = file.fileName,
                                        width = file.width,
                                        height = file.height,
                                        bytes = file.bytes,
                                    ),
                                )
                                Progress(
                                    donePages = updated.donePages,
                                    bytes = updated.bytes,
                                    coverFileName = updated.coverFileName,
                                )
                            }
                        }
                        if (progress == null) {
                            storage.file(key, file.fileName).delete()
                            return@fold
                        }
                        done = progress.donePages
                        bytes = progress.bytes
                        cover = progress.coverFileName
                        consecutiveFailures = 0
                    },
                    onFailure = { error ->
                        if (error is CancellationException) throw error
                        lastError = error
                        if (isFatal(error)) {
                            aborted = true
                            return@fold
                        }
                        failedThisRun += 1
                        consecutiveFailures += 1
                        stateMutex.withLock {
                            val latest = store.get(key) ?: return@withLock
                            if (latest.status == DownloadStatus.DOWNLOADING.name) {
                                store.upsert(
                                    latest.copy(
                                        failedPages = failedThisRun,
                                        error = error.message ?: error::class.simpleName,
                                        updatedAt = clock.now(),
                                    ),
                                )
                            }
                        }
                        if (consecutiveFailures >= MAX_CONSECUTIVE_PAGE_FAILURES) {
                            aborted = true
                        }
                    },
                )
                if (aborted) break
            }

            withContext(NonCancellable) {
                stateMutex.withLock {
                    val latest = store.get(key) ?: return@withLock
                    if (latest.status != DownloadStatus.DOWNLOADING.name) return@withLock
                    val completed = !aborted && done == table.size
                    store.upsert(
                        latest.copy(
                            status = if (completed) {
                                DownloadStatus.COMPLETED.name
                            } else {
                                DownloadStatus.FAILED.name
                            },
                            pageCount = table.size,
                            donePages = done,
                            bytes = bytes,
                            coverFileName = cover,
                            failedPages = if (completed) 0 else maxOf(failedThisRun, table.size - done),
                            error = if (completed) {
                                null
                            } else {
                                lastError?.let { it.message ?: it::class.simpleName } ?: "incomplete"
                            },
                            updatedAt = clock.now(),
                        ),
                    )
                }
            }
        } catch (e: CancellationException) {
            withContext(NonCancellable) {
                stateMutex.withLock {
                    val latest = store.get(key) ?: return@withLock
                    if (latest.status == DownloadStatus.DOWNLOADING.name) {
                        store.upsert(
                            latest.copy(
                                status = DownloadStatus.PAUSED.name,
                                updatedAt = clock.now(),
                            ),
                        )
                    }
                }
            }
        } catch (e: Throwable) {
            withContext(NonCancellable) {
                stateMutex.withLock {
                    val latest = store.get(key) ?: return@withLock
                    if (latest.status != DownloadStatus.DOWNLOADING.name) return@withLock
                    store.upsert(
                        latest.copy(
                            status = DownloadStatus.FAILED.name,
                            failedPages = maxOf(latest.failedPages, latest.pageCount - latest.donePages),
                            error = e.message ?: e::class.simpleName,
                            updatedAt = clock.now(),
                        ),
                    )
                }
            }
        }
    }

    private suspend fun downloadPage(
        source: ContentSource,
        work: Work,
        key: WorkKey,
        table: List<SourceWorkPage>,
        index: Int,
    ): Result<SavedPage> {
        var lastError: Throwable? = null
        val attempts = if (source.lazyPages != null) 2 else 1
        for (attempt in 0 until attempts) {
            currentCoroutineContext().ensureActive()
            val resolved = resolvePage(source, work, table, index, force = attempt > 0)
            if (resolved.isFailure) {
                val error = resolved.exceptionOrNull() ?: IOException("resolve failed")
                if (error is CancellationException) throw error
                lastError = error
                if (isFatal(error)) return Result.failure(error)
                if (attempt + 1 < attempts) {
                    delay(RETRY_DELAY_MS)
                    continue
                }
                break
            }
            val page = resolved.getOrThrow()
            val urls = pageDownloadUrls(page)
            if (urls.isEmpty()) {
                lastError = IOException("empty image url")
                if (attempt + 1 < attempts) {
                    delay(RETRY_DELAY_MS)
                    continue
                }
                break
            }
            for (url in urls) {
                currentCoroutineContext().ensureActive()
                val temp = storage.tempFile(key, index)
                temp.parentFile?.mkdirs()
                try {
                    val fetched = fetchImage(url, temp)
                    val target = storage.finalFile(key, index, fetched.extension)
                    if (target.exists()) target.delete()
                    if (!temp.renameTo(target)) {
                        temp.delete()
                        throw IOException("rename failed")
                    }
                    return Result.success(
                        SavedPage(
                            fileName = target.name,
                            bytes = fetched.bytes,
                            width = page.width,
                            height = page.height,
                        ),
                    )
                } catch (e: CancellationException) {
                    temp.delete()
                    throw e
                } catch (e: Throwable) {
                    temp.delete()
                    lastError = e
                }
            }
            if (attempt + 1 < attempts) delay(RETRY_DELAY_MS)
        }
        return Result.failure(lastError ?: IOException("download failed"))
    }

    private suspend fun resolvePage(
        source: ContentSource,
        work: Work,
        table: List<SourceWorkPage>,
        index: Int,
        force: Boolean,
    ): Result<SourceWorkPage> {
        val lazy = source.lazyPages
        if (lazy != null) {
            return lazy.resolvePage(work, index, force)
        }
        val page = table.getOrNull(index) ?: return Result.failure(IOException("page missing"))
        return if (pageDownloadUrls(page).isEmpty()) {
            Result.failure(IOException("empty image url"))
        } else {
            Result.success(page)
        }
    }

    private suspend fun fetchImage(url: String, temp: File): FetchedImage {
        val call = downloadClient.newCall(
            Request.Builder()
                .url(url)
                .header(ImageRelayInterceptor.BYPASS_HEADER, "1")
                .build(),
        )
        return suspendCancellableCoroutine { continuation ->
            continuation.invokeOnCancellation { call.cancel() }
            call.enqueue(object : Callback {
                override fun onFailure(call: Call, e: IOException) {
                    temp.delete()
                    if (!continuation.isCancelled) continuation.resumeWithException(e)
                }

                override fun onResponse(call: Call, response: Response) {
                    try {
                        response.use { resp ->
                            if (!resp.isSuccessful) throw IOException("HTTP ${resp.code}")
                            val body = resp.body
                            val contentType = resp.header("Content-Type")
                                ?.takeIf { it.isNotBlank() }
                                ?: body.contentType()?.toString().orEmpty()
                            if (!contentType.lowercase().startsWith("image/")) {
                                throw IOException("Not image: $contentType")
                            }
                            val expectedLength = body.contentLength()
                            val expectedHash = HASH_PATH.find(url)?.groupValues?.getOrNull(1)
                            val digest = expectedHash?.let { MessageDigest.getInstance("SHA-1") }
                            temp.parentFile?.mkdirs()
                            temp.outputStream().use { output ->
                                body.byteStream().use { input ->
                                    val buffer = ByteArray(64 * 1024)
                                    while (true) {
                                        val read = input.read(buffer)
                                        if (read < 0) break
                                        output.write(buffer, 0, read)
                                        digest?.update(buffer, 0, read)
                                    }
                                }
                            }
                            val bytes = temp.length()
                            if (bytes <= 0L) throw IOException("empty body")
                            if (expectedLength >= 0L && bytes != expectedLength) {
                                throw IOException("Incomplete image: $bytes of $expectedLength bytes")
                            }
                            if (digest != null && expectedHash != null) {
                                val actual = digest.digest().joinToString("") { "%02x".format(it) }
                                if (actual != expectedHash) {
                                    throw IOException("Image hash mismatch")
                                }
                            }
                            if (!continuation.isCancelled) {
                                continuation.resume(
                                    FetchedImage(
                                        bytes = bytes,
                                        extension = extensionFor(contentType, url),
                                    ),
                                )
                            }
                        }
                    } catch (e: Throwable) {
                        temp.delete()
                        if (!continuation.isCancelled) continuation.resumeWithException(e)
                    }
                }
            })
        }
    }

    private fun extensionFor(contentType: String, url: String): String {
        val type = contentType.lowercase()
        return when {
            "png" in type -> "png"
            "webp" in type -> "webp"
            "gif" in type -> "gif"
            "avif" in type -> "avif"
            "bmp" in type -> "bmp"
            "jpeg" in type || "jpg" in type -> "jpg"
            else -> url.substringBefore('?').substringBefore('#').substringAfterLast('.', "")
                .lowercase()
                .takeIf { it in KNOWN_EXTENSIONS } ?: "jpg"
        }
    }

    private fun pageDownloadUrls(page: SourceWorkPage): List<String> =
        listOf(page.originalUrl, page.fullUrl, page.url)
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .distinct()

    private fun isFatal(error: Throwable): Boolean = when (error) {
        is AppError.LoginRequired,
        is AppError.ChallengeRequired,
        is AppError.IpBanned,
        is AppError.QuotaExceeded,
        is AppError.NotFound,
        is AppError.Unavailable,
        -> true

        else -> false
    }

    private fun Work.toEntity(status: DownloadStatus, now: Long): DownloadEntity =
        DownloadEntity(
            source = source.name,
            workId = key.workId,
            authorId = authorId,
            authorName = authorName,
            authorAvatarUrl = authorAvatarUrl,
            categoryCd = categoryCd,
            categoryName = categoryName,
            title = title,
            thumbnailUrl = thumbnailUrl,
            imageCount = imageCount,
            r18 = r18,
            isManga = isManga,
            sourceKey = sourceKey,
            status = status.name,
            pageCount = imageCount,
            donePages = 0,
            failedPages = 0,
            bytes = 0L,
            coverFileName = null,
            createdAt = now,
            updatedAt = now,
            error = null,
        )

    private fun DownloadEntity.mergeFrom(work: Work): DownloadEntity = copy(
        authorId = work.authorId,
        authorName = work.authorName.ifBlank { authorName },
        authorAvatarUrl = work.authorAvatarUrl ?: authorAvatarUrl,
        categoryCd = work.categoryCd,
        categoryName = work.categoryName.ifBlank { categoryName },
        title = work.title.ifBlank { title },
        thumbnailUrl = work.thumbnailUrl.ifBlank { thumbnailUrl },
        imageCount = maxOf(imageCount, work.imageCount),
        r18 = work.r18,
        isManga = work.isManga,
        sourceKey = work.sourceKey.ifBlank { sourceKey },
    )

    private fun DownloadEntity.key(): WorkKey {
        val workSource = WorkSource.entries.firstOrNull { it.name == source } ?: WorkSource.EHENTAI
        return WorkKey(workSource, workId)
    }

    private fun DownloadEntity.toWork(): Work {
        val workSource = WorkSource.entries.firstOrNull { it.name == source }
            ?: error("unknown source: $source")
        val (id, kind) = decodeWorkId(workId)
        return Work(
            id = id,
            authorId = authorId,
            authorName = authorName,
            authorAvatarUrl = authorAvatarUrl,
            categoryCd = categoryCd,
            categoryName = categoryName,
            title = title,
            thumbnailUrl = thumbnailUrl,
            imageCount = imageCount,
            r18 = r18,
            source = workSource,
            kind = kind,
            isManga = isManga,
            sourceKey = sourceKey,
        )
    }

    private fun DownloadEntity.toItemOrNull(): DownloadItem? {
        val workSource = WorkSource.entries.firstOrNull { it.name == source } ?: return null
        val status = DownloadStatus.entries.firstOrNull { it.name == this.status } ?: return null
        val key = WorkKey(workSource, workId)
        val coverUri = coverFileName
            ?.let { fileName -> storage.file(key, fileName) }
            ?.takeIf { it.isFile }
            ?.let(storage::uri)
        return DownloadItem(
            key = key,
            work = toWork(),
            status = status,
            pageCount = pageCount,
            donePages = donePages,
            failedPages = failedPages,
            bytes = bytes,
            coverUri = coverUri,
            createdAt = createdAt,
            updatedAt = updatedAt,
            error = error,
        )
    }

    private fun DownloadEntity.isActive(): Boolean = status.isActiveName()

    private fun String.isActiveName(): Boolean =
        this == DownloadStatus.QUEUED.name || this == DownloadStatus.DOWNLOADING.name

    private fun String.isResumableName(): Boolean =
        this == DownloadStatus.PAUSED.name || this == DownloadStatus.FAILED.name

    private fun String.resumableOrNew(): Boolean =
        this == DownloadStatus.PAUSED.name || this == DownloadStatus.FAILED.name

    private companion object {
        const val MAX_CONSECUTIVE_PAGE_FAILURES = 3
        const val RETRY_DELAY_MS = 300L
        const val DOWNLOAD_CALL_TIMEOUT_MS = 180_000L
        val KNOWN_EXTENSIONS = setOf("jpg", "jpeg", "png", "webp", "gif", "avif", "bmp")
        val HASH_PATH = Regex("/h/([0-9a-f]{40})", RegexOption.IGNORE_CASE)
    }
}
