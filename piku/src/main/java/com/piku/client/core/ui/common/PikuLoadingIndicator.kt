package com.piku.client.core.ui.common

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.piku.client.R
import coil3.ImageLoader
import coil3.SingletonImageLoader
import coil3.compose.AsyncImagePainter
import coil3.compose.SubcomposeAsyncImage
import coil3.compose.SubcomposeAsyncImageContent
import com.piku.client.core.ui.theme.PikuColors

private const val ROTATION_DEGREES_PER_SECOND = 360f

@Composable
fun PikuLoadingIndicator(
    modifier: Modifier = Modifier,
    color: Color = PikuColors.accent,
    size: Dp = 22.dp,
    strokeWidth: Dp = 2.dp,
) {
    val rotation = remember { mutableFloatStateOf(0f) }
    LaunchedEffect(Unit) {
        var previousFrame = 0L
        while (true) {
            withFrameNanos { frameTime ->
                if (previousFrame != 0L) {
                    val elapsedSeconds = (frameTime - previousFrame) / 1_000_000_000f
                    rotation.floatValue =
                        (rotation.floatValue + elapsedSeconds * ROTATION_DEGREES_PER_SECOND) % 360f
                }
                previousFrame = frameTime
            }
        }
    }
    Canvas(
        modifier
            .size(size)
            .semantics { progressBarRangeInfo = ProgressBarRangeInfo.Indeterminate },
    ) {
        val stroke = strokeWidth.toPx()
        val diameter = this.size.minDimension
        val arcSize = Size(diameter - stroke, diameter - stroke)
        val topLeft = Offset(
            (this.size.width - arcSize.width) / 2f,
            (this.size.height - arcSize.height) / 2f,
        )
        rotate(rotation.floatValue) {
            drawArc(
                color = color,
                startAngle = -90f,
                sweepAngle = 270f,
                useCenter = false,
                topLeft = topLeft,
                size = arcSize,
                style = Stroke(width = stroke, cap = StrokeCap.Round),
            )
        }
    }
}

@Composable
fun PikuLoadingOverlay(
    modifier: Modifier = Modifier,
    color: Color = PikuColors.accent,
    size: Dp = 24.dp,
    strokeWidth: Dp = 2.dp,
) {
    Box(modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        PikuLoadingIndicator(color = color, size = size, strokeWidth = strokeWidth)
    }
}

@Composable
fun PikuAsyncImage(
    model: Any?,
    contentDescription: String?,
    modifier: Modifier = Modifier,
    imageLoader: ImageLoader? = null,
    alignment: Alignment = Alignment.Center,
    contentScale: ContentScale = ContentScale.Fit,
    colorFilter: ColorFilter? = null,
    showLoading: Boolean = true,
    loadingColor: Color = PikuColors.accent,
    loadingSize: Dp = 22.dp,
    loadingStrokeWidth: Dp = 2.dp,
    onLoading: ((AsyncImagePainter.State.Loading) -> Unit)? = null,
    onSuccess: ((AsyncImagePainter.State.Success) -> Unit)? = null,
    onError: ((AsyncImagePainter.State.Error) -> Unit)? = null,
    onRetry: (() -> Unit)? = null,
) {
    val loader = imageLoader ?: SingletonImageLoader.get(LocalContext.current)
    var retryNonce by remember(model) { mutableIntStateOf(0) }
    key(retryNonce) {
        SubcomposeAsyncImage(
            model = model,
            contentDescription = contentDescription,
            imageLoader = loader,
            modifier = modifier,
            alignment = alignment,
            contentScale = contentScale,
            colorFilter = colorFilter,
            onState = { state ->
                when (state) {
                    is AsyncImagePainter.State.Loading -> onLoading?.invoke(state)
                    is AsyncImagePainter.State.Success -> onSuccess?.invoke(state)
                    is AsyncImagePainter.State.Error -> onError?.invoke(state)
                    is AsyncImagePainter.State.Empty -> Unit
                }
            },
        ) {
            when (painter.state.collectAsState().value) {
                is AsyncImagePainter.State.Success -> SubcomposeAsyncImageContent()
                is AsyncImagePainter.State.Error -> if (onRetry != null) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .clickable {
                                retryNonce++
                                onRetry()
                            },
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = stringResource(R.string.common_retry),
                            color = loadingColor,
                            fontSize = 12.sp,
                        )
                    }
                } else if (showLoading) {
                    PikuLoadingOverlay(
                        color = loadingColor,
                        size = loadingSize,
                        strokeWidth = loadingStrokeWidth,
                    )
                }
                is AsyncImagePainter.State.Loading,
                is AsyncImagePainter.State.Empty,
                -> if (showLoading) {
                    PikuLoadingOverlay(
                        color = loadingColor,
                        size = loadingSize,
                        strokeWidth = loadingStrokeWidth,
                    )
                }
            }
        }
    }
}
