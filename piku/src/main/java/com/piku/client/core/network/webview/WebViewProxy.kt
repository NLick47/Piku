package com.piku.client.core.network.webview

import android.content.Context
import android.provider.Settings
import androidx.core.content.ContextCompat
import androidx.webkit.ProxyConfig
import androidx.webkit.ProxyController
import androidx.webkit.WebViewFeature
import kotlin.coroutines.resume
import kotlinx.coroutines.suspendCancellableCoroutine

internal suspend fun syncWebViewProxy(context: Context) {
    if (!WebViewFeature.isFeatureSupported(WebViewFeature.PROXY_OVERRIDE)) return
    val proxy = systemHttpProxy(context)
    suspendCancellableCoroutine { continuation ->
        val executor = ContextCompat.getMainExecutor(context)
        val resume = { if (continuation.isActive) continuation.resume(Unit) }
        runCatching {
            if (proxy != null) {
                val config = ProxyConfig.Builder().addProxyRule(proxy).build()
                ProxyController.getInstance().setProxyOverride(config, executor) { resume() }
            } else {
                ProxyController.getInstance().clearProxyOverride(executor) { resume() }
            }
        }.onFailure { resume() }
    }
}

private fun systemHttpProxy(context: Context): String? {
    val resolver = context.contentResolver
    val host = Settings.Global.getString(resolver, "global_http_proxy_host")?.trim().orEmpty()
    val port = Settings.Global.getInt(resolver, "global_http_proxy_port", 0)
    if (host.isNotEmpty() && port > 0) return "$host:$port"
    val raw = Settings.Global.getString(resolver, Settings.Global.HTTP_PROXY)?.trim().orEmpty()
    if (raw.isEmpty() || raw == ":0") return null
    val normalized = raw.removePrefix("http://").removePrefix("https://")
    return normalized.takeIf { it.contains(':') }
}
