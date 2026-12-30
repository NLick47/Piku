package com.piku.client.source.ehentai.ui.login

import com.piku.client.R
import com.piku.client.source.ehentai.data.auth.EhAuthError

internal fun Throwable.toEhLoginErrorRes(): Int = when (this) {
    EhAuthError.ChallengeRequired -> R.string.ehentai_login_error_challenge
    EhAuthError.InvalidCookie -> R.string.ehentai_login_error_cookie
    EhAuthError.Network -> R.string.login_error_network
    else -> R.string.login_error_unknown
}
