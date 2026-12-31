package com.piku.client.source.ehentai.ui.login

import android.webkit.CookieManager
import androidx.annotation.StringRes
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.piku.client.source.ehentai.data.auth.EhAuth
import com.piku.client.source.ehentai.data.remote.EhConfig
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject

sealed interface EhWebLoginUiState {
    data object Browsing : EhWebLoginUiState
    data object Adopting : EhWebLoginUiState
    data class Failed(@StringRes val errorRes: Int) : EhWebLoginUiState
    data object Success : EhWebLoginUiState
}

@HiltViewModel
class EhWebLoginViewModel @Inject constructor(
    private val auth: EhAuth,
) : ViewModel() {

    val loginPageUrl: String = EhConfig.LOGIN_PAGE_URL

    private val _uiState = MutableStateFlow<EhWebLoginUiState>(EhWebLoginUiState.Browsing)
    val uiState: StateFlow<EhWebLoginUiState> = _uiState.asStateFlow()

    init {
        clearWebCookies()
    }

    fun retry() {
        clearWebCookies()
        _uiState.value = EhWebLoginUiState.Browsing
    }

    fun onPageSettled() {
        if (_uiState.value !is EhWebLoginUiState.Browsing) return
        val cookies = readWebCookies() ?: return
        if (!cookies.contains("ipb_member_id=") || !cookies.contains("ipb_pass_hash=")) return
        adopt(cookies)
    }

    private fun adopt(cookies: String) {
        _uiState.value = EhWebLoginUiState.Adopting
        viewModelScope.launch {
            auth.adoptWebCookies(cookies)
                .onSuccess { _uiState.value = EhWebLoginUiState.Success }
                .onFailure { error -> _uiState.value = EhWebLoginUiState.Failed(error.toEhLoginErrorRes()) }
        }
    }

    private fun readWebCookies(): String? = runCatching {
        val manager = CookieManager.getInstance()
        listOf(
            "https://forums.e-hentai.org/",
            "https://e-hentai.org/",
            "https://exhentai.org/",
        ).mapNotNull { manager.getCookie(it) }
            .flatMap { it.split(';') }
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .distinct()
            .joinToString("; ")
            .takeIf { it.isNotEmpty() }
    }.getOrNull()

    private fun clearWebCookies() {
        runCatching {
            CookieManager.getInstance().removeAllCookies(null)
            CookieManager.getInstance().flush()
        }
    }

    override fun onCleared() {
        clearWebCookies()
    }
}
