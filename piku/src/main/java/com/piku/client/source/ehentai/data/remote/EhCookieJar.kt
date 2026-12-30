package com.piku.client.source.ehentai.data.remote

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import okhttp3.Cookie
import okhttp3.CookieJar
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import java.net.CookieStore

class EhCookieJar(
    private val delegate: CookieJar,
    private val store: CookieStore,
) : CookieJar {

    override fun loadForRequest(url: HttpUrl): List<Cookie> {
        val cookies = delegate.loadForRequest(url)
        if (!isEhentaiHost(url.host)) return cookies
        val hasContentWarning = cookies.any { it.name == CONTENT_WARNING_COOKIE }
        if (hasContentWarning) return cookies
        val warningCookie = Cookie.Builder()
            .name(CONTENT_WARNING_COOKIE)
            .value("1")
            .domain(EhSite.EHENTAI.host)
            .path("/")
            .build()
        return cookies + warningCookie
    }

    override fun saveFromResponse(url: HttpUrl, cookies: List<Cookie>) {
        val normalized = mutableListOf<Cookie>()
        for (cookie in cookies) {
            if (cookie.name in IDENTITY_COOKIES) {
                if (cookie.value.isBlank()) {
                    removeCookie(cookie.name, E_HOST)
                    removeCookie(cookie.name, EX_HOST)
                    continue
                }
                normalized += identityCookie(cookie.name, cookie.value, E_HOST)
                normalized += identityCookie(cookie.name, cookie.value, EX_HOST)
            } else if (cookie.name == IGNEOUS_COOKIE) {
                if (cookie.value.isBlank()) {
                    removeCookie(IGNEOUS_COOKIE, EX_HOST)
                } else {
                    normalized += identityCookie(cookie.name, cookie.value, EX_HOST)
                }
            } else if (url.host == FORUMS_HOST) {
                if (cookie.value.isNotBlank()) {
                    normalized += identityCookie(cookie.name, cookie.value, E_HOST)
                }
            } else {
                normalized += cookie
            }
        }
        if (normalized.isNotEmpty()) delegate.saveFromResponse(url, normalized)
    }

    fun hasIdentity(): Boolean = identityCookie(IPB_MEMBER_ID) != null && identityCookie(IPB_PASS_HASH) != null

    fun memberId(): String? = identityCookie(IPB_MEMBER_ID)

    fun importCookies(raw: String): Boolean {
        val parsed = parseCookieInput(raw)
        val memberId = parsed[IPB_MEMBER_ID]?.takeIf { it.isNotBlank() } ?: return false
        val passHash = parsed[IPB_PASS_HASH]?.takeIf { it.isNotBlank() } ?: return false
        store.removeAll()
        storeIdentity(IPB_MEMBER_ID, memberId)
        storeIdentity(IPB_PASS_HASH, passHash)
        parsed.forEach { (name, value) ->
            if (name == IPB_MEMBER_ID || name == IPB_PASS_HASH || value.isBlank()) return@forEach
            if (name == IGNEOUS_COOKIE || name == "yay") {
                storeCookie(name, value, EX_HOST)
            } else {
                storeCookie(name, value, E_HOST)
            }
        }
        return true
    }

    fun clear() {
        store.removeAll()
    }

    private fun identityCookie(name: String): String? = runCatching {
        delegate.loadForRequest(EhSite.EHENTAI.rootUrl.toHttpUrl())
            .firstOrNull { it.name == name }
            ?.value
            ?.takeIf { it.isNotBlank() }
    }.getOrNull()

    private fun storeIdentity(name: String, value: String) {
        storeCookie(name, value, E_HOST)
        storeCookie(name, value, EX_HOST)
    }

    private fun removeCookie(name: String, host: String) {
        store.getCookies()
            .filter { it.name == name && it.domain?.removePrefix(".") == host }
            .forEach { store.remove(null, it) }
    }

    private fun storeCookie(name: String, value: String, host: String) {
        val cookie = Cookie.Builder()
            .name(name)
            .value(value)
            .domain(host)
            .path("/")
            .secure()
            .httpOnly()
            .expiresAt(System.currentTimeMillis() + IMPORT_COOKIE_TTL_MS)
            .build()
        store.add(null, cookie.toHttpCookie())
    }

    private fun identityCookie(name: String, value: String, host: String): Cookie =
        Cookie.Builder()
            .name(name)
            .value(value)
            .domain(host)
            .path("/")
            .secure()
            .httpOnly()
            .build()

    companion object {
        private const val CONTENT_WARNING_COOKIE = "nw"
        private const val IPB_MEMBER_ID = "ipb_member_id"
        private const val IPB_PASS_HASH = "ipb_pass_hash"
        private const val IGNEOUS_COOKIE = "igneous"
        private const val FORUMS_HOST = "forums.e-hentai.org"
        private const val E_HOST = "e-hentai.org"
        private const val EX_HOST = "exhentai.org"
        private val IDENTITY_COOKIES = setOf(IPB_MEMBER_ID, IPB_PASS_HASH)
        private const val IMPORT_COOKIE_TTL_MS = 365L * 24 * 60 * 60 * 1000
        private val COOKIE_ATTRIBUTES = setOf(
            "path", "domain", "expires", "max-age", "secure", "httponly", "samesite", "priority",
        )

        internal fun parseCookieInput(raw: String): Map<String, String> {
            val text = raw.trim()
            if (text.isEmpty()) return emptyMap()
            if (text.startsWith("{")) {
                runCatching {
                    val root = Json.parseToJsonElement(text) as? JsonObject ?: return@runCatching null
                    root.mapNotNull { (key, element) ->
                        val value = (element as? JsonPrimitive)?.content ?: return@mapNotNull null
                        key.trim() to value.trim()
                    }.toMap()
                }.getOrNull()?.let { return it }
            }
            val result = LinkedHashMap<String, String>()
            text.lineSequence().forEach { line ->
                val cleaned = line.trim()
                    .removePrefix("Cookie:")
                    .removePrefix("cookie:")
                    .trim()
                cleaned.split(';').forEach { rawPart ->
                    val part = rawPart.trim()
                    val eq = part.indexOf('=')
                    val colon = part.indexOf(':')
                    val separator = when {
                        eq > 0 -> eq
                        colon > 0 -> colon
                        else -> return@forEach
                    }
                    val name = part.substring(0, separator).trim()
                    val value = part.substring(separator + 1).trim().trim('"')
                    if (name.isEmpty() || name.lowercase() in COOKIE_ATTRIBUTES) return@forEach
                    result[name] = value
                }
            }
            return result
        }
    }
}

private fun isEhentaiHost(host: String): Boolean =
    host == "e-hentai.org" || host.endsWith(".e-hentai.org")

private fun Cookie.toHttpCookie(): java.net.HttpCookie =
    java.net.HttpCookie(name, value).apply {
        domain = this@toHttpCookie.domain
        path = this@toHttpCookie.path
        isHttpOnly = this@toHttpCookie.httpOnly
        secure = this@toHttpCookie.secure
        maxAge = if (persistent) (expiresAt - System.currentTimeMillis()) / 1000 else -1
    }
