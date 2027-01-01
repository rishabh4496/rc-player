package com.rcplayer.app.player

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BackgroundPlaybackTest {
    @Test fun offloadsOnlyUntouchedAudio() {
        assertTrue(canOffloadAudio(speed = 1f, audioDelayMs = 0, audioBoostDb = 0, eqBandLevelsMb = listOf(0, 0, 0)))
        assertFalse(canOffloadAudio(1.5f, 0, 0, listOf(0)))
        assertFalse(canOffloadAudio(1f, 100, 0, listOf(0)))
        assertFalse(canOffloadAudio(1f, 0, 6, listOf(0)))
        assertFalse(canOffloadAudio(1f, 0, 0, listOf(0, 150)))
    }
}
