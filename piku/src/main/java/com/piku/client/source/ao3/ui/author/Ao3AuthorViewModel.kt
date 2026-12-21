package com.piku.client.source.ao3.ui.author

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.piku.client.R
import com.piku.client.core.model.AppError
import com.piku.client.core.model.Work
import com.piku.client.core.usecase.ToggleFavoriteUseCase
import com.piku.client.source.ao3.data.remote.Ao3UserParser
import com.piku.client.source.ao3.data.repository.Ao3Repository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

data class Ao3AuthorUiState(
    val user: String = "",
    val name: String = "",
    val profile: Ao3UserParser.Ao3UserProfile? = null,
    val works: List<Work> = emptyList(),
    val worksCount: Int? = null,
    val loading: Boolean = true,
    val loadingMore: Boolean = false,
    val loadMoreFailed: Boolean = false,
    val endReached: Boolean = false,
    val errorRes: Int? = null,
    val retryable: Boolean = true,
) {
    val displayName: String
        get() = name.ifBlank {
            profile?.displayName?.takeIf { it.isNotBlank() } ?: user
        }
}

@HiltViewModel
class Ao3AuthorViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    private val repository: Ao3Repository,
    private val toggleFavoriteUseCase: ToggleFavoriteUseCase,
) : ViewModel() {

    private val user: String = savedStateHandle.get<String>("user").orEmpty()
    private val nameArg: String = savedStateHandle.get<String>("name").orEmpty()

    private val _uiState = MutableStateFlow(Ao3AuthorUiState(user = user, name = nameArg))
    val uiState: StateFlow<Ao3AuthorUiState> = _uiState.asStateFlow()

    private var page = 0
    private var generation = 0
    private var loadJob: Job? = null

    init {
        load()
    }

    fun load() {
        if (user.isBlank()) {
            _uiState.update {
                it.copy(
                    loading = false,
                    errorRes = R.string.error_content_not_found,
                    retryable = false,
                )
            }
            return
        }
        generation++
        loadJob?.cancel()
        page = 0
        _uiState.update {
            it.copy(
                loading = true,
                loadingMore = false,
                loadMoreFailed = false,
                endReached = false,
                errorRes = null,
                retryable = true,
                works = emptyList(),
            )
        }
        val gen = generation
        loadJob = viewModelScope.launch {
            val worksResult = repository.userWorks(user, page = 1)
            if (gen != generation) return@launch
            worksResult.fold(
                onSuccess = { result ->
                    page = 1
                    _uiState.update {
                        it.copy(
                            loading = false,
                            errorRes = null,
                            works = result.works,
                            worksCount = result.totalWorks ?: it.worksCount,
                            endReached = !result.hasNext,
                        )
                    }
                },
                onFailure = { error ->
                    val notFound = error is AppError.NotFound
                    _uiState.update {
                        it.copy(
                            loading = false,
                            errorRes = if (notFound) {
                                R.string.error_content_not_found
                            } else {
                                R.string.home_error_network
                            },
                            retryable = !notFound,
                        )
                    }
                },
            )
            if (worksResult.isFailure) return@launch
            repository.userProfile(user).onSuccess { profile ->
                if (gen != generation) return@onSuccess
                _uiState.update {
                    it.copy(
                        profile = profile,
                        worksCount = profile.worksCount ?: it.worksCount,
                    )
                }
            }
        }
    }

    fun retry() = load()

    fun loadMore() {
        val state = _uiState.value
        if (state.loading || state.loadingMore || state.endReached || state.errorRes != null || state.loadMoreFailed) return
        val next = page + 1
        val gen = generation
        _uiState.update { it.copy(loadingMore = true) }
        viewModelScope.launch {
            repository.userWorks(user, next).fold(
                onSuccess = { result ->
                    if (gen != generation) return@fold
                    page = next
                    _uiState.update { current ->
                        val seen = current.works.map { it.id }.toSet()
                        current.copy(
                            loadingMore = false,
                            loadMoreFailed = false,
                            works = current.works + result.works.filterNot { it.id in seen },
                            worksCount = result.totalWorks ?: current.worksCount,
                            endReached = !result.hasNext,
                        )
                    }
                },
                onFailure = {
                    if (gen == generation) {
                        _uiState.update { it.copy(loadingMore = false, loadMoreFailed = true) }
                    }
                },
            )
        }
    }

    fun retryLoadMore() {
        if (!_uiState.value.loadMoreFailed) return
        _uiState.update { it.copy(loadMoreFailed = false) }
        loadMore()
    }

    fun toggleFavorite(work: Work) {
        viewModelScope.launch { toggleFavoriteUseCase(work) }
    }
}
