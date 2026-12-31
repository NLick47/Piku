package com.piku.client.core.ui.theme

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ImageToneFilterTest {

    private fun luma(red: Float, green: Float, blue: Float): Float =
        0.2126f * red + 0.7152f * green + 0.0722f * blue

    @Test
    fun luminanceCurvePreservesMidtonesAndRollsOffHighlights() {
        listOf(ThumbnailImageTone, ContentImageTone).forEach { tone ->
            assertEquals(0f, tone.rollLuminance(0f), 1e-6f)
            assertEquals(tone.knee, tone.rollLuminance(tone.knee), 1e-6f)
            assertEquals(tone.knee * 0.5f, tone.rollLuminance(tone.knee * 0.5f), 1e-6f)
            assertEquals(tone.ceiling, tone.rollLuminance(1f), 1e-6f)
            var previous = 0f
            for (step in 0..255) {
                val mapped = tone.rollLuminance(step / 255f)
                assertTrue("高光曲线必须单调", mapped >= previous - 1e-6f)
                previous = mapped
            }
        }
    }

    @Test
    fun lumaCompressionPreservesHueAndCapsPerceivedBrightness() {
        listOf(ThumbnailImageTone, ContentImageTone).forEach { tone ->
            assertEquals("中灰低于拐点不应被压暗", 1f, tone.lumaGain(0.5f, 0.5f, 0.5f), 1e-6f)
            assertEquals("纯红亮度低，应保持原色", 1f, tone.lumaGain(1f, 0f, 0f), 1e-6f)

            val whiteGain = tone.lumaGain(1f, 1f, 1f)
            assertEquals(tone.ceiling, whiteGain, 1e-6f)

            val red = 1f
            val green = 0.94f
            val blue = 0.82f
            val gain = tone.lumaGain(red, green, blue)
            assertTrue("亮色高光应被压缩", gain < 1f)
            val outRed = red * gain
            val outGreen = green * gain
            val outBlue = blue * gain
            assertEquals("高光压缩不改变色相比例", red / green, outRed / outGreen, 1e-6f)
            assertEquals(red / blue, outRed / outBlue, 1e-6f)
            assertEquals(
                "压缩后亮度落在滚降曲线上",
                tone.rollLuminance(luma(red, green, blue)),
                luma(outRed, outGreen, outBlue),
                1e-6f,
            )
            assertTrue(luma(outRed, outGreen, outBlue) <= tone.ceiling + 1e-6f)
        }
    }

    @Test
    fun fallbackMatrixKeepsBlackPointAndMatchesCeiling() {
        listOf(ThumbnailImageTone, ContentImageTone).forEach { tone ->
            val matrix = tameToneMatrixValues(tone.ceiling)
            listOf(4, 9, 14).forEach { offsetIndex ->
                assertEquals("回退滤镜不得带偏移，否则暗部会被裁成纯黑", 0f, matrix[offsetIndex])
            }
            assertEquals(0f, matrix[0] * 0f + matrix[4], 0f)
            assertEquals(tone.ceiling * 255f, matrix[0] * 255f + matrix[4], 1e-3f)
        }
    }

    @Test
    fun thumbnailToneSuppressesMoreHighlightsThanContentTone() {
        assertTrue(ThumbnailImageTone.ceiling < ContentImageTone.ceiling)
        assertTrue(ThumbnailImageTone.knee < ContentImageTone.knee)
    }

    @Test
    fun runtimeShaderOnlyAllowedForContentOnModernNonLowRamDevices() {
        assertTrue(shouldUseRuntimeShader(ContentImageTone, sdkInt = 33, lowRam = false))
        assertFalse(shouldUseRuntimeShader(ContentImageTone, sdkInt = 33, lowRam = true))
        assertFalse(shouldUseRuntimeShader(ContentImageTone, sdkInt = 32, lowRam = false))
        assertFalse(shouldUseRuntimeShader(ThumbnailImageTone, sdkInt = 33, lowRam = false))
    }
}
