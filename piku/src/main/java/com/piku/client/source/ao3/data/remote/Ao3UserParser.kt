package com.piku.client.source.ao3.data.remote

import com.piku.client.core.model.Work
import com.piku.client.core.ui.common.LinkText

object Ao3UserParser {

    data class Ao3UserProfile(
        val user: String,
        val displayName: String = user,
        val joinedAt: String = "",
        val pseuds: List<String> = emptyList(),
        val bio: String = "",
        val iconUrl: String = "",
        val worksCount: Int? = null,
        val hasProfileHeader: Boolean = false,
    )

    data class Ao3UserWorks(
        val works: List<Work>,
        val hasNext: Boolean,
        val totalWorks: Int?,
    )

    private val HEADER_NAME = Regex(
        """<div[^>]*class="[^"]*\bprimary header module\b[^"]*"[^>]*>.*?<h2[^>]*>(.*?)</h2>""",
        RegexOption.DOT_MATCHES_ALL,
    )
    private val ICON_BLOCK = Regex(
        """<p[^>]*class="[^"]*\bicon\b[^"]*"[^>]*>(.*?)</p>""",
        RegexOption.DOT_MATCHES_ALL,
    )
    private val IMG_SRC = Regex("""src=["']([^"']+)["']""")
    private val PSEUDS = Regex(
        """<dt[^>]*class="[^"]*\bpseuds\b[^"]*"[^>]*>.*?</dt>\s*<dd[^>]*class="[^"]*\bpseuds\b[^"]*"[^>]*>(.*?)</dd>""",
        RegexOption.DOT_MATCHES_ALL,
    )
    private val ANCHOR = Regex("""<a[^>]*>(.*?)</a>""", RegexOption.DOT_MATCHES_ALL)
    private val JOINED = Regex(
        """<dt[^>]*>\s*(?:I\s+joined\s+on|Joined(?:\s+on)?)\s*:?\s*</dt>\s*<dd[^>]*>(.*?)</dd>""",
        setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE),
    )
    private val BIO = Regex(
        """<div[^>]*class="[^"]*\bbio module\b[^"]*"[^>]*>.*?<blockquote[^>]*class="[^"]*\buserstuff\b[^"]*"[^>]*>(.*?)</blockquote>""",
        RegexOption.DOT_MATCHES_ALL,
    )
    private val WORKS_COUNT_LINK = Regex(
        """<a[^>]*href="/users/[^"]+/works"[^>]*>\s*Works\s*\(([\d,]+)\)\s*</a>""",
        RegexOption.IGNORE_CASE,
    )
    private val H2 = Regex("""<h2[^>]*>(.*?)</h2>""", RegexOption.DOT_MATCHES_ALL)
    private val TOTAL_OF = Regex("""\bof\s+([\d,]+)\s+Works?\b""", RegexOption.IGNORE_CASE)
    private val TOTAL_LEADING = Regex("""^\s*([\d,]+)\s+Works?\b""", RegexOption.IGNORE_CASE)

    fun parseProfile(html: String, user: String): Ao3UserProfile {
        val headerName = HEADER_NAME.find(html)?.groupValues?.get(1)
            ?.let { Ao3Html.cleanText(it) }
            ?.takeIf { it.isNotBlank() }
        val displayName = headerName ?: user

        val iconHtml = ICON_BLOCK.find(html)?.groupValues?.get(1).orEmpty()
        val iconUrl = IMG_SRC.find(iconHtml)?.groupValues?.get(1)
            ?.let(::absoluteUrl)
            .orEmpty()

        val pseuds = PSEUDS.find(html)?.groupValues?.get(1)
            ?.let { region ->
                ANCHOR.findAll(region)
                    .map { Ao3Html.cleanText(it.groupValues[1]) }
                    .filter { it.isNotBlank() }
                    .distinct()
                    .toList()
            }
            .orEmpty()

        val joinedAt = JOINED.find(html)?.groupValues?.get(1)
            ?.let { Ao3Html.cleanText(it) }
            .orEmpty()

        val bio = BIO.find(html)?.groupValues?.get(1)
            ?.let { raw ->
                Ao3Html.cleanText(LinkText.convert(Ao3Html.decodeEntities(raw)))
            }
            .orEmpty()

        val worksCount = WORKS_COUNT_LINK.find(html)?.groupValues?.get(1)
            ?.replace(",", "")
            ?.toIntOrNull()

        return Ao3UserProfile(
            user = user,
            displayName = displayName,
            joinedAt = joinedAt,
            pseuds = pseuds,
            bio = bio,
            iconUrl = iconUrl,
            worksCount = worksCount,
            hasProfileHeader = headerName != null,
        )
    }

    fun parseWorks(html: String): Ao3UserWorks = Ao3UserWorks(
        works = Ao3ListingParser.parse(html),
        hasNext = Ao3ListingParser.hasNextPage(html),
        totalWorks = parseTotalWorks(html),
    )

    fun parseTotalWorks(html: String): Int? {
        for (match in H2.findAll(html)) {
            val heading = Ao3Html.cleanText(match.groupValues[1])
            val count = TOTAL_OF.find(heading)?.groupValues?.get(1)
                ?: TOTAL_LEADING.find(heading)?.groupValues?.get(1)
            if (count != null) return count.replace(",", "").toIntOrNull()
        }
        return null
    }

    private fun absoluteUrl(raw: String): String {
        val decoded = Ao3Html.decodeEntities(raw.trim())
        return when {
            decoded.isBlank() -> ""
            decoded.startsWith("http://") || decoded.startsWith("https://") -> decoded
            decoded.startsWith("//") -> "https:$decoded"
            decoded.startsWith("/") -> "https://${Ao3Config.MAIN_HOST}$decoded"
            else -> "https://${Ao3Config.MAIN_HOST}/$decoded"
        }
    }
}
