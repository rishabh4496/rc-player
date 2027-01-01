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
    fun staleInFlightInferenceIsAbortedAfterThreePlaybackIntervals() {
        assertFalse(shouldAbortStaleNcnnInference(3 * 33_333L, 33_333L))
        assertTrue(shouldAbortStaleNcnnInference(3 * 33_333L + 1L, 33_333L))
        assertFalse(shouldAbortStaleNcnnInference(10_000L, 0L))
    }
    @Test
    fun firstInferenceGetsAWarmUpBudgetInsteadOfTheLiveOne() {
        assertFalse(shouldAbortStaleNcnnInference(600_000L, 33_333L, warmingUp = true))
        assertTrue(shouldAbortStaleNcnnInference(NCNN_WARM_UP_BUDGET_US + 1L, 33_333L, warmingUp = true))
    }

    @Test
    fun pausesAfterFirstLateCurrentResult() {
        val tracker = NcnnSlowResultTracker()

        assertTrue(tracker.onResult(isCurrentGeneration = true, wasLate = true))
    }

    @Test
    fun freshResultResetsLateResultCount() {
        val tracker = NcnnSlowResultTracker(lateResultLimit = 2)

        assertFalse(tracker.onResult(isCurrentGeneration = true, wasLate = true))
        assertFalse(tracker.onResult(isCurrentGeneration = true, wasLate = false))
        assertFalse(tracker.onResult(isCurrentGeneration = true, wasLate = true))
        assertTrue(tracker.onResult(isCurrentGeneration = true, wasLate = true))
    }

    @Test
    fun staleGenerationDoesNotAffectCurrentResultCount() {
        val tracker = NcnnSlowResultTracker(lateResultLimit = 2)

        assertFalse(tracker.onResult(isCurrentGeneration = true, wasLate = true))
        assertFalse(tracker.onResult(isCurrentGeneration = false, wasLate = true))
        assertTrue(tracker.onResult(isCurrentGeneration = true, wasLate = true))
    }

    @Test
    fun resetClearsConsecutiveLateResults() {
        val tracker = NcnnSlowResultTracker(lateResultLimit = 2)

        assertFalse(tracker.onResult(isCurrentGeneration = true, wasLate = true))
        tracker.reset()
        assertFalse(tracker.onResult(isCurrentGeneration = true, wasLate = true))
        assertTrue(tracker.onResult(isCurrentGeneration = true, wasLate = true))
    }
}
