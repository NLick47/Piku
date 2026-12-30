package com.piku.client.source.ehentai.data.source

import androidx.annotation.StringRes
import com.piku.client.R
import com.piku.client.source.ehentai.data.remote.EhConfig

data class EhOption(
    val id: String,
    @StringRes val labelRes: Int,
    val categoryMask: Int = EhConfig.CAT_ALL,
    val languageTag: String? = null,
    val minRating: Int = 0,
)

object EhOptions {

    const val GROUP_CATEGORY = "category"
    const val GROUP_LANGUAGE = "language"
    const val GROUP_RATING = "rating"

    const val OPTION_ALL = "all"
    const val OPTION_ANY = "any"

    val CATEGORY_OPTIONS = listOf(
        EhOption(OPTION_ALL, R.string.ehentai_cat_all, categoryMask = EhConfig.CAT_ALL),
        EhOption("doujinshi", R.string.ehentai_cat_doujinshi, categoryMask = EhConfig.CAT_DOUJINSHI),
        EhOption("manga", R.string.ehentai_cat_manga, categoryMask = EhConfig.CAT_MANGA),
        EhOption("artist_cg", R.string.ehentai_cat_artist_cg, categoryMask = EhConfig.CAT_ARTIST_CG),
        EhOption("game_cg", R.string.ehentai_cat_game_cg, categoryMask = EhConfig.CAT_GAME_CG),
        EhOption("image_set", R.string.ehentai_cat_image_set, categoryMask = EhConfig.CAT_IMAGE_SET),
        EhOption("cosplay", R.string.ehentai_cat_cosplay, categoryMask = EhConfig.CAT_COSPLAY),
        EhOption("asian_porn", R.string.ehentai_cat_asian_porn, categoryMask = EhConfig.CAT_ASIAN_PORN),
        EhOption("non_h", R.string.ehentai_cat_non_h, categoryMask = EhConfig.CAT_NON_H),
        EhOption("western", R.string.ehentai_cat_western, categoryMask = EhConfig.CAT_WESTERN),
        EhOption("misc", R.string.ehentai_cat_misc, categoryMask = EhConfig.CAT_MISC),
    )

    val LANGUAGE_OPTIONS = listOf(
        EhOption(OPTION_ALL, R.string.ehentai_lang_all, languageTag = null),
        EhOption("chinese", R.string.ehentai_lang_chinese, languageTag = "language:chinese"),
        EhOption("japanese", R.string.ehentai_lang_japanese, languageTag = "language:japanese"),
        EhOption("english", R.string.ehentai_lang_english, languageTag = "language:english"),
        EhOption("korean", R.string.ehentai_lang_korean, languageTag = "language:korean"),
    )

    val RATING_OPTIONS = listOf(
        EhOption(OPTION_ANY, R.string.ehentai_rating_any, minRating = 0),
        EhOption("2", R.string.ehentai_rating_2, minRating = 2),
        EhOption("3", R.string.ehentai_rating_3, minRating = 3),
        EhOption("4", R.string.ehentai_rating_4, minRating = 4),
    )

    fun categoryMask(filters: Map<String, String>): Int {
        val id = filters[GROUP_CATEGORY] ?: OPTION_ALL
        return CATEGORY_OPTIONS.firstOrNull { it.id == id }?.categoryMask ?: EhConfig.CAT_ALL
    }

    fun languageTag(filters: Map<String, String>): String? {
        val id = filters[GROUP_LANGUAGE] ?: OPTION_ALL
        return LANGUAGE_OPTIONS.firstOrNull { it.id == id }?.languageTag
    }

    fun minRating(filters: Map<String, String>): Int {
        val id = filters[GROUP_RATING] ?: OPTION_ANY
        return RATING_OPTIONS.firstOrNull { it.id == id }?.minRating ?: 0
    }
}
