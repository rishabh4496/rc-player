package com.rcplayer.app.player.ai

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SustainedFrameRateMonitorTest {
    /** Feeds [seconds] of 30 fps media, keeping only the frames [keep] allows. */
    private fun run(seconds: Int, fps: Float = 30f, keep: (Int) -> Boolean): Boolean {
        val monitor = SustainedFrameRateMonitor()
        var tripped = false
        for (frame in 0 until seconds * 30) {
            if (keep(frame)) tripped = monitor.onFrame(frame * 33_333L, fps) || tripped
        }
        return tripped
    }

    /** Media second at which the monitor first trips, or null. */
    private fun trippedAt(keep: (Int) -> Boolean): Double? {
        val monitor = SustainedFrameRateMonitor()
        for (frame in 0 until 600) {
            if (keep(frame) && monitor.onFrame(frame * 33_333L, 30f)) return frame / 30.0
        }
        return null
    }

    @Test fun aBrokenFrameRateTripsWithinFourSeconds() {
        assertTrue(trippedAt { it % 4 == 0 }!! < 4.0)
    }

    @Test fun aSlightShortfallWaitsForTwoWindows() {
        assertTrue(trippedAt { it % 5 != 0 }!! > 4.5)
    }

    @Test fun fullRateNeverTrips() = assertFalse(run(20) { true })

    @Test fun aSteadyShortfallTrips() {
        assertTrue(run(12) { it % 5 != 0 })
        assertTrue(run(12) { it % 2 == 0 })
    }

    @Test fun aBriefStallDoesNotTrip() = assertFalse(run(20) { it !in 150..170 })

    @Test fun unknownFrameRateIsNeverJudged() = assertFalse(run(12, fps = 0f) { it % 2 == 0 })

    @Test fun seeksAreNotCountedAsDroppedFrames() {
        val monitor = SustainedFrameRateMonitor()
        var timeUs = 0L
        repeat(600) { frame ->
            timeUs += if (frame % 45 == 0) 10_000_000L else 33_333L
            assertFalse(monitor.onFrame(timeUs, 30f))
        }
    }
}
