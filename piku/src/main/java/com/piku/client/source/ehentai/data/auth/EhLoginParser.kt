package com.piku.client.source.ehentai.data.auth

import com.piku.client.source.ehentai.data.remote.EhHtml

internal object EhLoginParser {

    private val LOGGED_IN_AS = Regex("""Logged in as[:\s]*(?:<[^>]+>\s*)*([^<]+)""", RegexOption.IGNORE_CASE)
    private val SHOWUSER = Regex("""showuser=\d+[^>]*>([^<]+)</a>""", RegexOption.IGNORE_CASE)

    fun parseHomeUsername(html: String): String? =
        LOGGED_IN_AS.find(html)?.groupValues?.getOrNull(1)?.let(EhHtml::clean)?.takeIf { it.isNotBlank() }
            ?: SHOWUSER.find(html)?.groupValues?.getOrNull(1)?.let(EhHtml::clean)?.takeIf { it.isNotBlank() }

    fun isChallenge(header: String?, body: String): Boolean {
        if (header?.contains("challenge", ignoreCase = true) == true) return true
        val lower = body.lowercase()
        return lower.contains("just a moment...") ||
            lower.contains("challenges.cloudflare.com") ||
            lower.contains("enable javascript and cookies to continue")
    }
}
