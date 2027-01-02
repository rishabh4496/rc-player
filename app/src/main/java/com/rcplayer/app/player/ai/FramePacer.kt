package com.rcplayer.app.player.ai

import android.opengl.GLES30

/*
 * media3 lets five decoded frames wait in front of an effect. When the effect is slower than the
 * video, every finished frame is then five frame times old, and the screen drops late frames: a GPU
 * running flat out showed 10 frames a second. Skipping frames before they are enhanced keeps the
 * queue moving, so what is enhanced is shown.
 */

/**
 * Picks the frames to enhance so the GPU is never asked for more than it can finish. While it keeps
 * up, that is every frame.
 */
internal class FramePacer(costWindow: Int = 15) {
    private val costsUs = LongArray(costWindow)
    private var costs = 0
    private var lastUs = NONE
    private var nextDueUs = NONE
    private var frameUs = 0L

    /**
     * How much longer a frame takes than the effect's own time: media3 converts and copies each one,
     * and the screen is composed, on the same GPU. Learned from whether frames arrive in time.
     */
    private var share = 1.2f
    private var lateSeen = -1
    private var windowStartMs = 0L
    private var lastLateMs = 0L

    /** [lateFrames] is the player's running count of frames that missed their time on screen. */
    fun onLateFrames(lateFrames: Int, nowMs: Long, playbackSpeed: Float) {
        if (lateSeen < 0 || lateFrames < lateSeen) {
            lateSeen = lateFrames
            windowStartMs = nowMs
        }
        if (nowMs - windowStartMs < WINDOW_MS) return
        val late = lateFrames - lateSeen
        lateSeen = lateFrames
        windowStartMs = nowMs
        // Late frames while the effect hardly loads the GPU have some other cause.
        val loaded = cheapestUs() * playbackSpeed > frameUs * LOADED
        if (late >= LATE_FRAMES && loaded) {
            share = minOf(share * 1.15f, MAX_SHARE)
            lastLateMs = nowMs
        } else if (late == 0 && nowMs - lastLateMs >= QUIET_MS) {
            share = maxOf(share * 0.98f, 1f)
        }
    }

    /** Records how long the GPU took over one enhanced frame. */
    fun onCost(costUs: Long) {
        if (costUs > 0) costsUs[costs++ % costsUs.size] = costUs
    }

    /** [playbackSpeed] is zero when paused: a stepped frame has all the time it needs. */
    fun shouldDraw(presentationTimeUs: Long, playbackSpeed: Float): Boolean {
        if (lastUs != NONE) {
            if (presentationTimeUs <= lastUs) nextDueUs = NONE else frameUs = presentationTimeUs - lastUs
        }
        lastUs = presentationTimeUs
        val cost = cheapestUs()
        if (cost == 0L || !(playbackSpeed > 0f)) {
            nextDueUs = NONE
            return true
        }
        // Video time that passes on screen while the GPU makes one frame.
        val gapUs = (cost * share * playbackSpeed).toLong()
        if (nextDueUs != NONE && presentationTimeUs + gapUs / 4 < nextDueUs) return false
        // Carries the remainder, so a gap a little over one frame skips one in many, not every other.
        nextDueUs = maxOf(nextDueUs, presentationTimeUs - gapUs / 2) + gapUs
        return true
    }

    /** The quickest recent frame: a slower one was sharing the GPU or waiting for its clock. */
    private fun cheapestUs(): Long {
        var cost = 0L
        for (index in 0 until minOf(costs, costsUs.size)) {
            if (cost == 0L || costsUs[index] < cost) cost = costsUs[index]
        }
        return cost
    }

    fun reset() {
        lastUs = NONE
        nextDueUs = NONE
    }

    /** For a new frame size, which costs a different amount. */
    fun forgetCosts() {
        costs = 0
        reset()
    }

    private companion object {
        const val NONE = Long.MIN_VALUE
        const val WINDOW_MS = 500L
        const val QUIET_MS = 5_000L
        const val LATE_FRAMES = 2
        const val LOADED = 0.75f
        const val MAX_SHARE = 2.5f
    }
}

/** Times enhanced frames on the GPU with EXT_disjoint_timer_query; results arrive a few frames later. */
internal class GpuTimer {
    private val pending = ArrayDeque<Int>()
    private var running = false
    private val value = IntArray(1)

    fun begin() {
        if (pending.size >= MAX_PENDING) return
        GLES30.glGenQueries(1, value, 0)
        GLES30.glBeginQuery(GL_TIME_ELAPSED, value[0])
        pending.addLast(value[0])
        running = true
    }

    fun end() {
        if (running) GLES30.glEndQuery(GL_TIME_ELAPSED)
        running = false
    }

    fun collect(onCostUs: (Long) -> Unit) {
        while (pending.isNotEmpty()) {
            val query = pending.first()
            GLES30.glGetQueryObjectuiv(query, GLES30.GL_QUERY_RESULT_AVAILABLE, value, 0)
            if (value[0] == 0) return
            GLES30.glGetQueryObjectuiv(query, GLES30.GL_QUERY_RESULT, value, 0)
            val nanoseconds = value[0].toLong() and 0xFFFF_FFFFL
            // Set when the GPU clock was interrupted, which makes the reading meaningless.
            GLES30.glGetIntegerv(GL_GPU_DISJOINT, value, 0)
            if (value[0] == 0) onCostUs(nanoseconds / 1_000L)
            pending.removeFirst()
            GLES30.glDeleteQueries(1, intArrayOf(query), 0)
        }
    }

    fun release() {
        end()
        pending.forEach { GLES30.glDeleteQueries(1, intArrayOf(it), 0) }
        pending.clear()
    }

    companion object {
        const val EXTENSION = "GL_EXT_disjoint_timer_query"
        private const val GL_TIME_ELAPSED = 0x88BF
        private const val GL_GPU_DISJOINT = 0x8FBB
        private const val MAX_PENDING = 4
    }
}
