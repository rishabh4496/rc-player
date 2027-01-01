package com.rcplayer.app.player.ai

/**
 * Notices when an effect keeps delivering fewer frames than the video has. It measures what the
 * device actually does, which no table of GPU names can predict across phones and tablets.
 */
internal class SustainedFrameRateMonitor(
    private val warmUpUs: Long = 1_000_000L,
    private val windowUs: Long = 2_000_000L,
    private val minimumRatio: Double = 0.9,
    private val severeRatio: Double = 0.6,
    private val badWindowsNeeded: Int = 2,
) {
    private var windowStartUs = NONE
    private var lastUs = NONE
    private var frames = 0
    private var badWindows = 0
    private var warmedUp = false

    /**
     * Returns true once the shortfall is certain enough to act on: at once after one window when
     * playback is badly broken, and only after [badWindowsNeeded] windows when it is slightly short.
     */
    fun onFrame(presentationTimeUs: Long, sourceFps: Float): Boolean {
        if (!(sourceFps > 0f)) {
            reset()
            return false
        }
        // A seek or a new video is a jump, not a run of dropped frames.
        if (lastUs != NONE && (presentationTimeUs <= lastUs || presentationTimeUs - lastUs > MAX_GAP_US)) reset()
        lastUs = presentationTimeUs
        if (windowStartUs == NONE) {
            windowStartUs = presentationTimeUs
            frames = 1
            return false
        }
        frames++
        val span = presentationTimeUs - windowStartUs
        if (span < if (warmedUp) windowUs else warmUpUs) return false
        val expected = span / 1_000_000.0 * sourceFps + 1.0
        val short = frames < expected * minimumRatio
        val severe = frames < expected * severeRatio
        windowStartUs = presentationTimeUs
        frames = 1
        // Shaders compile and textures fill during the warm-up.
        if (!warmedUp) {
            warmedUp = true
            return false
        }
        badWindows = if (short) badWindows + 1 else 0
        if (!severe && badWindows < badWindowsNeeded) return false
        reset()
        return true
    }

    fun reset() {
        windowStartUs = NONE
        lastUs = NONE
        frames = 0
        badWindows = 0
        warmedUp = false
    }

    private companion object {
        const val NONE = Long.MIN_VALUE
        const val MAX_GAP_US = 1_000_000L
    }
}
