package com.piku.client.core.ui.detail

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.MenuBook
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.outlined.Archive
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material.icons.outlined.Pause
import androidx.compose.material.icons.outlined.PhotoLibrary
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.piku.client.R
import com.piku.client.core.download.DownloadItem
import com.piku.client.core.download.DownloadStatus
import com.piku.client.core.ui.theme.GlassBarBgDark
import com.piku.client.core.ui.theme.GlassBarBgLight
import com.piku.client.core.ui.theme.GuideHintBgDark
import com.piku.client.core.ui.theme.GuideHintBgLight
import com.piku.client.core.ui.theme.HeartDark
import com.piku.client.core.ui.theme.HeartLight
import com.piku.client.core.ui.theme.HeartTintDark
import com.piku.client.core.ui.theme.HeartTintLight
import com.piku.client.core.ui.theme.PikuColors
import com.piku.client.core.ui.theme.ShadowAmbient
import com.piku.client.core.ui.theme.ShadowSpot
import com.piku.client.core.ui.theme.SoftBorderDark
import com.piku.client.core.ui.theme.SoftBorderLight
import kotlinx.coroutines.delay

private val DockShape = RoundedCornerShape(28.dp)
private val PrimaryShape = RoundedCornerShape(22.dp)
private val DockPrimaryMinWidth = 124.dp
private val DockPauseTouch = 44.dp
private val DockPauseVisual = 30.dp
private const val DockGuideMillis = 6_000L

@Composable
internal fun DetailActionDock(
    download: DownloadItem?,
    downloadSupported: Boolean,
    saveAllSupported: Boolean,
    archiveSupported: Boolean,
    favorited: Boolean,
    dark: Boolean,
    showGuideHint: Boolean,
    onPrimaryClick: () -> Unit,
    onPauseClick: () -> Unit,
    onSaveAll: () -> Unit,
    onArchive: () -> Unit,
    onFavoriteClick: () -> Unit,
    onFavoriteLongClick: () -> Unit,
    onDismissGuide: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .navigationBarsPadding()
            .padding(horizontal = 20.dp, vertical = 10.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        if (showGuideHint) {
            DockGuideHint(
                saveAllSupported = saveAllSupported,
                archiveSupported = archiveSupported,
                dark = dark,
                onDismiss = onDismissGuide,
            )
            Spacer(Modifier.height(8.dp))
        }
        Row(
            modifier = Modifier
                .shadow(
                    elevation = 10.dp,
                    shape = DockShape,
                    ambientColor = ShadowAmbient,
                    spotColor = ShadowSpot,
                )
                .clip(DockShape)
                .background(if (dark) GlassBarBgDark else GlassBarBgLight)
                .border(
                    BorderStroke(0.5.dp, if (dark) SoftBorderDark else SoftBorderLight),
                    DockShape,
                )
                .padding(6.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (downloadSupported) {
                DockDownloadPrimary(
                    download = download,
                    dark = dark,
                    onClick = onPrimaryClick,
                    onPauseClick = onPauseClick,
                )
            }
            if (saveAllSupported) {
                DockIconButton(
                    icon = Icons.Outlined.PhotoLibrary,
                    contentDescription = stringResource(R.string.detail_save_all),
                    onClick = onSaveAll,
                )
            }
            if (archiveSupported) {
                DockIconButton(
                    icon = Icons.Outlined.Archive,
                    contentDescription = stringResource(R.string.archive_action),
                    onClick = onArchive,
                )
            }
            val activeTint = if (dark) HeartTintDark else HeartTintLight
            val activeContentTint = if (dark) HeartDark else HeartLight
            DockIconButton(
                icon = if (favorited) Icons.Filled.Favorite else Icons.Outlined.FavoriteBorder,
                contentDescription = stringResource(R.string.detail_favorite),
                active = favorited,
                activeTint = activeTint,
                activeContentTint = activeContentTint,
                onClick = onFavoriteClick,
                onLongClick = onFavoriteLongClick,
            )
        }
    }
}

@Composable
private fun DockDownloadPrimary(
    download: DownloadItem?,
    dark: Boolean,
    onClick: () -> Unit,
    onPauseClick: () -> Unit,
) {
    val status = download?.status
    if (status == DownloadStatus.QUEUED || status == DownloadStatus.DOWNLOADING) {
        DockActiveDownload(
            download = download,
            onClick = onClick,
            onPauseClick = onPauseClick,
        )
        return
    }
    val failed = status == DownloadStatus.FAILED
    val foreground = if (failed) PikuColors.error else PikuColors.surface
    val background = if (failed) {
        PikuColors.error.copy(alpha = if (dark) 0.14f else 0.11f)
    } else {
        PikuColors.controlAccent
    }
    val border = if (failed) {
        BorderStroke(0.5.dp, PikuColors.error.copy(alpha = if (dark) 0.30f else 0.28f))
    } else {
        null
    }
    val labelRes = when (status) {
        DownloadStatus.PAUSED -> R.string.download_dock_resume
        DownloadStatus.FAILED -> R.string.download_dock_retry
        DownloadStatus.COMPLETED -> R.string.download_dock_read
        else -> R.string.download_dock_start
    }
    val icon = when (status) {
        DownloadStatus.PAUSED -> Icons.Filled.PlayArrow
        DownloadStatus.FAILED -> Icons.Outlined.Refresh
        DownloadStatus.COMPLETED -> Icons.AutoMirrored.Outlined.MenuBook
        else -> Icons.Outlined.Download
    }
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed) 0.97f else 1f,
        label = "dockPrimaryPress",
    )
    Box(
        modifier = Modifier
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .height(44.dp)
            .widthIn(min = DockPrimaryMinWidth)
            .clip(PrimaryShape)
            .background(background)
            .then(
                if (border != null) {
                    Modifier.border(border, PrimaryShape)
                } else {
                    Modifier
                },
            )
            .clickable(
                interactionSource = interaction,
                indication = null,
                onClick = onClick,
            )
            .padding(horizontal = 14.dp),
        contentAlignment = Alignment.Center,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = foreground,
                modifier = Modifier.size(18.dp),
            )
            Spacer(Modifier.width(7.dp))
            Text(
                text = stringResource(labelRes),
                color = foreground,
                fontSize = 13.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun DockActiveDownload(
    download: DownloadItem,
    onClick: () -> Unit,
    onPauseClick: () -> Unit,
) {
    val foreground = PikuColors.surface
    val mainInteraction = remember { MutableInteractionSource() }
    val pauseInteraction = remember { MutableInteractionSource() }
    val mainPressed by mainInteraction.collectIsPressedAsState()
    val pausePressed by pauseInteraction.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (mainPressed || pausePressed) 0.97f else 1f,
        label = "dockActivePress",
    )
    Row(
        modifier = Modifier
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .height(44.dp)
            .widthIn(min = DockPrimaryMinWidth)
            .clip(PrimaryShape)
            .background(PikuColors.controlAccent),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(
            modifier = Modifier
                .fillMaxHeight()
                .clickable(
                    interactionSource = mainInteraction,
                    indication = null,
                    onClick = onClick,
                )
                .padding(start = 10.dp, end = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (download.status == DownloadStatus.DOWNLOADING) {
                DockProgressRing(
                    fraction = download.fraction,
                    tint = foreground,
                )
                Spacer(Modifier.width(5.dp))
                Text(
                    text = if (download.pageCount > 0) {
                        stringResource(
                            R.string.download_dock_progress,
                            download.donePages,
                            download.pageCount,
                        )
                    } else {
                        stringResource(R.string.download_state_preparing)
                    },
                    color = foreground,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                )
            } else {
                Icon(
                    imageVector = Icons.Outlined.Schedule,
                    contentDescription = null,
                    tint = foreground,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(Modifier.width(5.dp))
                Text(
                    text = stringResource(R.string.download_state_queued),
                    color = foreground,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                )
            }
        }
        Box(
            modifier = Modifier
                .width(DockPauseTouch)
                .fillMaxHeight()
                .clickable(
                    interactionSource = pauseInteraction,
                    indication = null,
                    onClick = onPauseClick,
                ),
            contentAlignment = Alignment.Center,
        ) {
            Box(
                modifier = Modifier
                    .size(DockPauseVisual)
                    .clip(CircleShape)
                    .background(foreground.copy(alpha = 0.17f)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Outlined.Pause,
                    contentDescription = stringResource(R.string.download_action_pause),
                    tint = foreground,
                    modifier = Modifier.size(15.dp),
                )
            }
        }
    }
}

@Composable
private fun DockProgressRing(
    fraction: Float,
    tint: Color,
) {
    Canvas(Modifier.size(20.dp)) {
        val strokeWidth = 2.dp.toPx()
        val radius = (size.minDimension - strokeWidth) / 2f
        val center = Offset(size.width / 2f, size.height / 2f)
        drawCircle(
            color = tint.copy(alpha = 0.28f),
            radius = radius,
            center = center,
            style = Stroke(strokeWidth),
        )
        val sweep = 360f * fraction.coerceIn(0f, 1f)
        if (sweep > 0f) {
            drawArc(
                color = tint,
                startAngle = -90f,
                sweepAngle = sweep,
                useCenter = false,
                topLeft = Offset(center.x - radius, center.y - radius),
                size = Size(radius * 2f, radius * 2f),
                style = Stroke(strokeWidth, cap = StrokeCap.Round),
            )
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun DockIconButton(
    icon: ImageVector,
    contentDescription: String,
    onClick: () -> Unit,
    onLongClick: (() -> Unit)? = null,
    active: Boolean = false,
    activeTint: Color = Color.Transparent,
    activeContentTint: Color = Color.Transparent,
) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed) 0.86f else 1f,
        label = "dockIconPress",
    )
    val gesture = if (onLongClick != null) {
        Modifier.combinedClickable(
            interactionSource = interaction,
            indication = null,
            onLongClick = onLongClick,
            onClick = onClick,
        )
    } else {
        Modifier.clickable(
            interactionSource = interaction,
            indication = null,
            onClick = onClick,
        )
    }
    Box(
        modifier = Modifier
            .size(44.dp)
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .clip(CircleShape)
            .background(if (active) activeTint else Color.Transparent)
            .then(gesture),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            tint = if (active) activeContentTint else PikuColors.textSecondary,
            modifier = Modifier.size(22.dp),
        )
    }
}

@Composable
private fun DockGuideHint(
    saveAllSupported: Boolean,
    archiveSupported: Boolean,
    dark: Boolean,
    onDismiss: () -> Unit,
) {
    var visible by remember { mutableStateOf(false) }
    val alpha by animateFloatAsState(
        targetValue = if (visible) 1f else 0f,
        animationSpec = tween(220),
        label = "dockGuideAlpha",
    )
    LaunchedEffect(Unit) {
        visible = true
        delay(DockGuideMillis)
        visible = false
        delay(220)
        onDismiss()
    }
    val shape = RoundedCornerShape(14.dp)
    Row(
        modifier = Modifier
            .graphicsLayer { this.alpha = alpha }
            .shadow(
                elevation = 6.dp,
                shape = shape,
                ambientColor = ShadowAmbient,
                spotColor = ShadowSpot,
            )
            .clip(shape)
            .background(if (dark) GuideHintBgDark else GuideHintBgLight)
            .border(
                BorderStroke(0.5.dp, if (dark) SoftBorderDark else SoftBorderLight),
                shape,
            )
            .clickable(onClick = onDismiss)
            .padding(horizontal = 14.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        if (saveAllSupported) {
            DockGuideItem(
                icon = Icons.Outlined.PhotoLibrary,
                label = stringResource(R.string.detail_save_all),
                tint = PikuColors.textSecondary,
            )
        }
        if (archiveSupported) {
            DockGuideItem(
                icon = Icons.Outlined.Archive,
                label = stringResource(R.string.archive_action),
                tint = PikuColors.textSecondary,
            )
        }
        DockGuideItem(
            icon = Icons.Filled.Favorite,
            label = stringResource(R.string.detail_favorite),
            tint = if (dark) HeartDark else HeartLight,
        )
    }
}

@Composable
private fun DockGuideItem(
    icon: ImageVector,
    label: String,
    tint: Color,
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = tint,
            modifier = Modifier.size(14.dp),
        )
        Spacer(Modifier.width(3.dp))
        Text(
            text = label,
            color = PikuColors.textPrimary,
            fontSize = 10.sp,
            maxLines = 1,
        )
    }
}
