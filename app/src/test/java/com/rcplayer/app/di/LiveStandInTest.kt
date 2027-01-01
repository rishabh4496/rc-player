package com.rcplayer.app.di

import com.rcplayer.app.core.model.AiModelCatalog
import com.rcplayer.app.core.model.AiModelRuntime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class LiveStandInTest {
    private val candidates = setOf(
        "fsrcnnx_x2_fast", "fsrcnn_s_x2_fast", "nnedi3_nns16_win8x6_x2", "anime4k_upscale_cnn_x2_s",
    )

    @Test
    fun everyCandidateIsARealTimeShaderInTheCatalog() {
        candidates.forEach { assertEquals(AiModelRuntime.GLSL_SHADER, AiModelCatalog.findById(it)?.runtime) }
    }

    @Test
    fun heavyShadersAreNeverSubstitutes() {
        assertNull(liveStandInId(setOf("fsrcnnx_x2_high", "anime4k_upscale_cnn_x2_ul")))
        assertEquals("fsrcnn_s_x2_fast", liveStandInId(candidates - "fsrcnnx_x2_fast" + "fsrcnnx_x2_high"))
    }

    @Test
    fun noStandInWhenOnlyNeuralModelsAreInstalled() {
        assertNull(liveStandInId(setOf("realcugan_up2x_conservative_ncnn")))
    }
}
