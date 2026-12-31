package com.piku.client.core.network.image

import okhttp3.HttpUrl

enum class ImageUpstream(
    val host: String,
    val relayPrefix: String,
    /**
     * 直连探测用的图。
     * poipiku 用图床自己的小图标；pixiv 特意用 **master1200 大图**——小缩略图在这条线上
     * 也秒回，只有大图才代表"直连够不够用"，探测结论必须反映真正出问题的那个场景。
     */
    val probePath: String,
    /** 探测要不要真读 body：pixiv 的结论取决于大图传不传得完，只看响应头会永远判"可用" */
    val probeWithBody: Boolean = false,
    /** 这条上游有没有带点 SNI 的原生通道（依赖固定 IP 表，见 DoHDns.STATIC_ADDRESSES） */
    val nativeCapable: Boolean = false,
    val referer: String? = null,
    val relayPort: Int? = null,
    val directFallbackOnRelayRejected: Boolean = true,
    val swapsRouteOnTransferFailure: Boolean = true,
) {
    POIPIKU(
        "cdn.poipiku.com",
        "",
        "/assets/img/poipiku_icon_512x512_2.png",
        nativeCapable = true,
    ),
    PIXIV(
        "i.pximg.net",
        "/pximg",
        "/img-master/img/2026/09/27/00/43/35/150148598_p0_master1200.jpg",
        probeWithBody = true,
        referer = "https://www.pixiv.net/",
    ),
    EHENTAI(
        "ehgt.org",
        "/ehimg",
        "/g/blank.gif",
        probeWithBody = false,
        referer = "https://e-hentai.org/",
        relayPort = 443,
        directFallbackOnRelayRejected = false,
        swapsRouteOnTransferFailure = false,
    ),
    ;

    /** 直连探测地址（中转探测由 [relayPath] 换前缀） */
    val probeUrl: String get() = "https://$host$probePath"

    fun matchesHost(host: String): Boolean = when (this) {
        EHENTAI -> host == "ehgt.org" || host.endsWith(".ehgt.org") || host.endsWith(".hath.network")
        else -> host == this.host
    }

    fun matchesUrl(url: HttpUrl): Boolean = when (this) {
        EHENTAI -> matchesHost(url.host) || (url.host == "s.exhentai.org" && isExhentaiImagePath(url.encodedPath))
        else -> matchesHost(url.host)
    }

    private fun isExhentaiImagePath(path: String): Boolean =
        path.startsWith("/w/") || path.startsWith("/t/") || path.startsWith("/h/") || path.startsWith("/g/")

    fun relayPath(encodedPath: String): String = relayPrefix + encodedPath

    fun relayPath(url: HttpUrl): String = when (this) {
        EHENTAI -> "$relayPrefix/${url.host}/${url.port}${url.encodedPath}"
        else -> relayPath(url.encodedPath)
    }

    companion object {
        fun of(host: String): ImageUpstream? = entries.firstOrNull { it.matchesHost(host) }

        fun of(url: HttpUrl): ImageUpstream? = entries.firstOrNull { it.matchesUrl(url) }

        /** 是不是受管上游；不是（含中继自己）就不改写 */
        fun isUpstreamHost(host: String): Boolean = of(host) != null
    }
}
