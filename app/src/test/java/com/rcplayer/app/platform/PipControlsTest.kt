package com.rcplayer.app.platform

import androidx.media3.common.Player
import com.rcplayer.app.R
import com.rcplayer.app.player.RcMediaSessionService
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PipControlsTest {
    @Test
    fun showsPauseWhilePlayingOrActivelyBuffering() {
        assertTrue(
            shouldShowPipPauseAction(
                playbackState = Player.STATE_READY,
                playWhenReady = true,
                playbackSuppressionReason = Player.PLAYBACK_SUPPRESSION_REASON_NONE,
                hasError = false,
            ),
        )
        assertTrue(
            shouldShowPipPauseAction(
                playbackState = Player.STATE_BUFFERING,
                playWhenReady = true,
                playbackSuppressionReason = Player.PLAYBACK_SUPPRESSION_REASON_NONE,
                hasError = false,
            ),
        )
    }

    @Test
    fun showsPlayWhenPausedIdleEndedSuppressedOrErrored() {
        assertFalse(
            shouldShowPipPauseAction(
                playbackState = Player.STATE_READY,
                playWhenReady = false,
                playbackSuppressionReason = Player.PLAYBACK_SUPPRESSION_REASON_NONE,
                hasError = false,
            ),
        )
        assertFalse(
            shouldShowPipPauseAction(
                playbackState = Player.STATE_IDLE,
                playWhenReady = true,
                playbackSuppressionReason = Player.PLAYBACK_SUPPRESSION_REASON_NONE,
                hasError = false,
            ),
        )
        assertFalse(
            shouldShowPipPauseAction(
                playbackState = Player.STATE_ENDED,
                playWhenReady = true,
                playbackSuppressionReason = Player.PLAYBACK_SUPPRESSION_REASON_NONE,
                hasError = false,
            ),
        )
        assertFalse(
            shouldShowPipPauseAction(
                playbackState = Player.STATE_READY,
                playWhenReady = true,
                playbackSuppressionReason = Player.PLAYBACK_SUPPRESSION_REASON_TRANSIENT_AUDIO_FOCUS_LOSS,
                hasError = false,
            ),
        )
        assertFalse(
            shouldShowPipPauseAction(
                playbackState = Player.STATE_READY,
                playWhenReady = true,
                playbackSuppressionReason = Player.PLAYBACK_SUPPRESSION_REASON_NONE,
                hasError = true,
            ),
        )
    }

    @Test
    fun actionSpecsSwapIconLabelCommandAndRequestCode() {
        val play = pipPlayPauseActionSpec(showPause = false, playLabel = "Play", pauseLabel = "Pause")
        val pause = pipPlayPauseActionSpec(showPause = true, playLabel = "Play", pauseLabel = "Pause")

        assertEquals(PipPlaybackCommand.PLAY, play.command)
        assertEquals("Play", play.title)
        assertEquals("Play", play.contentDescription)
        assertEquals(R.drawable.ic_pip_play, play.iconResId)
        assertEquals(ACTION_PIP_PLAY_PAUSE, play.action)

        assertEquals(PipPlaybackCommand.PAUSE, pause.command)
        assertEquals("Pause", pause.title)
        assertEquals("Pause", pause.contentDescription)
        assertEquals(R.drawable.ic_pip_pause, pause.iconResId)
        assertEquals(ACTION_PIP_PLAY_PAUSE, pause.action)

        assertNotEquals(play.requestCode, pause.requestCode)
        assertNotEquals(pipControlExtraFor(play.command), pipControlExtraFor(pause.command))
    }

    @Test
    fun parsesOnlyValidPipPlayPauseIntents() {
        assertEquals(
            PipPlaybackCommand.PLAY,
            parsePipPlaybackCommand(ACTION_PIP_PLAY_PAUSE, PIP_CONTROL_PLAY),
        )
        assertEquals(
            PipPlaybackCommand.PAUSE,
            parsePipPlaybackCommand(ACTION_PIP_PLAY_PAUSE, PIP_CONTROL_PAUSE),
        )
        assertNull(parsePipPlaybackCommand("com.other.ACTION", PIP_CONTROL_PLAY))
        assertNull(parsePipPlaybackCommand(null, PIP_CONTROL_PLAY))
        assertNull(parsePipPlaybackCommand(ACTION_PIP_PLAY_PAUSE, 0))
        assertNull(parsePipPlaybackCommand(ACTION_PIP_PLAY_PAUSE, 99))
    }

    @Test
    fun playExecutesOnlyWhilePictureIsVisibleOnInteractiveScreen() {
        val activePip = PipVisibilityContext(
            isInPictureInPictureMode = true,
            isActivityStarted = true,
            isPlayerVisible = true,
            isScreenInteractive = true,
        )
        assertEquals(PipPlaybackCommand.PLAY, resolvePipCommandExecution(PipPlaybackCommand.PLAY, activePip))

        val expandedPlayer = activePip.copy(isInPictureInPictureMode = false)
        assertEquals(PipPlaybackCommand.PLAY, resolvePipCommandExecution(PipPlaybackCommand.PLAY, expandedPlayer))

        val closingPip = activePip.copy(isActivityStarted = false)
        assertNull(resolvePipCommandExecution(PipPlaybackCommand.PLAY, closingPip))

        val screenOffInPip = activePip.copy(isScreenInteractive = false)
        assertNull(resolvePipCommandExecution(PipPlaybackCommand.PLAY, screenOffInPip))

        val backgrounded = PipVisibilityContext(
            isInPictureInPictureMode = false,
            isActivityStarted = false,
            isPlayerVisible = true,
            isScreenInteractive = true,
        )
        assertNull(resolvePipCommandExecution(PipPlaybackCommand.PLAY, backgrounded))

        val libraryVisible = PipVisibilityContext(
            isInPictureInPictureMode = false,
            isActivityStarted = true,
            isPlayerVisible = false,
            isScreenInteractive = true,
        )
        assertNull(resolvePipCommandExecution(PipPlaybackCommand.PLAY, libraryVisible))

        assertNull(
            resolvePipCommandExecution(
                PipPlaybackCommand.PLAY,
                activePip,
                isActivityFinishingOrDestroyed = true,
            ),
        )
    }

    @Test
    fun pauseRemainsAllowedWhenHiddenButBlockedWhenFinishingOrMalformed() {
        val hidden = PipVisibilityContext(
            isInPictureInPictureMode = false,
            isActivityStarted = false,
            isPlayerVisible = false,
            isScreenInteractive = false,
        )
        assertEquals(PipPlaybackCommand.PAUSE, resolvePipCommandExecution(PipPlaybackCommand.PAUSE, hidden))
        assertNull(
            resolvePipCommandExecution(
                PipPlaybackCommand.PAUSE,
                hidden,
                isActivityFinishingOrDestroyed = true,
            ),
        )
        assertNull(resolvePipCommandExecution(null, hidden))
    }

    @Test
    fun playOperationHandlesEveryPlayerStateWithoutAccidentalToggle() {
        assertEquals(
            PipPlayOperation.NONE,
            resolvePipPlayOperation(
                playbackState = Player.STATE_READY,
                playWhenReady = false,
                playbackSuppressionReason = Player.PLAYBACK_SUPPRESSION_REASON_NONE,
                hasError = false,
                hasQueue = false,
            ),
        )
        assertEquals(
            PipPlayOperation.RETRY,
            resolvePipPlayOperation(
                playbackState = Player.STATE_READY,
                playWhenReady = true,
                playbackSuppressionReason = Player.PLAYBACK_SUPPRESSION_REASON_NONE,
                hasError = true,
                hasQueue = true,
            ),
        )
        assertEquals(
            PipPlayOperation.RETRY,
            resolvePipPlayOperation(
                playbackState = Player.STATE_IDLE,
                playWhenReady = false,
                playbackSuppressionReason = Player.PLAYBACK_SUPPRESSION_REASON_NONE,
                hasError = false,
                hasQueue = true,
            ),
        )
        assertEquals(
            PipPlayOperation.REPLAY,
            resolvePipPlayOperation(
                playbackState = Player.STATE_ENDED,
                playWhenReady = true,
                playbackSuppressionReason = Player.PLAYBACK_SUPPRESSION_REASON_NONE,
                hasError = false,
                hasQueue = true,
            ),
        )
        assertEquals(
            PipPlayOperation.RESUME_SUPPRESSED,
            resolvePipPlayOperation(
                playbackState = Player.STATE_READY,
                playWhenReady = true,
                playbackSuppressionReason = Player.PLAYBACK_SUPPRESSION_REASON_TRANSIENT_AUDIO_FOCUS_LOSS,
                hasError = false,
                hasQueue = true,
            ),
        )
        assertEquals(
            PipPlayOperation.PLAY,
            resolvePipPlayOperation(
                playbackState = Player.STATE_READY,
                playWhenReady = false,
                playbackSuppressionReason = Player.PLAYBACK_SUPPRESSION_REASON_NONE,
                hasError = false,
                hasQueue = true,
            ),
        )
        assertEquals(
            PipPlayOperation.NONE,
            resolvePipPlayOperation(
                playbackState = Player.STATE_READY,
                playWhenReady = true,
                playbackSuppressionReason = Player.PLAYBACK_SUPPRESSION_REASON_NONE,
                hasError = false,
                hasQueue = true,
            ),
        )
    }

    @Test
    fun pictureHiddenPausesBufferingOrPlayingWhenBackgroundAudioDisabled() {
        assertTrue(shouldPauseOnPictureHidden(backgroundAudioEnabled = false, isPlaying = true, playWhenReady = true))
        assertTrue(shouldPauseOnPictureHidden(backgroundAudioEnabled = false, isPlaying = false, playWhenReady = true))
        assertFalse(shouldPauseOnPictureHidden(backgroundAudioEnabled = false, isPlaying = false, playWhenReady = false))
        assertFalse(shouldPauseOnPictureHidden(backgroundAudioEnabled = true, isPlaying = true, playWhenReady = true))
        assertFalse(shouldPauseOnPictureHidden(backgroundAudioEnabled = true, isPlaying = false, playWhenReady = true))
        assertFalse(RcMediaSessionService.shouldKeepServiceAlive(isPlaying = true, backgroundAudioEnabled = false))
        assertTrue(RcMediaSessionService.shouldKeepServiceAlive(isPlaying = true, backgroundAudioEnabled = true))
    }

    @Test
    fun aspectRatioDefaultsAndClampsToAndroidBounds() {
        assertEquals(16, pipAspectRatio(0, 0).numerator)
        assertEquals(9, pipAspectRatio(0, 0).denominator)
        assertEquals(9, pipAspectRatio(100, 500).numerator)
        assertEquals(20, pipAspectRatio(100, 500).denominator)
        assertEquals(21, pipAspectRatio(500, 100).numerator)
        assertEquals(9, pipAspectRatio(500, 100).denominator)
        assertEquals(1920, pipAspectRatio(1920, 1080).numerator)
        assertEquals(1080, pipAspectRatio(1920, 1080).denominator)
    }
}
