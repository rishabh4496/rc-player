package com.rcplayer.app.player

/** Where a previously watched video should start. */
object ResumePolicy {
    /** Positions are saved every few seconds, so a finished video can be recorded just short of its end. */
    private const val END_MARGIN_MS = 5_000L

    fun isFinished(positionMs: Long, durationMs: Long): Boolean =
        durationMs > 0L && positionMs >= durationMs - minOf(END_MARGIN_MS, durationMs / 2)

    fun startPosition(savedMs: Long, durationMs: Long): Long =
        if (isFinished(savedMs, durationMs)) 0L else savedMs
}
