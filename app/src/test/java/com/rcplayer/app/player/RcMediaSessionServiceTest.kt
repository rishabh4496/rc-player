package com.rcplayer.app.player

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RcMediaSessionServiceTest {
    @Test
    fun shouldKeepServiceAlive_whenPlayingAndBackgroundAudioEnabled() {
        assertTrue(RcMediaSessionService.shouldKeepServiceAlive(isPlaying = true, backgroundAudioEnabled = true))
    }

    @Test
    fun shouldNotKeepServiceAlive_whenPlayingAndBackgroundAudioDisabled() {
        assertFalse(RcMediaSessionService.shouldKeepServiceAlive(isPlaying = true, backgroundAudioEnabled = false))
    }

    @Test
    fun shouldNotKeepServiceAlive_whenPausedAndBackgroundAudioEnabled() {
        assertFalse(RcMediaSessionService.shouldKeepServiceAlive(isPlaying = false, backgroundAudioEnabled = true))
    }

    @Test
    fun shouldNotKeepServiceAlive_whenPausedAndBackgroundAudioDisabled() {
        assertFalse(RcMediaSessionService.shouldKeepServiceAlive(isPlaying = false, backgroundAudioEnabled = false))
    }
}
