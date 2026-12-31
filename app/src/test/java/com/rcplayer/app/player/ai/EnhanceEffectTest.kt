package com.rcplayer.app.player.ai

import androidx.media3.common.VideoFrameProcessingException
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.BaseGlShaderProgram
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class EnhanceEffectTest {
    @Test fun upscaleDoublesSmallFramesAndNeverShrinksLargeFrames() {
        assertEquals(EnhanceDimensions(1280, 720), computeEnhanceDimensions(640, 360, upscale = true))
        assertEquals(EnhanceDimensions(2560, 1440), computeEnhanceDimensions(1920, 1080, upscale = true))
        assertEquals(EnhanceDimensions(3840, 2160), computeEnhanceDimensions(3840, 2160, upscale = true))
        assertEquals(EnhanceDimensions(1080, 4000), computeEnhanceDimensions(1080, 4000, upscale = true))
    }

    @Test fun disabledUpscalePreservesInputDimensions() {
        assertEquals(EnhanceDimensions(3840, 2160), computeEnhanceDimensions(3840, 2160, upscale = false))
    }

    @Test fun invalidInputDimensionsAreRejected() {
        assertThrows(IllegalArgumentException::class.java) {
            computeEnhanceDimensions(0, 720, upscale = true)
        }
    }

    @Test fun standaloneUpscaleUsesGsrSharpnessWhileKeepingCasOff() {
        val standalone = resolveEnhancePassSharpness(upscale = true, casSharpness = 0f, useHdr = false)
        assertEquals(DEFAULT_GSR_SHARPNESS, standalone.gsrSharpness, 0.0001f)
        assertTrue(standalone.gsrSharpness > 0f)
        assertEquals(0f, standalone.casSharpness, 0.0001f)
    }

    @Test fun sharpenWithoutUpscalePassesFullCasSharpnessAndZeroGsr() {
        val sharpenOnly = resolveEnhancePassSharpness(upscale = false, casSharpness = 0.70f, useHdr = false)
        assertEquals(0f, sharpenOnly.gsrSharpness, 0.0001f)
        assertEquals(0.70f, sharpenOnly.casSharpness, 0.0001f)

        val off = resolveEnhancePassSharpness(upscale = false, casSharpness = 0f, useHdr = false)
        assertEquals(0f, off.gsrSharpness, 0.0001f)
        assertEquals(0f, off.casSharpness, 0.0001f)
    }

    @Test fun combinedUpscaleAndSharpenBalancesGsrAndCasWithoutDoubleSharpening() {
        val mid = resolveEnhancePassSharpness(upscale = true, casSharpness = 0.70f, useHdr = false)
        val max = resolveEnhancePassSharpness(upscale = true, casSharpness = 1.0f, useHdr = false)

        assertTrue(mid.gsrSharpness in COMBINED_GSR_MIN_SHARPNESS..DEFAULT_GSR_SHARPNESS)
        assertTrue(mid.gsrSharpness < DEFAULT_GSR_SHARPNESS)
        assertTrue(mid.casSharpness > 0f && mid.casSharpness < 0.70f)

        assertEquals(COMBINED_GSR_MIN_SHARPNESS, max.gsrSharpness, 0.0001f)
        assertEquals(COMBINED_CAS_SCALE, max.casSharpness, 0.0001f)
        assertTrue(max.casSharpness > mid.casSharpness)

        // HDR disables CAS while preserving GSR edge reconstruction.
        val hdrUpscale = resolveEnhancePassSharpness(upscale = true, casSharpness = 0.80f, useHdr = true)
        assertEquals(DEFAULT_GSR_SHARPNESS, hdrUpscale.gsrSharpness, 0.0001f)
        assertEquals(0f, hdrUpscale.casSharpness, 0.0001f)

        // Non-finite inputs are safely sanitized.
        val nan = resolveEnhancePassSharpness(upscale = true, casSharpness = Float.NaN, useHdr = false)
        assertEquals(DEFAULT_GSR_SHARPNESS, nan.gsrSharpness, 0.0001f)
        assertEquals(0f, nan.casSharpness, 0.0001f)
    }

    @Test fun remasterShaderAnchorsBlackFloorAndUsesPreVividLocalContrast() {
        assertTrue(FINISH_FRAGMENT.contains("smoothstep(0.0, 0.04, mapped)"))
        assertTrue(FINISH_FRAGMENT.contains("float local = baseY - neighbourhood;"))
    }

    @Test fun finishShaderUsesAdaptiveFiveTapCasAndExternalSplitCanBeDisabled() {
        assertTrue(FINISH_FRAGMENT.contains("vec3 north = texture(uInput"))
        assertTrue(FINISH_FRAGMENT.contains("vec3 west = texture(uInput"))
        assertTrue(FINISH_FRAGMENT.contains("sqrt(clamp(min(mn"))
        assertTrue(FINISH_FRAGMENT.contains("float localDetail = clamp(centerLuma - neighbourLuma"))
        assertTrue(FINISH_FRAGMENT.contains("if (uSplit > 0.0"))
    }

    @androidx.annotation.OptIn(UnstableApi::class)
    @Test fun failedConfigureReportsRuntimeErrorAndNeverSignalsFirstFrame() {
        var runtimeError: String? = null
        var firstFrameCalled = false
        val effect = EnhanceEffect(
            upscale = false,
            sharpness = { 0f },
            vivid = { 0f },
            split = { 0f },
            remaster = { 0.75f },
            onRuntimeError = { runtimeError = it },
            onFirstFrameDrawn = { firstFrameCalled = true },
        )
        val program = effect.toGlShaderProgram(
            context = android.content.ContextWrapper(null),
            useHdr = false,
        ) as BaseGlShaderProgram

        assertThrows(VideoFrameProcessingException::class.java) {
            program.configure(640, 360)
        }
        assertNotNull(runtimeError)
        assertFalse(firstFrameCalled)
    }
}
