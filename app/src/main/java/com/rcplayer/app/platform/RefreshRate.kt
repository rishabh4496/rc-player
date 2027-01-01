package com.rcplayer.app.platform

import kotlin.math.abs
import kotlin.math.roundToInt

data class ScreenMode(val id: Int, val width: Int, val height: Int, val refreshRate: Float)

/**
 * The display mode to ask for while a video plays: same resolution, with the lowest refresh rate
 * that shows every frame for the same length of time. Null leaves the screen as it is.
 */
fun refreshModeFor(modes: List<ScreenMode>, current: ScreenMode, videoFps: Float): Int? {
    if (videoFps <= 0f) return null
    return modes
        .filter { it.width == current.width && it.height == current.height }
        .mapNotNull { mode ->
            val ratio = mode.refreshRate / videoFps
            val repeats = ratio.roundToInt()
            val error = abs(ratio - repeats) / ratio
            if (repeats >= 1 && error < TOLERANCE) Triple(repeats, error, mode.id) else null
        }
        .minWithOrNull(compareBy<Triple<Int, Float, Int>> { it.first }.thenBy { it.second })
        ?.third
}

// Wide enough for 23.976 on a 24 Hz screen, narrow enough to reject 25 on 24 Hz.
private const val TOLERANCE = 0.002f
