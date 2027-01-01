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

@OptIn(UnstableApi::class)
class RcMediaSessionService : MediaSessionService() {
    private var mediaSession: MediaSession? = null
    @Volatile private var backgroundAudioEnabled = false
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val container get() = (application as RcPlayerApplication).container

    override fun onCreate() {
        super.onCreate()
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
        mediaSession = MediaSession.Builder(this, container.playbackEngine.exoPlayer)
            .setSessionActivity(sessionActivity)
            .build()
            // Registered here because no controller connects to do it; without this Media3 never
            // shows the playback notification that keeps the service in the foreground.
            .also(::addSession)
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? = mediaSession

    override fun onTaskRemoved(rootIntent: Intent?) {
        // Read intent to play before Media3's default handling can pause: a rebuffering stream
        // is not "playing" but the listener has not stopped it.
        val wantsToPlay = container.playbackEngine.exoPlayer.playWhenReady
        super.onTaskRemoved(rootIntent)
        if (!shouldKeepServiceAlive(wantsToPlay, backgroundAudioEnabled)) {
            container.playbackEngine.stopPlayback()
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
                if (!application.container.playbackEngine.stateFlow.value.isPlaying) {
                    context.stopService(Intent(context, RcMediaSessionService::class.java))
                }
            }
        }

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
