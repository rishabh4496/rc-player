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

    @Test
    fun shouldRunNotificationService_whenActiveMediaIsPlayingOrBuffering() {
        assertTrue(RcMediaSessionService.shouldRunNotificationService(hasActiveItem = true, isPlaying = true, isBuffering = false))
        assertTrue(RcMediaSessionService.shouldRunNotificationService(hasActiveItem = true, isPlaying = false, isBuffering = true))
        assertFalse(RcMediaSessionService.shouldRunNotificationService(hasActiveItem = true, isPlaying = false, isBuffering = false))
        assertFalse(RcMediaSessionService.shouldRunNotificationService(hasActiveItem = false, isPlaying = true, isBuffering = false))
    }
}
