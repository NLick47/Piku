package com.piku.client.core.ui.offline

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.DeleteSweep
import androidx.compose.material.icons.outlined.Pause
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.piku.client.R
import com.piku.client.core.model.Work
import com.piku.client.core.model.WorkKey
import com.piku.client.core.model.WorkSource
import com.piku.client.core.ui.common.PikuBackButton
import com.piku.client.core.ui.common.PikuSegmented
import com.piku.client.core.ui.downloads.DownloadsContent
import com.piku.client.core.ui.downloads.DownloadsViewModel
import com.piku.client.core.ui.downloads.downloadSize
import com.piku.client.core.ui.novelcache.NovelCacheContent
import com.piku.client.core.ui.novelcache.NovelCacheSelectionHeader
import com.piku.client.core.ui.novelcache.NovelCacheViewModel
import com.piku.client.core.ui.sheets.ConfirmDestructiveDialog
import com.piku.client.core.ui.theme.GlassBarBgDark
import com.piku.client.core.ui.theme.GlassHeaderTintDark
import com.piku.client.core.ui.theme.GlassHeaderTintLight
import com.piku.client.core.ui.theme.HomeBgBottomDark
import com.piku.client.core.ui.theme.HomeBgBottomLight
import com.piku.client.core.ui.theme.HomeBgTopDark
import com.piku.client.core.ui.theme.HomeBgTopLight
import com.piku.client.core.ui.theme.LocalDarkTheme
import com.piku.client.core.ui.theme.PikuColors
import com.piku.client.core.ui.theme.SoftBorderDark

@Composable
fun OfflineLibraryScreen(
    initialTab: String = "",
    onBack: () -> Unit,
    onOpenImageWork: (Work) -> Unit,
    onOpenImageReader: (WorkKey) -> Unit,
    onOpenNovelReader: (WorkSource, String) -> Unit,
    onOpenNovelWork: (Work) -> Unit,
    downloadsViewModel: DownloadsViewModel = hiltViewModel(),
    novelCacheViewModel: NovelCacheViewModel = hiltViewModel(),
) {
    val dark = LocalDarkTheme.current
    val downloadsState by downloadsViewModel.state.collectAsStateWithLifecycle()
    val novelItems by novelCacheViewModel.allItems.collectAsStateWithLifecycle()
    val novelTotalBytes by novelCacheViewModel.totalBytes.collectAsStateWithLifecycle()

    var requestedTab by rememberSaveable { mutableStateOf(initialTab) }
    val tab = resolveOfflineTab(
        requested = requestedTab,
        hasImages = downloadsState.items.isNotEmpty(),
        hasNovels = novelItems.isNotEmpty(),
    )
    var novelSelectionMode by remember { mutableStateOf(false) }
    var novelSelected by remember { mutableStateOf(emptySet<WorkKey>()) }
    var confirmNovelClear by remember { mutableStateOf(false) }
    var confirmNovelDeleteSelected by remember { mutableStateOf(false) }

    val totalCount = downloadsState.items.size + novelItems.size
    val totalBytes = downloadsState.totalBytes + novelTotalBytes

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
        if (tab == OfflineTab.NOVELS && novelSelectionMode) {
            NovelCacheSelectionHeader(
                count = novelSelected.size,
                onClose = {
                    novelSelectionMode = false
                    novelSelected = emptySet()
                },
                onDelete = { confirmNovelDeleteSelected = true },
            )
        } else {
            val showDownloadToggle =
                tab == OfflineTab.IMAGES &&
                    (downloadsState.activeCount > 0 || downloadsState.resumableCount > 0)
            val pauseActive = downloadsState.activeCount > 0
            val actionIcon: ImageVector? = when {
                showDownloadToggle -> if (pauseActive) Icons.Outlined.Pause else Icons.Outlined.PlayArrow
                tab == OfflineTab.NOVELS && novelItems.isNotEmpty() -> Icons.Outlined.DeleteSweep
                else -> null
            }
            val actionLabel: String? = when {
                showDownloadToggle -> stringResource(
                    if (pauseActive) R.string.download_pause_all else R.string.download_resume_all,
                )
                tab == OfflineTab.NOVELS && novelItems.isNotEmpty() ->
                    stringResource(R.string.novel_cache_clear_all)
                else -> null
            }
            val onAction: (() -> Unit)? = when {
                showDownloadToggle -> {
                    { if (pauseActive) downloadsViewModel.pauseAll() else downloadsViewModel.resumeAll() }
                }
                tab == OfflineTab.NOVELS && novelItems.isNotEmpty() -> {
                    { confirmNovelClear = true }
                }
                else -> null
            }
            OfflineHeader(
                count = totalCount,
                totalBytes = totalBytes,
                dark = dark,
                onBack = onBack,
                actionIcon = actionIcon,
                actionLabel = actionLabel,
                onAction = onAction,
            )
            OfflineTabBar(
                selected = tab,
                imageCount = downloadsState.items.size,
                novelCount = novelItems.size,
                onSelect = { target ->
                    requestedTab = when (target) {
                        OfflineTab.IMAGES -> "images"
                        OfflineTab.NOVELS -> "novels"
                    }
                },
            )
        }

        when (tab) {
            OfflineTab.IMAGES -> DownloadsContent(
                state = downloadsState,
                dark = dark,
                onOpenWork = onOpenImageWork,
                onOpenReader = onOpenImageReader,
                onPause = downloadsViewModel::pause,
                onResume = downloadsViewModel::resume,
                onDelete = downloadsViewModel::delete,
                modifier = Modifier.weight(1f),
            )

            OfflineTab.NOVELS -> NovelCacheContent(
                viewModel = novelCacheViewModel,
                dark = dark,
                selectionMode = novelSelectionMode,
                selected = novelSelected,
                onToggleSelected = { key ->
                    novelSelected = if (key in novelSelected) {
                        novelSelected - key
                    } else {
                        novelSelected + key
                    }
                },
                onStartSelection = { key ->
                    novelSelectionMode = true
                    novelSelected = setOf(key)
                },
                onOpenReader = onOpenNovelReader,
                onOpenWork = onOpenNovelWork,
                modifier = Modifier.weight(1f),
            )
        }
    }

    if (confirmNovelClear) {
        ConfirmDestructiveDialog(
            title = stringResource(R.string.novel_cache_clear_all_title),
            message = stringResource(
                R.string.novel_cache_clear_all_message,
                downloadSize(novelTotalBytes),
            ),
            confirmLabel = stringResource(R.string.novel_cache_clear_all),
            onConfirm = {
                confirmNovelClear = false
                novelCacheViewModel.clearAll()
            },
            onDismiss = { confirmNovelClear = false },
            dark = dark,
        )
    }

    if (confirmNovelDeleteSelected) {
        val picked = novelItems.filter { it.summary.key in novelSelected }
        ConfirmDestructiveDialog(
            title = stringResource(R.string.novel_cache_delete_selected_title),
            message = stringResource(
                R.string.novel_cache_delete_selected_message,
                picked.size,
                downloadSize(picked.sumOf { it.summary.byteSize }),
            ),
            confirmLabel = stringResource(R.string.novel_cache_menu_delete),
            onConfirm = {
                confirmNovelDeleteSelected = false
                novelCacheViewModel.deleteAll(novelSelected)
                novelSelectionMode = false
                novelSelected = emptySet()
            },
            onDismiss = { confirmNovelDeleteSelected = false },
            dark = dark,
        )
    }
}

@Composable
private fun OfflineHeader(
    count: Int,
    totalBytes: Long,
    dark: Boolean,
    onBack: () -> Unit,
    actionIcon: ImageVector?,
    actionLabel: String?,
    onAction: (() -> Unit)?,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .statusBarsPadding()
            .background(if (dark) GlassHeaderTintDark else GlassHeaderTintLight),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 4.dp, end = 10.dp, top = 8.dp, bottom = 8.dp),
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
                    text = stringResource(R.string.offline_title),
                    color = PikuColors.textPrimary,
                    fontSize = 17.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                )
                Text(
                    text = stringResource(
                        R.string.offline_page_subtitle,
                        count,
                        downloadSize(totalBytes),
                    ),
                    color = PikuColors.textFaint,
                    fontSize = 11.sp,
                )
            }
            if (actionIcon != null && actionLabel != null && onAction != null) {
                val shape = RoundedCornerShape(16.dp)
                Row(
                    modifier = Modifier
                        .height(32.dp)
                        .clip(shape)
                        .background(if (dark) GlassBarBgDark else PikuColors.surfaceSoft)
                        .border(
                            0.5.dp,
                            if (dark) SoftBorderDark else PikuColors.border,
                            shape,
                        )
                        .clickable(onClick = onAction)
                        .padding(horizontal = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        imageVector = actionIcon,
                        contentDescription = null,
                        tint = PikuColors.textSecondary,
                        modifier = Modifier.size(14.dp),
                    )
                    Spacer(Modifier.width(4.dp))
                    Text(
                        text = actionLabel,
                        color = PikuColors.textPrimary,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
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
private fun OfflineTabBar(
    selected: OfflineTab,
    imageCount: Int,
    novelCount: Int,
    onSelect: (OfflineTab) -> Unit,
) {
    PikuSegmented(
        labels = listOf(
            stringResource(R.string.offline_tab_images, imageCount),
            stringResource(R.string.offline_tab_novels, novelCount),
        ),
        selectedIndex = selected.ordinal,
        onSelect = { onSelect(OfflineTab.entries[it]) },
        modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 10.dp, bottom = 6.dp),
        height = 36.dp,
    )
}
