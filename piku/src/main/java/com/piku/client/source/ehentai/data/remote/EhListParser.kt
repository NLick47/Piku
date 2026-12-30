package com.piku.client.source.ehentai.data.remote

import com.piku.client.core.model.AppError

object EhListParser {

    private val ROW = Regex("<tr\\b[^>]*>(.*?)</tr>", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE))
    private val GALLERY_LINK = Regex(
        """href="(?:https?:)?//(?:e-hentai\.org|exhentai\.org)?/?g/(\d+)/([0-9a-f]{10})/?""",
        RegexOption.IGNORE_CASE,
    )
    private val GLINK = Regex("""class="glink"[^>]*>(.*?)</div>""", RegexOption.DOT_MATCHES_ALL)
    private val CATEGORY = Regex("""class="cn[^"]*"[^>]*>(.*?)</div>""", RegexOption.DOT_MATCHES_ALL)
    private val DATA_SRC = Regex("""data-src="([^"]+)" """.trimEnd())
    private val IMG_SRC = Regex("""<img[^>]+src="([^"]+)" """.trimEnd())
    private val UPLOADER = Regex(
        """href="[^"]*/uploader/([^"]+)"[^>]*>(.*?)</a>""",
        RegexOption.DOT_MATCHES_ALL,
    )
    private val PAGES = Regex(""">\s*(\d+)\s*pages\s*<""", RegexOption.IGNORE_CASE)
    private val POSTED = Regex("""id="posted_\d+"[^>]*>([^<]+)<""")
    private val NEXT = Regex("id=\"unext\"[^>]*href=\"([^\"]+)\"", RegexOption.IGNORE_CASE)
    private val NEXT_PARAM = Regex("""[?&]next=(\d+)""")
    private val TOTAL = Regex("""class="searchtext"[^>]*>(.*?)</div>""", RegexOption.DOT_MATCHES_ALL)

    fun parse(html: String): EhListPage {
        EhHtml.checkErrors(html)
        val items = mutableListOf<EhListItem>()
        val seen = mutableSetOf<Long>()
        ROW.findAll(html).forEach { mr ->
            val row = mr.groupValues[1]
            if (!row.contains("gl1c") && !row.contains("gl3c") && !row.contains("glname")) return@forEach
            val link = GALLERY_LINK.find(row) ?: return@forEach
            val gid = link.groupValues[1].toLongOrNull() ?: return@forEach
            if (!seen.add(gid)) return@forEach
            val token = link.groupValues[2].lowercase()
            val title = GLINK.find(row)?.groupValues?.getOrNull(1)?.let(EhHtml::clean).orEmpty()
            val category = CATEGORY.find(row)?.groupValues?.getOrNull(1)?.let(EhHtml::clean).orEmpty()
            val thumb = normalizeThumb(
                DATA_SRC.find(row)?.groupValues?.getOrNull(1)
                    ?: IMG_SRC.findAll(row).map { it.groupValues[1] }.firstOrNull { !it.startsWith("data:") }
                    ?: "",
            )
            val uploaderMatch = UPLOADER.find(row)
            val uploader = uploaderMatch?.let { m ->
                EhHtml.clean(m.groupValues[2]).ifBlank {
                    java.net.URLDecoder.decode(m.groupValues[1], Charsets.UTF_8.name())
                }.ifBlank { EhHtml.clean(m.groupValues[1]) }
            }.orEmpty()
            val pages = PAGES.find(row)?.groupValues?.getOrNull(1)?.toIntOrNull() ?: 0
            val posted = POSTED.find(row)?.groupValues?.getOrNull(1)?.let(EhHtml::clean).orEmpty()
            items += EhListItem(
                gid = gid,
                token = token,
                title = title,
                category = category,
                thumb = thumb,
                uploader = uploader,
                pages = pages,
                postedText = posted,
            )
        }
        val nextHref = NEXT.find(html)?.groupValues?.getOrNull(1)?.let(EhHtml::unescape)
        val nextCursor = nextHref?.let { NEXT_PARAM.find(it)?.groupValues?.getOrNull(1) }
        val totalText = TOTAL.find(html)?.groupValues?.getOrNull(1)?.let(EhHtml::clean)
        return EhListPage(items = items, nextCursor = nextCursor, totalText = totalText)
    }

    fun normalizeThumb(raw: String): String {
        var url = EhHtml.unescape(raw).trim()
        if (url.startsWith("//")) url = "https:$url"
        return url
    }

    @Suppress("unused")
    private fun requireValid(page: EhListPage): EhListPage {
        if (page.items.isEmpty() && page.totalText == null) {
            return page
        }
        return page
    }
}
