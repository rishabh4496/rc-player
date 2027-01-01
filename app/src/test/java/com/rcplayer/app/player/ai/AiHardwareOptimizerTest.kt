package com.rcplayer.app.player.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AiHardwareOptimizerTest {
    @Test fun classifiesRepresentativeAndroidGpus() {
        val pad7 = AiHardwareOptimizer.classify("Adreno (TM) 732", cpuCores = 8, totalRamMb = 12_288)
        assertEquals(AiHardwareTier.HIGH, pad7.tier)
        assertEquals(1920, pad7.glslMaxLongEdge)
        assertEquals(1080, pad7.glslMaxShortEdge)
        assertEquals(1280, pad7.heavyShaderMaxLongEdge)
        assertEquals(720, pad7.heavyShaderMaxShortEdge)
        assertEquals(512, pad7.ncnnMaxLongEdgeX2)
        assertEquals(AiHardwareTier.ULTRA, AiHardwareOptimizer.classify("Adreno (TM) 750", 8, 8192).tier)
        assertEquals(AiHardwareTier.ULTRA, AiHardwareOptimizer.classify("Adreno (TM) 830", 8, 8192).tier)
        assertEquals(AiHardwareTier.ULTRA, AiHardwareOptimizer.classify("Immortalis-G925", 8, 8192).tier)
        assertEquals(AiHardwareTier.BALANCED, AiHardwareOptimizer.classify("Adreno (TM) 650", 8, 8192).tier)
        assertEquals(AiHardwareTier.BALANCED, AiHardwareOptimizer.classify("Mali-G78", 8, 8192).tier)
        assertEquals(AiHardwareTier.COMPACT, AiHardwareOptimizer.classify("SwiftShader", 8, 8192).tier)
        assertEquals(AiHardwareTier.COMPACT, AiHardwareOptimizer.classify("Mali-G52", 8, 8192).tier)
    }

    @Test fun ncnnInputsStayWithinDimensionsAndMemoryLimits() {
        val profile = AiHardwareOptimizer.classify("Adreno 732", 8, 12_288)
        listOf(1280 to 720 to 4, 1920 to 1080 to 3, 1920 to 1080 to 4, 3840 to 2160 to 4).forEach { (size, scale) ->
            val (width, height) = AiHardwareOptimizer.computeNcnnWorkingInputSize(size.first, size.second, scale, profile)
            val outputWidth = width.toLong() * scale
            val outputHeight = height.toLong() * scale
            assertTrue("$outputWidth x $outputHeight", outputWidth <= 3840 && outputHeight <= 2160)
            assertTrue(outputWidth * outputHeight * 4L <= 64L * 1024L * 1024L)
            assertTrue(width <= size.first && height <= size.second)
            assertTrue(width % 2 == 0 && height % 2 == 0)
        }
    }

    @Test fun heavyMpvShadersRespectEveryTierCaps() {
        AiHardwareTier.entries.forEach { tier ->
            val profile = AiHardwareOptimizer.classify(when (tier) {
                AiHardwareTier.ULTRA -> "Adreno 750"
                AiHardwareTier.HIGH -> "Adreno 732"
                AiHardwareTier.BALANCED -> "Adreno 650"
                AiHardwareTier.COMPACT -> "SwiftShader"
            }, 8, 12_288)
            val (width, height) = AiHardwareOptimizer.computeMpvWorkingDimensions(3840, 2160, 1, 1, 25, profile)
            assertTrue(width <= profile.heavyShaderMaxLongEdge && height <= profile.heavyShaderMaxLongEdge)
            assertTrue(maxOf(width, height) <= profile.heavyShaderMaxLongEdge)
            assertTrue(minOf(width, height) <= profile.heavyShaderMaxShortEdge)
            assertTrue(width % 2 == 0 && height % 2 == 0)
        }
    }

    @Test fun doublingPassesStayExactlyTwiceTheNetworkInput() {
        val profile = AiHardwareOptimizer.classify("Adreno (TM) 732", 8, 12_288)
        listOf(1280 to 720, 1920 to 1080, 720 to 1280, 3840 to 2160).forEach { (width, height) ->
            listOf(8, 25).forEach { passes ->
                val single = AiHardwareOptimizer.computeMpvWorkingDimensions(width, height, 1, 1, passes, profile)
                val double = AiHardwareOptimizer.computeMpvWorkingDimensions(width, height, 2, 2, passes, profile)
                assertEquals(single.first * 2 to single.second * 2, double)
            }
        }
    }

    @Test fun enhancedOutputIsNeverSmallerThanTheSource() {
        val profile = AiHardwareOptimizer.classify("Adreno (TM) 732", 8, 12_288)
        assertEquals(1920 to 1080, AiHardwareOptimizer.computeMpvOutputDimensions(1280, 720, 2, 2, 25, profile))
        assertEquals(3840 to 2160, AiHardwareOptimizer.computeMpvOutputDimensions(3840, 2160, 2, 2, 25, profile))
    }

    @Test fun mediumpOnlyChangesFloatDefaultAndKeepsSamplingPrecision() {
        val source = """#version 300 es
precision highp float;
in vec2 vTexCoord;
uniform vec2 u_MAIN_size;
uniform vec2 u_MAIN_pt;
void main() { gl_FragColor = vec4(vTexCoord, 0.0, 1.0); }
"""
        val result = MpvShaderParser.toMediumpFragmentSource(source)
        assertTrue(result.contains("precision mediump float;"))
        assertTrue(result.contains("in highp vec2 vTexCoord;"))
        assertTrue(result.contains("uniform highp vec2 u_MAIN_size;"))
        assertTrue(result.contains("uniform highp vec2 u_MAIN_pt;"))
    }
}
