package com.rcplayer.app.ui.player

import com.rcplayer.app.core.model.GestureSensitivity
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.roundToLong

/** Pure calculations shared by the player gesture recognizer and its unit tests. */
object PlayerGestureMath {
    const val MIN_SEEK_SENSITIVITY_PERCENT = 25
    const val DEFAULT_SEEK_SENSITIVITY_PERCENT = 100
    const val MAX_SEEK_SENSITIVITY_PERCENT = 300

    enum class GestureZone { LEFT, CENTER, RIGHT }

    data class VolumeBoostValue(
        val volumeStep: Int,
        val audioBoostDb: Int?,
        val fraction: Float,
    )

    data class ZoomPan(
        val scale: Float,
        val panX: Float,
        val panY: Float,
    )

    fun isInsideGestureBounds(
        x: Float,
        y: Float,
        width: Float,
        height: Float,
        edgeLeft: Float,
        edgeRight: Float,
        edgeTop: Float,
        edgeBottom: Float,
    ): Boolean = width > 0f && height > 0f &&
        x >= edgeLeft && x <= width - edgeRight &&
        y >= edgeTop && y <= height - edgeBottom

    /** Vertical swipes use 45% side zones with a 10% center deadband. */
    fun verticalSwipeZone(x: Float, width: Float): GestureZone {
        if (width <= 0f) return GestureZone.CENTER
        val fraction = (x / width).coerceIn(0f, 1f)
        return when {
            fraction < 0.45f -> GestureZone.LEFT
            fraction > 0.55f -> GestureZone.RIGHT
            else -> GestureZone.CENTER
        }
    }

    /** Double-tap uses thirds; the middle third toggles playback. */
    fun doubleTapZone(x: Float, width: Float): GestureZone {
        if (width <= 0f) return GestureZone.CENTER
        val fraction = (x / width).coerceIn(0f, 1f)
        return when {
            fraction < 1f / 3f -> GestureZone.LEFT
            fraction >= 2f / 3f -> GestureZone.RIGHT
            else -> GestureZone.CENTER
        }
    }

    fun isHorizontalSeek(dx: Float, dy: Float, hysteresis: Float = 1.15f): Boolean =
        abs(dx) > abs(dy) * hysteresis

    /** Signed sweep delta, calibrated to the sensitivity preset rather than media duration. */
    fun horizontalSeekDeltaMs(
        dx: Float,
        width: Float,
        sensitivity: GestureSensitivity,
        durationMs: Long,
        fineScrubFraction: Float = 0f,
    ): Long {
        if (width <= 0f || durationMs <= 0L) return 0L
        val precisionScale = 1f - 0.9f * fineScrubFraction.coerceIn(0f, 1f)
        val delta = (dx / width) * sensitivity.sweepDurationMs * precisionScale
        return delta.coerceIn(-durationMs.toFloat(), durationMs.toFloat()).toLong()
    }

    fun horizontalSeekTargetMs(
        startPositionMs: Long,
        dx: Float,
        width: Float,
        sensitivity: GestureSensitivity,
        durationMs: Long,
        fineScrubFraction: Float = 0f,
    ): Long {
        if (durationMs <= 0L) return startPositionMs.coerceAtLeast(0L)
        return (startPositionMs + horizontalSeekDeltaMs(dx, width, sensitivity, durationMs, fineScrubFraction))
            .coerceIn(0L, durationMs)
    }

    /**
     * Maps finger horizontal speed (in screen widths per second) to a seek-rate multiplier.
     * Slow movement gives fine precision (~0.25×), steady dragging sits near 1.0×, and fast
     * swipes accelerate smoothly up to 5.0×.
     */
    fun touchSeekVelocityMultiplier(screensPerSecond: Float): Float {
        val speed = screensPerSecond.coerceIn(0f, 6f)
        return (0.25 + 1.75 * speed.toDouble().pow(1.15)).toFloat().coerceAtMost(5.0f)
    }

    /**
     * Incremental signed seek delta for a single touch move sample, scaling with both the user's
     * adjustable [sensitivityPercent] (25–300%) and finger velocity so slow drags allow fine
     * control while fast swipes cover large spans smoothly.
     */
    fun incrementalHorizontalSeekDeltaMs(
        stepDx: Float,
        dtMs: Long,
        width: Float,
        sensitivityPercent: Int,
        durationMs: Long,
        fineScrubFraction: Float = 0f,
        smoothedSpeedScreensPerSec: Float? = null,
    ): Double {
        if (width <= 0f || durationMs <= 0L || stepDx == 0f) return 0.0
        val sensitivityScale = sensitivityPercent
            .coerceIn(MIN_SEEK_SENSITIVITY_PERCENT, MAX_SEEK_SENSITIVITY_PERCENT) / 100.0
        val speed = smoothedSpeedScreensPerSec
            ?: (abs(stepDx) / width / (dtMs.coerceAtLeast(1L) / 1_000f))
        val velocityGain = touchSeekVelocityMultiplier(speed).toDouble()
        val precisionScale = 1.0 - 0.85 * fineScrubFraction.coerceIn(0f, 1f).toDouble()
        val baseSweepMs = GestureSensitivity.NORMAL.sweepDurationMs.toDouble()
        val delta = (stepDx.toDouble() / width.toDouble()) * baseSweepMs * sensitivityScale * velocityGain * precisionScale
        return delta.coerceIn(-durationMs.toDouble(), durationMs.toDouble())
    }

    /**
     * Progressive per-tick step for held seek (keyboard arrows / J-L or held on-screen skip
     * buttons). Starts gentle (~2 s per tick at 100%) and accelerates smoothly the longer the
     * control is held (~6.5 s at 1 s, ~20 s at 2 s, ~42.5 s at 3 s, capped cleanly and scaled by
     * [sensitivityPercent]). Short videos cap each tick to 15% of duration so they stay controllable.
     */
    fun holdSeekStepMs(
        elapsedHoldMs: Long,
        sensitivityPercent: Int = DEFAULT_SEEK_SENSITIVITY_PERCENT,
        durationMs: Long = 0L,
    ): Long {
        val elapsedSec = elapsedHoldMs.coerceAtLeast(0L) / 1_000.0
        val baseStepMs = (2_000.0 + 4_500.0 * elapsedSec * elapsedSec).coerceAtMost(90_000.0)
        val sensitivityScale = sensitivityPercent
            .coerceIn(MIN_SEEK_SENSITIVITY_PERCENT, MAX_SEEK_SENSITIVITY_PERCENT) / 100.0
        val scaled = (baseStepMs * sensitivityScale).roundToLong().coerceAtLeast(500L)
        if (durationMs <= 0L) return scaled
        val durationCap = maxOf(2_000L, (durationMs * 0.15).roundToLong())
        return scaled.coerceAtMost(durationCap)
    }

    /**
     * Computes the seek jump for repeated rapid taps on keyboard forward/backward keys. The first
     * two taps stay at [baseStepMs] for predictable single/double taps; further rapid taps in the
     * same direction accelerate progressively and scale with [sensitivityPercent].
     */
    fun rapidKeyTapSeekDeltaMs(
        consecutiveTaps: Int,
        baseStepMs: Long,
        sensitivityPercent: Int = DEFAULT_SEEK_SENSITIVITY_PERCENT,
    ): Long {
        val base = baseStepMs.coerceAtLeast(1_000L)
        if (consecutiveTaps <= 2) return base
        val sensitivityScale = sensitivityPercent
            .coerceIn(MIN_SEEK_SENSITIVITY_PERCENT, MAX_SEEK_SENSITIVITY_PERCENT) / 100.0
        val ramp = 1.0 + 0.5 * (consecutiveTaps - 2).coerceAtMost(8)
        return (base * ramp * sensitivityScale).roundToLong().coerceAtLeast(base / 2L)
    }

    /** Positive dy lowers brightness; a value below zero requests Android automatic brightness. */
    fun brightnessForSwipe(
        startBrightness: Float,
        dy: Float,
        height: Float,
        minSweepPx: Float,
    ): Float? {
        val denominator = max(height * 0.65f, minSweepPx).coerceAtLeast(1f)
        val value = startBrightness - dy / denominator
        return if (value < 0f) null else value.coerceIn(0.01f, 1f)
    }

    /** Maps a vertical drag to 0..1 volume fraction. Positive dy lowers volume. */
    fun volumeFractionForSwipe(
        startFraction: Float,
        dy: Float,
        height: Float,
        minSweepPx: Float,
    ): Float {
        val denominator = max(height * 0.65f, minSweepPx).coerceAtLeast(1f)
        return (startFraction - dy / denominator).coerceIn(0f, 1f)
    }

    /**
     * Maps the combined volume/boost fader. 0..1 covers the device stream, and 1..2 covers
     * 0..15 dB when boost gestures are enabled.
     */
    fun volumeBoostForFraction(fraction: Float, maxStreamVolume: Int, volumeBoostEnabled: Boolean): VolumeBoostValue {
        val maximum = maxStreamVolume.coerceAtLeast(0)
        val bounded = fraction.coerceIn(0f, if (volumeBoostEnabled) 2f else 1f)
        return if (volumeBoostEnabled && bounded > 1f) {
            val boostDb = ((bounded - 1f) * 15f).roundToInt().coerceIn(0, 15)
            VolumeBoostValue(maximum, boostDb, bounded)
        } else {
            val volumeFraction = bounded.coerceAtMost(1f)
            VolumeBoostValue((volumeFraction * maximum).roundToInt().coerceIn(0, maximum), null, bounded)
        }
    }

    /** Maps a real stream volume and boost value back into the combined fader range. */
    fun volumeBoostFraction(volume: Int, maxStreamVolume: Int, audioBoostDb: Int, volumeBoostEnabled: Boolean): Float {
        if (!volumeBoostEnabled) return if (maxStreamVolume <= 0) 0f else (volume.toFloat() / maxStreamVolume).coerceIn(0f, 1f)
        // Boost sits above full device volume. With the volume lower than that, the fader starts at the
        // real volume: starting in the boost range made the first downward swipe jump to maximum.
        return when {
            maxStreamVolume <= 0 -> 0f
            audioBoostDb > 0 && volume >= maxStreamVolume -> 1f + audioBoostDb.coerceIn(0, 15) / 15f
            else -> (volume.toFloat() / maxStreamVolume).coerceIn(0f, 1f)
        }
    }

    fun pinchZoomScale(startScale: Float, distanceRatio: Float, snapThreshold: Float = 0.04f): Float {
        val scale = (startScale * distanceRatio).coerceIn(1f, 4f)
        return if (scale - 1f <= snapThreshold) 1f else scale
    }

    /** Clamps pan to the enlarged image bounds so its uncovered black area cannot enter view. */
    fun clampZoomPan(
        scale: Float,
        panX: Float,
        panY: Float,
        width: Float,
        height: Float,
    ): ZoomPan {
        val boundedScale = scale.coerceIn(1f, 4f)
        val maxPanX = (width.coerceAtLeast(0f) * (boundedScale - 1f) / 2f).coerceAtLeast(0f)
        val maxPanY = (height.coerceAtLeast(0f) * (boundedScale - 1f) / 2f).coerceAtLeast(0f)
        return ZoomPan(
            scale = boundedScale,
            panX = panX.coerceIn(-maxPanX, maxPanX),
            panY = panY.coerceIn(-maxPanY, maxPanY),
        )
    }
}
