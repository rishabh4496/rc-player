package com.rcplayer.app.platform

import android.app.PendingIntent
import android.app.RemoteAction
import android.content.Context
import android.content.Intent
import android.graphics.drawable.Icon
import androidx.media3.common.Player
import com.rcplayer.app.R

enum class PipPlaybackCommand {
    PLAY,
    PAUSE,
}

enum class PipPlayOperation {
    NONE,
    RETRY,
    REPLAY,
    RESUME_SUPPRESSED,
    PLAY,
}

data class PipActionSpec(
    val command: PipPlaybackCommand,
    val title: String,
    val contentDescription: String,
    val iconResId: Int,
    val requestCode: Int,
    val action: String = ACTION_PIP_PLAY_PAUSE,
    val controlExtra: String = EXTRA_PIP_CONTROL_ACTION,
)

data class PipParamsState(
    val showPause: Boolean,
    val autoEnter: Boolean,
    val width: Int,
    val height: Int,
)

data class PipVisibilityContext(
    val isInPictureInPictureMode: Boolean,
    val isActivityStarted: Boolean,
    val isPlayerVisible: Boolean,
    val isScreenInteractive: Boolean,
) {
    val isPictureVisible: Boolean
        get() = isScreenInteractive && isActivityStarted && (isInPictureInPictureMode || isPlayerVisible)
}

const val ACTION_PIP_PLAY_PAUSE = "com.rcplayer.app.action.PIP_PLAY_PAUSE"
const val EXTRA_PIP_CONTROL_ACTION = "com.rcplayer.app.extra.PIP_CONTROL_ACTION"
const val PIP_CONTROL_PLAY = 1
const val PIP_CONTROL_PAUSE = 2
private const val PIP_REQUEST_CODE_PLAY = 101
private const val PIP_REQUEST_CODE_PAUSE = 102

/**
 * Whether the PiP control button should show Pause (and issue a pause command) rather than Play.
 * Buffering with playWhenReady counts as playing so the user can cancel loading.
 */
fun shouldShowPipPauseAction(
    playbackState: Int,
    playWhenReady: Boolean,
    playbackSuppressionReason: Int,
    hasError: Boolean,
): Boolean = !hasError &&
    playWhenReady &&
    playbackSuppressionReason == Player.PLAYBACK_SUPPRESSION_REASON_NONE &&
    playbackState != Player.STATE_IDLE &&
    playbackState != Player.STATE_ENDED

/**
 * Maps playback state to explicit PiP RemoteAction metadata so repeated taps stay idempotent
 * (two Pause taps never accidentally resume playback).
 */
fun pipPlayPauseActionSpec(
    showPause: Boolean,
    playLabel: String,
    pauseLabel: String,
): PipActionSpec = if (showPause) {
    PipActionSpec(
        command = PipPlaybackCommand.PAUSE,
        title = pauseLabel,
        contentDescription = pauseLabel,
        iconResId = R.drawable.ic_pip_pause,
        requestCode = PIP_REQUEST_CODE_PAUSE,
    )
} else {
    PipActionSpec(
        command = PipPlaybackCommand.PLAY,
        title = playLabel,
        contentDescription = playLabel,
        iconResId = R.drawable.ic_pip_play,
        requestCode = PIP_REQUEST_CODE_PLAY,
    )
}

fun pipControlExtraFor(command: PipPlaybackCommand): Int = when (command) {
    PipPlaybackCommand.PLAY -> PIP_CONTROL_PLAY
    PipPlaybackCommand.PAUSE -> PIP_CONTROL_PAUSE
}

/**
 * Parses a PiP broadcast action/extra into an explicit playback command, or null if unrelated
 * or malformed.
 */
fun parsePipPlaybackCommand(action: String?, controlExtra: Int): PipPlaybackCommand? {
    if (action != ACTION_PIP_PLAY_PAUSE) return null
    return when (controlExtra) {
        PIP_CONTROL_PLAY -> PipPlaybackCommand.PLAY
        PIP_CONTROL_PAUSE -> PipPlaybackCommand.PAUSE
        else -> null
    }
}

/**
 * Decides whether a parsed PiP command may execute in the current lifecycle/window state.
 * Pause is always permitted because it never starts playback. Play is permitted only while
 * the video picture is visible on an interactive screen, so stale PiP broadcasts cannot start
 * background playback against the Background Audio preference.
 */
fun resolvePipCommandExecution(
    command: PipPlaybackCommand?,
    visibility: PipVisibilityContext,
    isActivityFinishingOrDestroyed: Boolean = false,
): PipPlaybackCommand? {
    if (command == null || isActivityFinishingOrDestroyed) return null
    return when (command) {
        PipPlaybackCommand.PAUSE -> PipPlaybackCommand.PAUSE
        PipPlaybackCommand.PLAY -> command.takeIf { visibility.isPictureVisible }
    }
}

/**
 * Determines which player operation a PiP PLAY command should perform without toggling into pause.
 */
fun resolvePipPlayOperation(
    playbackState: Int,
    playWhenReady: Boolean,
    playbackSuppressionReason: Int,
    hasError: Boolean,
    hasQueue: Boolean,
): PipPlayOperation {
    if (!hasQueue) return PipPlayOperation.NONE
    return when {
        hasError || playbackState == Player.STATE_IDLE -> PipPlayOperation.RETRY
        playbackState == Player.STATE_ENDED -> PipPlayOperation.REPLAY
        playbackSuppressionReason != Player.PLAYBACK_SUPPRESSION_REASON_NONE -> PipPlayOperation.RESUME_SUPPRESSED
        !playWhenReady -> PipPlayOperation.PLAY
        else -> PipPlayOperation.NONE
    }
}

/**
 * Whether hiding the picture must pause playback when Background Audio is disabled.
 * Includes playWhenReady so a buffering video cannot begin playing audio in the background.
 */
fun shouldPauseOnPictureHidden(
    backgroundAudioEnabled: Boolean,
    isPlaying: Boolean,
    playWhenReady: Boolean,
): Boolean = !backgroundAudioEnabled && (isPlaying || playWhenReady)

data class PipAspectRatio(val numerator: Int, val denominator: Int)

/**
 * Aspect ratio clamped inside Android PiP's accepted [1/2.39, 2.39/1] range.
 */
fun pipAspectRatio(width: Int, height: Int): PipAspectRatio =
    if (width > 0 && height > 0) {
        val raw = width.toFloat() / height.toFloat()
        when {
            raw < 0.45f -> PipAspectRatio(9, 20)
            raw > 2.35f -> PipAspectRatio(21, 9)
            else -> PipAspectRatio(width, height)
        }
    } else {
        PipAspectRatio(16, 9)
    }

fun buildPipPlayPauseIntent(context: Context, spec: PipActionSpec): Intent =
    Intent(spec.action)
        .setPackage(context.packageName)
        .putExtra(spec.controlExtra, pipControlExtraFor(spec.command))

fun buildPipPlayPauseRemoteAction(context: Context, showPause: Boolean): RemoteAction {
    val spec = pipPlayPauseActionSpec(
        showPause = showPause,
        playLabel = context.getString(R.string.pip_action_play),
        pauseLabel = context.getString(R.string.pip_action_pause),
    )
    val pendingIntent = PendingIntent.getBroadcast(
        context,
        spec.requestCode,
        buildPipPlayPauseIntent(context, spec),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )
    return RemoteAction(
        Icon.createWithResource(context, spec.iconResId),
        spec.title,
        spec.contentDescription,
        pendingIntent,
    )
}
