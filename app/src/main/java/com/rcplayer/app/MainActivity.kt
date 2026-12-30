package com.rcplayer.app

import android.Manifest
import android.app.PictureInPictureParams
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.os.Build
import android.os.Bundle
import android.util.Rational
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.rcplayer.app.core.model.HdrFormat
import com.rcplayer.app.core.model.OrientationPreference
import com.rcplayer.app.core.model.PlayerSettings
import com.rcplayer.app.platform.RcShortcutsManager
import com.rcplayer.app.ui.navigation.RcNavHost
import com.rcplayer.app.ui.theme.RcPlayerTheme

class MainActivity : ComponentActivity() {
    private val container get() = (application as RcPlayerApplication).container

    private var playerVisibleState by mutableStateOf(false)
    private var backgroundAudioAllowed = false
    private var shortcutTargetState by mutableStateOf<String?>(null)
    private var shortcutHostIdState by mutableStateOf<String?>(null)

    private val pickVideosLauncher = registerForActivityResult(
        ActivityResultContracts.OpenMultipleDocuments(),
    ) { uris ->
        if (uris.isNotEmpty()) {
            container.libraryViewModel.onPickLocalUris(uris)
        }
    }

    private val pickSubtitleLauncher = registerForActivityResult(
        ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri != null) {
            runCatching {
                contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            container.playerViewModel.loadExternalSubtitle(uri.toString())
        }
    }

    private val videoPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted ->
        if (granted) {
            container.libraryViewModel.refresh()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
        )
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            window.attributes = window.attributes.apply {
                layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            }
        }
        captureShortcutIntent(intent)
        requestMediaReadPermissionIfNeeded()

        setContent {
            val settings by container.settingsStore.settingsFlow.collectAsStateWithLifecycle(
                initialValue = PlayerSettings(),
            )
            val playbackState by container.playbackEngine.stateFlow.collectAsStateWithLifecycle()
            val playerVisible = playerVisibleState
            backgroundAudioAllowed = settings.backgroundAudioEnabled

            LaunchedEffect(settings.orientationPreference, playerVisible) {
                applyOrientationPreference(settings.orientationPreference, playerVisible)
            }

            LaunchedEffect(playbackState.hdrUiState, playerVisible) {
                val hdrActive = playerVisible &&
                    playbackState.hdrUiState.deviceSupportsHdr &&
                    playbackState.hdrUiState.activeFormat != HdrFormat.SDR
                window.colorMode = if (hdrActive) {
                    ActivityInfo.COLOR_MODE_HDR
                } else {
                    ActivityInfo.COLOR_MODE_DEFAULT
                }
            }

            LaunchedEffect(playbackState.isPlaying, playerVisible) {
                if (playerVisible && playbackState.isPlaying) {
                    window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                } else {
                    window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                }
                updateAutoPipParams(playerVisible && playbackState.isPlaying)
            }

            RcPlayerTheme(themeId = settings.themeId, uiStyle = settings.uiStyle) {
                RcNavHost(
                    libraryViewModel = container.libraryViewModel,
                    networkHubViewModel = container.networkHubViewModel,
                    playerViewModel = container.playerViewModel,
                    pictureLabViewModel = container.pictureLabViewModel,
                    exoPlayer = container.playbackEngine.exoPlayer,
                    onPickLocalFiles = { pickVideosLauncher.launch(arrayOf("video/*")) },
                    onStartPlayback = { container.startPlaybackFromQueue() },
                    onRequestToggleOrientation = { toggleOrientationManually() },
                    onPlayerVisibilityChanged = { visible -> playerVisibleState = visible },
                    initialShortcutTarget = shortcutTargetState,
                    initialShortcutHostId = shortcutHostIdState,
                    onShortcutConsumed = {
                        shortcutTargetState = null
                        shortcutHostIdState = null
                    },
                    onEnterPip = { enterPipMode() },
                    onPickExternalSubtitle = {
                        pickSubtitleLauncher.launch(arrayOf("application/x-subrip", "text/vtt", "text/*", "*/*"))
                    },
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        captureShortcutIntent(intent)
    }

    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S &&
            playerVisibleState &&
            container.playbackEngine.stateFlow.value.isPlaying
        ) {
            enterPipMode()
        }
    }

    override fun onStop() {
        super.onStop()
        if (!isInPictureInPictureMode &&
            !backgroundAudioAllowed &&
            container.playbackEngine.stateFlow.value.isPlaying
        ) {
            container.playbackEngine.playPause()
        }
    }

    private fun captureShortcutIntent(intent: Intent?) {
        val target = intent?.getStringExtra(RcShortcutsManager.EXTRA_NAV_TARGET) ?: return
        shortcutTargetState = target
        shortcutHostIdState = intent.getStringExtra(RcShortcutsManager.EXTRA_HOST_ID)
    }

    private fun buildPipParams(autoEnter: Boolean): PictureInPictureParams {
        val stats = container.playbackEngine.stateFlow.value.mediaStats
        val ratio = if (stats.width > 0 && stats.height > 0) {
            val raw = stats.width.toFloat() / stats.height.toFloat()
            // Android PiP rejects aspect ratios outside [1/2.39, 2.39/1].
            when {
                raw < 0.45f -> Rational(9, 20)
                raw > 2.35f -> Rational(21, 9)
                else -> Rational(stats.width, stats.height)
            }
        } else {
            Rational(16, 9)
        }
        val builder = PictureInPictureParams.Builder().setAspectRatio(ratio)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            builder.setAutoEnterEnabled(autoEnter)
            builder.setSeamlessResizeEnabled(true)
        }
        return builder.build()
    }

    private fun updateAutoPipParams(autoEnter: Boolean) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
            packageManager.hasSystemFeature(PackageManager.FEATURE_PICTURE_IN_PICTURE)
        ) {
            runCatching { setPictureInPictureParams(buildPipParams(autoEnter)) }
        }
    }

    private fun enterPipMode() {
        if (packageManager.hasSystemFeature(PackageManager.FEATURE_PICTURE_IN_PICTURE)) {
            runCatching { enterPictureInPictureMode(buildPipParams(autoEnter = true)) }
        }
    }

    private fun applyOrientationPreference(preference: OrientationPreference, playerVisible: Boolean) {
        requestedOrientation = when (preference) {
            OrientationPreference.PORTRAIT -> ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
            OrientationPreference.LANDSCAPE ->
                if (playerVisible) ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
                else ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
            OrientationPreference.AUTO -> ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        }
    }

    private fun toggleOrientationManually() {
        val isLandscape = resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
        requestedOrientation = if (isLandscape) {
            ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
        } else {
            ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        }
    }

    private fun requestMediaReadPermissionIfNeeded() {
        val permission = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            Manifest.permission.READ_MEDIA_VIDEO
        } else {
            Manifest.permission.READ_EXTERNAL_STORAGE
        }
        val granted = ContextCompat.checkSelfPermission(this, permission) == PackageManager.PERMISSION_GRANTED
        if (!granted) {
            videoPermissionLauncher.launch(permission)
        }
    }
}
