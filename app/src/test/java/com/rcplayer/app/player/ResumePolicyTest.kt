package com.rcplayer.app.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ResumePolicyTest {
    @Test
    fun aVideoWatchedToTheEndStartsOver() {
        assertEquals(0L, ResumePolicy.startPosition(savedMs = 24_000L, durationMs = 24_000L))
        // The last periodic save can be a few seconds short of the end.
        assertEquals(0L, ResumePolicy.startPosition(savedMs = 21_000L, durationMs = 24_000L))
    }

    @Test
    fun aPartlyWatchedVideoResumesWhereItStopped() {
        assertEquals(10_000L, ResumePolicy.startPosition(savedMs = 10_000L, durationMs = 24_000L))
        assertEquals(3_600_000L, ResumePolicy.startPosition(savedMs = 3_600_000L, durationMs = 7_200_000L))
    }

    @Test
    fun anUnknownDurationKeepsTheSavedPosition() {
        assertEquals(21_000L, ResumePolicy.startPosition(savedMs = 21_000L, durationMs = 0L))
    }

    @Test
    fun aVeryShortClipIsNotFinishedInItsFirstHalf() {
        assertFalse(ResumePolicy.isFinished(positionMs = 1_000L, durationMs = 4_000L))
        assertTrue(ResumePolicy.isFinished(positionMs = 3_000L, durationMs = 4_000L))
    }
}
