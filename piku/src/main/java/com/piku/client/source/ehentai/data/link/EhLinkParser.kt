package com.piku.client.source.ehentai.data.link

import com.piku.client.core.model.WorkKind
import com.piku.client.core.model.WorkSource
import com.piku.client.core.source.MAX_LINK_LENGTH
import com.piku.client.core.source.SourceLink
import com.piku.client.core.source.SourceLinkParser
import javax.inject.Inject

class EhLinkParser @Inject constructor() : SourceLinkParser {

    override val sourceId = WorkSource.EHENTAI

    override val hosts = setOf("e-hentai.org", "www.e-hentai.org", "exhentai.org", "www.exhentai.org")

    override fun parse(url: String): SourceLink? = parseEhLink(url)
}

private val GALLERY_LINK = Regex(
    """^(?:https?://)?(?:www\.)?(?:e-hentai|exhentai)\.org/(?:g|mpv)/(\d+)/([0-9a-fA-F]{10})/?(?:[?#].*)?$""",
    RegexOption.IGNORE_CASE,
)

private val PAGE_LINK = Regex(
    """^(?:https?://)?(?:www\.)?(?:e-hentai|exhentai)\.org/s/([0-9a-fA-F]{10})/(\d+)-(\d+)/?(?:[?#].*)?$""",
    RegexOption.IGNORE_CASE,
)

fun parseEhLink(raw: String): SourceLink? {
    val input = raw.trim()
    if (input.isEmpty() || input.length > MAX_LINK_LENGTH) return null
    GALLERY_LINK.matchEntire(input)?.let { m ->
        val gid = m.groupValues[1].toLongOrNull() ?: return null
        val token = m.groupValues[2].lowercase()
        return SourceLink.Work(
            source = WorkSource.EHENTAI,
            workId = gid,
            kind = WorkKind.ILLUST,
            sourceKey = token,
        )
    }
    PAGE_LINK.matchEntire(input)?.let { m ->
        val pageToken = m.groupValues[1].lowercase()
        val gid = m.groupValues[2].toLongOrNull() ?: return null
        val page = m.groupValues[3].toIntOrNull() ?: return null
        return SourceLink.Work(
            source = WorkSource.EHENTAI,
            workId = gid,
            kind = WorkKind.ILLUST,
            sourceKey = "s:$pageToken:$page",
        )
    }
    return null
}
