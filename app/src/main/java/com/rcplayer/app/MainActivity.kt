package com.rcplayer.app

import android.Manifest
import android.app.PictureInPictureParams
import android.content.BroadcastReceiver
import android.content.ContentResolver
import android.content.Context
import android.content.IntentFilter
import android.media.AudioManager
import android.net.Uri
import android.provider.MediaStore
import android.provider.OpenableColumns
import android.provider.Settings
import android.view.InputDevice
import android.view.MotionEvent
import android.view.inputmethod.InputMethodManager
import android.widget.Toast
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.os.Build
import android.annotation.SuppressLint
import android.os.Bundle
import android.view.View
import android.view.ViewTreeObserver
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
import androidx.compose.runtime.SideEffect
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
import com.rcplayer.app.platform.PlayerOrientationRequest
import com.rcplayer.app.platform.RcShortcutsManager
import com.rcplayer.app.platform.ScreenMode
import com.rcplayer.app.platform.buildPipPlayPauseRemoteAction
import com.rcplayer.app.platform.cancelUpdatedNotification
import com.rcplayer.app.platform.externalVideoSource
import com.rcplayer.app.platform.isM3uPlaylistLink
import com.rcplayer.app.platform.loadM3uPlaylist
import com.rcplayer.app.platform.parsePipPlaybackCommand
import com.rcplayer.app.platform.pipAspectRatio
import com.rcplayer.app.platform.playerOrientationRequest
import com.rcplayer.app.platform.refreshModeFor
import com.rcplayer.app.platform.resolvePipCommandExecution
import com.rcplayer.app.platform.resolvePipPlayOperation
import com.rcplayer.app.platform.shouldPauseOnPictureHidden
import com.rcplayer.app.platform.shouldShowPipPauseAction
import com.rcplayer.app.player.inferSubtitleMimeType
import com.rcplayer.app.player.RcMediaSessionService
import com.rcplayer.app.ui.navigation.RcNavHost
import com.rcplayer.app.ui.player.PlayerKeyHandler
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

    /** Opening a document picker stops this activity, which pauses playback. */
    private var resumeAfterSubtitlePicker = false

    private fun rememberPlaybackForSubtitlePicker() {
        resumeAfterSubtitlePicker = container.playbackEngine.exoPlayer.playWhenReady
    }

    private fun resumeAfterSubtitlePicker() {
        if (!resumeAfterSubtitlePicker) return
        resumeAfterSubtitlePicker = false
        val engine = container.playbackEngine
        // playPause() on a finished video starts it over, so leave one that ended where it is.
        if (!engine.exoPlayer.playWhenReady && engine.exoPlayer.playbackState != Player.STATE_ENDED) {
            engine.playPause()
        }
    }

    private val pickSubtitleLauncher = registerForActivityResult(
        ActivityResultContracts.OpenDocument(),
    ) { uri ->
        resumeAfterSubtitlePicker()
        if (uri != null) {
            runCatching {
                contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            lifecycleScope.launch {
                val mimeType = resolveSubtitleMimeType(uri)
                container.playerViewModel.loadExternalSubtitle(uri.toString(), mimeType)
            }
        }
    }

    private val pickLocalSubtitleFolderLauncher = registerForActivityResult(
        ActivityResultContracts.OpenDocumentTree(),
    ) { uri ->
        resumeAfterSubtitlePicker()
        if (uri != null) {
            lifecycleScope.launch {
                val item = container.playbackEngine.stateFlow.value.currentItem ?: return@launch
                val subtitleUri = container.mediaLibraryRepository.grantLocalSubtitleFolder(uri, item)
                if (subtitleUri != null) {
                    val mimeType = resolveSubtitleMimeType(Uri.parse(subtitleUri))
                    container.playerViewModel.loadExternalSubtitle(subtitleUri, mimeType)
                } else {
                    Toast.makeText(this@MainActivity, "Folder access saved. No matching sidecar was found next to this video.", Toast.LENGTH_LONG).show()
                }
            }
        }
    }

    /** A cloud provider can take seconds to answer, so this stays off the main thread. */
    private suspend fun resolveSubtitleMimeType(uri: Uri): String = withContext(Dispatchers.IO) {
        val displayName = runCatching {
            contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
                ?.use { cursor ->
                    val column = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (column >= 0 && cursor.moveToFirst()) cursor.getString(column) else null
                }
        }.getOrNull()
        val contentMimeType = runCatching { contentResolver.getType(uri) }.getOrNull()
        inferSubtitleMimeType(displayName ?: uri.toString(), contentMimeType)
    }

    private var mediaPermissionDeferred = false

    private val runtimePermissionsLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions(),
    ) { results ->
        val mediaGranted = results[Manifest.permission.READ_MEDIA_VIDEO] == true ||
            results[Manifest.permission.READ_EXTERNAL_STORAGE] == true ||
            hasSelectedVideoAccess()
        if (mediaGranted) {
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
        // A recreated activity, or one reopened from Recents, carries the same intent again.
        if (savedInstanceState == null && intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY == 0) {
            captureShortcutIntent(intent)
            captureViewIntent(intent)
        }
        // A video opened from another app plays first; the library asks for access once the player closes.
        if (savedInstanceState == null) {
            if (intent.data == null) requestMediaReadPermissionIfNeeded() else mediaPermissionDeferred = true
        }
        registerPipControls()

        // The launch screen stays up until the saved theme is read, so the default one never flashes.
        var settingsRead = false
        val root = findViewById<View>(android.R.id.content)
        root.viewTreeObserver.addOnPreDrawListener(object : ViewTreeObserver.OnPreDrawListener {
            override fun onPreDraw(): Boolean {
                if (settingsRead) root.viewTreeObserver.removeOnPreDrawListener(this)
                return settingsRead
            }
        })

        setContent {
            val saved by container.settingsStore.settingsFlow.collectAsStateWithLifecycle(initialValue = null)
            val settings = saved ?: return@setContent
            SideEffect { settingsRead = true }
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
                    updateController = container.updateController,
                    exoPlayer = container.playbackEngine.exoPlayer,
                    onPickLocalFiles = { pickVideosLauncher.launch(arrayOf("video/*")) },
                    onRequestMediaPermission = ::requestMediaReadPermissionIfNeeded,
                    onOpenAppSettings = ::openAppSettings,
                    onOpenLink = { link -> openExternalVideo(Uri.parse(link)) },
                    openPlayerRequest = openPlayerRequest,
                    onPlayerRequestConsumed = { openPlayerRequest = false },
                    onStartPlayback = { container.startPlaybackFromQueue() },
                    onStopPlayback = {
                        container.stopPlayback()
                        requestDeferredMediaPermission()
                    },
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
                        rememberPlaybackForSubtitlePicker()
                        pickSubtitleLauncher.launch(arrayOf("application/x-subrip", "text/vtt", "application/pgs", "application/x-pgs", "text/*", "*/*"))
                    },
                    onPickLocalSubtitleFolder = {
                        rememberPlaybackForSubtitlePicker()
                        pickLocalSubtitleFolderLauncher.launch(null)
                    },
                )
            }
        }
    }

    // Handled here rather than in Compose: in touch mode nothing on the player has focus.
    @SuppressLint("RestrictedApi") // lint false positive on Activity.dispatchKeyEvent
    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (event.action == KeyEvent.ACTION_UP) playerKeys.endHold(event.keyCode)
        return (playerVisibleState && playerKeys.handle(event)) || super.dispatchKeyEvent(event)
    }

    override fun dispatchTouchEvent(event: MotionEvent): Boolean {
        // A finger on the screen ends Tab browsing, so the keys control playback again.
        if (event.actionMasked == MotionEvent.ACTION_DOWN) container.playerViewModel.keyboard.browsing = false
        return super.dispatchTouchEvent(event)
    }

    // A mouse or touchpad behaves as on a desktop player: moving shows the controls, the wheel
    // changes the volume.
    override fun dispatchGenericMotionEvent(event: MotionEvent): Boolean {
        if (playerVisibleState && event.isFromSource(InputDevice.SOURCE_MOUSE)) {
            val keyboard = container.playerViewModel.keyboard
            when (event.actionMasked) {
                MotionEvent.ACTION_HOVER_MOVE -> if (event.eventTime - lastMouseWakeMs > 300) {
                    lastMouseWakeMs = event.eventTime
                    keyboard.wake()
                }
                MotionEvent.ACTION_SCROLL -> if (!keyboard.panelOpen) {
                    val scroll = event.getAxisValue(MotionEvent.AXIS_VSCROLL)
                    if (scroll != 0f) {
                        getSystemService(AudioManager::class.java)?.adjustStreamVolume(
                            AudioManager.STREAM_MUSIC,
                            if (scroll > 0) AudioManager.ADJUST_RAISE else AudioManager.ADJUST_LOWER,
                            AudioManager.FLAG_SHOW_UI,
                        )
                        return true
                    }
                }
            }
        }
        return super.dispatchGenericMotionEvent(event)
    }

    private var lastMouseWakeMs = 0L

    private val playerKeys by lazy {
        PlayerKeyHandler(
            vm = container.playerViewModel,
            audio = getSystemService(AudioManager::class.java),
            isPlaying = ::isPlayingForKeys,
            isTyping = { getSystemService(InputMethodManager::class.java)?.isAcceptingText == true },
            rotate = ::toggleOrientationManually,
            back = { onBackPressedDispatcher.onBackPressed() },
        )
    }

    private fun isPlayingForKeys(): Boolean {
        val cast = container.playerViewModel.castState.value
        if (cast.isCasting) return cast.isPlaying
        val player = container.playbackEngine.exoPlayer
        return shouldShowPipPauseAction(
            playbackState = player.playbackState,
            playWhenReady = player.playWhenReady,
            playbackSuppressionReason = player.playbackSuppressionReason,
            hasError = player.playerError != null,
        )
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        captureShortcutIntent(intent)
        captureViewIntent(intent)
    }

    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        // PiP is entered explicitly via the player PiP action; pressing Home pauses/stops unless
        // Background Audio is enabled so playback never runs unexpectedly in the background.
    }

    @Composable
    private fun PlaybackWindowEffects(playerVisible: Boolean, backgroundAudioEnabled: Boolean) {
        val hdrFlow = remember(container) {
            container.playbackEngine.stateFlow.map { it.hdrUiState }.distinctUntilChanged()
        }
        val playbackActivityFlow = remember(container) {
            container.playbackEngine.stateFlow
                .map { Triple(it.currentItem != null, it.isPlaying, it.isBuffering) }
                .distinctUntilChanged()
        }
        val hdrUiState by hdrFlow.collectAsStateWithLifecycle(initialValue = HdrUiState.sdrFallback())
        val playbackActivity by playbackActivityFlow.collectAsStateWithLifecycle(
            initialValue = Triple(false, false, false),
        )
        val (hasActiveItem, isPlaying, isBuffering) = playbackActivity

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

        LaunchedEffect(hasActiveItem, isPlaying, isBuffering, playerVisible, backgroundAudioEnabled) {
            if (playerVisible && isPlaying) {
                window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            } else {
                window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            }
            updatePipParams()
            // Always show a live Media3 playback notification while active media plays or buffers,
            // and remove it cleanly as soon as playback is stopped or idle.
            if (RcMediaSessionService.shouldRunNotificationService(hasActiveItem, isPlaying, isBuffering)) {
                RcMediaSessionService.ensureRunning(this@MainActivity)
            } else if (!hasActiveItem) {
                RcMediaSessionService.stopNow(this@MainActivity)
            } else if (!backgroundAudioEnabled) {
                RcMediaSessionService.stopIfIdle(this@MainActivity)
            }
        }
    }

    @Composable
    private fun RefreshRateEffect(active: Boolean) {
        val fpsFlow = remember(container) {
            // At 2x a 30 fps video puts 60 frames a second on screen.
            container.playbackEngine.stateFlow.map { it.mediaStats.frameRate * it.speed }.distinctUntilChanged()
        }
        val fps by fpsFlow.collectAsStateWithLifecycle(initialValue = 0f)
        val displayId = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) display?.displayId else null
        LaunchedEffect(active, fps, displayId) {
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
        cancelUpdatedNotification(this)
        // Also finishes an install that was waiting for the "allow installing" switch.
        container.updateController.onForeground()
        container.playbackEngine.setHostVisible(true)
        container.playbackEngine.setBackgrounded(false)
    }

    override fun onStop() {
        super.onStop()
        // The key that was running through the video may never report its release now.
        container.playerViewModel.stopHoldSeek()
        if (!isChangingConfigurations) container.playbackEngine.setHostVisible(false)
        // A floating window on a lit screen is still being watched. Behind a dark screen it is not.
        val screenOn = getSystemService(PowerManager::class.java).isInteractive
        // A recreated activity (theme, density or window change) is still on screen.
        if (!isChangingConfigurations && (!isInPictureInPictureMode || !screenOn)) onPictureHidden()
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
        val state = engine.stateFlow.value
        // While casting, the service carries the TV's lock-screen and notification controls.
        val cast = container.playerViewModel.castState.value
        if (cast.isCasting || cast.isConnecting) {
            if (engine.exoPlayer.playWhenReady) engine.pause()
            RcMediaSessionService.ensureRunning(this)
            return
        }
        if (backgroundAudioAllowed && state.currentItem != null) {
            engine.setBackgrounded(true)
            if (state.isPlaying || engine.exoPlayer.playWhenReady) {
                RcMediaSessionService.ensureRunning(this)
            }
        } else if (shouldPauseOnPictureHidden(
                backgroundAudioEnabled = false,
                isPlaying = state.isPlaying,
                playWhenReady = engine.exoPlayer.playWhenReady,
            )
        ) {
            engine.pause()
            RcMediaSessionService.stopNow(this)
        } else if (!state.isPlaying) {
            RcMediaSessionService.stopNow(this)
        }
    }

    private fun captureShortcutIntent(intent: Intent?) {
        if (intent?.getBooleanExtra(RcMediaSessionService.EXTRA_OPEN_PLAYER, false) == true &&
            container.playbackEngine.stateFlow.value.currentItem != null
        ) {
            openPlayerRequest = true
        }
        val target = intent?.getStringExtra(RcShortcutsManager.EXTRA_NAV_TARGET) ?: return
        shortcutTargetState = target
        shortcutHostIdState = intent.getStringExtra(RcShortcutsManager.EXTRA_HOST_ID)
    }

    /** Asks for media access that was put off so a video opened from another app could play first. */
    private fun requestDeferredMediaPermission() {
        if (!mediaPermissionDeferred) return
        mediaPermissionDeferred = false
        requestMediaReadPermissionIfNeeded()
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
                // A malformed file link from another app has no canonical path; that must not crash.
                val path = uri.path?.let {
                    if (uri.scheme.equals(ContentResolver.SCHEME_FILE, ignoreCase = true)) {
                        runCatching { File(it).canonicalPath }.getOrNull()
                    } else it
                }
                val privateRoots = buildList {
                    add(dataDir.canonicalPath)
                    add(createDeviceProtectedStorageContext().dataDir.canonicalPath)
                    add("/data/data/$packageName")
                }.distinct()
                externalVideoSource(uri.scheme, path, privateRoots)?.let { source ->
                    // Gallery entries stay readable; other grants end unless they can be persisted.
                    val remember = !uri.scheme.equals(ContentResolver.SCHEME_CONTENT, ignoreCase = true) ||
                        uri.authority == MediaStore.AUTHORITY || runCatching {
                        contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    }.isSuccess
                    Triple(source, displayName(uri), remember)
                }
            }
            if (requestId != latestExternalOpenRequest) return@launch
            if (video == null) {
                Toast.makeText(this@MainActivity, "RC Player can't open this video.", Toast.LENGTH_LONG).show()
                requestDeferredMediaPermission()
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
                is M3uLoadResult.Failed -> {
                    Toast.makeText(this@MainActivity, result.message, Toast.LENGTH_LONG).show()
                    requestDeferredMediaPermission()
                }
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
        val name = if (uri.scheme.equals(ContentResolver.SCHEME_CONTENT, ignoreCase = true)) {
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
        // While casting, play and pause happen on the TV and the local player never reports them.
        lifecycleScope.launch {
            container.playerViewModel.castState
                .map { it.isCasting to it.isPlaying }
                .distinctUntilChanged()
                .collect { updatePipParams() }
        }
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
        val vm = container.playerViewModel
        val isCasting = vm.castState.value.isCasting
        if (isCasting) {
            val castPlaying = vm.castState.value.isPlaying
            when (command) {
                PipPlaybackCommand.PAUSE -> if (castPlaying) vm.toggleCastPlayback()
                PipPlaybackCommand.PLAY -> if (!castPlaying) vm.toggleCastPlayback()
            }
            updatePipParams()
            return
        }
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
        val cast = container.playerViewModel.castState.value
        val player = container.playbackEngine.exoPlayer
        val stats = container.playbackEngine.stateFlow.value.mediaStats
        val showPause = if (cast.isCasting) {
            cast.isPlaying
        } else {
            shouldShowPipPauseAction(
                playbackState = player.playbackState,
                playWhenReady = player.playWhenReady,
                playbackSuppressionReason = player.playbackSuppressionReason,
                hasError = player.playerError != null,
            )
        }
        return PipParamsState(
            showPause = showPause,
            autoEnter = false,
            width = stats.outputWidth.takeIf { it > 0 } ?: stats.width,
            height = stats.outputHeight.takeIf { it > 0 } ?: stats.height,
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
        requestedOrientation = when (playerOrientationRequest(preference, playerVisible)) {
            PlayerOrientationRequest.PORTRAIT -> ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
            PlayerOrientationRequest.LANDSCAPE_SENSOR -> ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
            PlayerOrientationRequest.UNSPECIFIED -> ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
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

    private fun hasSelectedVideoAccess(): Boolean =
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED) ==
            PackageManager.PERMISSION_GRANTED

    // Opens this app's page in system settings, where a refused media permission can be turned back on.
    private fun openAppSettings() {
        startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", packageName, null)))
    }

    private fun requestMediaReadPermissionIfNeeded() {
        val needed = buildList {
            val mediaPermission = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                Manifest.permission.READ_MEDIA_VIDEO
            } else {
                Manifest.permission.READ_EXTERNAL_STORAGE
            }
            if (ContextCompat.checkSelfPermission(this@MainActivity, mediaPermission) != PackageManager.PERMISSION_GRANTED &&
                !hasSelectedVideoAccess()
            ) {
                add(mediaPermission)
                // Lets Android 14 remember "selected videos only" instead of asking on every start.
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                    add(Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED)
                }
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                ContextCompat.checkSelfPermission(this@MainActivity, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
            ) {
                add(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
        if (needed.isNotEmpty()) {
            runtimePermissionsLauncher.launch(needed.toTypedArray())
        }
    }
}
