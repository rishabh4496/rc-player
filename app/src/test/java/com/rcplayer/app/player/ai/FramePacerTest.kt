package com.rcplayer.app.player.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FramePacerTest {
    /** How many of a second's frames are enhanced. */
    private fun drawn(pacer: FramePacer, framesPerSecond: Int, speed: Float, seconds: Int = 10): Int =
        (0 until framesPerSecond * seconds * speed.toInt().coerceAtLeast(1)).count { frame ->
            pacer.shouldDraw(frame * 1_000_000L / framesPerSecond, speed)
        }

    private fun pacer(costUs: Long) = FramePacer().apply { onCost(costUs) }

    @Test fun nothingIsSkippedWhileTheGpuKeepsUp() {
        // 13.5 ms a frame: 30 fps at 2x needs one every 16.7 ms.
        assertEquals(600, drawn(pacer(13_500), framesPerSecond = 30, speed = 2f))
        assertEquals(600, drawn(pacer(13_500), framesPerSecond = 60, speed = 1f))
    }

    @Test fun anUnknownCostSkipsNothing() {
        assertEquals(1200, drawn(FramePacer(), framesPerSecond = 30, speed = 4f))
    }

    @Test fun anOverloadedGpuIsAskedOnlyForWhatItCanFinish() {
        // 30 fps at 4x over ten seconds of wall time, 16.8 ms each with the rest of the pipeline.
        val frames = drawn(pacer(14_000), framesPerSecond = 30, speed = 4f)

        assertTrue("$frames", frames in 590..600)
    }

    @Test fun aSmallShortfallSkipsFewFramesRatherThanEveryOther() {
        // 35 ms of video passes per GPU frame, just over the 33.3 ms between frames.
        val frames = drawn(pacer(14_600), framesPerSecond = 30, speed = 2f)

        assertTrue("$frames", frames in 565..575)
    }

    @Test fun aPausedVideoEnhancesEveryFrameItIsGiven() {
        val pacer = pacer(40_000)

        assertTrue((0 until 10).all { pacer.shouldDraw(it * 16_667L, 0f) })
    }

    @Test fun aSeekBackDrawsAtOnce() {
        val pacer = pacer(40_000)
        pacer.shouldDraw(5_000_000L, 1f)

        assertTrue(pacer.shouldDraw(1_000_000L, 1f))
    }

    /** Frames enhanced in one second of 30 fps video at 2x, after [late] frames in each half second. */
    private fun drawnAfter(pacer: FramePacer, late: Int, halfSeconds: Int): Int {
        pacer.shouldDraw(0L, 2f)
        pacer.shouldDraw(33_333L, 2f)
        (0..halfSeconds).forEach { pacer.onLateFrames(it * late, it * 500L, 2f) }
        pacer.reset()
        return drawn(pacer, framesPerSecond = 30, speed = 2f, seconds = 1)
    }

    @Test fun lateFramesUnderLoadMakeItAskForLess() {
        val frames = drawnAfter(pacer(13_500), late = 3, halfSeconds = 4)

        assertTrue("$frames", frames < 45)
    }

    @Test fun lateFramesFromSomethingElseChangeNothing() {
        // 5 ms a frame leaves the GPU mostly idle, so the drops are not the effect's doing.
        assertEquals(60, drawnAfter(pacer(5_000), late = 3, halfSeconds = 20))
    }

    @Test fun theAllowanceComesBackOnceFramesArriveInTime() {
        val pacer = pacer(13_500)
        drawnAfter(pacer, late = 3, halfSeconds = 4)
        (5..80).forEach { pacer.onLateFrames(12, it * 500L, 2f) }
        pacer.reset()

        assertEquals(60, drawn(pacer, framesPerSecond = 30, speed = 2f, seconds = 1))
    }

    @Test fun theQuickestRecentFrameSetsTheCost() {
        val pacer = pacer(13_000)
        pacer.onCost(90_000)

        assertEquals(600, drawn(pacer, framesPerSecond = 30, speed = 2f))
    }
}
