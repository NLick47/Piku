package com.piku.client.core.ui.downloads

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.piku.client.R
import com.piku.client.core.download.DownloadRepository
import com.piku.client.core.download.DownloadedPage
import com.piku.client.core.model.Work
import com.piku.client.core.model.WorkKey
import com.piku.client.core.model.WorkSource
import com.piku.client.core.reader.ImageShareRequest
import com.piku.client.core.reader.ViewerImage
import com.piku.client.core.storage.media.ImageSaver
import com.piku.client.core.storage.media.ImageShareHelper
import com.piku.client.core.storage.prefs.MangaReaderSettings
import com.piku.client.core.storage.prefs.SettingsRepository
import com.piku.client.core.ui.common.FeedbackChannel
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.File
import java.net.URI
import javax.inject.Inject

data class DownloadReaderActionState(
    val sharing: Boolean = false,
    val sharingTargetPackage: String? = null,
)

@HiltViewModel
class DownloadReaderViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    private val repository: DownloadRepository,
    private val settingsRepository: SettingsRepository,
    private val imageSaver: ImageSaver,
    private val imageShareHelper: ImageShareHelper,
) : ViewModel() {

    private val key: WorkKey? = runCatching {
        WorkKey(
            source = WorkSource.valueOf(savedStateHandle.get<String>("source").orEmpty()),
            workId = savedStateHandle.get<String>("workId").orEmpty(),
        )
    }.getOrNull()

    val settings: StateFlow<MangaReaderSettings> = settingsRepository.mangaReaderSettings

    val feedback = FeedbackChannel()

    private val _state = MutableStateFlow<ReaderState>(ReaderState.Loading)
    val state: StateFlow<ReaderState> = _state.asStateFlow()

    private val _actionState = MutableStateFlow(DownloadReaderActionState())
    val actionState: StateFlow<DownloadReaderActionState> = _actionState.asStateFlow()

    private val _shareRequest = MutableStateFlow<ImageShareRequest?>(null)
    val shareRequest: StateFlow<ImageShareRequest?> = _shareRequest.asStateFlow()

    private var work: Work? = null
    private var pages: List<DownloadedPage> = emptyList()
    private var shareJob: Job? = null
    private var saveAllRunning = false

    init {
        val target = key
        if (target == null) {
            _state.value = ReaderState.Missing
        } else {
            viewModelScope.launch {
                val data = repository.readerData(target)
                if (data == null) {
                    _state.value = ReaderState.Missing
                } else {
                    work = data.work
                    pages = data.pages
                    val progress = settingsRepository.getImageProgress(target)
                    val start = if (progress > 0) {
                        (progress - 1).coerceIn(0, data.pages.lastIndex)
                    } else {
                        0
                    }
                    _state.value = ReaderState.Ready(
                        title = data.work.title,
                        images = data.pages.map { page ->
                            ViewerImage(
                                thumbnailUrl = page.uri,
                                fullUrl = null,
                                hdUrl = null,
                            )
                        },
                        startPage = start,
                    )
                }
            }
        }
    }

    fun saveProgress(page: Int) {
        key?.let { settingsRepository.setImageProgress(it, page + 1) }
    }

    fun setSettings(settings: MangaReaderSettings, persist: Boolean) {
        settingsRepository.setMangaReaderSettings(settings, persist)
    }

    fun savePage(page: Int) {
        val pageData = pages.getOrNull(page) ?: return
        val file = fileOf(pageData) ?: return
        viewModelScope.launch {
            val result = runCatching { imageSaver.saveFile(file, baseName(page)) }
            feedback.show(
                if (result.isSuccess) R.string.detail_save_saved else R.string.detail_save_failed,
            )
        }
    }

    fun saveAllPages() {
        if (pages.isEmpty() || saveAllRunning) return
        saveAllRunning = true
        val snapshot = pages.toList()
        viewModelScope.launch {
            try {
                var ok = 0
                snapshot.forEachIndexed { index, pageData ->
                    val file = fileOf(pageData) ?: return@forEachIndexed
                    val result = runCatching { imageSaver.saveFile(file, baseName(index)) }
                    if (result.isSuccess) ok += 1
                }
                val failed = snapshot.size - ok
                when {
                    failed == 0 -> feedback.show(R.string.detail_save_all_success, snapshot.size)
                    ok == 0 -> feedback.show(R.string.detail_save_failed)
                    else -> feedback.show(R.string.detail_save_all_partial, ok, failed)
                }
            } finally {
                saveAllRunning = false
            }
        }
    }

    fun sharePage(page: Int, targetPackage: String? = null) {
        val pageData = pages.getOrNull(page) ?: return
        if (_actionState.value.sharing) return
        shareJob?.cancel()
        shareJob = viewModelScope.launch {
            _actionState.value = DownloadReaderActionState(
                sharing = true,
                sharingTargetPackage = targetPackage,
            )
            try {
                val file = fileOf(pageData) ?: error("missing file")
                val uri = imageShareHelper.getLocalImageUri(
                    file = file,
                    key = key?.toString().orEmpty(),
                    page = page,
                )
                _actionState.value = DownloadReaderActionState()
                _shareRequest.value = ImageShareRequest(
                    uri = uri,
                    targetPackage = targetPackage,
                    shareText = "",
                )
            } catch (e: CancellationException) {
                _actionState.value = DownloadReaderActionState()
                throw e
            } catch (e: Exception) {
                _actionState.value = DownloadReaderActionState()
                feedback.show(R.string.detail_share_failed)
            }
        }
    }

    fun cancelShare() {
        shareJob?.cancel()
        shareJob = null
        if (_actionState.value.sharing) {
            _actionState.value = DownloadReaderActionState()
        }
    }

    fun clearShareRequest() {
        _shareRequest.value = null
    }

    private fun fileOf(page: DownloadedPage): File? = runCatching { File(URI(page.uri)) }.getOrNull()

    private fun baseName(page: Int): String = "Piku_${work?.id ?: 0}_${page + 1}"

    sealed interface ReaderState {
        data object Loading : ReaderState
        data object Missing : ReaderState
        data class Ready(
            val title: String,
            val images: List<ViewerImage>,
            val startPage: Int,
        ) : ReaderState
    }
}
