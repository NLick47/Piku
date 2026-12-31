package com.piku.client.source.ehentai.data.auth

import android.content.Context
import android.webkit.WebSettings
import com.piku.client.source.ehentai.data.remote.EhConfig

internal fun ehWebViewUserAgent(context: Context): String {
    val major = runCatching {
        Regex("""Chrome/(\d+)""").find(WebSettings.getDefaultUserAgent(context))?.groupValues?.getOrNull(1)
    }.getOrNull() ?: EhConfig.CHROME_VERSION
    return "Mozilla/5.0 (Linux; Android 10; K) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/$major.0.0.0 Mobile Safari/537.36"
}
