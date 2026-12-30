package com.piku.client.source.ehentai.ui.login

import androidx.annotation.StringRes
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.piku.client.R
import com.piku.client.source.ehentai.data.auth.EhAuth
import com.piku.client.source.ehentai.data.remote.EhCookieJar
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject

sealed interface EhCookieLoginUiState {
    data object Idle : EhCookieLoginUiState
    data object Loading : EhCookieLoginUiState
    data class Error(@StringRes val errorRes: Int) : EhCookieLoginUiState
}

@HiltViewModel
class EhCookieLoginViewModel @Inject constructor(
    private val auth: EhAuth,
) : ViewModel() {

    var memberId by mutableStateOf("")
        private set
    var passHash by mutableStateOf("")
        private set
    var loggedIn by mutableStateOf(false)
        private set

    private var clipboardPayload: String? = null

    private val _uiState = MutableStateFlow<EhCookieLoginUiState>(EhCookieLoginUiState.Idle)
    val uiState: StateFlow<EhCookieLoginUiState> = _uiState.asStateFlow()

    fun onMemberIdChange(value: String) {
        memberId = value
        clipboardPayload = null
        clearError()
    }

    fun onPassHashChange(value: String) {
        passHash = value
        clipboardPayload = null
        clearError()
    }

    fun fillFromClipboard(text: String?) {
        val parsed = text?.let(EhCookieJar::parseCookieInput).orEmpty()
        val id = parsed[KEY_MEMBER_ID]?.takeIf { it.isNotBlank() }
        val hash = parsed[KEY_PASS_HASH]?.takeIf { it.isNotBlank() }
        if (id == null || hash == null) {
            _uiState.value = EhCookieLoginUiState.Error(R.string.ehentai_cookie_clipboard_invalid)
            return
        }
        memberId = id
        passHash = hash
        clipboardPayload = parsed.entries.joinToString("; ") { "${it.key}=${it.value}" }
        _uiState.value = EhCookieLoginUiState.Idle
    }

    fun submit() {
        if (memberId.isBlank() || passHash.isBlank() || _uiState.value is EhCookieLoginUiState.Loading) return
        val payload = clipboardPayload
            ?: "$KEY_MEMBER_ID=${memberId.trim()}; $KEY_PASS_HASH=${passHash.trim()}"
        viewModelScope.launch {
            _uiState.value = EhCookieLoginUiState.Loading
            auth.importCookies(payload)
                .onSuccess {
                    _uiState.value = EhCookieLoginUiState.Idle
                    loggedIn = true
                }
                .onFailure { error ->
                    _uiState.value = EhCookieLoginUiState.Error(error.toEhLoginErrorRes())
                }
        }
    }

    private fun clearError() {
        if (_uiState.value is EhCookieLoginUiState.Error) _uiState.value = EhCookieLoginUiState.Idle
    }

    private companion object {
        const val KEY_MEMBER_ID = "ipb_member_id"
        const val KEY_PASS_HASH = "ipb_pass_hash"
    }
}
