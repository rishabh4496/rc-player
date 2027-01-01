package com.rcplayer.app.player

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import com.rcplayer.app.MainActivity
import com.rcplayer.app.RcPlayerApplication
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch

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

        val sessionActivity = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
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
        super.onTaskRemoved(rootIntent)
        val isPlaying = container.playbackEngine.stateFlow.value.isPlaying
        if (!shouldKeepServiceAlive(isPlaying, backgroundAudioEnabled)) stopSelf()
    }

    override fun onDestroy() {
        serviceScope.cancel()
        mediaSession?.release()
        mediaSession = null
        super.onDestroy()
    }

    companion object {
        // A plain start, called while the app is visible. Media3 promotes the service itself; a
        // foreground start would crash the app if playback paused before it had done so.
        fun ensureRunning(context: Context) {
            runCatching { context.startService(Intent(context, RcMediaSessionService::class.java)) }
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
    }
}
