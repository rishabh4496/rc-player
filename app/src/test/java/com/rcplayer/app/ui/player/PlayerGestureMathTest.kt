package com.rcplayer.app.ui.player

import com.rcplayer.app.core.model.GestureSensitivity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PlayerGestureMathTest {
    @Test fun verticalSwipeZonesHaveFortyFiveTenFortyFiveLayout() {
        assertEquals(PlayerGestureMath.GestureZone.LEFT, PlayerGestureMath.verticalSwipeZone(0f, 1000f))
        assertEquals(PlayerGestureMath.GestureZone.LEFT, PlayerGestureMath.verticalSwipeZone(449f, 1000f))
        assertEquals(PlayerGestureMath.GestureZone.CENTER, PlayerGestureMath.verticalSwipeZone(450f, 1000f))
        assertEquals(PlayerGestureMath.GestureZone.CENTER, PlayerGestureMath.verticalSwipeZone(550f, 1000f))
        assertEquals(PlayerGestureMath.GestureZone.RIGHT, PlayerGestureMath.verticalSwipeZone(551f, 1000f))
        assertEquals(PlayerGestureMath.GestureZone.CENTER, PlayerGestureMath.verticalSwipeZone(500f, 0f))
    }

    @Test fun doubleTapZonesAreEvenThirds() {
        assertEquals(PlayerGestureMath.GestureZone.LEFT, PlayerGestureMath.doubleTapZone(0f, 900f))
        assertEquals(PlayerGestureMath.GestureZone.CENTER, PlayerGestureMath.doubleTapZone(300f, 900f))
        assertEquals(PlayerGestureMath.GestureZone.CENTER, PlayerGestureMath.doubleTapZone(599f, 900f))
        assertEquals(PlayerGestureMath.GestureZone.RIGHT, PlayerGestureMath.doubleTapZone(600f, 900f))
        assertEquals(PlayerGestureMath.GestureZone.CENTER, PlayerGestureMath.doubleTapZone(10f, 0f))
    }

    @Test fun gestureBoundsExcludeEachEdgeAndIncludeInterior() {
        fun inside(x: Float, y: Float) = PlayerGestureMath.isInsideGestureBounds(
            x, y, 100f, 100f, edgeLeft = 10f, edgeRight = 12f, edgeTop = 8f, edgeBottom = 9f,
        )
        assertFalse(inside(9f, 50f))
        assertFalse(inside(89f, 50f))
        assertFalse(inside(50f, 7f))
        assertFalse(inside(50f, 92f))
        assertTrue(inside(10f, 8f))
        assertTrue(inside(88f, 91f))
        assertFalse(PlayerGestureMath.isInsideGestureBounds(1f, 1f, 0f, 100f, 0f, 0f, 0f, 0f))
    }

    @Test fun seekSweepUsesPresetCalibrationAndClampsTargets() {
        assertEquals(9_000L, PlayerGestureMath.horizontalSeekDeltaMs(100f, 1000f, GestureSensitivity.NORMAL, 60_000L))
        assertEquals(-18_000L, PlayerGestureMath.horizontalSeekDeltaMs(-100f, 1000f, GestureSensitivity.HIGH, 60_000L))
        assertEquals(45_000L, PlayerGestureMath.horizontalSeekDeltaMs(1000f, 1000f, GestureSensitivity.LOW, 60_000L))
        assertEquals(60_000L, PlayerGestureMath.horizontalSeekDeltaMs(2000f, 1000f, GestureSensitivity.LOW, 60_000L))
        assertEquals(0L, PlayerGestureMath.horizontalSeekTargetMs(2_000L, -500f, 1000f, GestureSensitivity.NORMAL, 60_000L))
        assertEquals(60_000L, PlayerGestureMath.horizontalSeekTargetMs(59_000L, 100f, 1000f, GestureSensitivity.NORMAL, 60_000L))
    }

    @Test fun liftingDuringHorizontalSeekEnablesTenPercentFineScrub() {
        val normal = PlayerGestureMath.horizontalSeekDeltaMs(100f, 1000f, GestureSensitivity.NORMAL, 100_000L)
        val fine = PlayerGestureMath.horizontalSeekDeltaMs(100f, 1000f, GestureSensitivity.NORMAL, 100_000L, 1f)

        assertEquals(9_000L, normal)
        assertEquals(900L, fine)
        assertEquals(
            10_900L,
            PlayerGestureMath.horizontalSeekTargetMs(10_000L, 100f, 1000f, GestureSensitivity.NORMAL, 100_000L, 1f),
        )
    }

    @Test fun brightnessCanReturnToAutomaticAndClampsToVisibleRange() {
        assertEquals(0.5f, PlayerGestureMath.brightnessForSwipe(0.8f, 126.75f, 650f, 20f)!!, 0.0001f)
        assertEquals(1f, PlayerGestureMath.brightnessForSwipe(0.8f, -500f, 650f, 20f)!!, 0.0001f)
        assertEquals(0.01f, PlayerGestureMath.brightnessForSwipe(0.8f, 335f, 650f, 20f)!!, 0.0001f)
        assertNull(PlayerGestureMath.brightnessForSwipe(0.1f, 200f, 650f, 20f))
    }

    @Test fun volumeAndBoostShareOneContinuousFaderRange() {
        assertEquals(0.5f, PlayerGestureMath.volumeFractionForSwipe(0.8f, 126.75f, 650f, 20f), 0.0001f)
        assertEquals(0, PlayerGestureMath.volumeBoostForFraction(0f, 15, true).volumeStep)
        assertEquals(15, PlayerGestureMath.volumeBoostForFraction(1f, 15, true).volumeStep)
        assertNull(PlayerGestureMath.volumeBoostForFraction(1f, 15, true).audioBoostDb)
        assertEquals(8, PlayerGestureMath.volumeBoostForFraction(1.5f, 15, true).audioBoostDb)
        assertEquals(15, PlayerGestureMath.volumeBoostForFraction(2f, 15, true).audioBoostDb)
        assertEquals(15, PlayerGestureMath.volumeBoostForFraction(2f, 15, false).volumeStep)
        assertEquals(1f + 7f / 15f, PlayerGestureMath.volumeBoostFraction(15, 15, 7, true), 0.0001f)
        // Boost left on with the volume turned down must not start the swipe above full volume.
        assertEquals(3f / 15f, PlayerGestureMath.volumeBoostFraction(3, 15, 7, true), 0.0001f)
    }

    @Test fun pinchScaleSnapsToOneAndClampsPanToImageBounds() {
        assertEquals(1f, PlayerGestureMath.pinchZoomScale(1f, 1.02f), 0.0001f)
        assertEquals(1.5f, PlayerGestureMath.pinchZoomScale(1f, 1.5f), 0.0001f)
        assertEquals(4f, PlayerGestureMath.pinchZoomScale(3f, 2f), 0.0001f)
        assertEquals(1f, PlayerGestureMath.pinchZoomScale(1.5f, 0.1f), 0.0001f)
        val pan = PlayerGestureMath.clampZoomPan(2f, 900f, -900f, 400f, 200f)
        assertEquals(2f, pan.scale, 0.0001f)
        assertEquals(200f, pan.panX, 0.0001f)
        assertEquals(-100f, pan.panY, 0.0001f)
        assertEquals(0f, PlayerGestureMath.clampZoomPan(1f, 20f, -20f, 400f, 200f).panX, 0.0001f)
    }

    @Test fun axisLockHasHorizontalHysteresis() {
        assertTrue(PlayerGestureMath.isHorizontalSeek(116f, 100f))
        assertFalse(PlayerGestureMath.isHorizontalSeek(115f, 100f))
        assertFalse(PlayerGestureMath.isHorizontalSeek(40f, 50f))
        assertTrue(PlayerGestureMath.isHorizontalSeek(-200f, 10f))
    }

    @Test fun pinchZoomRequiresBothMasterGesturesAndPinchSetting() {
        assertTrue(shouldAllowPinchZoom(effectiveGestures = true, pinchZoomEnabled = true))
        assertFalse(shouldAllowPinchZoom(effectiveGestures = false, pinchZoomEnabled = true))
        assertFalse(shouldAllowPinchZoom(effectiveGestures = true, pinchZoomEnabled = false))
        assertFalse(shouldAllowPinchZoom(effectiveGestures = false, pinchZoomEnabled = false))
    }

    @Test fun speedBoostLabelFormatsConfiguredLongPressSpeed() {
        assertEquals("1.5× SPEED", formatSpeedBoostLabel(1.5f))
        assertEquals("2.0× SPEED", formatSpeedBoostLabel(2.0f))
        assertEquals("2.5× SPEED", formatSpeedBoostLabel(2.5f))
        assertEquals("3.0× SPEED", formatSpeedBoostLabel(3.0f))
        assertEquals("1.0× SPEED", formatSpeedBoostLabel(0.5f))
        assertEquals("4.0× SPEED", formatSpeedBoostLabel(6.0f))
    }

    @Test fun incrementalHorizontalSeekRespondsToFingerSpeedAndSensitivity() {
        // Same 100 px drag: slow movement gives fine control, fast swipe covers far more time.
        val slow = PlayerGestureMath.incrementalHorizontalSeekDeltaMs(
            stepDx = 100f, dtMs = 1_000L, width = 1_000f, sensitivityPercent = 100, durationMs = 600_000L,
        )
        val medium = PlayerGestureMath.incrementalHorizontalSeekDeltaMs(
            stepDx = 100f, dtMs = 200L, width = 1_000f, sensitivityPercent = 100, durationMs = 600_000L,
        )
        val fast = PlayerGestureMath.incrementalHorizontalSeekDeltaMs(
            stepDx = 100f, dtMs = 50L, width = 1_000f, sensitivityPercent = 100, durationMs = 600_000L,
        )
        assertTrue("slow ($slow) < medium ($medium)", slow < medium)
        assertTrue("medium ($medium) < fast ($fast)", medium < fast)
        assertTrue("slow drag stays fine (< 4s)", slow in 2_000.0..4_500.0)
        assertTrue("fast drag accelerates strongly (> 25s)", fast > 25_000.0)

        // Adjusting sensitivity scales the delta proportionally (50% vs 100% vs 200%).
        val fineSens = PlayerGestureMath.incrementalHorizontalSeekDeltaMs(
            stepDx = 100f, dtMs = 200L, width = 1_000f, sensitivityPercent = 50, durationMs = 600_000L,
        )
        val highSens = PlayerGestureMath.incrementalHorizontalSeekDeltaMs(
            stepDx = 100f, dtMs = 200L, width = 1_000f, sensitivityPercent = 200, durationMs = 600_000L,
        )
        assertEquals(medium * 0.5, fineSens, 1.0)
        assertEquals(medium * 2.0, highSens, 1.0)

        // Backward swipe is symmetric.
        val backward = PlayerGestureMath.incrementalHorizontalSeekDeltaMs(
            stepDx = -100f, dtMs = 200L, width = 1_000f, sensitivityPercent = 100, durationMs = 600_000L,
        )
        assertEquals(-medium, backward, 1.0)
    }

    @Test fun holdSeekStepAcceleratesOverTimeAndScalesWithSensitivity() {
        val atStart = PlayerGestureMath.holdSeekStepMs(0L, sensitivityPercent = 100, durationMs = 3_600_000L)
        val atOneSec = PlayerGestureMath.holdSeekStepMs(1_000L, sensitivityPercent = 100, durationMs = 3_600_000L)
        val atTwoSec = PlayerGestureMath.holdSeekStepMs(2_000L, sensitivityPercent = 100, durationMs = 3_600_000L)
        val atThreeSec = PlayerGestureMath.holdSeekStepMs(3_000L, sensitivityPercent = 100, durationMs = 3_600_000L)
        val atTenSec = PlayerGestureMath.holdSeekStepMs(10_000L, sensitivityPercent = 100, durationMs = 3_600_000L)

        assertEquals(2_000L, atStart)
        assertEquals(6_500L, atOneSec)
        assertEquals(20_000L, atTwoSec)
        assertEquals(42_500L, atThreeSec)
        assertEquals(90_000L, atTenSec)

        // Sensitivity scales the curve cleanly (50% halves, 200% doubles).
        assertEquals(10_000L, PlayerGestureMath.holdSeekStepMs(2_000L, sensitivityPercent = 50, durationMs = 3_600_000L))
        assertEquals(40_000L, PlayerGestureMath.holdSeekStepMs(2_000L, sensitivityPercent = 200, durationMs = 3_600_000L))

        // Short clips cap each tick so holding stays controllable.
        assertEquals(9_000L, PlayerGestureMath.holdSeekStepMs(3_000L, sensitivityPercent = 100, durationMs = 60_000L))
    }

    @Test fun rapidKeyboardTapsAccelerateAfterSecondTap() {
        assertEquals(10_000L, PlayerGestureMath.rapidKeyTapSeekDeltaMs(1, 10_000L, 100))
        assertEquals(10_000L, PlayerGestureMath.rapidKeyTapSeekDeltaMs(2, 10_000L, 100))
        assertEquals(15_000L, PlayerGestureMath.rapidKeyTapSeekDeltaMs(3, 10_000L, 100))
        assertEquals(20_000L, PlayerGestureMath.rapidKeyTapSeekDeltaMs(4, 10_000L, 100))
        assertEquals(40_000L, PlayerGestureMath.rapidKeyTapSeekDeltaMs(4, 10_000L, 200))
    }
}
