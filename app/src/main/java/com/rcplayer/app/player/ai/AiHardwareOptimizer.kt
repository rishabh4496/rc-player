package com.rcplayer.app.player.ai

import android.app.ActivityManager
import android.content.Context
import kotlin.math.min
import kotlin.math.roundToInt

enum class AiHardwareTier(val badgeLabel: String) { ULTRA("ULTRA"), HIGH("HIGH"), BALANCED("BALANCED"), COMPACT("COMPACT") }

data class AiHardwareProfile(
    val tier: AiHardwareTier,
    val gpuRenderer: String,
    val glslMaxLongEdge: Int,
    val glslMaxShortEdge: Int,
    val heavyShaderMaxLongEdge: Int,
    val heavyShaderMaxShortEdge: Int,
    val ncnnMaxLongEdgeX2: Int,
    val ncnnMaxLongEdgeX3: Int,
    val ncnnMaxLongEdgeX4: Int,
    val ncnnTileSize: Int,
    val preferMediumpAlu: Boolean,
)

object AiHardwareOptimizer {
    private data class Limits(val glslLong: Int, val glslShort: Int, val heavyLong: Int, val heavyShort: Int,
                              val x2: Int, val x3: Int, val x4: Int, val tile: Int)
    private val limits = mapOf(
        AiHardwareTier.ULTRA to Limits(2560, 1440, 1920, 1080, 640, 480, 426, 320),
        // Adreno 732 can sustain regular shader passes at 1080p, but 12+ pass models
        // need a source-resolution cap to leave GPU time for the 120/144 Hz UI compositor.
        AiHardwareTier.HIGH to Limits(1920, 1080, 1280, 720, 512, 426, 360, 256),
        AiHardwareTier.BALANCED to Limits(1600, 900, 1280, 720, 426, 360, 320, 256),
        AiHardwareTier.COMPACT to Limits(1280, 720, 960, 540, 320, 256, 256, 192),
    )

    fun classify(gpuRenderer: String?, cpuCores: Int = Runtime.getRuntime().availableProcessors(), totalRamMb: Long = 8192L): AiHardwareProfile {
        val renderer = gpuRenderer.orEmpty()
        val value = renderer.lowercase()
        val base = when {
            value.contains("swiftshader") || value.contains("angle") && value.contains("swiftshader") ||
                value.contains("powervr") || value.contains("mali-g52") || value.contains("mali-g5") ||
                value.contains("mali-t") || value.contains("unknown") || renderer.isBlank() || value.contains("emulator") -> AiHardwareTier.COMPACT
            value.contains("immortalis-g925") || value.contains("immortalis-g720") ||
                value.contains("xclipse 940") || value.contains("xclipse 950") ||
                Regex("adreno[^0-9]*(8[0-9]{2}|750|740|735)").containsMatchIn(value) -> AiHardwareTier.ULTRA
            value.contains("immortalis-g715") || value.contains("mali-g715") || value.contains("mali-g710") ||
                value.contains("xclipse 920") || value.contains("xclipse 930") ||
                Regex("adreno[^0-9]*(732|730|725|720)").containsMatchIn(value) -> AiHardwareTier.HIGH
            value.contains("mali-g78") || value.contains("mali-g77") || value.contains("mali-g610") ||
                value.contains("mali-g615") || value.contains("mali-g68") ||
                Regex("adreno[^0-9]*6[0-9]{2}").containsMatchIn(value) || Regex("adreno[^0-9]*710").containsMatchIn(value) -> AiHardwareTier.BALANCED
            Regex("adreno[^0-9]*5[0-9]{2}").containsMatchIn(value) -> AiHardwareTier.COMPACT
            else -> AiHardwareTier.COMPACT
        }
        val ultraQualified = cpuCores >= 8 && totalRamMb >= 8000L
        val initial = if (base == AiHardwareTier.ULTRA && !ultraQualified) AiHardwareTier.HIGH else base
        val tier = if ((cpuCores < 6 || totalRamMb < 4500L) && initial != AiHardwareTier.COMPACT) downgrade(initial) else initial
        val cap = limits.getValue(tier)
        return AiHardwareProfile(tier, renderer, cap.glslLong, cap.glslShort, cap.heavyLong, cap.heavyShort,
            cap.x2, cap.x3, cap.x4, cap.tile, preferMediumpAlu = true)
    }

    private fun downgrade(tier: AiHardwareTier) = when (tier) {
        AiHardwareTier.ULTRA -> AiHardwareTier.HIGH
        AiHardwareTier.HIGH -> AiHardwareTier.BALANCED
        AiHardwareTier.BALANCED, AiHardwareTier.COMPACT -> AiHardwareTier.COMPACT
    }

    fun detectTotalRamMb(context: Context?): Long = try {
        if (context == null) 6144L else {
            val manager = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
            val info = ActivityManager.MemoryInfo()
            if (manager == null) 6144L else {
                manager.getMemoryInfo(info)
                (info.totalMem / (1024L * 1024L)).takeIf { it > 0L } ?: 6144L
            }
        }
    } catch (_: Exception) { 6144L }

    fun computeNcnnWorkingInputSize(inputWidth: Int, inputHeight: Int, scaleFactor: Int, profile: AiHardwareProfile): Pair<Int, Int> {
        require(inputWidth >= 16 && inputHeight >= 16 && scaleFactor in 2..4)
        val cap = when (scaleFactor) { 2 -> profile.ncnnMaxLongEdgeX2; 3 -> profile.ncnnMaxLongEdgeX3; else -> profile.ncnnMaxLongEdgeX4 }
        val maxPixels = (64L * 1024L * 1024L) / 4L
        val scale = min(1.0, min(cap.toDouble() / maxOf(inputWidth, inputHeight),
            min(3840.0 / (inputWidth * scaleFactor),
                min(2160.0 / (inputHeight * scaleFactor),
                    kotlin.math.sqrt(maxPixels.toDouble() / (inputWidth.toDouble() * inputHeight * scaleFactor * scaleFactor))))))
        fun even(value: Double, source: Int): Int = ((value / 2.0).toInt() * 2)
            .coerceAtLeast(16).coerceAtMost(source - (source % 2))
        return even(inputWidth * scale, inputWidth) to even(inputHeight * scale, inputHeight)
    }

    /**
     * Size of one shader pass. Only the frame fed into the network is capped: every pass keeps its
     * declared ratio to that frame, because 2× reconstruction passes pick one of four feature
     * channels from the pixel position and break up on a 1× or 1.5× raster.
     */
    fun computeMpvWorkingDimensions(inputWidth: Int, inputHeight: Int, widthScale: Int, heightScale: Int, passCount: Int, profile: AiHardwareProfile): Pair<Int, Int> {
        require(inputWidth > 0 && inputHeight > 0 && widthScale in 1..2 && heightScale in 1..2)
        val heavy = passCount >= 12
        val longCap = min(if (heavy) profile.heavyShaderMaxLongEdge else profile.glslMaxLongEdge, 1920)
        val shortCap = min(if (heavy) profile.heavyShaderMaxShortEdge else profile.glslMaxShortEdge, 1080)
        val capScale = min(1.0, min(longCap.toDouble() / maxOf(inputWidth, inputHeight), shortCap.toDouble() / minOf(inputWidth, inputHeight)))
        val width = if (capScale < 1.0) (inputWidth * capScale).roundToInt() / 2 * 2 else inputWidth
        val height = if (capScale < 1.0) (inputHeight * capScale).roundToInt() / 2 * 2 else inputHeight
        return width * widthScale to height * heightScale
    }

    /** Size of the enhanced frame handed to the player: never smaller than the source video. */
    fun computeMpvOutputDimensions(inputWidth: Int, inputHeight: Int, widthScale: Int, heightScale: Int, passCount: Int, profile: AiHardwareProfile): Pair<Int, Int> {
        val (width, height) = computeMpvWorkingDimensions(inputWidth, inputHeight, widthScale, heightScale, passCount, profile)
        val fit = min(
            1.0,
            min(
                profile.glslMaxLongEdge.toDouble() / maxOf(width, height),
                profile.glslMaxShortEdge.toDouble() / minOf(width, height),
            ),
        )
        return if (inputWidth >= width * fit) {
            inputWidth to inputHeight
        } else {
            (width * fit).roundToInt() to (height * fit).roundToInt()
        }
    }
}
