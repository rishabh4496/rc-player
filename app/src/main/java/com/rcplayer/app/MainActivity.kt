package com.rcplayer.app

import android.Manifest
import android.app.PictureInPictureParams
import android.content.BroadcastReceiver
import android.content.ContentResolver
import android.content.Context
import android.content.IntentFilter
import android.net.Uri
import android.provider.MediaStore
import android.provider.OpenableColumns
import android.widget.Toast
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.os.Build
import android.annotation.SuppressLint
import android.os.Bundle
import android.os.PowerManager
import android.view.Display
import android.util.Rational
import android.view.KeyEvent
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import androidx.media3.common.Player
import com.rcplayer.app.core.model.HdrFormat
import com.rcplayer.app.core.model.HdrUiState
import com.rcplayer.app.core.model.OrientationPreference
import com.rcplayer.app.core.model.PlayerSettings
import com.rcplayer.app.platform.ACTION_PIP_PLAY_PAUSE
import com.rcplayer.app.platform.EXTRA_PIP_CONTROL_ACTION
import com.rcplayer.app.platform.M3uLoadResult
import com.rcplayer.app.platform.PipParamsState
import com.rcplayer.app.platform.PipPlayOperation
import com.rcplayer.app.platform.PipPlaybackCommand
import com.rcplayer.app.platform.PipVisibilityContext
import com.rcplayer.app.platform.RcShortcutsManager
import com.rcplayer.app.platform.ScreenMode
import com.rcplayer.app.platform.buildPipPlayPauseRemoteAction
import com.rcplayer.app.platform.externalVideoSource
import com.rcplayer.app.platform.isM3uPlaylistLink
import com.rcplayer.app.platform.loadM3uPlaylist
import com.rcplayer.app.platform.parsePipPlaybackCommand
import com.rcplayer.app.platform.pipAspectRatio
import com.rcplayer.app.platform.refreshModeFor
import com.rcplayer.app.platform.resolvePipCommandExecution
import com.rcplayer.app.platform.resolvePipPlayOperation
import com.rcplayer.app.platform.shouldPauseOnPictureHidden
import com.rcplayer.app.platform.shouldShowPipPauseAction
import com.rcplayer.app.player.RcMediaSessionService
import com.rcplayer.app.ui.navigation.RcNavHost
import com.rcplayer.app.ui.theme.RcPlayerTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

class MainActivity : ComponentActivity() {
    private val container get() = (application as RcPlayerApplication).container
    private val supportsPictureInPicture: Boolean
        get() = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
            packageManager.hasSystemFeature(PackageManager.FEATURE_PICTURE_IN_PICTURE)

    private var playerVisibleState by mutableStateOf(false)
    private var backgroundAudioAllowed = false
    private var pipControlsRegistered = false
    private var lastPipParamsState: PipParamsState? = null
    private var shortcutTargetState by mutableStateOf<String?>(null)
    private var shortcutHostIdState by mutableStateOf<String?>(null)
    private var openPlayerRequest by mutableStateOf(false)
    private var latestExternalOpenRequest = 0L

    private val pipActionReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent?) {
            handlePipActionIntent(intent)
        }
    }

    private val pipPlayerListener = object : Player.Listener {
        override fun onEvents(player: Player, events: Player.Events) {
            if (events.containsAny(
                    Player.EVENT_PLAYBACK_STATE_CHANGED,
                    Player.EVENT_PLAY_WHEN_READY_CHANGED,
                    Player.EVENT_IS_PLAYING_CHANGED,
                    Player.EVENT_PLAYBACK_SUPPRESSION_REASON_CHANGED,
                    Player.EVENT_PLAYER_ERROR,
                    Player.EVENT_VIDEO_SIZE_CHANGED,
                )
            ) {
                updatePipParams()
            }
        }
    }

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
        // A recreated activity, or one reopened from Recents, carries the same intent again.
        if (savedInstanceState == null && intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY == 0) {
            captureViewIntent(intent)
        }
        requestMediaReadPermissionIfNeeded()
        registerPipControls()

        setContent {
            val settings by container.settingsStore.settingsFlow.collectAsStateWithLifecycle(
                initialValue = PlayerSettings(),
            )
            val playerVisible = playerVisibleState
            backgroundAudioAllowed = settings.backgroundAudioEnabled

            LaunchedEffect(settings.orientationPreference, playerVisible) {
                applyOrientationPreference(settings.orientationPreference, playerVisible)
            }

            PlaybackWindowEffects(
                playerVisible = playerVisible,
                backgroundAudioEnabled = settings.backgroundAudioEnabled,
            )
            RefreshRateEffect(active = playerVisible && settings.matchRefreshRate)

            RcPlayerTheme(themeId = settings.themeId, uiStyle = settings.uiStyle) {
                RcNavHost(
                    libraryViewModel = container.libraryViewModel,
                    networkHubViewModel = container.networkHubViewModel,
                    playerViewModel = container.playerViewModel,
                    pictureLabViewModel = container.pictureLabViewModel,
                    tmdbLibraryService = container.tmdbLibraryService,
                    exoPlayer = container.playbackEngine.exoPlayer,
                    onPickLocalFiles = { pickVideosLauncher.launch(arrayOf("video/*")) },
                    onOpenLink = { link -> openExternalVideo(Uri.parse(link)) },
                    openPlayerRequest = openPlayerRequest,
                    onPlayerRequestConsumed = { openPlayerRequest = false },
                    onStartPlayback = { container.startPlaybackFromQueue() },
                    onRequestToggleOrientation = { toggleOrientationManually() },
                    onPlayerVisibilityChanged = { visible -> playerVisibleState = visible },
                    initialShortcutTarget = shortcutTargetState,
                    initialShortcutHostId = shortcutHostIdState,
                    onShortcutConsumed = {
                        shortcutTargetState = null
                        shortcutHostIdState = null
                    },
                    onEnterPip = if (supportsPictureInPicture) ::enterPipMode else null,
                    onPickExternalSubtitle = {
                        pickSubtitleLauncher.launch(arrayOf("application/x-subrip", "text/vtt", "text/*", "*/*"))
                    },
                )
            }
        }
    }

    // Handled here rather than in Compose: in touch mode nothing on the player has focus.
    @SuppressLint("RestrictedApi") // lint false positive on Activity.dispatchKeyEvent
    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (!playerVisibleState) return super.dispatchKeyEvent(event)
        val engine = container.playbackEngine
        val playing = engine.stateFlow.value.isPlaying
        val action: () -> Unit = when (event.keyCode) {
            KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, KeyEvent.KEYCODE_HEADSETHOOK -> engine::playPause
            KeyEvent.KEYCODE_MEDIA_PLAY -> { { if (!playing) engine.playPause() } }
            KeyEvent.KEYCODE_MEDIA_PAUSE -> { { if (playing) engine.playPause() } }
            KeyEvent.KEYCODE_MEDIA_REWIND -> { { engine.seekBy(-10_000) } }
            KeyEvent.KEYCODE_MEDIA_FAST_FORWARD -> { { engine.seekBy(10_000) } }
            KeyEvent.KEYCODE_MEDIA_PREVIOUS -> { { engine.previous() } }
            KeyEvent.KEYCODE_MEDIA_NEXT -> { { engine.next() } }
            else -> return super.dispatchKeyEvent(event)
        }
        if (event.action == KeyEvent.ACTION_UP) action()
        return true
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        captureShortcutIntent(intent)
        captureViewIntent(intent)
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

    @Composable
    private fun PlaybackWindowEffects(playerVisible: Boolean, backgroundAudioEnabled: Boolean) {
        val hdrFlow = remember(container) {
            container.playbackEngine.stateFlow.map { it.hdrUiState }.distinctUntilChanged()
        }
        val playingFlow = remember(container) {
            container.playbackEngine.stateFlow.map { it.isPlaying }.distinctUntilChanged()
        }
        val hdrUiState by hdrFlow.collectAsStateWithLifecycle(initialValue = HdrUiState.sdrFallback())
        val isPlaying by playingFlow.collectAsStateWithLifecycle(initialValue = false)

        LaunchedEffect(hdrUiState, playerVisible) {
            val hdrActive = playerVisible &&
                hdrUiState.deviceSupportsHdr &&
                hdrUiState.activeFormat != HdrFormat.SDR
            window.colorMode = if (hdrActive) {
                ActivityInfo.COLOR_MODE_HDR
            } else {
                ActivityInfo.COLOR_MODE_DEFAULT
            }
            if (Build.VERSION.SDK_INT >= 35) {
                val displayMaxNits = runCatching { display?.hdrCapabilities?.desiredMaxLuminance }.getOrNull()
                val headroom = if (hdrActive && displayMaxNits != null && displayMaxNits.isFinite()) {
                    (displayMaxNits / 203f).coerceAtLeast(1f)
                } else {
                    1f
                }
                runCatching { window.setDesiredHdrHeadroom(headroom) }
            }
        }

        LaunchedEffect(isPlaying, playerVisible, backgroundAudioEnabled) {
            if (playerVisible && isPlaying) {
                window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            } else {
                window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            }
            updatePipParams()
            // Start foreground MediaSessionService while app is visible (API 31+ forbids background FGS starts).
            if (isPlaying && backgroundAudioEnabled) {
                RcMediaSessionService.ensureRunning(this@MainActivity)
            } else if (!isPlaying) {
                RcMediaSessionService.stopIfIdle(this@MainActivity)
            }
        }
    }

    @Composable
    private fun RefreshRateEffect(active: Boolean) {
        val fpsFlow = remember(container) {
            container.playbackEngine.stateFlow.map { it.mediaStats.frameRate }.distinctUntilChanged()
        }
        val fps by fpsFlow.collectAsStateWithLifecycle(initialValue = 0f)
        LaunchedEffect(active, fps) {
            val modeId = if (active) preferredModeId(fps) else 0
            if (window.attributes.preferredDisplayModeId != modeId) {
                window.attributes = window.attributes.apply { preferredDisplayModeId = modeId }
            }
        }
    }

    private fun preferredModeId(fps: Float): Int {
        @Suppress("DEPRECATION")
        val screen = (if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) display else windowManager.defaultDisplay)
            ?: return 0
        fun Display.Mode.toScreenMode() = ScreenMode(modeId, physicalWidth, physicalHeight, refreshRate)
        return refreshModeFor(screen.supportedModes.map { it.toScreenMode() }, screen.mode.toScreenMode(), fps) ?: 0
    }

    override fun onStart() {
        super.onStart()
        container.playbackEngine.setBackgrounded(false)
    }

    override fun onStop() {
        super.onStop()
        // A floating window on a lit screen is still being watched. Behind a dark screen it is not.
        val screenOn = getSystemService(PowerManager::class.java).isInteractive
        if (!isInPictureInPictureMode || !screenOn) onPictureHidden()
    }

    override fun onDestroy() {
        unregisterPipControls()
        super.onDestroy()
    }

    override fun onPictureInPictureModeChanged(isInPictureInPictureMode: Boolean, newConfig: Configuration) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig)
        // Closing the floating window stops the activity while it still reports picture-in-picture,
        // then reports the change. Expanding it back to full screen leaves the activity started.
        if (!isInPictureInPictureMode && lifecycle.currentState == Lifecycle.State.CREATED) {
            onPictureHidden()
        } else {
            updatePipParams(force = true)
        }
    }

    private fun onPictureHidden() {
        val engine = container.playbackEngine
        if (backgroundAudioAllowed) {
            engine.setBackgrounded(true)
        } else if (shouldPauseOnPictureHidden(
                backgroundAudioEnabled = false,
                isPlaying = engine.stateFlow.value.isPlaying,
                playWhenReady = engine.exoPlayer.playWhenReady,
            )
        ) {
            engine.pause()
            RcMediaSessionService.stopIfIdle(this)
        }
    }

    private fun captureShortcutIntent(intent: Intent?) {
        val target = intent?.getStringExtra(RcShortcutsManager.EXTRA_NAV_TARGET) ?: return
        shortcutTargetState = target
        shortcutHostIdState = intent.getStringExtra(RcShortcutsManager.EXTRA_HOST_ID)
    }

    private fun captureViewIntent(intent: Intent) {
        if (intent.action == Intent.ACTION_VIEW) intent.data?.let(::openExternalVideo)
    }

    private fun openExternalVideo(uri: Uri) {
        val requestId = ++latestExternalOpenRequest
        val webLink = uri.scheme.equals("http", ignoreCase = true) || uri.scheme.equals("https", ignoreCase = true)
        if (webLink && isM3uPlaylistLink(uri.toString())) {
            openExternalPlaylist(uri.toString(), requestId)
            return
        }
        lifecycleScope.launch {
            val video = withContext(Dispatchers.IO) {
                // A playlist file from another app would play as one broken video, so refuse it here.
                if (displayName(uri).endsWith(".m3u", ignoreCase = true)) return@withContext null
                val path = uri.path?.let {
                    if (uri.scheme == ContentResolver.SCHEME_FILE) File(it).canonicalPath else it
                }
                val privateRoots = listOf(dataDir, createDeviceProtectedStorageContext().dataDir)
                    .map { it.canonicalPath }
                externalVideoSource(uri.scheme, path, privateRoots)?.let { source ->
                    // Gallery entries stay readable; other grants end unless they can be persisted.
                    val remember = uri.scheme != ContentResolver.SCHEME_CONTENT ||
                        uri.authority == MediaStore.AUTHORITY || runCatching {
                        contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    }.isSuccess
                    Triple(source, displayName(uri), remember)
                }
            }
            if (requestId != latestExternalOpenRequest) return@launch
            if (video == null) {
                Toast.makeText(this@MainActivity, "RC Player can't open this video.", Toast.LENGTH_LONG).show()
                return@launch
            }
            val (source, title, remember) = video
            container.queueExternalVideo(uri.toString(), title, source, remember)
            openPlayerRequest = true
        }
    }

    /** Downloads a pasted .m3u link and queues its supported entries in file order. */
    private fun openExternalPlaylist(link: String, requestId: Long) {
        lifecycleScope.launch {
            val result = withContext(Dispatchers.IO) { loadM3uPlaylist(link) }
            if (requestId != latestExternalOpenRequest) return@launch
            when (result) {
                is M3uLoadResult.Failed -> Toast.makeText(this@MainActivity, result.message, Toast.LENGTH_LONG).show()
                is M3uLoadResult.Loaded -> {
                    if (result.skipped > 0) {
                        Toast.makeText(
                            this@MainActivity,
                            "Skipped ${result.skipped} playlist entries RC Player can't open.",
                            Toast.LENGTH_LONG,
                        ).show()
                    }
                    container.queueExternalPlaylist(result.items)
                    openPlayerRequest = true
                }
            }
        }
    }

    private fun displayName(uri: Uri): String {
        val name = if (uri.scheme == ContentResolver.SCHEME_CONTENT) {
            runCatching {
                contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
                    if (it.moveToFirst()) it.getString(0) else null
                }
            }.getOrNull()
        } else {
            null
        }
        return name ?: uri.lastPathSegment ?: "Video"
    }

    private fun registerPipControls() {
        if (!supportsPictureInPicture || pipControlsRegistered) return
        ContextCompat.registerReceiver(
            this,
            pipActionReceiver,
            IntentFilter(ACTION_PIP_PLAY_PAUSE),
            ContextCompat.RECEIVER_NOT_EXPORTED,
        )
        container.playbackEngine.exoPlayer.addListener(pipPlayerListener)
        pipControlsRegistered = true
        updatePipParams(force = true)
    }

    private fun unregisterPipControls() {
        if (!pipControlsRegistered) return
        pipControlsRegistered = false
        runCatching { unregisterReceiver(pipActionReceiver) }
        container.playbackEngine.exoPlayer.removeListener(pipPlayerListener)
    }

    private fun handlePipActionIntent(intent: Intent?) {
        val rawCommand = parsePipPlaybackCommand(
            action = intent?.action,
            controlExtra = intent?.getIntExtra(EXTRA_PIP_CONTROL_ACTION, 0) ?: 0,
        )
        val screenOn = getSystemService(PowerManager::class.java)?.isInteractive == true
        val visibility = PipVisibilityContext(
            isInPictureInPictureMode = isInPictureInPictureMode,
            isActivityStarted = lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED),
            isPlayerVisible = playerVisibleState,
            isScreenInteractive = screenOn,
        )
        val command = resolvePipCommandExecution(
            command = rawCommand,
            visibility = visibility,
            isActivityFinishingOrDestroyed = isFinishing || isDestroyed,
        ) ?: return
        val engine = container.playbackEngine
        when (command) {
            PipPlaybackCommand.PAUSE -> {
                engine.pause()
                if (!backgroundAudioAllowed) {
                    RcMediaSessionService.stopIfIdle(this)
                }
            }
            PipPlaybackCommand.PLAY -> {
                val player = engine.exoPlayer
                when (
                    resolvePipPlayOperation(
                        playbackState = player.playbackState,
                        playWhenReady = player.playWhenReady,
                        playbackSuppressionReason = player.playbackSuppressionReason,
                        hasError = player.playerError != null,
                        hasQueue = player.mediaItemCount > 0,
                    )
                ) {
                    PipPlayOperation.RETRY -> engine.retryCurrent()
                    PipPlayOperation.REPLAY -> engine.selectQueueIndex(player.currentMediaItemIndex)
                    PipPlayOperation.RESUME_SUPPRESSED -> player.play()
                    PipPlayOperation.PLAY -> engine.playPause()
                    PipPlayOperation.NONE -> Unit
                }
            }
        }
        updatePipParams()
    }

    private fun currentPipParamsState(): PipParamsState {
        val player = container.playbackEngine.exoPlayer
        val stats = container.playbackEngine.stateFlow.value.mediaStats
        val showPause = shouldShowPipPauseAction(
            playbackState = player.playbackState,
            playWhenReady = player.playWhenReady,
            playbackSuppressionReason = player.playbackSuppressionReason,
            hasError = player.playerError != null,
        )
        return PipParamsState(
            showPause = showPause,
            autoEnter = playerVisibleState && showPause,
            width = stats.width,
            height = stats.height,
        )
    }

    private fun buildPipParams(paramsState: PipParamsState): PictureInPictureParams {
        val ratio = pipAspectRatio(paramsState.width, paramsState.height)
        val builder = PictureInPictureParams.Builder()
            .setAspectRatio(Rational(ratio.numerator, ratio.denominator))
            .setActions(listOf(buildPipPlayPauseRemoteAction(this, paramsState.showPause)))
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            builder.setAutoEnterEnabled(paramsState.autoEnter)
            builder.setSeamlessResizeEnabled(true)
        }
        return builder.build()
    }

    private fun updatePipParams(force: Boolean = false) {
        if (!supportsPictureInPicture) return
        val next = currentPipParamsState()
        if (!force && next == lastPipParamsState) return
        runCatching { setPictureInPictureParams(buildPipParams(next)) }
            .onSuccess { lastPipParamsState = next }
    }

    private fun enterPipMode() {
        if (!supportsPictureInPicture) return
        val next = currentPipParamsState()
        runCatching { enterPictureInPictureMode(buildPipParams(next)) }
            .onSuccess { lastPipParamsState = next }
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
