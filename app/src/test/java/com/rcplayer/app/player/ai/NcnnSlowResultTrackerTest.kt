package com.rcplayer.app.player.ai

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NcnnSlowResultTrackerTest {
    @Test fun lastUpscaledFrameIsRetainedForThreePlaybackIntervals() {
        assertTrue(shouldUseRetainedEnhancedFrame(true, 3 * 33_333L, 33_333L))
        assertFalse(shouldUseRetainedEnhancedFrame(true, 3 * 33_333L + 1L, 33_333L))
        assertFalse(shouldUseRetainedEnhancedFrame(false, 0L, 33_333L))
    }
    @Test
    fun pausesOnlyAfterThreeConsecutiveLateCurrentResults() {
        val tracker = NcnnSlowResultTracker(lateResultLimit = 3)

        assertFalse(tracker.onResult(isCurrentGeneration = true, wasLate = true))
        assertFalse(tracker.onResult(isCurrentGeneration = true, wasLate = true))
        assertTrue(tracker.onResult(isCurrentGeneration = true, wasLate = true))
    }

    @Test
    fun freshResultResetsLateResultCount() {
        val tracker = NcnnSlowResultTracker(lateResultLimit = 3)

        assertFalse(tracker.onResult(isCurrentGeneration = true, wasLate = true))
        assertFalse(tracker.onResult(isCurrentGeneration = true, wasLate = true))
        assertFalse(tracker.onResult(isCurrentGeneration = true, wasLate = false))
        assertFalse(tracker.onResult(isCurrentGeneration = true, wasLate = true))
        assertFalse(tracker.onResult(isCurrentGeneration = true, wasLate = true))
        assertTrue(tracker.onResult(isCurrentGeneration = true, wasLate = true))
    }

    @Test
    fun staleGenerationDoesNotAffectCurrentResultCount() {
        val tracker = NcnnSlowResultTracker(lateResultLimit = 3)

        assertFalse(tracker.onResult(isCurrentGeneration = true, wasLate = true))
        assertFalse(tracker.onResult(isCurrentGeneration = false, wasLate = true))
        assertFalse(tracker.onResult(isCurrentGeneration = true, wasLate = true))
        assertTrue(tracker.onResult(isCurrentGeneration = true, wasLate = true))
    }

    @Test
    fun resetClearsConsecutiveLateResults() {
        val tracker = NcnnSlowResultTracker(lateResultLimit = 3)

        assertFalse(tracker.onResult(isCurrentGeneration = true, wasLate = true))
        tracker.reset()
        assertFalse(tracker.onResult(isCurrentGeneration = true, wasLate = true))
        assertFalse(tracker.onResult(isCurrentGeneration = true, wasLate = true))
        assertTrue(tracker.onResult(isCurrentGeneration = true, wasLate = true))
    }
}
