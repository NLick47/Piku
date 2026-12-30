package com.piku.client.core.ui.downloads

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.DownloadForOffline
import androidx.compose.material.icons.outlined.Pause
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.piku.client.R
import com.piku.client.core.download.DownloadItem
import com.piku.client.core.download.DownloadStatus
import com.piku.client.core.model.Work
import com.piku.client.core.model.WorkKey
import com.piku.client.core.ui.common.PikuAsyncImage
import com.piku.client.core.ui.common.PikuBackButton
import com.piku.client.core.ui.common.PikuLoadingIndicator
import com.piku.client.core.ui.common.labelRes
import com.piku.client.core.ui.sheets.ConfirmDestructiveDialog
import com.piku.client.core.ui.theme.GlassHeaderTintDark
import com.piku.client.core.ui.theme.GlassHeaderTintLight
import com.piku.client.core.ui.theme.HomeBgBottomDark
import com.piku.client.core.ui.theme.HomeBgBottomLight
import com.piku.client.core.ui.theme.HomeBgTopDark
import com.piku.client.core.ui.theme.HomeBgTopLight
import com.piku.client.core.ui.theme.LocalDarkTheme
import com.piku.client.core.ui.theme.PikuColors
import com.piku.client.core.ui.theme.PikuLayout
import com.piku.client.core.ui.theme.SoftBorderLight
import com.piku.client.core.ui.theme.WorkCardBgDark
import com.piku.client.core.ui.theme.WorkCardBorderDark
import java.util.Locale

@Composable
fun DownloadsScreen(
    onBack: () -> Unit,
    onOpenWork: (Work) -> Unit,
    onOpenReader: (WorkKey) -> Unit,
    viewModel: DownloadsViewModel = hiltViewModel(),
) {
    val dark = LocalDarkTheme.current
    val state by viewModel.state.collectAsStateWithLifecycle()
    var deleteTarget by remember { mutableStateOf<DownloadItem?>(null) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    if (dark) listOf(HomeBgTopDark, HomeBgBottomDark)
                    else listOf(HomeBgTopLight, HomeBgBottomLight),
                ),
            )
            .navigationBarsPadding(),
    ) {
        DownloadsHeader(
            count = state.items.size,
            totalBytes = state.totalBytes,
            activeCount = state.activeCount,
            resumableCount = state.resumableCount,
            dark = dark,
            onBack = onBack,
            onPauseAll = viewModel::pauseAll,
            onResumeAll = viewModel::resumeAll,
        )

        if (state.items.isEmpty()) {
            DownloadsEmptyState()
        } else {
            LazyColumn(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                items(state.items, key = { it.key.toString() }) { item ->
                    DownloadCard(
                        item = item,
                        dark = dark,
                        onClick = {
                            if (item.status == DownloadStatus.COMPLETED) {
                                onOpenReader(item.key)
                            } else {
                                onOpenWork(item.work)
                            }
                        },
                        onPause = { viewModel.pause(item) },
                        onResume = { viewModel.resume(item) },
                        onDelete = { deleteTarget = item },
                    )
                }
            }
        }
    }

    deleteTarget?.let { item ->
        ConfirmDestructiveDialog(
            title = stringResource(R.string.download_delete_title),
            message = stringResource(
                R.string.download_delete_message,
                item.work.title.ifBlank { stringResource(R.string.detail_untitled) },
                downloadSize(item.bytes),
            ),
            confirmLabel = stringResource(R.string.download_delete_confirm),
            onConfirm = {
                deleteTarget = null
                viewModel.delete(item)
            },
            onDismiss = { deleteTarget = null },
            dark = dark,
        )
    }
}

@Composable
private fun DownloadsHeader(
    count: Int,
    totalBytes: Long,
    activeCount: Int,
    resumableCount: Int,
    dark: Boolean,
    onBack: () -> Unit,
    onPauseAll: () -> Unit,
    onResumeAll: () -> Unit,
) {
    val showToggle = activeCount > 0 || resumableCount > 0
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .statusBarsPadding()
            .background(if (dark) GlassHeaderTintDark else GlassHeaderTintLight),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 4.dp, end = 8.dp, top = 8.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            PikuBackButton(
                onClick = onBack,
                dark = dark,
                contentDescription = stringResource(R.string.back),
            )
            Column(
                modifier = Modifier
                    .weight(1f)
                    .padding(start = 2.dp),
            ) {
                Text(
                    text = stringResource(R.string.download_title),
                    color = PikuColors.textPrimary,
                    fontSize = 17.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                )
                Text(
                    text = stringResource(
                        R.string.download_page_subtitle,
                        count,
                        downloadSize(totalBytes),
                    ),
                    color = PikuColors.textFaint,
                    fontSize = 11.sp,
                )
            }
            if (showToggle) {
                val pause = activeCount > 0
                Box(
                    modifier = Modifier
                        .size(36.dp)
                        .clip(CircleShape)
                        .clickable(onClick = if (pause) onPauseAll else onResumeAll),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = if (pause) Icons.Outlined.Pause else Icons.Outlined.PlayArrow,
                        contentDescription = stringResource(
                            if (pause) R.string.download_pause_all else R.string.download_resume_all,
                        ),
                        tint = PikuColors.textSecondary,
                        modifier = Modifier.size(19.dp),
                    )
                }
            }
        }
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(0.5.dp)
                .background(PikuColors.border.copy(alpha = 0.6f)),
        )
    }
}

@Composable
private fun DownloadsEmptyState() {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 40.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Box(
            modifier = Modifier
                .size(76.dp)
                .clip(CircleShape)
                .background(PikuColors.surfaceSoft),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = Icons.Outlined.DownloadForOffline,
                contentDescription = null,
                tint = PikuColors.textFaint,
                modifier = Modifier.size(34.dp),
            )
        }
        Spacer(Modifier.height(16.dp))
        Text(
            text = stringResource(R.string.download_empty),
            color = PikuColors.textPrimary,
            fontSize = 15.sp,
            fontWeight = FontWeight.Medium,
        )
        Spacer(Modifier.height(6.dp))
        Text(
            text = stringResource(R.string.download_empty_hint),
            color = PikuColors.textFaint,
            fontSize = 12.sp,
            lineHeight = 18.sp,
        )
    }
}

@Composable
private fun DownloadCard(
    item: DownloadItem,
    dark: Boolean,
    onClick: () -> Unit,
    onPause: () -> Unit,
    onResume: () -> Unit,
    onDelete: () -> Unit,
) {
    val shape = RoundedCornerShape(PikuLayout.CardCorner)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(if (dark) WorkCardBgDark else Color(0xE6FFFFFF))
            .border(
                BorderStroke(
                    0.5.dp,
                    if (dark) WorkCardBorderDark else SoftBorderLight,
                ),
                shape,
            )
            .clickable(onClick = onClick)
            .padding(12.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            DownloadThumbnail(item, dark)
            Spacer(Modifier.width(12.dp))
            Column(
                modifier = Modifier
                    .weight(1f)
                    .padding(vertical = 2.dp),
            ) {
                Text(
                    text = item.work.title.ifBlank { stringResource(R.string.detail_untitled) },
                    color = PikuColors.textPrimary,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    lineHeight = 19.sp,
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    text = buildString {
                        append(stringResource(item.work.source.labelRes()))
                        val author = item.work.authorName.trim()
                        if (author.isNotEmpty()) {
                            append(" · ")
                            append(author)
                        }
                    },
                    color = PikuColors.textFaint,
                    fontSize = 11.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(10.dp))
                DownloadStatusLine(item)
                if (item.status != DownloadStatus.COMPLETED && item.pageCount > 0) {
                    Spacer(Modifier.height(6.dp))
                    DownloadProgressBar(item, dark)
                }
            }
            Spacer(Modifier.width(6.dp))
            DownloadActions(
                item = item,
                onPause = onPause,
                onResume = onResume,
                onDelete = onDelete,
            )
        }
    }
}

@Composable
private fun DownloadThumbnail(item: DownloadItem, dark: Boolean) {
    val model = item.coverUri?.takeIf { it.isNotBlank() } ?: item.work.thumbnailUrl
    Box(
        modifier = Modifier
            .width(72.dp)
            .height(100.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(PikuColors.surfaceSoft),
        contentAlignment = Alignment.Center,
    ) {
        if (model.isNotBlank()) {
            PikuAsyncImage(
                model = model,
                contentDescription = null,
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop,
                showLoading = false,
            )
        } else {
            Icon(
                imageVector = Icons.Outlined.DownloadForOffline,
                contentDescription = null,
                tint = PikuColors.textFaint,
                modifier = Modifier.size(24.dp),
            )
        }
    }
}

@Composable
private fun DownloadStatusLine(item: DownloadItem) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (item.status == DownloadStatus.DOWNLOADING && item.pageCount == 0) {
            PikuLoadingIndicator(
                size = 12.dp,
                strokeWidth = 1.5.dp,
                color = PikuColors.textSecondary,
            )
            Spacer(Modifier.width(6.dp))
        }
        Text(
            text = when (item.status) {
                DownloadStatus.QUEUED -> stringResource(R.string.download_state_queued)
                DownloadStatus.DOWNLOADING -> if (item.pageCount > 0) {
                    stringResource(
                        R.string.download_state_downloading,
                        item.donePages.coerceAtMost(item.pageCount),
                        item.pageCount,
                    )
                } else {
                    stringResource(R.string.download_state_preparing)
                }
                DownloadStatus.PAUSED -> stringResource(R.string.download_state_paused)
                DownloadStatus.FAILED -> stringResource(R.string.download_state_failed)
                DownloadStatus.COMPLETED -> stringResource(
                    R.string.download_state_completed,
                    downloadSize(item.bytes),
                )
            },
            color = when (item.status) {
                DownloadStatus.FAILED -> PikuColors.error
                DownloadStatus.COMPLETED -> PikuColors.textSecondary
                else -> PikuColors.accent
            },
            fontSize = 12.sp,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
        )
        if (item.status != DownloadStatus.COMPLETED && item.pageCount > 0) {
            Spacer(Modifier.weight(1f))
            Text(
                text = "${item.donePages.coerceAtMost(item.pageCount)}/${item.pageCount}",
                color = PikuColors.textFaint,
                fontSize = 11.sp,
                maxLines = 1,
            )
        }
    }
}

@Composable
private fun DownloadProgressBar(item: DownloadItem, dark: Boolean) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(3.dp)
            .clip(RoundedCornerShape(2.dp))
            .background(if (dark) Color(0x33FFFFFF) else Color(0x1A000000)),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth(item.fraction.coerceAtLeast(0.02f))
                .height(3.dp)
                .background(
                    if (item.status == DownloadStatus.FAILED) PikuColors.error else PikuColors.accent,
                ),
        )
    }
}

@Composable
private fun DownloadActions(
    item: DownloadItem,
    onPause: () -> Unit,
    onResume: () -> Unit,
    onDelete: () -> Unit,
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        when {
            item.status.active -> ActionIcon(
                icon = Icons.Outlined.Pause,
                contentDescription = stringResource(R.string.download_action_pause),
                onClick = onPause,
            )
            item.status.resumable -> ActionIcon(
                icon = if (item.status == DownloadStatus.FAILED) {
                    Icons.Outlined.Refresh
                } else {
                    Icons.Outlined.PlayArrow
                },
                contentDescription = stringResource(
                    if (item.status == DownloadStatus.FAILED) {
                        R.string.download_action_retry
                    } else {
                        R.string.download_action_resume
                    },
                ),
                onClick = onResume,
            )
        }
        ActionIcon(
            icon = Icons.Outlined.DeleteOutline,
            contentDescription = stringResource(R.string.download_delete_confirm),
            onClick = onDelete,
            tint = PikuColors.textSecondary,
        )
    }
}

@Composable
private fun ActionIcon(
    icon: ImageVector,
    contentDescription: String,
    onClick: () -> Unit,
    tint: Color = PikuColors.textSecondary,
) {
    Box(
        modifier = Modifier
            .size(32.dp)
            .clip(CircleShape)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            tint = tint,
            modifier = Modifier.size(18.dp),
        )
    }
}

@Composable
internal fun downloadSize(bytes: Long): String {
    val mb = 1024L * 1024L
    return if (bytes >= mb) {
        stringResource(
            R.string.download_size_mb,
            String.format(Locale.getDefault(), "%.1f", bytes / mb.toDouble()),
        )
    } else {
        val kb = if (bytes <= 0L) 0L else (bytes + 1023) / 1024
        stringResource(R.string.download_size_kb, kb.toString())
    }
}
