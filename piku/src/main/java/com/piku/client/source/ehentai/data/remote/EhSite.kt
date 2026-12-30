package com.piku.client.source.ehentai.data.remote

enum class EhSite(
    val key: String,
    val host: String,
    val rootUrl: String,
    val apiUrl: String,
) {
    EHENTAI(
        key = "ehentai",
        host = "e-hentai.org",
        rootUrl = "https://e-hentai.org/",
        apiUrl = "https://api.e-hentai.org/api.php",
    ),
    EXHENTAI(
        key = "exhentai",
        host = "exhentai.org",
        rootUrl = "https://exhentai.org/",
        apiUrl = "https://s.exhentai.org/api.php",
    ),
    ;

    val origin: String get() = rootUrl.trimEnd('/')

    companion object {
        fun fromKey(key: String?): EhSite? = entries.firstOrNull { it.key == key }
    }
}
