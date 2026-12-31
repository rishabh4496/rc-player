package com.rcplayer.app.player.ai

import java.nio.ByteBuffer
import java.nio.FloatBuffer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ImageQualityMetricsTest {
    @Test fun identicalFloatBufferHasZeroErrorAndInfinitePsnr() {
        val pixels = floatArrayOf(
            0f, 0f, 0f, 0.2f, 0.4f, 0.6f,
            0.8f, 0.5f, 0.3f, 1f, 1f, 1f,
        )
        val result = ImageQualityMetrics.compare(
            FloatBuffer.wrap(pixels), FloatBuffer.wrap(pixels.copyOf()), width = 2, height = 2,
        )
        assertEquals(0.0, result.mae, 0.0)
        assertEquals(0.0, result.mse, 0.0)
        assertEquals(Double.POSITIVE_INFINITY, result.psnrDb, 0.0)
        assertEquals(0.0, result.edgeEnergyDelta, 0.0)
        assertEquals(result.referenceLaplacianEdgeEnergy, result.laplacianEdgeEnergy, 0.0)
    }

    @Test fun casLikeEdgeRecoveryRaisesEdgeEnergyAndKeepsFinitePsnr() {
        val width = 6
        val height = 3
        val reference = FloatArray(width * height * 3)
        val sourceLine = floatArrayOf(0f, 0.2f, 0.4f, 0.6f, 0.8f, 1f)
        val sharpenedLine = floatArrayOf(0f, 0f, 0.15f, 0.85f, 1f, 1f)
        val sharpened = FloatArray(reference.size)
        for (y in 0 until height) for (x in 0 until width) for (channel in 0..2) {
            val index = (y * width + x) * 3 + channel
            reference[index] = sourceLine[x]
            sharpened[index] = sharpenedLine[x]
        }

        val result = ImageQualityMetrics.compare(reference, sharpened, width, height)
        assertTrue(result.mae > 0.0)
        assertTrue(result.mse > 0.0)
        assertTrue(result.psnrDb.isFinite())
        assertTrue(result.edgeEnergyDelta > 0.0)
        assertTrue(result.laplacianEdgeEnergy > result.referenceLaplacianEdgeEnergy)
    }

    @Test fun byteBuffersAreReadFromTheirCurrentPositionsAsNormalizedRgb() {
        val reference = ByteBuffer.wrap(byteArrayOf(99, 0, 64, -1, 10, 20, 30, 99)).apply {
            position(1)
            limit(7)
        }
        val candidate = ByteBuffer.wrap(byteArrayOf(0, 64, -1, 10, 20, 30))
        val result = ImageQualityMetrics.compare(reference, candidate, width = 2, height = 1)
        assertEquals(0.0, result.mae, 0.0)
        assertEquals(Double.POSITIVE_INFINITY, result.psnrDb, 0.0)
    }
}
