package com.piku.client.core.ui.downloads

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.piku.client.core.download.DownloadItem
import com.piku.client.core.download.DownloadRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

data class DownloadsUiState(
    val items: List<DownloadItem> = emptyList(),
    val totalBytes: Long = 0L,
) {
    val activeCount: Int get() = items.count { it.status.active }
    val resumableCount: Int get() = items.count { it.status.resumable }
}

@HiltViewModel
class DownloadsViewModel @Inject constructor(
    private val repository: DownloadRepository,
) : ViewModel() {

    val state: StateFlow<DownloadsUiState> = repository.observeAll()
        .map { items ->
            DownloadsUiState(items = items, totalBytes = items.sumOf { it.bytes })
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), DownloadsUiState())

    fun pause(item: DownloadItem) {
        viewModelScope.launch { repository.pause(item.key) }
    }

    fun resume(item: DownloadItem) {
        viewModelScope.launch { repository.enqueue(item.work) }
    }

    fun delete(item: DownloadItem) {
        viewModelScope.launch { repository.delete(item.key) }
    }

    fun pauseAll() {
        viewModelScope.launch { repository.pauseAll() }
    }

    fun resumeAll() {
        viewModelScope.launch { repository.resumeAll() }
    }

    private companion object {
        const val STOP_TIMEOUT_MS = 5_000L
    }
}
