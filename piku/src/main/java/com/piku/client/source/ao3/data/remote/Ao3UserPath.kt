package com.piku.client.source.ao3.data.remote

import java.net.URLEncoder

internal object Ao3UserPath {
    fun encode(user: String): String =
        URLEncoder.encode(user.trim(), "UTF-8").replace("+", "%20")
}
