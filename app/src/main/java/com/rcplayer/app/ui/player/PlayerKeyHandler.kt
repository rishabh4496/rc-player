package com.rcplayer.app.ui.player

import android.media.AudioManager
import android.view.InputDevice
import android.view.KeyEvent
import java.util.Locale

/**
 * Turns key presses into player controls. It runs from the activity, not from Compose: in touch
 * mode nothing on the player has focus, so Compose would never see the keys.
 */
internal class PlayerKeyHandler(
    private val vm: PlayerViewModel,
    private val audio: AudioManager?,
    private val isPlaying: () -> Boolean,
    private val isTyping: () -> Boolean,
    private val rotate: () -> Unit,
    private val back: () -> Unit,
) {
    private val held = mutableSetOf<Int>()

    /** The arrow or skip key now running through the video, if one is held down. */
    private var holdSeekKey: Int? = null

    /** Called for every key released, even one that no longer reaches the player. */
    fun endHold(keyCode: Int) {
        if (keyCode != holdSeekKey) return
        holdSeekKey = null
        vm.stopHoldSeek()
    }

    /** True when the key was used here and must not reach the views. */
    fun handle(event: KeyEvent): Boolean {
        val keyboard = vm.keyboard
        val code = event.keyCode
        val down = event.action == KeyEvent.ACTION_DOWN
        if (code == KeyEvent.KEYCODE_ESCAPE && keyboard.browsing) {
            if (!down) keyboard.browsing = false
            return true
        }
        val shortcut = playerShortcut(
            keyCode = code,
            ctrl = event.isCtrlPressed,
            alt = event.isAltPressed || event.isMetaPressed,
            fullKeyboard = event.device?.keyboardType == InputDevice.KEYBOARD_TYPE_ALPHABETIC,
        ) ?: return false
        // Back is handled here: Compose would spend Escape on moving focus out of a button, and an
        // open panel would then never close.
        if (shortcut.action == KeyAction.BACK) {
            if (code == KeyEvent.KEYCODE_DEL && isTyping()) return false
        } else if (!shortcut.media) {
            val closingQueue = shortcut.action == KeyAction.QUEUE && vm.uiState.value.isQueueDrawerOpen
            if (keyboard.panelOpen && !closingQueue) return false
            if (shortcut.action == KeyAction.BROWSE) {
                // The Tab itself goes on, to move focus.
                if (down) {
                    keyboard.browsing = true
                    keyboard.wake()
                }
                return false
            }
            if (keyboard.browsing) return false
        }
        if (down) {
            val first = held.add(code)
            val tapMs = when (shortcut.action) {
                KeyAction.FORWARD_10 -> 10_000L
                KeyAction.BACK_10 -> -10_000L
                else -> 0L
            }
            if (tapMs != 0L && !first && event.repeatCount > 0) {
                // Held: the first press already moved 10 s, now it runs on in 20 s steps.
                if (holdSeekKey != code) {
                    holdSeekKey = code
                    keyboard.clearScreen()
                    vm.startHoldSeek(forward = tapMs > 0, alreadySoughtMs = tapMs)
                }
            } else if (shortcut.action.repeats && (first || event.repeatCount % 4 == 0)) {
                // A held key repeats about 20 times a second; a quarter of that is controllable.
                run(shortcut)
            }
        } else {
            // Android can swallow the press that ends touch mode, so a lone release still counts.
            val sawDown = held.remove(code)
            if (!event.isCanceled && (!shortcut.action.repeats || !sawDown)) run(shortcut)
        }
        return true
    }

    private fun run(shortcut: KeyShortcut) {
        val keyboard = vm.keyboard
        val playback = vm.uiState.value.playback
        when (shortcut.action) {
            KeyAction.PLAY_PAUSE -> {
                vm.togglePlayPause()
                keyboard.wake()
            }
            KeyAction.PLAY -> if (!isPlaying()) vm.togglePlayPause()
            KeyAction.PAUSE -> if (isPlaying()) vm.togglePlayPause()
            KeyAction.BACK_10 -> seek(-10_000, "−10 s")
            KeyAction.FORWARD_10 -> seek(10_000, "+10 s")
            KeyAction.BACK_60 -> seek(-60_000, "−1 min")
            KeyAction.FORWARD_60 -> seek(60_000, "+1 min")
            KeyAction.VOLUME_UP -> volume(AudioManager.ADJUST_RAISE)
            KeyAction.VOLUME_DOWN -> volume(AudioManager.ADJUST_LOWER)
            KeyAction.MUTE -> volume(AudioManager.ADJUST_TOGGLE_MUTE)
            KeyAction.NEXT -> vm.playNext()
            KeyAction.PREVIOUS -> vm.playPrevious()
            KeyAction.SLOWER, KeyAction.FASTER -> speed(
                steppedSpeed(PlayerViewModel.speeds, playback.speed, shortcut.action == KeyAction.FASTER),
            )
            KeyAction.NORMAL_SPEED -> speed(1f)
            // The player names the new size on screen itself.
            KeyAction.RESIZE -> vm.cycleResizeMode(includeRatios = true)
            KeyAction.ROTATE -> rotate()
            KeyAction.SUBTITLES -> {
                val tracks = playback.subtitleTracks
                if (tracks.isEmpty()) {
                    keyboard.announce("No subtitles")
                } else {
                    val next = nextSubtitleTrack(tracks)
                    vm.selectSubtitleTrack(next)
                    keyboard.announce(next?.let { "Subtitles: ${it.label}" } ?: "Subtitles off")
                }
            }
            KeyAction.AUDIO_TRACK -> {
                val tracks = playback.audioTracks
                if (tracks.size < 2) {
                    keyboard.announce("Only one audio track")
                } else {
                    val next = tracks[(tracks.indexOfFirst { it.selected } + 1) % tracks.size]
                    vm.selectAudioTrack(next)
                    keyboard.announce("Audio: ${next.label}")
                }
            }
            KeyAction.REPEAT -> {
                vm.cycleRepeatMode()
                keyboard.announce(vm.uiState.value.playback.repeatMode.label.let {
                    if (it.startsWith("Repeat")) it else "Repeat ${it.lowercase(Locale.ROOT)}"
                })
            }
            KeyAction.QUEUE -> vm.toggleQueueDrawer()
            KeyAction.START -> jump(0)
            KeyAction.END -> jump(100)
            KeyAction.JUMP -> jump(shortcut.percent)
            KeyAction.BACK -> back()
            KeyAction.HELP -> keyboard.helpOpen = true
            KeyAction.BROWSE -> Unit
        }
    }

    private fun seek(deltaMs: Long, label: String) {
        vm.seekBy(deltaMs)
        vm.keyboard.clearScreen()
        // The timeline shows where it went. A lock or an open panel keeps it off, so say it then.
        if (vm.uiState.value.isControlsLocked || vm.keyboard.panelOpen) vm.keyboard.announce(label)
    }

    private fun jump(percent: Int) {
        val cast = vm.castState.value
        val duration = cast.durationMs.takeIf { cast.isCasting && it > 0 }
            ?: vm.uiState.value.playback.durationMs
        if (duration <= 0) return
        vm.seekTo(duration * percent / 100)
        vm.keyboard.clearScreen()
    }

    private fun speed(value: Float) {
        vm.setSpeed(value)
        vm.keyboard.announce("Speed ${if (value % 1f == 0f) value.toInt().toString() else value.toString()}×")
    }

    private fun volume(direction: Int) {
        audio?.adjustStreamVolume(AudioManager.STREAM_MUSIC, direction, AudioManager.FLAG_SHOW_UI)
    }
}
