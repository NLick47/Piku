package com.piku.client.source.ehentai.data.remote

import java.net.URLEncoder

object EhUrl {

    fun applyLanguage(query: String, languageTag: String?): String {
        if (languageTag.isNullOrBlank()) return query.trim()
        if (query.contains("language:", ignoreCase = true) ||
            Regex("""(^|\s)l:""").containsMatchIn(query) ||
            query.contains("gid:", ignoreCase = true)
        ) {
            return query.trim()
        }
        return listOf(languageTag, query.trim()).filter { it.isNotEmpty() }.joinToString(" ")
    }

    fun search(
        site: EhSite,
        query: String = "",
        categoryMask: Int = EhConfig.CAT_ALL,
        languageTag: String? = null,
        minRating: Int = 0,
        next: String? = null,
    ): String {
        val params = mutableListOf<Pair<String, String>>()
        val q = applyLanguage(query, languageTag)
        if (q.isNotEmpty()) params += "f_search" to q
        val excluded = EhConfig.CAT_ALL xor (categoryMask and EhConfig.CAT_ALL)
        params += "f_cats" to excluded.toString()
        if (minRating > 0) {
            params += "advsearch" to "1"
            params += "f_srdd" to minRating.toString()
        }
        if (!next.isNullOrBlank()) params += "next" to next
        return site.rootUrl + query(params)
    }

    fun tag(site: EhSite, tag: String, next: String? = null): String {
        val params = mutableListOf<Pair<String, String>>()
        if (!next.isNullOrBlank()) params += "next" to next
        return site.rootUrl + "tag/" + encodePath(tag) + query(params)
    }

    fun gallery(site: EhSite, gid: Long, token: String, previewChunk: Int? = null): String {
        val base = site.rootUrl + "g/$gid/$token/"
        return if (previewChunk != null && previewChunk > 0) "${base}?p=$previewChunk" else base
    }

    fun multiPageViewer(site: EhSite, gid: Long, token: String): String =
        site.rootUrl + "mpv/$gid/$token/"

    fun page(site: EhSite, gid: Long, index: Int, pageToken: String, nlToken: String? = null): String {
        val base = site.rootUrl + "s/$pageToken/$gid-${index + 1}"
        return if (nlToken.isNullOrBlank()) base else "$base?nl=${encodeQuery(nlToken)}"
    }

    fun pageFromUrlParts(site: EhSite, gid: Long, page: Int, pageToken: String): String =
        site.rootUrl + "s/$pageToken/$gid-$page"

    fun uploader(site: EhSite, name: String): String = site.rootUrl + "uploader/" + encodePath(name)

    fun archive(site: EhSite, gid: Long, token: String): String =
        site.rootUrl + "archiver.php?gid=$gid&token=" + encodeQuery(token)

    fun absolute(site: EhSite, raw: String): String {
        val value = raw.trim()
        return when {
            value.startsWith("http://") || value.startsWith("https://") -> value
            value.startsWith("//") -> "https:$value"
            value.startsWith("/") -> site.origin + value
            else -> site.rootUrl + value
        }
    }

    fun popular(site: EhSite): String = site.rootUrl + "popular"

    fun toplist(site: EhSite, page: Int, tl: String = EhConfig.TOPLIST_DEFAULT): String {
        val params = mutableListOf<Pair<String, String>>("tl" to tl)
        if (page > 0) params += "p" to page.toString()
        return site.rootUrl + "toplist.php" + query(params)
    }

    fun encodePath(value: String): String =
        URLEncoder.encode(value, Charsets.UTF_8.name()).replace("+", "%20")

    fun encodeQuery(value: String): String =
        URLEncoder.encode(value, Charsets.UTF_8.name()).replace("+", "%20")

    private fun query(params: List<Pair<String, String>>): String =
        if (params.isEmpty()) "" else params.joinToString("&", prefix = "?") { (k, v) ->
            "${encodeQuery(k)}=${encodeQuery(v)}"
        }
}
