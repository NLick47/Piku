package com.piku.client.source.ehentai.data.remote

import com.piku.client.core.source.ArchiveExportError
import com.piku.client.core.source.SourceArchiveOption
import com.piku.client.core.source.SourceArchiveOptions

internal object EhArchiveParser {

    private val DIV_TAG = Regex("""<div\b[^>]*>|</div\s*>""", RegexOption.IGNORE_CASE)
    private val OPEN_DIV_ID = Regex("""<div\b[^>]*\bid\s*=\s*["']([^"']+)["'][^>]*>""", RegexOption.IGNORE_CASE)
    private val FORM = Regex("""<form\b[^>]*>(.*?)</form>""", RegexOption.DOT_MATCHES_ALL)
    private val INPUT_VALUE = Regex(
        """<input\b[^>]*\bvalue\s*=\s*["']([^"']*)["'][^>]*>""",
        RegexOption.IGNORE_CASE,
    )
    private val P_STRONG = Regex(
        """<p\b[^>]*>\s*<strong\b[^>]*>(.*?)</strong>""",
        setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE),
    )
    private val DIV_STRONG = Regex(
        """<div\b[^>]*>\s*<strong\b[^>]*>(.*?)</strong>""",
        setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE),
    )
    private val HATH = Regex(
        """<p>\s*<a\b[^>]*onclick="return do_hathdl\('([^']+)'\)"[^>]*>([^<]+)</a>\s*</p>\s*<p>([^<]+)</p>\s*<p>([^<]+)</p>""",
        setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE),
    )
    private val FUNDS = Regex(
        """<p>\s*([\d,]+)\s*GP\s*\[[^\]]*]\s*(?:&nbsp;|\s)+\s*([\d,]+)\s*Credits\s*\[[^\]]*]\s*</p>""",
        RegexOption.IGNORE_CASE,
    )
    private val ANCHOR_HREF = Regex(
        """<a\b[^>]*\bhref\s*=\s*["']([^"']+)["']""",
        RegexOption.IGNORE_CASE,
    )

    fun parseList(html: String): SourceArchiveOptions {
        val scope = findDivById(html, "db") ?: html
        val options = LinkedHashMap<String, SourceArchiveOption>()
        val forms = FORM.findAll(scope).toList()
        forms.forEachIndexed { index, form ->
            val formHtml = form.groupValues[1]
            val values = INPUT_VALUE.findAll(formHtml)
                .map { EhHtml.unescape(it.groupValues[1]).trim() }
                .filter { it.isNotEmpty() }
                .toList()
            if (values.isEmpty()) return@forEachIndexed
            val res = values.first()
            val name = values.lastOrNull().orEmpty()
            val tailStart = form.range.last + 1
            val tailEnd = forms.getOrNull(index + 1)?.range?.first
                ?.coerceAtMost(tailStart + MAX_OPTION_TAIL)
                ?: minOf(scope.length, tailStart + MAX_OPTION_TAIL)
            if (tailStart >= tailEnd) return@forEachIndexed
            val tail = scope.substring(tailStart, tailEnd)
            val size = P_STRONG.find(tail)?.groupValues?.getOrNull(1)?.let(EhHtml::clean).orEmpty()
            val cost = DIV_STRONG.find(tail)?.groupValues?.getOrNull(1)?.let(EhHtml::clean)
                ?.replace(",", "")
                .orEmpty()
            val option = SourceArchiveOption(
                id = res,
                name = name,
                size = size,
                cost = cost,
            )
            options.putIfAbsent(option.key(), option)
        }
        HATH.findAll(scope).forEach { match ->
            val option = SourceArchiveOption(
                id = match.groupValues[1].trim(),
                name = EhHtml.clean(match.groupValues[2]),
                size = EhHtml.clean(match.groupValues[3]),
                cost = EhHtml.clean(match.groupValues[4]).replace(",", ""),
                isHAtH = true,
            )
            if (option.id.isNotBlank()) options.putIfAbsent(option.key(), option)
        }
        val funds = FUNDS.find(html)?.let { match ->
            val gp = match.groupValues[1].replace(",", "")
            val credits = match.groupValues[2].replace(",", "")
            "$gp GP · $credits Credits"
        }
        return SourceArchiveOptions(options = options.values.toList(), funds = funds)
    }

    fun parseDownloadUrl(html: String, site: EhSite): String? {
        checkArchiveErrors(html)
        val block = findDivById(html, "continue") ?: return null
        val href = ANCHOR_HREF.find(block)?.groupValues?.getOrNull(1) ?: return null
        val resolved = EhUrl.absolute(site, EhHtml.unescape(href))
        return "$resolved?start=1"
    }

    fun checkArchiveErrors(html: String) {
        if (html.contains("You must have a H@H client assigned to your account to use this feature.")) {
            throw ArchiveExportError.NoHAtHClient
        }
        if (html.contains("You do not have enough funds to download this archive.") ||
            html.contains("Insufficient funds.")
        ) {
            throw ArchiveExportError.InsufficientFunds
        }
    }

    private fun SourceArchiveOption.key(): String = "${if (isHAtH) "h" else "f"}:$id:$name"

    private fun findDivById(html: String, id: String): String? {
        val opens = OPEN_DIV_ID.findAll(html).filter { it.groupValues[1] == id }
        val open = opens.firstOrNull() ?: return null
        val start = open.range.first
        var depth = 1
        var pos = open.range.last + 1
        while (pos < html.length) {
            val match = DIV_TAG.find(html, pos) ?: return null
            if (match.value.startsWith("</")) {
                depth--
                if (depth == 0) return html.substring(start, match.range.last + 1)
            } else {
                depth++
            }
            pos = match.range.last + 1
        }
        return null
    }

    private const val MAX_OPTION_TAIL = 2000
}
