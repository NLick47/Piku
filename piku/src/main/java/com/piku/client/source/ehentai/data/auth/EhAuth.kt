package com.piku.client.source.ehentai.data.auth

import android.content.Context
import com.piku.client.R
import com.piku.client.core.model.AuthStatus
import com.piku.client.core.model.WorkSource
import com.piku.client.core.source.SourceAccount
import com.piku.client.core.source.SourceAuth
import com.piku.client.core.source.SourceAuthRoutes
import com.piku.client.source.ehentai.data.remote.EhConfig
import com.piku.client.source.ehentai.data.remote.EhCookieJar
import com.piku.client.source.ehentai.data.remote.EhSite
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Named
import javax.inject.Singleton

sealed class EhAuthError : Exception() {
    data object ChallengeRequired : EhAuthError()
    data object InvalidCookie : EhAuthError()
    data object Network : EhAuthError()
    data object NotLoggedIn : EhAuthError()
    data object ExhentaiUnavailable : EhAuthError()
    data object Unknown : EhAuthError()
}

@Singleton
class EhAuth @Inject constructor(
    @Named(EhConfig.CLIENT_NAME) private val client: OkHttpClient,
    private val cookieJar: EhCookieJar,
    private val session: EhSessionStore,
    @ApplicationContext private val context: Context,
) : SourceAuth {

    override val source = WorkSource.EHENTAI

    override val loginRoute: String = SourceAuthRoutes.EHENTAI_LOGIN

    override val logoutMessageRes = R.string.ehentai_logout_message

    val site: StateFlow<EhSite> = session.site

    private val storedName = session.username()
    private val storedAvatar = session.avatarUrl()
    private val restored = storedName != null && cookieJar.hasIdentity()

    private val _status = MutableStateFlow(
        if (restored) AuthStatus.LOGGED_IN else AuthStatus.LOGGED_OUT,
    )
    override val status: StateFlow<AuthStatus> = _status.asStateFlow()

    private val _account = MutableStateFlow(
        storedName?.takeIf { restored }?.let { toAccount(it, storedAvatar) },
    )
    override val account: StateFlow<SourceAccount?> = _account.asStateFlow()

    init {
        if (!restored) {
            if (cookieJar.hasIdentity()) cookieJar.clear()
            if (session.site.value != EhSite.EHENTAI) session.setSite(EhSite.EHENTAI)
        }
    }

    suspend fun importCookies(raw: String): Result<Unit> = withContext(Dispatchers.IO) {
        try {
            clearSession()
            if (!cookieJar.importCookies(raw)) {
                cookieJar.clear()
                return@withContext Result.failure(EhAuthError.InvalidCookie)
            }
            when (val verify = verifyEhentaiSession()) {
                is EhentaiVerify.Ok -> {
                    adopt(verify.username ?: "E-Hentai", null)
                    refreshProfileBestEffort()
                    activateExhentaiIfAvailable()
                    Result.success(Unit)
                }
                EhentaiVerify.Challenge -> {
                    cookieJar.clear()
                    Result.failure(EhAuthError.ChallengeRequired)
                }
                EhentaiVerify.Invalid -> {
                    cookieJar.clear()
                    Result.failure(EhAuthError.InvalidCookie)
                }
                EhentaiVerify.Network -> {
                    cookieJar.clear()
                    Result.failure(EhAuthError.Network)
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(EhAuthError.Unknown)
        }
    }

    suspend fun adoptWebCookies(raw: String): Result<Unit> = withContext(Dispatchers.IO) {
        try {
            clearSession()
            if (!cookieJar.importCookies(raw)) {
                cookieJar.clear()
                return@withContext Result.failure(EhAuthError.InvalidCookie)
            }
            adopt("E-Hentai", null)
            refreshProfileBestEffort()
            activateExhentaiIfAvailable()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(EhAuthError.Unknown)
        }
    }

    suspend fun selectSite(target: EhSite): Result<Unit> = withContext(Dispatchers.IO) {
        if (target == session.site.value) return@withContext Result.success(Unit)
        if (target == EhSite.EHENTAI) {
            session.setSite(EhSite.EHENTAI)
            return@withContext Result.success(Unit)
        }
        if (!isLoggedIn()) return@withContext Result.failure(EhAuthError.NotLoggedIn)
        if (probeExhentai()) {
            session.setSite(EhSite.EXHENTAI)
            Result.success(Unit)
        } else {
            Result.failure(EhAuthError.ExhentaiUnavailable)
        }
    }

    override fun logout() {
        clearSession()
    }

    private fun clearSession() {
        cookieJar.clear()
        session.setUsername(null)
        session.setAvatarUrl(null)
        session.setSite(EhSite.EHENTAI)
        _account.value = null
        _status.value = AuthStatus.LOGGED_OUT
    }

    private fun adopt(username: String, avatarUrl: String?) {
        val name = username.trim().ifBlank { "E-Hentai" }
        session.setUsername(name)
        session.setAvatarUrl(avatarUrl)
        _account.value = toAccount(name, avatarUrl)
        _status.value = AuthStatus.LOGGED_IN
    }

    private fun refreshProfileBestEffort() {
        val profile = fetchForumProfile() ?: return
        val name = profile.displayName.trim().takeIf { it.isNotBlank() } ?: return
        adopt(name, profile.avatarUrl)
    }

    private fun fetchForumProfile(): EhProfile? {
        if (!cookieJar.hasIdentity()) return null
        val userAgent = ehWebViewUserAgent(context)
        val homeHtml = fetchText(
            EhConfig.FORUMS_HOME_URL,
            EhConfig.FORUMS_HOME_URL,
            userAgent,
        ) ?: return null
        val profileUrl = EhProfileParser.parseProfileUrl(homeHtml) ?: return null
        val profileHtml = fetchText(profileUrl, EhConfig.FORUMS_HOME_URL, userAgent) ?: return null
        return EhProfileParser.parseProfile(profileHtml)
    }

    private fun fetchText(url: String, referer: String, userAgent: String): String? {
        return try {
            val request = Request.Builder()
                .url(url)
                .header(EhConfig.REFERER_HEADER, referer)
                .header(EhConfig.USER_AGENT_HEADER, userAgent)
                .build()
            client.newCall(request).execute().use { response ->
                val body = response.body?.string().orEmpty()
                if (response.header("cf-mitigated") == "challenge") return null
                if (EhLoginParser.isChallenge(null, body)) return null
                if (!response.isSuccessful || body.isBlank()) return null
                body
            }
        } catch (e: IOException) {
            null
        }
    }

    private fun activateExhentaiIfAvailable() {
        if (probeExhentai()) {
            session.setSite(EhSite.EXHENTAI)
        } else if (session.site.value == EhSite.EXHENTAI) {
            session.setSite(EhSite.EHENTAI)
        }
    }

    private fun verifyEhentaiSession(): EhentaiVerify {
        return try {
            val request = Request.Builder()
                .url(EhConfig.HOME_URL)
                .header(EhConfig.REFERER_HEADER, EhSite.EHENTAI.rootUrl)
                .build()
            client.newCall(request).execute().use { response ->
                val body = response.body?.string().orEmpty()
                if (EhLoginParser.isChallenge(response.header("cf-mitigated"), body)) {
                    return EhentaiVerify.Challenge
                }
                val finalUrl = response.request.url.toString()
                if (finalUrl.contains("bounce_login.php")) return EhentaiVerify.Invalid
                if (!response.isSuccessful) {
                    return if (response.code >= 500) EhentaiVerify.Network else EhentaiVerify.Invalid
                }
                if (body.isBlank()) return EhentaiVerify.Invalid
                EhentaiVerify.Ok(EhLoginParser.parseHomeUsername(body))
            }
        } catch (e: IOException) {
            EhentaiVerify.Network
        }
    }

    private fun probeExhentai(): Boolean {
        if (!cookieJar.hasIdentity()) return false
        repeat(2) {
            try {
                val request = Request.Builder()
                    .url(EhConfig.UCONFIG_EX_URL)
                    .header(EhConfig.REFERER_HEADER, EhSite.EXHENTAI.rootUrl)
                    .build()
                client.newCall(request).execute().use { response ->
                    val body = response.body?.string().orEmpty()
                    if (EhLoginParser.isChallenge(response.header("cf-mitigated"), body)) return false
                    val finalUrl = response.request.url.toString()
                    val hostOk = response.request.url.host.let {
                        it == EhSite.EXHENTAI.host || it.endsWith(".${EhSite.EXHENTAI.host}")
                    }
                    if (hostOk &&
                        !finalUrl.contains("bounce_login.php") &&
                        response.isSuccessful &&
                        body.isNotBlank()
                    ) {
                        return true
                    }
                }
            } catch (e: IOException) {
                return false
            }
        }
        return false
    }

    private fun toAccount(username: String, avatarUrl: String? = null): SourceAccount = SourceAccount(
        displayName = username,
        account = username,
        avatarUrl = avatarUrl,
    )

    private sealed interface EhentaiVerify {
        data class Ok(val username: String?) : EhentaiVerify
        data object Challenge : EhentaiVerify
        data object Invalid : EhentaiVerify
        data object Network : EhentaiVerify
    }
}
