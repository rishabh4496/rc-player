package com.rcplayer.app.platform

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageInstaller
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.rcplayer.app.R
import com.rcplayer.app.RcPlayerApplication
import com.rcplayer.app.data.update.PackageInstallGateway
import com.rcplayer.app.data.update.UpdatePreferences
import java.io.File
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private const val PREFERENCES = "rc_update"
private const val KEY_AUTO_CHECK = "auto_check"
private const val KEY_DISMISSED = "dismissed_version"
private const val KEY_INSTALLING = "installing_from_app"
private const val KEY_INSTALLING_AT = "installing_from_app_at_ms"
private const val INSTALL_FLAG_TTL_MS = 15 * 60 * 1000L
private const val KEY_PENDING_INSTALL = "pending_install_version"
private const val CHANNEL = "updates"
private const val NOTIFICATION_ID = 4201

class SharedUpdatePreferences(context: Context) : UpdatePreferences {
    private val preferences = context.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE)

    override var autoCheck: Boolean
        get() = preferences.getBoolean(KEY_AUTO_CHECK, true)
        set(value) = preferences.edit().putBoolean(KEY_AUTO_CHECK, value).apply()

    override var dismissed: String?
        get() = preferences.getString(KEY_DISMISSED, null)
        set(value) = preferences.edit().putString(KEY_DISMISSED, value).apply()

    override var pendingInstall: String?
        get() = preferences.getString(KEY_PENDING_INSTALL, null)
        set(value) = preferences.edit().putString(KEY_PENDING_INSTALL, value).apply()
}

/** The system screen where the user allows this app to install its own updates. */
fun unknownSourcesIntent(context: Context): Intent =
    Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${context.packageName}"))

class ApkInstaller(private val context: Context) : PackageInstallGateway {
    @Volatile private var pendingPrompt: Intent? = null

    override fun canInstall(): Boolean = context.packageManager.canRequestPackageInstalls()

    override suspend fun problemWith(apk: File): String? = withContext(Dispatchers.IO) {
        val manager = context.packageManager
        val candidate = manager.getPackageArchiveInfo(apk.absolutePath, signatureFlag())
            ?: return@withContext "The downloaded file is not a valid app package."
        val installed = manager.getPackageInfo(context.packageName, signatureFlag())
        when {
            candidate.packageName != context.packageName -> "The downloaded package is a different app."
            versionCode(candidate) <= versionCode(installed) -> "The downloaded package is not newer than this one."
            // Some Android versions report no signer for an archive; the installer still enforces it.
            lineage(candidate).isNotEmpty() && !lineage(candidate).containsAll(signers(installed)) ->
                "The downloaded package is signed with a different key, so it was not installed."
            else -> null
        }
    }

    override suspend fun install(apk: File) = withContext(Dispatchers.IO) {
        val installer = context.packageManager.packageInstaller
        // A session left over from an abandoned attempt would pile up otherwise.
        installer.mySessions.forEach { runCatching { installer.abandonSession(it.sessionId) } }
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
            setAppPackageName(context.packageName)
            setSize(apk.length())
            // Once this app has installed itself, later updates need no confirmation.
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
            }
        }
        val id = installer.createSession(params)
        try {
            installer.openSession(id).use { session ->
                session.openWrite("rc-player.apk", 0, apk.length()).use { output ->
                    apk.inputStream().use { it.copyTo(output, 256 * 1024) }
                    session.fsync(output)
                }
                pendingPrompt = null
                context.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE)
                    .edit()
                    .putBoolean(KEY_INSTALLING, true)
                    .putLong(KEY_INSTALLING_AT, System.currentTimeMillis())
                    .commit()
                val status = PendingIntent.getBroadcast(
                    context,
                    id,
                    Intent(context, UpdateInstallReceiver::class.java),
                    PendingIntent.FLAG_UPDATE_CURRENT or
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) PendingIntent.FLAG_MUTABLE else 0,
                )
                session.commit(status.intentSender)
            }
        } catch (error: Exception) {
            runCatching { installer.abandonSession(id) }
            context.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE)
                .edit().remove(KEY_INSTALLING).remove(KEY_INSTALLING_AT).apply()
            throw IOException("Could not start the installation: ${error.message}", error)
        }
    }

    override fun showPendingPrompt(): Boolean {
        val prompt = pendingPrompt ?: return false
        return runCatching { context.startActivity(prompt) }.isSuccess
    }

    fun rememberPrompt(prompt: Intent) {
        pendingPrompt = prompt
    }

    @Suppress("DEPRECATION")
    private fun signatureFlag() =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) PackageManager.GET_SIGNING_CERTIFICATES
        else PackageManager.GET_SIGNATURES

    @Suppress("DEPRECATION")
    private fun versionCode(info: PackageInfo): Long =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) info.longVersionCode else info.versionCode.toLong()

    @Suppress("DEPRECATION")
    private fun signers(info: PackageInfo): Set<String> {
        val signatures = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            info.signingInfo?.apkContentsSigners
        } else {
            info.signatures
        }
        return signatures.orEmpty().map { it.toCharsString() }.toSet()
    }

    /** The signers of [info] and, after a key rotation, the certificates it rotated from. */
    private fun lineage(info: PackageInfo): Set<String> {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            val signing = info.signingInfo
            if (signing != null && !signing.hasMultipleSigners()) {
                return signing.signingCertificateHistory.orEmpty().map { it.toCharsString() }.toSet()
            }
        }
        return signers(info)
    }
}

/** What the system says about an installation this app started. */
class UpdateInstallReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val container = (context.applicationContext as RcPlayerApplication).container
        when (val status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                @Suppress("DEPRECATION")
                val prompt = intent.getParcelableExtra<Intent>(Intent.EXTRA_INTENT) ?: return
                prompt.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                container.apkInstaller.rememberPrompt(prompt)
                runCatching { context.startActivity(prompt) }
            }
            PackageInstaller.STATUS_SUCCESS -> Unit
            else -> {
                context.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE)
                    .edit().remove(KEY_INSTALLING).remove(KEY_INSTALLING_AT).apply()
                val reason = intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE)
                val discardPackage = status == PackageInstaller.STATUS_FAILURE_CONFLICT ||
                    status == PackageInstaller.STATUS_FAILURE_INVALID
                container.updateController.onInstallFailed(
                    message = when (status) {
                        PackageInstaller.STATUS_FAILURE_ABORTED -> null
                        PackageInstaller.STATUS_FAILURE_STORAGE -> "Not enough free space to install the update."
                        PackageInstaller.STATUS_FAILURE_CONFLICT ->
                            "This update cannot replace the installed app. It may be signed with a different key."
                        else -> "Installation failed" + reason?.let { ": $it" }.orEmpty()
                    },
                    discardPackage = discardPackage,
                )
            }
        }
    }
}

/**
 * Runs in the new version after it replaces the old one. It reopens the app when Android allows a
 * background start, and always leaves a notification to tap, because newer Android often refuses.
 */
class AppUpdatedReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_MY_PACKAGE_REPLACED) return
        val preferences = context.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE)
        // An update installed by a computer or a store should not make the app jump to the front.
        val startedAt = preferences.getLong(KEY_INSTALLING_AT, 0L)
        val fresh = startedAt == 0L || (System.currentTimeMillis() - startedAt) in 0L..INSTALL_FLAG_TTL_MS
        if (!preferences.getBoolean(KEY_INSTALLING, false) || !fresh) {
            preferences.edit().remove(KEY_INSTALLING).remove(KEY_INSTALLING_AT).apply()
            return
        }
        preferences.edit().remove(KEY_INSTALLING).remove(KEY_INSTALLING_AT).commit()
        val launch = context.packageManager.getLaunchIntentForPackage(context.packageName)
            ?: context.packageManager.getLeanbackLaunchIntentForPackage(context.packageName)
            ?: return
        launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        notifyUpdated(context, launch)
        runCatching { context.startActivity(launch) }
    }

    private fun notifyUpdated(context: Context, launch: Intent) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) return
        val notifications = NotificationManagerCompat.from(context)
        if (!notifications.areNotificationsEnabled()) return
        notifications.createNotificationChannel(
            NotificationChannel(CHANNEL, "App updates", NotificationManager.IMPORTANCE_HIGH),
        )
        val version = context.packageManager.getPackageInfo(context.packageName, 0).versionName
        val open = PendingIntent.getActivity(
            context, 0, launch, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val notification = NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_pip_play)
            .setContentTitle("RC Player updated to $version")
            .setContentText("Tap to open")
            .setContentIntent(open)
            .setAutoCancel(true)
            .build()
        runCatching { notifications.notify(NOTIFICATION_ID, notification) }
    }
}

fun cancelUpdatedNotification(context: Context) {
    NotificationManagerCompat.from(context).cancel(NOTIFICATION_ID)
}
