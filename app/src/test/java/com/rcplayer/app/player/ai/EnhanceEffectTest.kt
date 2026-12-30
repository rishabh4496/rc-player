package com.rcplayer.app.player.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class EnhanceEffectTest {
    @Test fun upscaleDoublesSmallFramesAndCapsLongEdgeAt2560() {
        assertEquals(EnhanceDimensions(1280, 720), computeEnhanceDimensions(640, 360, upscale = true))
        assertEquals(EnhanceDimensions(2560, 1440), computeEnhanceDimensions(1920, 1080, upscale = true))
        assertEquals(EnhanceDimensions(2560, 1440), computeEnhanceDimensions(3840, 2160, upscale = true))
        assertEquals(EnhanceDimensions(691, 2560), computeEnhanceDimensions(1080, 4000, upscale = true))
    }

    @Test fun disabledUpscalePreservesInputDimensions() {
        assertEquals(EnhanceDimensions(3840, 2160), computeEnhanceDimensions(3840, 2160, upscale = false))
    }

    @Test fun invalidInputDimensionsAreRejected() {
        assertThrows(IllegalArgumentException::class.java) {
            computeEnhanceDimensions(0, 720, upscale = true)
        }
    }
}
