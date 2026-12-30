package com.piku.client.source.ehentai.data.remote

import com.piku.client.core.model.AppError

internal object EhHtml {

    private val TAG = Regex("<[^>]+>")
    private val WHITESPACE = Regex("\\s+")
    private val NUM_ENTITY = Regex("&#(\\d+);")
    private val HEX_ENTITY = Regex("&#x([0-9a-fA-F]+);")

    fun unescape(raw: String): String {
        var s = raw
        s = s.replace("&nbsp;", " ")
        s = s.replace("&amp;", "&")
        s = s.replace("&lt;", "<")
        s = s.replace("&gt;", ">")
        s = s.replace("&quot;", "\"")
        s = s.replace("&#039;", "'").replace("&#39;", "'").replace("&apos;", "'")
        s = NUM_ENTITY.replace(s) { m -> m.groupValues[1].toIntOrNull()?.toChar()?.toString() ?: m.value }
        s = HEX_ENTITY.replace(s) { m ->
            m.groupValues[1].toIntOrNull(16)?.toChar()?.toString() ?: m.value
        }
        return s.replace("&amp;", "&")
    }

    fun stripTags(raw: String): String = TAG.replace(raw, "").trim()

    fun clean(raw: String): String =
        unescape(stripTags(raw)).replace('\u00a0', ' ').replace(WHITESPACE, " ").trim()

    fun divBlock(html: String, marker: String): String? {
        val markerAt = html.indexOf(marker)
        if (markerAt < 0) return null
        val start = html.lastIndexOf("<div", markerAt).takeIf { it >= 0 } ?: markerAt
        var depth = 0
        val tagRegex = Regex("<div\\b[^>]*>|</div>", RegexOption.IGNORE_CASE)
        var pos = start
        while (pos < html.length) {
            val m = tagRegex.find(html, pos) ?: return null
            if (m.value.startsWith("</")) depth-- else depth++
            if (depth == 0) return html.substring(start, m.range.last + 1)
            pos = m.range.last + 1
        }
        return null
    }

    fun findGroup(pattern: Regex, html: String, transform: (String) -> String = ::clean): String? =
        pattern.find(html)?.groupValues?.getOrNull(1)?.let(transform)?.takeIf { it.isNotEmpty() }

    fun checkErrors(html: String, url: String = "") {
        val lower = html.lowercase()
        if (url.contains("bounce_login.php")) throw AppError.LoginRequired
        if (lower.contains("this page requires you to log on") ||
            lower.contains("sad panda")
        ) {
            throw AppError.LoginRequired
        }
        if (lower.contains("just a moment...") ||
            lower.contains("enable javascript and cookies to continue") ||
            lower.contains("cf-challenge") ||
            lower.contains("challenges.cloudflare.com/cdn-cgi")
        ) {
            throw AppError.ChallengeRequired
        }
        if (lower.contains("your ip address has been temporarily banned") ||
            lower.contains("excessive pageloads") ||
            lower.contains("temporarily banned for")
        ) {
            throw AppError.IpBanned
        }
        if (lower.contains("this gallery has been removed") ||
            lower.contains("gallery not available") ||
            lower.contains("this gallery has been removed or is unavailable") ||
            lower.contains("the gallery has been removed")
        ) {
            throw AppError.Unavailable
        }
    }
}
