package com.piku.client.source.ehentai.data.remote

import com.piku.client.core.model.AppError

object EhPageParser {

    private val IMG_SRC_A = Regex("<img[^>]+id=\"img\"[^>]+src=\"([^\"]+)\"", RegexOption.IGNORE_CASE)
    private val IMG_SRC_B = Regex("<img[^>]+src=\"([^\"]+)\"[^>]+id=\"img\"", RegexOption.IGNORE_CASE)
    private val SHOW_KEY = Regex("var\\s+showkey\\s*=\\s*\"([^\"]+)\"")
    private val NL_TOKEN = Regex("""nl\('([^']+)'\)""")
    private val WIDTH = Regex("""width:\s*(\d+)px""")
    private val HEIGHT = Regex("""height:\s*(\d+)px""")
    private val ORIGINAL = Regex("href=\"([^\"]*/fullimg/[^\"]+)\"")

    fun isQuotaUrl(url: String): Boolean =
        Regex("""(?:^|/)(?:g/)?509s?\.gif(?:\?|$)""", RegexOption.IGNORE_CASE).containsMatchIn(url) ||
            url.contains("/g/509.gif") || url.contains("/g/509s.gif") || url.contains("/img/509.gif")

    fun parseHtml(html: String): EhPageData {
        EhHtml.checkErrors(html)
        val imageUrl = extractImageUrl(html) ?: throw AppError.Parse
        val styleTag = Regex("""<img[^>]*id="img"[^>]*>""", RegexOption.IGNORE_CASE).find(html)?.value.orEmpty()
        val width = WIDTH.find(styleTag)?.groupValues?.getOrNull(1)?.toIntOrNull() ?: 0
        val height = HEIGHT.find(styleTag)?.groupValues?.getOrNull(1)?.toIntOrNull() ?: 0
        return EhPageData(
            imageUrl = imageUrl,
            nlToken = nlToken(html),
            showKey = SHOW_KEY.find(html)?.groupValues?.getOrNull(1),
            width = width,
            height = height,
            originalUrl = originalUrl(html),
        )
    }

    fun parseShowpageFragment(
        i3: String,
        i6: String = "",
        width: Int = 0,
        height: Int = 0,
    ): EhPageData? {
        val imageUrl = extractImageUrl(i3) ?: return null
        return EhPageData(
            imageUrl = imageUrl,
            nlToken = nlToken(i6) ?: nlToken(i3),
            width = width,
            height = height,
            originalUrl = originalUrl(i6) ?: originalUrl(i3),
        )
    }

    private fun extractImageUrl(fragment: String): String? =
        (IMG_SRC_A.find(fragment)?.groupValues?.getOrNull(1)
            ?: IMG_SRC_B.find(fragment)?.groupValues?.getOrNull(1))
            ?.let(EhHtml::unescape)
            ?.takeIf { it.isNotBlank() }

    private fun nlToken(fragment: String): String? =
        NL_TOKEN.find(fragment)?.groupValues?.getOrNull(1)?.takeIf { it.isNotBlank() }

    private fun originalUrl(fragment: String): String? =
        ORIGINAL.find(fragment)?.groupValues?.getOrNull(1)?.let(EhHtml::unescape)
}
