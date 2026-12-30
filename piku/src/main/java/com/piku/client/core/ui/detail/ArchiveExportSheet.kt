package com.piku.client.core.ui.detail

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.piku.client.R
import com.piku.client.core.source.SourceArchiveOption
import com.piku.client.core.ui.common.PikuBottomSheet
import com.piku.client.core.ui.common.PikuLoadingIndicator
import com.piku.client.core.ui.common.PikuSheetSubtitle
import com.piku.client.core.ui.common.PikuSheetTitle
import com.piku.client.core.ui.theme.PikuColors

data class ArchiveSheetState(
    val visible: Boolean = false,
    val loading: Boolean = false,
    val options: List<SourceArchiveOption> = emptyList(),
    val funds: String? = null,
    val errorRes: Int? = null,
    val loginRequired: Boolean = false,
    val requesting: SourceArchiveOption? = null,
)

sealed interface ArchiveExportEvent {
    data class Download(val url: String) : ArchiveExportEvent
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ArchiveExportSheet(
    state: ArchiveSheetState,
    dark: Boolean,
    onDismiss: () -> Unit,
    onSelect: (SourceArchiveOption) -> Unit,
    onLoginClick: () -> Unit,
    onRetry: () -> Unit,
) {
    if (!state.visible) return
    val cardBg = if (dark) Color.White.copy(alpha = 0.07f) else Color.White.copy(alpha = 0.65f)
    val cardBorder = PikuColors.border.copy(alpha = 0.5f)
    PikuBottomSheet(
        onDismissRequest = onDismiss,
        dark = dark,
        scrollable = true,
    ) {
        PikuSheetTitle(text = stringResource(R.string.archive_export_title))
        if (!state.funds.isNullOrBlank()) {
            Spacer(Modifier.height(4.dp))
            PikuSheetSubtitle(text = stringResource(R.string.archive_funds, state.funds))
        }
        Spacer(Modifier.height(14.dp))

        when {
            state.loginRequired -> {
                Text(
                    text = stringResource(R.string.archive_login_required),
                    color = PikuColors.textSecondary,
                    fontSize = 13.sp,
                    lineHeight = 19.sp,
                )
                Spacer(Modifier.height(10.dp))
                Text(
                    text = stringResource(R.string.archive_login_action),
                    color = PikuColors.accent,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Medium,
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .clickable(onClick = onLoginClick)
                        .padding(horizontal = 10.dp, vertical = 8.dp),
                )
            }
            state.loading -> {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(120.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    PikuLoadingIndicator(size = 24.dp, color = PikuColors.accent)
                }
            }
            state.options.isEmpty() -> {
                if (state.errorRes != null) {
                    Text(
                        text = stringResource(state.errorRes),
                        color = PikuColors.error,
                        fontSize = 13.sp,
                    )
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = stringResource(R.string.common_retry),
                        color = PikuColors.accent,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Medium,
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .clickable(onClick = onRetry)
                            .padding(horizontal = 10.dp, vertical = 8.dp),
                    )
                } else {
                    Text(
                        text = stringResource(R.string.archive_empty),
                        color = PikuColors.textSecondary,
                        fontSize = 13.sp,
                    )
                }
            }
            else -> {
                if (state.errorRes != null) {
                    Text(
                        text = stringResource(state.errorRes),
                        color = PikuColors.error,
                        fontSize = 12.sp,
                        modifier = Modifier.padding(bottom = 10.dp),
                    )
                }
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(cardBg)
                        .border(0.5.dp, cardBorder, RoundedCornerShape(14.dp)),
                ) {
                    state.options.forEachIndexed { index, option ->
                        if (index > 0) {
                            Box(
                                Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 14.dp)
                                    .height(0.5.dp)
                                    .background(PikuColors.border.copy(alpha = 0.5f)),
                            )
                        }
                        ArchiveOptionRow(
                            option = option,
                            requesting = state.requesting == option,
                            enabled = state.requesting == null,
                            onClick = { onSelect(option) },
                        )
                    }
                }
            }
        }
        Spacer(Modifier.height(10.dp))
    }
}

@Composable
private fun ArchiveOptionRow(
    option: SourceArchiveOption,
    requesting: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 13.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = optionTitle(option),
                color = PikuColors.textPrimary,
                fontSize = 14.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            val meta = buildList {
                if (option.size.isNotBlank()) add(option.size)
                optionCost(option)?.let(::add)
            }.joinToString(" · ")
            if (meta.isNotBlank()) {
                Spacer(Modifier.height(2.dp))
                Text(
                    text = meta,
                    color = PikuColors.textFaint,
                    fontSize = 11.sp,
                )
            }
        }
        if (requesting) {
            Spacer(Modifier.width(10.dp))
            PikuLoadingIndicator(size = 18.dp, color = PikuColors.accent, strokeWidth = 2.dp)
        }
    }
}

@Composable
private fun optionTitle(option: SourceArchiveOption): String = when {
    option.isHAtH -> stringResource(R.string.archive_hath, option.name)
    option.id == "org" -> stringResource(R.string.archive_original)
    else -> stringResource(R.string.archive_resample)
}

@Composable
private fun optionCost(option: SourceArchiveOption): String? {
    val cost = option.cost.trim()
    if (cost.isEmpty()) return null
    return if (cost == "0" || cost.equals("free", ignoreCase = true) || cost.equals("free!", ignoreCase = true)) {
        stringResource(R.string.archive_free)
    } else {
        cost
    }
}
