package com.piku.client.source.ehentai.data.remote

object EhConfig {

    const val LOGIN_PAGE_URL = "https://forums.e-hentai.org/index.php?act=Login"
    const val FORUMS_HOME_URL = "https://forums.e-hentai.org/"
    const val HOME_URL = "https://e-hentai.org/home.php"
    const val UCONFIG_EX_URL = "https://exhentai.org/uconfig.php"
    const val EXHENTAI_ROOT = "https://exhentai.org/"

    const val CHROME_VERSION = "126"

    const val USER_AGENT =
        "Mozilla/5.0 (Linux; Android 10; K) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/$CHROME_VERSION.0.0.0 Mobile Safari/537.36"

    const val DESKTOP_USER_AGENT =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/$CHROME_VERSION.0 Safari/537.36"

    const val CLIENT_NAME = "ehentai"
    const val PREFS_COOKIE_FILE = "ehentai_cookies.txt"
    const val PREFS_SETTINGS_FILE = "ehentai_settings"

    const val REFERER_HEADER = "X-Piku-Referer"
    const val USER_AGENT_HEADER = "X-Piku-User-Agent"

    const val REQUEST_GAP_MS = 1_100L

    const val API_BATCH_SIZE = 25
    const val API_PAUSE_EVERY = 5
    const val API_PAUSE_MS = 5_000L

    const val REQUEST_TIMEOUT_MS = 30_000L

    const val PREVIEW_PAGE_SIZE = 20

    const val DETAIL_TTL_MS = 10 * 60_000L
    const val PAGE_URL_TTL_MS = 5 * 60_000L

    const val TOPLIST_MAX_PAGES = 200
    const val TOPLIST_DEFAULT = "15"

    const val CAT_MISC = 0x1
    const val CAT_DOUJINSHI = 0x2
    const val CAT_MANGA = 0x4
    const val CAT_ARTIST_CG = 0x8
    const val CAT_GAME_CG = 0x10
    const val CAT_IMAGE_SET = 0x20
    const val CAT_COSPLAY = 0x40
    const val CAT_ASIAN_PORN = 0x80
    const val CAT_NON_H = 0x100
    const val CAT_WESTERN = 0x200
    const val CAT_PRIVATE = 0x400
    const val CAT_ALL = 0x7FF

    fun categoryBit(name: String): Int = when (name.trim().lowercase()) {
        "misc" -> CAT_MISC
        "doujinshi" -> CAT_DOUJINSHI
        "manga" -> CAT_MANGA
        "artist cg", "artist cg sets", "artistcg" -> CAT_ARTIST_CG
        "game cg", "game cg sets", "gamecg" -> CAT_GAME_CG
        "image set", "image sets", "imageset" -> CAT_IMAGE_SET
        "cosplay" -> CAT_COSPLAY
        "asian porn", "asianporn" -> CAT_ASIAN_PORN
        "non-h" -> CAT_NON_H
        "western" -> CAT_WESTERN
        "private" -> CAT_PRIVATE
        else -> CAT_MISC
    }

    fun isMangaCategory(name: String): Boolean = when (name.trim().lowercase()) {
        "doujinshi", "manga", "artist cg", "artist cg sets", "artistcg",
        "game cg", "game cg sets", "gamecg" -> true
        else -> false
    }

    fun isAdultCategory(name: String): Boolean = !name.equals("Non-H", ignoreCase = true)
}
