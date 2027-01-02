package com.rcplayer.app.player

import androidx.annotation.OptIn
import androidx.media3.common.ForwardingPlayer
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import com.rcplayer.app.data.network.cast.DlnaCastState

/** Routes system transport controls to the TV while the foreground player stays paused. */
@OptIn(UnstableApi::class)
internal class CastAwareMediaSessionPlayer(
    player: Player,
    private val castStateProvider: () -> DlnaCastState,
    private val toggleCastPlayback: () -> Unit,
    private val seekCastTo: (Long) -> Unit,
    private val nextCastItem: () -> Unit,
    private val previousCastItem: () -> Unit,
    private val stopCastPlayback: () -> Unit,
) : ForwardingPlayer(player) {
    private fun activeCastState() = castStateProvider().takeIf { it.isCasting }

    override fun play() {
        val cast = activeCastState()
        routeCastAwareSessionCommand(cast != null, { if (cast?.isPlaying == false) toggleCastPlayback() }) {
            getWrappedPlayer().play()
        }
    }

    override fun pause() {
        val cast = activeCastState()
        routeCastAwareSessionCommand(cast != null, { if (cast?.isPlaying == true) toggleCastPlayback() }) {
            getWrappedPlayer().pause()
        }
    }

    override fun setPlayWhenReady(playWhenReady: Boolean) {
        val cast = activeCastState()
        routeCastAwareSessionCommand(cast != null, {
            if (cast?.isPlaying != playWhenReady) toggleCastPlayback()
        }) {
            getWrappedPlayer().setPlayWhenReady(playWhenReady)
        }
    }

    override fun seekTo(positionMs: Long) {
        val cast = activeCastState()
        routeCastAwareSessionCommand(cast != null, { seekCastTo(positionMs) }) {
            getWrappedPlayer().seekTo(positionMs)
        }
    }

    override fun seekTo(mediaItemIndex: Int, positionMs: Long) {
        val cast = activeCastState()
        routeCastAwareSessionCommand(cast != null && mediaItemIndex == getCurrentMediaItemIndex(), {
            seekCastTo(positionMs)
        }) {
            getWrappedPlayer().seekTo(mediaItemIndex, positionMs)
        }
    }

    override fun seekToDefaultPosition() {
        val cast = activeCastState()
        routeCastAwareSessionCommand(cast != null, { seekCastTo(0L) }) {
            getWrappedPlayer().seekToDefaultPosition()
        }
    }

    override fun seekToDefaultPosition(mediaItemIndex: Int) {
        val cast = activeCastState()
        routeCastAwareSessionCommand(cast != null && mediaItemIndex == getCurrentMediaItemIndex(), {
            seekCastTo(0L)
        }) {
            getWrappedPlayer().seekToDefaultPosition(mediaItemIndex)
        }
    }

    override fun seekBack() {
        val cast = activeCastState()
        routeCastAwareSessionCommand(cast != null, {
            seekCastTo((cast?.positionMs ?: 0L) - getSeekBackIncrement())
        }) {
            getWrappedPlayer().seekBack()
        }
    }

    override fun seekForward() {
        val cast = activeCastState()
        routeCastAwareSessionCommand(cast != null, {
            val duration = cast?.durationMs?.takeIf { it > 0L } ?: Long.MAX_VALUE
            seekCastTo(((cast?.positionMs ?: 0L) + getSeekForwardIncrement()).coerceAtMost(duration))
        }) {
            getWrappedPlayer().seekForward()
        }
    }

    override fun seekToPreviousMediaItem() {
        routeCastAwareSessionCommand(activeCastState() != null, previousCastItem) {
            getWrappedPlayer().seekToPreviousMediaItem()
        }
    }

    override fun seekToPrevious() {
        routeCastAwareSessionCommand(activeCastState() != null, previousCastItem) {
            getWrappedPlayer().seekToPrevious()
        }
    }

    override fun seekToNextMediaItem() {
        routeCastAwareSessionCommand(activeCastState() != null, nextCastItem) {
            getWrappedPlayer().seekToNextMediaItem()
        }
    }

    override fun seekToNext() {
        routeCastAwareSessionCommand(activeCastState() != null, nextCastItem) {
            getWrappedPlayer().seekToNext()
        }
    }

    override fun stop() {
        routeCastAwareSessionCommand(activeCastState() != null, stopCastPlayback) {
            getWrappedPlayer().stop()
        }
    }

    override fun getPlaybackState(): Int = if (activeCastState() != null) Player.STATE_READY else getWrappedPlayer().playbackState

    override fun isPlaying(): Boolean = activeCastState()?.isPlaying ?: getWrappedPlayer().isPlaying

    override fun getPlayWhenReady(): Boolean = activeCastState()?.isPlaying ?: getWrappedPlayer().playWhenReady

    override fun getCurrentPosition(): Long = activeCastState()?.positionMs?.coerceAtLeast(0L)
        ?: getWrappedPlayer().currentPosition

    override fun getDuration(): Long = activeCastState()?.durationMs?.takeIf { it > 0L }
        ?: getWrappedPlayer().duration

    override fun getBufferedPosition(): Long = activeCastState()?.positionMs?.coerceAtLeast(0L)
        ?: getWrappedPlayer().bufferedPosition

    override fun getTotalBufferedDuration(): Long = if (activeCastState() != null) 0L
        else getWrappedPlayer().totalBufferedDuration
}

internal inline fun routeCastAwareSessionCommand(
    isCasting: Boolean,
    castCommand: () -> Unit,
    localCommand: () -> Unit,
) {
    if (isCasting) castCommand() else localCommand()
}