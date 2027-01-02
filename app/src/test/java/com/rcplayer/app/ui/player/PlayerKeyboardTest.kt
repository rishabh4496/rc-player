package com.rcplayer.app.ui.player

import android.view.KeyEvent
import com.rcplayer.app.core.model.TrackOption
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PlayerKeyboardTest {
    private fun action(keyCode: Int, ctrl: Boolean = false, alt: Boolean = false, fullKeyboard: Boolean = true) =
        playerShortcut(keyCode, ctrl, alt, fullKeyboard)?.action

    @Test
    fun arrowsSeekAndChangeVolumeOnAKeyboard() {
        assertEquals(KeyAction.BACK_10, action(KeyEvent.KEYCODE_DPAD_LEFT))
        assertEquals(KeyAction.FORWARD_10, action(KeyEvent.KEYCODE_DPAD_RIGHT))
        assertEquals(KeyAction.VOLUME_UP, action(KeyEvent.KEYCODE_DPAD_UP))
        assertEquals(KeyAction.VOLUME_DOWN, action(KeyEvent.KEYCODE_DPAD_DOWN))
        assertEquals(KeyAction.FORWARD_60, action(KeyEvent.KEYCODE_DPAD_RIGHT, ctrl = true))
        assertEquals(KeyAction.PLAY_PAUSE, action(KeyEvent.KEYCODE_SPACE))
        assertEquals(KeyAction.PLAY_PAUSE, action(KeyEvent.KEYCODE_DPAD_CENTER))
        assertEquals(KeyAction.NEXT, action(KeyEvent.KEYCODE_PAGE_DOWN))
    }

    @Test
    fun aRemoteKeepsItsArrowsForMovingBetweenButtons() {
        assertNull(action(KeyEvent.KEYCODE_DPAD_LEFT, fullKeyboard = false))
        assertNull(action(KeyEvent.KEYCODE_ENTER, fullKeyboard = false))
        // Its media keys still work.
        assertEquals(KeyAction.NEXT, action(KeyEvent.KEYCODE_MEDIA_NEXT, fullKeyboard = false))
    }

    @Test
    fun systemKeysAreLeftAlone() {
        assertNull(action(KeyEvent.KEYCODE_VOLUME_UP))
        assertNull(action(KeyEvent.KEYCODE_VOLUME_MUTE))
        assertNull(action(KeyEvent.KEYCODE_SPACE, alt = true))
        assertNull(action(KeyEvent.KEYCODE_C, ctrl = true))
    }

    @Test
    fun escapeAndTheBackKeyGoBack() {
        assertEquals(KeyAction.BACK, action(KeyEvent.KEYCODE_ESCAPE))
        assertEquals(KeyAction.BACK, action(KeyEvent.KEYCODE_DEL))
    }

    @Test
    fun digitsJumpToThatTenthOfTheVideo() {
        assertEquals(0, playerShortcut(KeyEvent.KEYCODE_0, ctrl = false, alt = false, fullKeyboard = true)?.percent)
        assertEquals(70, playerShortcut(KeyEvent.KEYCODE_7, ctrl = false, alt = false, fullKeyboard = true)?.percent)
        assertEquals(90, playerShortcut(KeyEvent.KEYCODE_NUMPAD_9, ctrl = false, alt = false, fullKeyboard = true)?.percent)
    }

    @Test
    fun speedStepsStopAtBothEnds() {
        val speeds = PlayerViewModel.speeds
        assertEquals(1.25f, steppedSpeed(speeds, 1f, up = true))
        assertEquals(.75f, steppedSpeed(speeds, 1f, up = false))
        assertEquals(3f, steppedSpeed(speeds, 2f, up = true))
        assertEquals(4f, steppedSpeed(speeds, 4f, up = true))
        assertEquals(3f, steppedSpeed(speeds, 4f, up = false))
        assertEquals(.5f, steppedSpeed(speeds, .5f, up = false))
    }

    @Test
    fun subtitlesCycleThroughTheTracksAndThenOff() {
        val first = TrackOption(0, 0, "English")
        val second = TrackOption(1, 0, "Hindi")
        assertEquals(first, nextSubtitleTrack(listOf(first, second)))
        assertEquals(second, nextSubtitleTrack(listOf(first.copy(selected = true), second)))
        assertNull(nextSubtitleTrack(listOf(first, second.copy(selected = true))))
    }

    @Test
    fun keySeekLabelFormatsForwardAndBackwardDeltas() {
        assertEquals("+10 s", formatKeySeekLabel(10_000L))
        assertEquals("−10 s", formatKeySeekLabel(-10_000L))
        assertEquals("+40 s", formatKeySeekLabel(40_000L))
        assertEquals("−25 s", formatKeySeekLabel(-25_000L))
    }

    @Test
    fun minuteJumpsDoNotAutoRepeatWhenHeld() {
        org.junit.Assert.assertFalse(KeyAction.BACK_60.repeats)
        org.junit.Assert.assertFalse(KeyAction.FORWARD_60.repeats)
        org.junit.Assert.assertTrue(KeyAction.BACK_10.repeats)
        org.junit.Assert.assertTrue(KeyAction.FORWARD_10.repeats)
    }
}
