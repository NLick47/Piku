package com.piku.client.core.ui.common

import com.piku.client.R
import com.piku.client.core.model.AppError

fun AppError.toFeedErrorRes(): Int = when (this) {
    is AppError.Network -> R.string.home_error_network
    is AppError.NotFound -> R.string.error_content_not_found
    is AppError.LoginRequired -> R.string.ehentai_error_login
    is AppError.QuotaExceeded -> R.string.ehentai_error_quota
    is AppError.IpBanned -> R.string.ehentai_error_banned
    is AppError.ChallengeRequired -> R.string.ehentai_error_challenge
    is AppError.Unavailable -> R.string.ehentai_error_unavailable
    else -> R.string.home_error_parse
}