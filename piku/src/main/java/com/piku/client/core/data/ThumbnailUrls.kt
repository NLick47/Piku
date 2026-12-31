package com.piku.client.core.data

internal enum class ThumbnailTier {
    SQUARE,
    PROPORTIONAL,
    SEAMLESS,
    HERO,
}

internal object ThumbnailUrls {

    fun forTier(url: String, tier: ThumbnailTier): String = when (tier) {
        ThumbnailTier.SQUARE -> feedThumbUrl(url)
        ThumbnailTier.PROPORTIONAL -> proportionalThumbUrl(url)
        ThumbnailTier.SEAMLESS -> seamlessThumbUrl(url)
        ThumbnailTier.HERO -> heroFeedThumbUrl(url)
    }

    fun feedThumbUrl(url: String): String =
        if ("_640.jpg" in url) url.replace("_640.jpg", "_360.jpg") else url

    fun seamlessThumbUrl(url: String): String =
        pximgTierThumb(url, "360x360_70") { path ->
            when {
                path.startsWith("img-master/") && path.endsWith("_master1200.jpg") ->
                    path.removeSuffix("_master1200.jpg") + "_square1200.jpg"
                path.startsWith("img-master/") && path.endsWith("_square1200.jpg") -> path
                path.startsWith("custom-thumb/") && path.endsWith("_master1200.jpg") ->
                    path.removeSuffix("_master1200.jpg") + "_custom1200.jpg"
                path.startsWith("custom-thumb/") && path.endsWith("_custom1200.jpg") -> path
                else -> null
            }
        }

    fun proportionalThumbUrl(url: String): String =
        pximgTierThumb(url, "540x540_70") { path ->
            when {
                path.startsWith("img-master/") && path.endsWith("_master1200.jpg") -> path
                path.startsWith("img-master/") && path.endsWith("_square1200.jpg") ->
                    path.removeSuffix("_square1200.jpg") + "_master1200.jpg"
                path.startsWith("custom-thumb/") && path.endsWith("_custom1200.jpg") -> path
                path.startsWith("custom-thumb/") && path.endsWith("_master1200.jpg") ->
                    path.removeSuffix("_master1200.jpg") + "_custom1200.jpg"
                else -> null
            }
        }

    fun heroFeedThumbUrl(url: String): String =
        if (url.startsWith("https://i.pximg.net/c/") && url.contains("/img-master/")) {
            "https://i.pximg.net/" + url.removePrefix("https://i.pximg.net/c/").substringAfter('/')
        } else {
            url
        }

    fun pixivSpeedTierThumb(url: String): String {
        if (!url.startsWith("https://i.pximg.net/c/")) return url
        if (!url.contains("/img-master/") || !WEB_SQUARE_THUMB_SUFFIX.containsMatchIn(url)) return url
        val path = url.removePrefix("https://i.pximg.net/c/").substringAfter('/')
        return "https://i.pximg.net/c/540x540_70/" + WEB_SQUARE_THUMB_SUFFIX.replace(path, "_master1200.jpg")
    }

    fun pixivProportionalThumb(url: String): String {
        if (!url.startsWith("https://i.pximg.net/c/")) return url
        if (!WEB_CROPPED_THUMB_SUFFIX.containsMatchIn(url)) return url
        val path = url.removePrefix("https://i.pximg.net/c/").substringAfter('/')
        return if (path.startsWith("custom-thumb/")) {
            "https://i.pximg.net/c/540x540_70/$path"
        } else {
            "https://i.pximg.net/" + WEB_CROPPED_THUMB_SUFFIX.replace(path, "_master1200.jpg")
        }
    }

    fun pixivRelatedThumb(url: String): String {
        if (!url.startsWith("https://i.pximg.net/c/")) return url
        if (!url.contains("/img-master/") || !url.endsWith("_master1200.jpg")) return url
        val path = url.removePrefix("https://i.pximg.net/c/").substringAfter('/')
        return "https://i.pximg.net/c/250x250_80_a2/" +
            path.removeSuffix("_master1200.jpg") + "_square1200.jpg"
    }

    fun pixivTagThumb(square: String, medium: String): String = when {
        square.startsWith(SQUARE_THUMB_170) -> SQUARE_THUMB_540 + square.removePrefix(SQUARE_THUMB_170)
        medium.isNotBlank() -> medium
        else -> square
    }

    fun detailTierUrl(url: String): String =
        url.replace("_360.jpg", "_640.jpg")

    fun fileKey(url: String): String =
        PIXIV_CROPPED_FILE.replace(
            PIXIV_SIZE_PREFIX.replace(feedThumbUrl(url), "https://i.pximg.net/")
                .replace("://i.pximg.net/custom-thumb/", "://i.pximg.net/img-master/"),
            "_master1200.jpg",
        )

    private fun pximgTierThumb(
        url: String,
        tier: String,
        fileOf: (String) -> String?,
    ): String {
        val downgraded = feedThumbUrl(url)
        if (!downgraded.startsWith("https://i.pximg.net/")) return downgraded
        val raw = downgraded.removePrefix("https://i.pximg.net/")
        val path = if (raw.startsWith("c/")) raw.removePrefix("c/").substringAfter('/') else raw
        val file = fileOf(path) ?: return downgraded
        return "https://i.pximg.net/c/$tier/$file"
    }

    private val WEB_CROPPED_THUMB_SUFFIX = Regex("_(square|custom)1200\\.jpg$")
    private val WEB_SQUARE_THUMB_SUFFIX = Regex("_square1200\\.jpg$")
    private const val SQUARE_THUMB_170 = "https://i.pximg.net/c/170x170_90_a2/"
    private const val SQUARE_THUMB_540 = "https://i.pximg.net/c/540x540_70/"
    private val PIXIV_SIZE_PREFIX = Regex("^https://i\\.pximg\\.net/c/[^/]+/")
    private val PIXIV_CROPPED_FILE = Regex("_(square|custom)1200\\.jpg$")
}
