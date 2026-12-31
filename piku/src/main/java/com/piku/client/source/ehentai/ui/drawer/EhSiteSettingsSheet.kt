package com.piku.client.source.ehentai.ui.drawer

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.piku.client.core.ui.common.PikuLoadingIndicator
import com.piku.client.R
import com.piku.client.core.ui.common.PikuBottomSheet
import com.piku.client.core.ui.common.PikuSheetSubtitle
import com.piku.client.core.ui.common.PikuSheetTitle
import com.piku.client.core.ui.theme.PikuColors
import com.piku.client.source.ehentai.data.auth.EhAuthError
import com.piku.client.source.ehentai.data.remote.EhSite
import com.piku.client.source.poipiku.ui.login.LoginErrorBanner
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EhSiteSettingsSheet(
    current: EhSite,
    loggedIn: Boolean,
    onSelect: suspend (EhSite) -> Result<Unit>,
    onDismiss: () -> Unit,
    dark: Boolean,
) {
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    var errorRes by remember { mutableStateOf<Int?>(null) }

    PikuBottomSheet(
        onDismissRequest = onDismiss,
        dark = dark,
        scrollable = true,
    ) {
        PikuSheetTitle(text = stringResource(R.string.ehentai_site_title))
        Spacer(Modifier.height(6.dp))
        PikuSheetSubtitle(text = stringResource(R.string.ehentai_site_hint))
        Spacer(Modifier.height(14.dp))
        EhSite.entries.forEach { site ->
            SiteOptionRow(
                title = stringResource(site.labelRes()),
                subtitle = stringResource(site.subtitleRes()),
                selected = current == site,
                enabled = !busy,
                onClick = {
                    if (busy) return@SiteOptionRow
                    if (site == current) {
                        onDismiss()
                        return@SiteOptionRow
                    }
                    if (site == EhSite.EXHENTAI && !loggedIn) {
                        errorRes = R.string.ehentai_site_error_login
                        return@SiteOptionRow
                    }
                    errorRes = null
                    scope.launch {
                        busy = true
                        val result = onSelect(site)
                        busy = false
                        result.onSuccess { onDismiss() }
                            .onFailure { error ->
                                errorRes = when (error) {
                                    EhAuthError.NotLoggedIn -> R.string.ehentai_site_error_login
                                    EhAuthError.ExhentaiUnavailable -> R.string.ehentai_site_error_ex
                                    EhAuthError.Network -> R.string.login_error_network
                                    else -> R.string.login_error_unknown
                                }
                            }
                    }
                },
            )
            Spacer(Modifier.height(4.dp))
        }
        if (busy) {
            Spacer(Modifier.height(8.dp))
            PikuLoadingIndicator(
                color = PikuColors.accent,
                size = 18.dp,
                strokeWidth = 2.dp,
            )
        }
        errorRes?.let { res ->
            Spacer(Modifier.height(10.dp))
            LoginErrorBanner(message = stringResource(res), dark = dark)
        }
        Spacer(Modifier.height(8.dp))
    }
}

internal fun EhSite.subtitleRes(): Int = when (this) {
    EhSite.EHENTAI -> R.string.ehentai_site_main_hint
    EhSite.EXHENTAI -> R.string.ehentai_site_ex_hint
}

@Composable
private fun SiteOptionRow(
    title: String,
    subtitle: String,
    selected: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                text = title,
                color = PikuColors.textPrimary,
                fontSize = 14.sp,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            )
            Spacer(Modifier.height(2.dp))
            Text(
                text = subtitle,
                color = PikuColors.textSecondary,
                fontSize = 11.sp,
            )
        }
        if (selected) {
            Spacer(Modifier.width(8.dp))
            Icon(
                imageVector = Icons.Outlined.Check,
                contentDescription = null,
                tint = PikuColors.accent,
                modifier = Modifier.size(20.dp),
            )
        }
    }
}
