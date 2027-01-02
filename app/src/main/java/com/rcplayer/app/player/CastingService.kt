package com.rcplayer.app.player

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.wifi.WifiManager
import android.os.IBinder
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import com.rcplayer.app.MainActivity
import com.rcplayer.app.RcPlayerApplication
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/**
 * Runs while a TV is being cast to. The TV streams the video from this device, so the app, the CPU
 * and Wi-Fi have to stay awake with the screen off.
 */
class CastingService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val cast get() = (application as RcPlayerApplication).container.dlnaCastController
    private var wakeLock: PowerManager.WakeLock? = null
    private var wifiLock: WifiManager.WifiLock? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        RcMediaSessionService.ensureRunning(this)
        getSystemService(NotificationManager::class.java)
            .createNotificationChannel(NotificationChannel(CHANNEL_ID, "Casting", NotificationManager.IMPORTANCE_LOW))
        showNotification(cast.state.value.renderer?.name)
        wakeLock = getSystemService(PowerManager::class.java)
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "rcplayer:cast")
            .apply { acquire(LOCK_TIMEOUT_MS) }
        @Suppress("DEPRECATION") // The replacement mode only holds while the screen is on.
        wifiLock = runCatching {
            applicationContext.getSystemService(WifiManager::class.java)
                ?.createWifiLock(WifiManager.WIFI_MODE_FULL_HIGH_PERF, "rcplayer:cast")
                ?.apply { acquire() }
        }.getOrNull()
        scope.launch {
            cast.state.map { it.renderer?.name }.distinctUntilChanged().collect(::showNotification)
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) cast.stop()
        // The cast can end before the service gets here; never hold the wake lock without one.
        if (cast.state.value.let { !it.isConnecting && !it.isCasting }) stopSelf()
        return START_NOT_STICKY
    }

    // Swiping the app away ends the stream, so tell the TV rather than leaving it stalled.
    override fun onTaskRemoved(rootIntent: Intent?) {
        cast.stop()
        stopSelf()
    }

    override fun onDestroy() {
        scope.cancel()
        wakeLock?.takeIf { it.isHeld }?.release()
        wifiLock?.takeIf { it.isHeld }?.release()
        super.onDestroy()
    }

    private fun showNotification(tvName: String?) {
        val openPlayerIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(RcMediaSessionService.EXTRA_OPEN_PLAYER, true)
        }
        val open = PendingIntent.getActivity(
            this, 0, openPlayerIntent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val stop = PendingIntent.getService(
            this, 0, Intent(this, CastingService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val notification = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_media_play)
            .setContentTitle(if (tvName.isNullOrBlank()) "Casting" else "Casting to $tvName")
            .setContentIntent(open)
            .setOngoing(true)
            .addAction(android.R.drawable.ic_menu_close_clear_cancel, "Stop casting", stop)
            .build()
        // Refused if Android considers the app to be in the background; casting still works then.
        runCatching {
            ServiceCompat.startForeground(
                this, NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK,
            )
        }
    }

    companion object {
        private const val CHANNEL_ID = "casting"
        private const val NOTIFICATION_ID = 2001
        private const val ACTION_STOP = "com.rcplayer.app.STOP_CASTING"
        private const val LOCK_TIMEOUT_MS = 12L * 60 * 60 * 1000

        // A plain start, made while the app is visible; the service promotes itself.
        fun setRunning(context: Context, running: Boolean) {
            val intent = Intent(context, CastingService::class.java)
            runCatching { if (running) context.startService(intent) else context.stopService(intent) }
        }
    }
}
