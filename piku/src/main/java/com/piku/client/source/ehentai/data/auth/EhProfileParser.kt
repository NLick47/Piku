package com.piku.client.source.ehentai.data.auth

import com.piku.client.source.ehentai.data.remote.EhConfig
import com.piku.client.source.ehentai.data.remote.EhHtml
import java.net.URI

data class EhProfile(
    val displayName: String,
    val avatarUrl: String?,
)

object EhProfileParser {

    private val FIRST_LINK = Regex("<a\\b[^>]*href=\"([^\"]+)\"", RegexOption.IGNORE_CASE)
    private val ROW1_INNER_DIV = Regex(
        "<div\\b[^>]*>(.*?)</div>",
        setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE),
    )
    private val IMG_SRC = Regex("<img\\b[^>]*src=\"([^\"]+)\"", RegexOption.IGNORE_CASE)
    private val CLOSE_DIV = Regex("</div>", RegexOption.IGNORE_CASE)

    fun parseProfileUrl(html: String): String? {
        val marker = html.indexOf("id=\"userlinks\"")
        if (marker < 0) return null
        val tail = html.substring(marker)
        val href = FIRST_LINK.find(tail)?.groupValues?.getOrNull(1)?.let(EhHtml::unescape) ?: return null
        val resolved = resolveUrl(EhConfig.FORUMS_HOME_URL, href) ?: return null
        val uri = runCatching { URI(resolved) }.getOrNull() ?: return null
        val host = uri.host?.lowercase().orEmpty()
        if (!host.endsWith("e-hentai.org")) return null
        return resolved
    }

    fun parseProfile(html: String): EhProfile? {
        parseRow1(html)?.let { return it }
        parseLegacy(html)?.let { return it }
        return null
    }

    private fun parseRow1(html: String): EhProfile? {
        val block = EhHtml.divBlock(html, "class=\"row1") ?: return null
        val inner = block.substringAfter('>').substringBeforeLast("</div>")
        val divs = ROW1_INNER_DIV.findAll(inner).toList()
        val name = divs.getOrNull(0)?.groupValues?.getOrNull(1)?.let(EhHtml::clean)?.takeIf { it.isNotBlank() }
            ?: return null
        val avatar = divs.getOrNull(1)?.groupValues?.getOrNull(1)
            ?.let { IMG_SRC.find(it)?.groupValues?.getOrNull(1) }
            ?.let(EhHtml::unescape)
            ?.let { resolveUrl(EhConfig.FORUMS_HOME_URL, it) }
        return EhProfile(name, avatar)
    }

    private fun parseLegacy(html: String): EhProfile? {
        val marker = html.indexOf("id=\"profilename\"")
        if (marker < 0) return null
        val openEnd = html.indexOf('>', marker)
        if (openEnd < 0) return null
        val close = CLOSE_DIV.find(html, openEnd) ?: return null
        val name = EhHtml.clean(html.substring(openEnd + 1, close.range.first)).takeIf { it.isNotBlank() }
            ?: return null
        val avatar = IMG_SRC.find(html, close.range.last + 1)
            ?.groupValues?.getOrNull(1)
            ?.let(EhHtml::unescape)
            ?.let { resolveUrl(EhConfig.FORUMS_HOME_URL, it) }
        return EhProfile(name, avatar)
    }

    private fun resolveUrl(base: String, raw: String): String? {
        val value = raw.trim()
        if (value.isEmpty()) return null
        if (value.startsWith("//")) return "https:$value"
        val uri = runCatching { URI(base).resolve(value) }.getOrNull() ?: return null
        val scheme = uri.scheme?.lowercase()
        if (scheme != "http" && scheme != "https") return null
        return uri.toString()
    }
}
