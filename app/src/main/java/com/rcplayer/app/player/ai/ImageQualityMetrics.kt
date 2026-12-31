package com.rcplayer.app.player.ai

import java.nio.ByteBuffer
import java.nio.FloatBuffer
import kotlin.math.ln
import kotlin.math.max

data class ImageQualityMetricsResult(
    val mae: Double,
    val mse: Double,
    val psnrDb: Double,
    /** Mean squared four-neighbor luma Laplacian energy for the candidate image. */
    val laplacianEdgeEnergy: Double,
    val referenceLaplacianEdgeEnergy: Double,
    val edgeEnergyDelta: Double,
)

/** Metrics for packed, normalized RGB samples laid out row-major, three channels per pixel. */
object ImageQualityMetrics {
    fun compare(reference: FloatArray, candidate: FloatArray, width: Int, height: Int): ImageQualityMetricsResult =
        compareNormalized(reference, candidate, width, height)

    fun compare(reference: ByteArray, candidate: ByteArray, width: Int, height: Int): ImageQualityMetricsResult =
        compareNormalized(reference.toNormalizedRgb(), candidate.toNormalizedRgb(), width, height)

    fun compare(reference: FloatBuffer, candidate: FloatBuffer, width: Int, height: Int): ImageQualityMetricsResult =
        compare(reference.copyRemaining(), candidate.copyRemaining(), width, height)

    fun compare(reference: ByteBuffer, candidate: ByteBuffer, width: Int, height: Int): ImageQualityMetricsResult =
        compare(reference.copyRemaining(), candidate.copyRemaining(), width, height)

    fun laplacianEdgeEnergy(rgb: FloatArray, width: Int, height: Int): Double {
        validate(rgb.size, width, height)
        return edgeEnergy(rgb, width, height)
    }

    fun laplacianEdgeEnergy(rgb: ByteArray, width: Int, height: Int): Double =
        laplacianEdgeEnergy(rgb.toNormalizedRgb(), width, height)

    fun laplacianEdgeEnergy(rgb: FloatBuffer, width: Int, height: Int): Double =
        laplacianEdgeEnergy(rgb.copyRemaining(), width, height)

    fun laplacianEdgeEnergy(rgb: ByteBuffer, width: Int, height: Int): Double =
        laplacianEdgeEnergy(rgb.copyRemaining().toNormalizedRgb(), width, height)

    fun edgeEnergyDelta(reference: FloatArray, candidate: FloatArray, width: Int, height: Int): Double {
        validate(reference.size, width, height)
        validate(candidate.size, width, height)
        return edgeEnergy(candidate, width, height) - edgeEnergy(reference, width, height)
    }

    fun edgeEnergyDelta(reference: ByteArray, candidate: ByteArray, width: Int, height: Int): Double =
        edgeEnergyDelta(reference.toNormalizedRgb(), candidate.toNormalizedRgb(), width, height)

    fun edgeEnergyDelta(reference: FloatBuffer, candidate: FloatBuffer, width: Int, height: Int): Double =
        edgeEnergyDelta(reference.copyRemaining(), candidate.copyRemaining(), width, height)

    fun edgeEnergyDelta(reference: ByteBuffer, candidate: ByteBuffer, width: Int, height: Int): Double =
        edgeEnergyDelta(reference.copyRemaining().toNormalizedRgb(), candidate.copyRemaining().toNormalizedRgb(), width, height)

    private fun compareNormalized(
        reference: FloatArray,
        candidate: FloatArray,
        width: Int,
        height: Int,
    ): ImageQualityMetricsResult {
        validate(reference.size, width, height)
        validate(candidate.size, width, height)
        var absolute = 0.0
        var squared = 0.0
        for (index in reference.indices) {
            val a = normalized(reference[index])
            val b = normalized(candidate[index])
            val difference = a - b
            absolute += kotlin.math.abs(difference)
            squared += difference * difference
        }
        val mae = absolute / reference.size
        val mse = squared / reference.size
        val psnr = if (mse == 0.0) Double.POSITIVE_INFINITY else 10.0 * ln(1.0 / mse) / ln(10.0)
        val referenceEdges = edgeEnergy(reference, width, height)
        val candidateEdges = edgeEnergy(candidate, width, height)
        return ImageQualityMetricsResult(
            mae = mae,
            mse = mse,
            psnrDb = psnr,
            laplacianEdgeEnergy = candidateEdges,
            referenceLaplacianEdgeEnergy = referenceEdges,
            edgeEnergyDelta = candidateEdges - referenceEdges,
        )
    }

    private fun edgeEnergy(rgb: FloatArray, width: Int, height: Int): Double {
        if (width < 3 || height < 3) return 0.0
        var energy = 0.0
        var count = 0
        fun luma(x: Int, y: Int): Double {
            val index = (y * width + x) * CHANNELS
            return 0.2126 * normalized(rgb[index]).toDouble() +
                0.7152 * normalized(rgb[index + 1]).toDouble() +
                0.0722 * normalized(rgb[index + 2]).toDouble()
        }
        for (y in 1 until height - 1) {
            for (x in 1 until width - 1) {
                val laplacian = 4.0 * luma(x, y) - luma(x - 1, y) - luma(x + 1, y) - luma(x, y - 1) - luma(x, y + 1)
                energy += laplacian * laplacian
                count++
            }
        }
        return energy / max(1, count)
    }

    private fun validate(sampleCount: Int, width: Int, height: Int) {
        require(width > 0 && height > 0) { "Image dimensions must be positive" }
        require(sampleCount == width * height * CHANNELS) {
            "Expected ${width * height * CHANNELS} packed RGB samples, got $sampleCount"
        }
    }

    private fun normalized(value: Float): Float = if (value.isFinite()) value.coerceIn(0f, 1f) else 0f

    private fun ByteArray.toNormalizedRgb(): FloatArray = FloatArray(size) { (this[it].toInt() and 0xff) / 255f }
    private fun ByteBuffer.copyRemaining(): ByteArray = duplicate().let { buffer ->
        ByteArray(buffer.remaining()).also(buffer::get)
    }
    private fun FloatBuffer.copyRemaining(): FloatArray = duplicate().let { buffer ->
        FloatArray(buffer.remaining()).also(buffer::get)
    }

    private const val CHANNELS = 3
}
