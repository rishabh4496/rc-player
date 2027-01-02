package com.rcplayer.app.ui.player

import android.view.KeyEvent
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.rcplayer.app.core.model.TrackOption

/** A player control reachable from a key. [repeats] ones keep going while the key is held. */
internal enum class KeyAction(val repeats: Boolean = false) {
    PLAY_PAUSE, PLAY, PAUSE,
    BACK_10(true), FORWARD_10(true), BACK_60, FORWARD_60,
    VOLUME_UP(true), VOLUME_DOWN(true), MUTE,
    NEXT, PREVIOUS,
    SLOWER, FASTER, NORMAL_SPEED,
    RESIZE, ROTATE, SUBTITLES, AUDIO_TRACK, REPEAT, QUEUE,
    START, END, JUMP,
    BROWSE, BACK, HELP,
}

/** [media] keys work even while a panel is open; [percent] is where a digit key jumps to. */
internal data class KeyShortcut(val action: KeyAction, val media: Boolean = false, val percent: Int = 0)

/**
 * The control a key stands for, or null to leave it to the system and the focused view.
 * Only a [fullKeyboard] takes over arrows and letters: a TV style remote needs its arrows to move
 * between buttons. Volume keys are always the system's.
 */
internal fun playerShortcut(
    keyCode: Int,
    ctrl: Boolean,
    alt: Boolean,
    fullKeyboard: Boolean,
): KeyShortcut? {
    val media = when (keyCode) {
        KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, KeyEvent.KEYCODE_HEADSETHOOK -> KeyAction.PLAY_PAUSE
        KeyEvent.KEYCODE_MEDIA_PLAY -> KeyAction.PLAY
        KeyEvent.KEYCODE_MEDIA_PAUSE, KeyEvent.KEYCODE_MEDIA_STOP -> KeyAction.PAUSE
        KeyEvent.KEYCODE_MEDIA_REWIND, KeyEvent.KEYCODE_MEDIA_SKIP_BACKWARD,
        KeyEvent.KEYCODE_MEDIA_STEP_BACKWARD -> KeyAction.BACK_10
        KeyEvent.KEYCODE_MEDIA_FAST_FORWARD, KeyEvent.KEYCODE_MEDIA_SKIP_FORWARD,
        KeyEvent.KEYCODE_MEDIA_STEP_FORWARD -> KeyAction.FORWARD_10
        KeyEvent.KEYCODE_MEDIA_PREVIOUS, KeyEvent.KEYCODE_CHANNEL_DOWN -> KeyAction.PREVIOUS
        KeyEvent.KEYCODE_MEDIA_NEXT, KeyEvent.KEYCODE_CHANNEL_UP -> KeyAction.NEXT
        KeyEvent.KEYCODE_CAPTIONS -> KeyAction.SUBTITLES
        KeyEvent.KEYCODE_MEDIA_AUDIO_TRACK -> KeyAction.AUDIO_TRACK
        KeyEvent.KEYCODE_TV_ZOOM_MODE -> KeyAction.RESIZE
        else -> null
    }
    if (media != null) return KeyShortcut(media, media = true)
    // Alt and Windows key combinations belong to Android.
    if (!fullKeyboard || alt) return null
    if (ctrl) return when (keyCode) {
        KeyEvent.KEYCODE_DPAD_LEFT -> KeyShortcut(KeyAction.BACK_60)
        KeyEvent.KEYCODE_DPAD_RIGHT -> KeyShortcut(KeyAction.FORWARD_60)
        else -> null
    }
    digitOf(keyCode)?.let { return KeyShortcut(KeyAction.JUMP, percent = it * 10) }
    val action = when (keyCode) {
        KeyEvent.KEYCODE_SPACE, KeyEvent.KEYCODE_K, KeyEvent.KEYCODE_ENTER,
        KeyEvent.KEYCODE_NUMPAD_ENTER, KeyEvent.KEYCODE_DPAD_CENTER -> KeyAction.PLAY_PAUSE
        KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_J -> KeyAction.BACK_10
        KeyEvent.KEYCODE_DPAD_RIGHT, KeyEvent.KEYCODE_L -> KeyAction.FORWARD_10
        KeyEvent.KEYCODE_DPAD_UP -> KeyAction.VOLUME_UP
        KeyEvent.KEYCODE_DPAD_DOWN -> KeyAction.VOLUME_DOWN
        KeyEvent.KEYCODE_M -> KeyAction.MUTE
        KeyEvent.KEYCODE_N, KeyEvent.KEYCODE_PAGE_DOWN -> KeyAction.NEXT
        KeyEvent.KEYCODE_P, KeyEvent.KEYCODE_PAGE_UP -> KeyAction.PREVIOUS
        KeyEvent.KEYCODE_LEFT_BRACKET -> KeyAction.SLOWER
        KeyEvent.KEYCODE_RIGHT_BRACKET -> KeyAction.FASTER
        KeyEvent.KEYCODE_BACKSLASH -> KeyAction.NORMAL_SPEED
        KeyEvent.KEYCODE_A -> KeyAction.RESIZE
        KeyEvent.KEYCODE_F, KeyEvent.KEYCODE_F11 -> KeyAction.ROTATE
        KeyEvent.KEYCODE_S, KeyEvent.KEYCODE_C -> KeyAction.SUBTITLES
        KeyEvent.KEYCODE_B -> KeyAction.AUDIO_TRACK
        KeyEvent.KEYCODE_R -> KeyAction.REPEAT
        KeyEvent.KEYCODE_Q -> KeyAction.QUEUE
        KeyEvent.KEYCODE_MOVE_HOME -> KeyAction.START
        KeyEvent.KEYCODE_MOVE_END -> KeyAction.END
        KeyEvent.KEYCODE_TAB -> KeyAction.BROWSE
        KeyEvent.KEYCODE_ESCAPE, KeyEvent.KEYCODE_DEL -> KeyAction.BACK
        KeyEvent.KEYCODE_F1, KeyEvent.KEYCODE_SLASH -> KeyAction.HELP
        else -> return null
    }
    return KeyShortcut(action)
}

private fun digitOf(keyCode: Int): Int? = when (keyCode) {
    in KeyEvent.KEYCODE_0..KeyEvent.KEYCODE_9 -> keyCode - KeyEvent.KEYCODE_0
    in KeyEvent.KEYCODE_NUMPAD_0..KeyEvent.KEYCODE_NUMPAD_9 -> keyCode - KeyEvent.KEYCODE_NUMPAD_0
    else -> null
}

/** The speed one step up or down from [current], stopping at both ends. */
internal fun steppedSpeed(speeds: List<Float>, current: Float, up: Boolean): Float =
    if (up) speeds.firstOrNull { it > current + .001f } ?: speeds.last()
    else speeds.lastOrNull { it < current - .001f } ?: speeds.first()

/** The subtitle after the selected one; null turns them off after the last. */
internal fun nextSubtitleTrack(tracks: List<TrackOption>): TrackOption? =
    tracks.getOrNull(tracks.indexOfFirst { it.selected } + 1)

internal data class KeyMessage(val text: String, val serial: Int)

/** What the keyboard and the player UI need to tell each other. */
internal class PlayerKeyboard {
    /** A panel or drawer is open: it gets the keys, so it can be browsed and typed in. */
    var panelOpen = false

    /** Tab was pressed: keys move between the buttons until Esc, a touch or the controls hiding. */
    var browsing = false

    var helpOpen by mutableStateOf(false)

    /** Goes up each time a key should bring the controls back. */
    var wakes by mutableIntStateOf(0)
        private set

    var message by mutableStateOf<KeyMessage?>(null)
        private set

    /** Goes up each time a key seek should take the controls off the picture. */
    var dismissals by mutableIntStateOf(0)
        private set

    private var serial = 0

    fun wake() {
        wakes++
    }

    fun clearScreen() {
        dismissals++
    }

    fun announce(text: String) {
        message = KeyMessage(text, ++serial)
    }

    fun clearMessage() {
        message = null
    }

    fun reset() {
        panelOpen = false
        browsing = false
        helpOpen = false
        message = null
    }
}

/** Shown by F1 or "/", and from Settings. */
internal val KeyboardHelp = listOf(
    "Space, K, OK, Enter" to "Play or pause",
    "← →  or  J L" to "Back or forward 10 s (rapid taps accelerate)",
    "Hold ← →  or  J L" to "Seek faster the longer you hold",
    "Ctrl + ← →" to "Back or forward 1 min",
    "↑ ↓" to "Volume",
    "M" to "Mute",
    "N P  or  PgDn PgUp" to "Next or previous video",
    "0 – 9" to "Jump to 0% – 90%",
    "Home, End" to "Start or end",
    "[  ]  \\" to "Slower, faster, normal speed",
    "A" to "Change screen size",
    "F" to "Rotate full screen",
    "S or C" to "Subtitles",
    "B" to "Audio track",
    "R" to "Repeat",
    "Q" to "Playlist",
    "Tab" to "Move between buttons",
    "Esc, Back" to "Go back",
)
