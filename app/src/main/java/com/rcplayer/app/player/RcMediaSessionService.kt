package com.rcplayer.app.player

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.DefaultMediaNotificationProvider
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import com.rcplayer.app.MainActivity
import com.rcplayer.app.R
import com.rcplayer.app.RcPlayerApplication
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

@OptIn(UnstableApi::class)
class RcMediaSessionService : MediaSessionService() {
    private var mediaSession: MediaSession? = null
    @Volatile private var backgroundAudioEnabled = false
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val container get() = (application as RcPlayerApplication).container

    override fun onCreate() {
        super.onCreate()
        backgroundAudioEnabled = container.playerViewModel.uiState.value.backgroundAudioEnabled
        serviceScope.launch {
            container.settingsStore.settingsFlow.collect { settings ->
                backgroundAudioEnabled = settings.backgroundAudioEnabled
            }
        }

        setMediaNotificationProvider(
            DefaultMediaNotificationProvider.Builder(this)
                .setChannelId(NOTIFICATION_CHANNEL_ID)
                .setChannelName(R.string.notification_channel_playback)
                .setNotificationId(NOTIFICATION_ID)
                .build()
                .apply { setSmallIcon(R.drawable.ic_pip_play) },
        )

        val openPlayerIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(EXTRA_OPEN_PLAYER, true)
        }
        val sessionActivity = PendingIntent.getActivity(
            this,
            0,
            openPlayerIntent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val localPlayer = container.playbackEngine.exoPlayer
        mediaSession = MediaSession.Builder(this, localPlayer)
            .setSessionActivity(sessionActivity)
            .setPeriodicPositionUpdateEnabled(true)
            .build()
            // Registered here because no controller connects to do it; without this Media3 never
            // shows the playback notification that keeps the service in the foreground.
            .also(::addSession)
        serviceScope.launch(Dispatchers.Main.immediate) {
            var wasCasting = false
            container.dlnaCastController.state
                .map { it.isCasting to it.isPlaying }
                .distinctUntilChanged()
                .collect { (isCasting, _) ->
                    val session = mediaSession ?: return@collect
                    if (isCasting) {
                        val playerViewModel = container.playerViewModel
                        session.setPlayer(
                            CastAwareMediaSessionPlayer(
                                player = localPlayer,
                                castStateProvider = { container.dlnaCastController.state.value },
                                toggleCastPlayback = playerViewModel::togglePlayPause,
                                seekCastTo = playerViewModel::seekTo,
                                nextCastItem = playerViewModel::playNext,
                                previousCastItem = playerViewModel::playPrevious,
                                stopCastPlayback = playerViewModel::stopPlayback,
                            ),
                        )
                    } else {
                        if (session.player !== localPlayer) session.setPlayer(localPlayer)
                        if (wasCasting && !backgroundAudioEnabled && !localPlayer.playWhenReady) stopSelf()
                    }
                    wasCasting = isCasting
                }
        }
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? = mediaSession

    override fun onTaskRemoved(rootIntent: Intent?) {
        // Read intent to play before Media3's default handling can pause: a rebuffering stream
        // is not "playing" but the listener has not stopped it.
        val castActive = container.dlnaCastController.state.value.let { it.isCasting || it.isConnecting }
        val wantsToPlay = castActive || container.playbackEngine.exoPlayer.playWhenReady
        if (!castActive) super.onTaskRemoved(rootIntent)
        if (!castActive && !shouldKeepServiceAlive(wantsToPlay, backgroundAudioEnabled)) {
            // Through the container, so the resume position is saved on the way out.
            container.stopPlayback()
            stopSelf()
        }
    }

    override fun onDestroy() {
        serviceScope.cancel()
        mediaSession?.release()
        mediaSession = null
        super.onDestroy()
    }

    companion object {
        const val EXTRA_OPEN_PLAYER = "com.rcplayer.app.extra.OPEN_PLAYER"
        const val NOTIFICATION_CHANNEL_ID = "rc_media_playback"
        const val NOTIFICATION_ID = 1001

        // A plain start, called while the app is visible. Media3 promotes the service itself; a
        // foreground start would crash the app if playback paused before it had done so.
        fun ensureRunning(context: Context) {
            runCatching { context.startService(Intent(context, RcMediaSessionService::class.java)) }
        }

        /** Immediately stops the media service and removes its notification. */
        fun stopNow(context: Context) {
            runCatching { context.stopService(Intent(context, RcMediaSessionService::class.java)) }
        }

        fun stopIfIdle(context: Context) {
            runCatching {
                val application = context.applicationContext as RcPlayerApplication
                val castActive = application.container.dlnaCastController.state.value.let { it.isCasting || it.isConnecting }
                if (shouldStopServiceIfIdle(application.container.playbackEngine.stateFlow.value.isPlaying, castActive)) {
                    context.stopService(Intent(context, RcMediaSessionService::class.java))
                }
            }
        }

        fun shouldStopServiceIfIdle(isPlaying: Boolean, isCastingOrConnecting: Boolean): Boolean = !isPlaying && !isCastingOrConnecting

        fun shouldKeepServiceAlive(isPlaying: Boolean, backgroundAudioEnabled: Boolean): Boolean =
            isPlaying && backgroundAudioEnabled

        /**
         * Media notification should be shown whenever active media is playing or buffering so the
         * user always has live playback controls in the Android shade and lockscreen.
         */
        fun shouldRunNotificationService(
            hasActiveItem: Boolean,
            isPlaying: Boolean,
            isBuffering: Boolean,
        ): Boolean = hasActiveItem && (isPlaying || isBuffering)
    }
}
