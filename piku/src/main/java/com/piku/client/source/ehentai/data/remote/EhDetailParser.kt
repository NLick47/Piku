package com.piku.client.source.ehentai.data.remote

import com.piku.client.core.model.AppError

object EhDetailParser {

    private val GN = Regex("""<h1 id="gn"[^>]*>(.*?)</h1>""", RegexOption.DOT_MATCHES_ALL)
    private val GJ = Regex("""<h1 id="gj"[^>]*>(.*?)</h1>""", RegexOption.DOT_MATCHES_ALL)
    private val UPLOADER = Regex(
        """id="gdn"[^>]*>.*?<a[^>]+href="[^"]*/uploader/([^"]+)"[^>]*>(.*?)</a>""",
        RegexOption.DOT_MATCHES_ALL,
    )
    private val CATEGORY = Regex(
        """<div id="gdc"[^>]*>.*?<div[^>]*>(.*?)</div>""",
        RegexOption.DOT_MATCHES_ALL,
    )
    private val META_ROW = Regex(
        """<td class="gdt1">(.*?)</td>\s*<td class="gdt2"[^>]*>(.*?)</td>""",
        RegexOption.DOT_MATCHES_ALL,
    )
    private val RATING = Regex("""Average:\s*([0-9]+(?:\.[0-9]+)?)""")
    private val RATING_COUNT = Regex("""id="rating_count"[^>]*>\s*([0-9]+)""")
    private val FAV_COUNT = Regex("""id="favcount"[^>]*>\s*([0-9,]+)""")
    private val TAG_ROW = Regex("""<tr\b[^>]*>(.*?)</tr>""", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE))
    private val TAG_NS = Regex("""<td class="tc"[^>]*>(.*?)</td>""", RegexOption.DOT_MATCHES_ALL)
    private val TAG_A = Regex("""<a\b[^>]*>(.*?)</a>""", RegexOption.DOT_MATCHES_ALL)
    private val PREVIEW_LINK = Regex(
        """href="(?:https?:)?//(?:e-hentai\.org|exhentai\.org)?/?s/([0-9a-f]{10})/(\d+)-(\d+)""",
        RegexOption.IGNORE_CASE,
    )
    private val ARCHIVE_LINK = Regex(
        """<a[^<>]*onclick="return popUp\('([^']+)'[^)]+\)">Archive Download</a>""",
    )

    fun parse(html: String, gid: Long): EhDetail {
        EhHtml.checkErrors(html)
        val title = GN.find(html)?.groupValues?.getOrNull(1)?.let(EhHtml::clean).orEmpty()
        val titleJpn = GJ.find(html)?.groupValues?.getOrNull(1)?.let(EhHtml::clean).orEmpty()
        val previews = parsePreviews(html, gid)
        if (title.isBlank() && previews.isEmpty()) throw AppError.Unavailable

        val uploaderMatch = UPLOADER.find(html)
        val uploader = uploaderMatch?.let { m ->
            EhHtml.clean(m.groupValues[2]).ifBlank {
                java.net.URLDecoder.decode(m.groupValues[1], Charsets.UTF_8.name())
            }.ifBlank { EhHtml.clean(m.groupValues[1]) }
        }.orEmpty()
        val category = CATEGORY.find(html)?.groupValues?.getOrNull(1)?.let(EhHtml::clean).orEmpty()

        val meta = mutableMapOf<String, String>()
        val gdd = EhHtml.divBlock(html, "id=\"gdd\"") ?: ""
        META_ROW.findAll(gdd).forEach { m ->
            val key = EhHtml.clean(m.groupValues[1]).trimEnd(':').trim()
            val value = EhHtml.clean(m.groupValues[2])
            if (key.isNotEmpty()) meta[key] = value
        }
        val pages = meta["Length"]?.let { Regex("""(\d+)""").find(it)?.groupValues?.getOrNull(1)?.toIntOrNull() }
            ?: previews.size
        val favorited = FAV_COUNT.find(html)?.groupValues?.getOrNull(1)?.replace(",", "")?.toIntOrNull()
            ?: meta["Favorited"]?.let { Regex("""(\d+)""").find(it)?.groupValues?.getOrNull(1)?.toIntOrNull() }
            ?: 0
        val rating = RATING.find(html)?.groupValues?.getOrNull(1)?.toFloatOrNull() ?: 0f
        val ratingCount = RATING_COUNT.find(html)?.groupValues?.getOrNull(1)?.toIntOrNull() ?: 0

        return EhDetail(
            gid = gid,
            title = title,
            titleJpn = titleJpn,
            uploader = uploader,
            category = category,
            posted = meta["Posted"].orEmpty(),
            language = meta["Language"].orEmpty(),
            fileSize = meta["File Size"].orEmpty(),
            pages = pages,
            favorited = favorited,
            rating = rating,
            ratingCount = ratingCount,
            tags = parseTags(html),
            previews = previews,
            archiveUrl = ARCHIVE_LINK.find(html)
                ?.groupValues
                ?.getOrNull(1)
                ?.let(EhHtml::unescape)
                ?.trim()
                .orEmpty(),
        )
    }

    fun parsePreviews(html: String, gid: Long): List<EhPreview> {
        EhHtml.checkErrors(html)
        val block = EhHtml.divBlock(html, "id=\"gdt\"") ?: return emptyList()
        val byPosition = sortedMapOf<Int, String>()
        PREVIEW_LINK.findAll(block).forEach { m ->
            val pageToken = m.groupValues[1].lowercase()
            if (m.groupValues[2].toLongOrNull() != gid) return@forEach
            val position = (m.groupValues[3].toIntOrNull() ?: return@forEach) - 1
            if (position >= 0) byPosition.putIfAbsent(position, pageToken)
        }
        return byPosition.map { (position, pToken) -> EhPreview(position, pToken) }
    }

    fun parseTags(html: String): List<String> {
        val block = EhHtml.divBlock(html, "id=\"taglist\"") ?: return emptyList()
        val result = LinkedHashSet<String>()
        TAG_ROW.findAll(block).forEach { rowMatch ->
            val row = rowMatch.groupValues[1]
            val ns = TAG_NS.find(row)?.groupValues?.getOrNull(1)?.let(EhHtml::clean)
                ?.trimEnd(':', ' ')?.trim().orEmpty()
            val afterNs = row.substringAfter("</td>", row)
            TAG_A.findAll(afterNs).forEach { a ->
                val name = EhHtml.clean(a.groupValues[1])
                if (name.isNotBlank()) {
                    result += if (ns.isBlank()) name else "$ns:$name"
                }
            }
        }
        return result.toList()
    }
}
