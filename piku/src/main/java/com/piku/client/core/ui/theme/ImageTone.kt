package com.piku.client.core.ui.theme

import android.app.ActivityManager
import android.content.Context
import android.graphics.RenderEffect as AndroidRenderEffect
import android.graphics.RuntimeShader
import android.os.Build
import android.util.Log
import androidx.annotation.RequiresApi
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.RenderEffect
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import com.piku.client.R
import java.util.concurrent.ConcurrentHashMap

@Immutable
data class ImageTone(
    val knee: Float,
    val ceiling: Float,
    val runtimeShader: Boolean,
) {
    internal fun rollLuminance(luma: Float): Float {
        val value = luma.coerceIn(0f, 1f)
        if (value <= knee) return value
        val t = ((value - knee) / (1f - knee)).coerceIn(0f, 1f)
        return knee + (ceiling - knee) * t * (2f - t)
    }

    internal fun lumaGain(red: Float, green: Float, blue: Float): Float {
        val luma = (0.2126f * red + 0.7152f * green + 0.0722f * blue).coerceIn(0f, 1f)
        if (luma <= 0f) return 1f
        return rollLuminance(luma) / luma
    }
}

internal val ThumbnailImageTone = ImageTone(
    knee = 180f / 255f,
    ceiling = 217.5f / 255f,
    runtimeShader = false,
)

internal val ContentImageTone = ImageTone(
    knee = 205f / 255f,
    ceiling = 230f / 255f,
    runtimeShader = true,
)

internal fun tameToneMatrixValues(gain: Float): FloatArray = floatArrayOf(
    gain, 0f, 0f, 0f, 0f,
    0f, gain, 0f, 0f, 0f,
    0f, 0f, gain, 0f, 0f,
    0f, 0f, 0f, 1f, 0f,
)

private class ToneRenderer(
    val renderEffect: RenderEffect?,
    val colorFilter: ColorFilter?,
)

private val toneRenderers = ConcurrentHashMap<ImageTone, ToneRenderer>()
private var toneShaderSource: String? = null

@Composable
internal fun Modifier.imageTone(tone: ImageTone?): Modifier {
    if (tone == null) return this
    val context = LocalContext.current
    val renderer = remember(tone) {
        toneRenderers.getOrPut(tone) { createToneRenderer(tone, context) }
    }
    return graphicsLayer {
        val effect = renderer.renderEffect
        if (effect != null) {
            renderEffect = effect
        } else {
            colorFilter = renderer.colorFilter
        }
    }
}

internal fun shouldUseRuntimeShader(tone: ImageTone, sdkInt: Int, lowRam: Boolean): Boolean =
    tone.runtimeShader && !lowRam && sdkInt >= Build.VERSION_CODES.TIRAMISU

private fun createToneRenderer(tone: ImageTone, context: Context): ToneRenderer {
    val isLowRam = (context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager)
        ?.isLowRamDevice == true
    val effect = runCatching { createRuntimeToneEffectIfAllowed(tone, context, isLowRam) }
        .onFailure { Log.w("ImageTone", "RuntimeShader failed, falling back to linear", it) }
        .getOrNull()
    if (effect != null) return ToneRenderer(effect, null)
    val fallback = ColorFilter.colorMatrix(ColorMatrix(tameToneMatrixValues(tone.ceiling)))
    return ToneRenderer(null, fallback)
}

private fun createRuntimeToneEffectIfAllowed(
    tone: ImageTone,
    context: Context,
    lowRam: Boolean,
): RenderEffect? {
    if (!shouldUseRuntimeShader(tone, Build.VERSION.SDK_INT, lowRam)) return null
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return null
    return createRuntimeToneEffect(tone, context)
}

@RequiresApi(Build.VERSION_CODES.TIRAMISU)
private fun createRuntimeToneEffect(tone: ImageTone, context: Context): RenderEffect {
    val shader = RuntimeShader(loadToneShader(context)).apply {
        setFloatUniform("knee", tone.knee)
        setFloatUniform("ceiling", tone.ceiling)
    }
    return AndroidRenderEffect.createRuntimeShaderEffect(shader, "content").asComposeRenderEffect()
}

private fun loadToneShader(context: Context): String {
    toneShaderSource?.let { return it }
    val source = context.resources.openRawResource(R.raw.image_tone)
        .bufferedReader()
        .use { it.readText() }
    toneShaderSource = source
    return source
}
