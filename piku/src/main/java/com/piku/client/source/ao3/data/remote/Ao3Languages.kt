package com.piku.client.source.ao3.data.remote

import androidx.annotation.StringRes
import com.piku.client.R
import com.piku.client.core.source.SourceSearch

internal object Ao3Languages {

    const val ALL = SourceSearch.LANGUAGE_ALL

    data class Option(val id: String, @StringRes val labelRes: Int)

    val options: List<Option> = listOf(
        Option("zh", R.string.ao3_language_zh),
        Option("yue", R.string.ao3_language_yue),
        Option("en", R.string.ao3_language_en),
        Option("ja", R.string.ao3_language_ja),
        Option("ko", R.string.ao3_language_ko),
        Option("es", R.string.ao3_language_es),
        Option("fr", R.string.ao3_language_fr),
        Option("de", R.string.ao3_language_de),
        Option("ru", R.string.ao3_language_ru),
        Option("ptBR", R.string.ao3_language_pt_br),
        Option("it", R.string.ao3_language_it),
        Option("vi", R.string.ao3_language_vi),
        Option("th", R.string.ao3_language_th),
        Option("id", R.string.ao3_language_id),
    )

    fun codeOf(choice: String?): String? =
        choice?.takeIf { chosen -> options.any { it.id == chosen } }
}
