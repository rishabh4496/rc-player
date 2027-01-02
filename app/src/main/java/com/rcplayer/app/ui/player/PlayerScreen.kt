package com.rcplayer.app.ui.player

import com.rcplayer.app.core.model.RepeatMode
import com.rcplayer.app.ui.components.RcRevealScrim
import androidx.compose.animation.core.spring
import androidx.compose.animation.togetherWith
import androidx.compose.animation.AnimatedContent
import com.rcplayer.app.ui.components.rcFocusableRing
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.Key
import androidx.compose.foundation.layout.sizeIn
import com.rcplayer.app.core.model.ResizeMode
import androidx.core.util.Consumer
import androidx.core.app.PictureInPictureModeChangedInfo
import androidx.compose.ui.platform.LocalContext
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.DisposableEffect
import androidx.activity.ComponentActivity
import android.content.ContextWrapper
import android.content.Context
import com.rcplayer.app.ui.components.poster.PosterVideoThumbnail
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.WindowInsets
import com.rcplayer.app.ui.adaptive.DeviceFormFactor
import androidx.compose.ui.graphics.Shape
import androidx.compose.foundation.shape.CutCornerShape
import androidx.compose.foundation.shape.CircleShape
import com.rcplayer.app.core.contracts.RcPalette
import com.rcplayer.app.core.contracts.RcSurfaceKind
import com.rcplayer.app.ui.components.rcSoftShadow
import com.rcplayer.app.ui.components.chromeSp
import com.rcplayer.app.ui.components.rcSurface
import com.rcplayer.app.ui.components.rcOverlaySurface
import com.rcplayer.app.ui.components.rcBackdrop
import android.content.res.Configuration
import android.graphics.Color as PlatformColor
import android.graphics.BitmapFactory
import android.util.TypedValue
import android.view.KeyEvent as AndroidKeyEvent
import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivity
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterExitState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.*
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.rounded.*
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.material3.*
import com.rcplayer.app.ui.components.RcButton as Button
import com.rcplayer.app.ui.components.RcOutlinedButton as OutlinedButton
import com.rcplayer.app.ui.components.RcTextButton as TextButton
import com.rcplayer.app.ui.components.RcSwitch as Switch
import com.rcplayer.app.ui.components.RcSlider as Slider
import com.rcplayer.app.ui.components.RcFilterChip as FilterChip
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.BiasAlignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.composed
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import android.view.ViewTreeObserver
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.CaptionStyleCompat
import androidx.media3.ui.PlayerView
import com.rcplayer.app.core.contracts.RcTheme
import com.rcplayer.app.core.model.*
import com.rcplayer.app.ui.adaptive.rememberDeviceLayoutProfile
import com.rcplayer.app.ui.components.cinema.CinemaSeekBar
import com.rcplayer.app.ui.components.toolbar.FloatingPlayerToolbar
import com.rcplayer.app.ui.components.toolbar.PlayerTool
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.ui.platform.LocalViewConfiguration
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterIsInstance
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.StateFlow
import androidx.compose.ui.layout.layout
import androidx.compose.ui.draw.drawBehind
import kotlinx.coroutines.withContext
import java.util.Locale
import kotlin.math.roundToInt

internal enum class Picker(val title: String) {
    SPEED("Playback speed"), SUBS("Subtitles"), AUDIO("Audio"), DECODER("Decoder mode"), HDR("HDR output"),
    PICTURE("Picture enhancements"), AI("AI Enhancement"),
    SLEEP("Sleep timer"), LOOP("Repeat & A-B loop"), STATS("Media info / stream stats");

    val tabLabel: String
        get() = if (this == AI || this == HDR) name else name.lowercase(Locale.ROOT).replaceFirstChar { it.uppercase() }
}

@Composable
fun PlayerScreen(
    viewModel: PlayerViewModel,
    exoPlayer: ExoPlayer?,
    onBack: () -> Unit,
    onOpenSettingsLab: () -> Unit,
    onRequestToggleOrientation: () -> Unit,
    modifier: Modifier = Modifier,
    onEnterPip: (() -> Unit)? = null,
    onPickExternalSubtitle: (() -> Unit)? = null,
    onPickLocalSubtitleFolder: (() -> Unit)? = null,
) {
    val playerViewContext = LocalContext.current
    val persistentPlayerView = remember(playerViewContext) {
        PlayerView(playerViewContext).apply {
            useController = false
            isClickable = false
            isFocusable = false
        }
    }
    DisposableEffect(persistentPlayerView) {
        onDispose { persistentPlayerView.player = null }
    }
    val nonTickUiState = remember(viewModel) {
        viewModel.uiState.map { ui -> ui.copy(playback = ui.playback.copy(positionMs = 0L)) }
            .distinctUntilChanged()
    }
    val initialUiState = remember(viewModel) {
        val initial = viewModel.uiState.value
        initial.copy(playback = initial.playback.copy(positionMs = 0L))
    }
    val localState by nonTickUiState.collectAsStateWithLifecycle(initialValue = initialUiState)
    val castState by viewModel.castState.collectAsStateWithLifecycle()
    val state = if (castState.isCasting) localState.copy(
        playback = localState.playback.copy(
            isPlaying = castState.isPlaying,
            positionMs = castState.positionMs,
            durationMs = castState.durationMs.takeIf { it > 0 } ?: localState.playback.durationMs,
        ),
    ) else localState
    var showCastPicker by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(castState.isCasting) {
        if (castState.isCasting) showCastPicker = false
    }
    if (showCastPicker) {
        CastDevicePickerDialog(
            state = castState,
            onDismiss = { showCastPicker = false },
            onScan = viewModel::scanCastDevices,
            onSelect = viewModel::castTo,
        )
    }
    val layout = rememberDeviceLayoutProfile()
    val foldDecision = rememberFoldPlayerLayoutDecision()
    val wide = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE
    val p = RcTheme.palette
    val density = LocalDensity.current.density
    val style = RcTheme.style
    var picker by rememberSaveable { mutableStateOf<Picker?>(null) }
    var perksOpen by remember(wide) { mutableStateOf(false) }
    var portraitControlsVisible by remember { mutableStateOf(true) }
    var portraitControlInteraction by remember { mutableIntStateOf(0) }
    var portraitPointerDown by remember { mutableStateOf(false) }
    val comparisonScrollVertical = state.comparisonScrollVertical
    val showPicker: (Picker) -> Unit = {
        perksOpen = false
        picker = it
    }
    val closePicker = { picker = null }
    val inPip = rememberInPictureInPicture()
    // The brightness swipe overrides this window only while the player is showing.
    val playerWindow = LocalActivity.current?.window
    DisposableEffect(playerWindow) {
        fun applyBrightness(value: Float) {
            playerWindow?.let { window -> window.attributes = window.attributes.apply { screenBrightness = value } }
        }
        viewModel.sessionBrightness.value?.let(::applyBrightness)
        onDispose { applyBrightness(android.view.WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE) }
    }
    // Held here because rotating moves the panel to another layout, which would drop what was typed.
    var subtitleQuery by rememberSaveable(state.playback.currentItem?.id) {
        mutableStateOf(state.playback.currentItem?.title.orEmpty())
    }
    val panel: @Composable (Picker, Modifier) -> Unit = { selected, panelModifier ->
        LivePanel(selected, state, viewModel, onOpenSettingsLab, onPickExternalSubtitle, onPickLocalSubtitleFolder,
            showPicker, closePicker, panelModifier, state.gesturesEnabled, viewModel::toggleGesturesEnabled,
            subtitleQuery, { subtitleQuery = it })
    }
    BackHandler(enabled = !inPip && (picker != null || perksOpen || state.isQueueDrawerOpen || state.isControlsLocked)) {
        when {
            picker != null -> closePicker()
            perksOpen -> perksOpen = false
            state.isQueueDrawerOpen -> viewModel.toggleQueueDrawer()
            state.isControlsLocked -> viewModel.toggleControlsLock()
        }
    }
    val keyboard = viewModel.keyboard
    val menuOpen = LocalOverflowMenuOpen.current.value
    SideEffect {
        keyboard.panelOpen = picker != null || perksOpen || menuOpen || state.isQueueDrawerOpen ||
            state.playback.errorMessage != null
    }
    DisposableEffect(keyboard) { onDispose { keyboard.reset() } }
    LaunchedEffect(keyboard.wakes) {
        portraitControlsVisible = true
        portraitControlInteraction++
    }
    LaunchedEffect(portraitControlsVisible) {
        if (!portraitControlsVisible) keyboard.browsing = false
    }
    val dismissalsAtEntry = remember(keyboard) { keyboard.dismissals }
    LaunchedEffect(keyboard.dismissals) {
        if (keyboard.dismissals != dismissalsAtEntry) portraitControlsVisible = false
    }
    if (keyboard.helpOpen) KeyboardHelpDialog { keyboard.helpOpen = false }
    if (inPip) {
        // The tiny window holds the picture and its subtitles only.
        Box(modifier.fillMaxSize().background(Color.Black)) {
            Video(persistentPlayerView, exoPlayer, ResizeMode.FIT, state.subtitleStyle, 1f, 0f, 0f)
        }
        return
    }
    if (foldDecision.posture != FoldPlayerPosture.STANDARD || !wide) {
        LaunchedEffect(
            menuOpen,
            portraitControlsVisible,
            portraitControlInteraction,
            portraitPointerDown,
            showCastPicker,
            state.playback.isPlaying,
            state.playback.errorMessage,
            state.seekView,
            picker,
            perksOpen,
            state.isControlsLocked,
            state.isQueueDrawerOpen,
        ) {
            if (
                portraitControlsVisible && state.playback.isPlaying && state.playback.errorMessage == null &&
                !state.seekView && picker == null && !perksOpen && !state.isControlsLocked &&
                !state.isQueueDrawerOpen && !menuOpen && !portraitPointerDown && !showCastPicker
            ) {
                delay(3_500)
                portraitControlsVisible = false
            }
        }
    }
    if (foldDecision.posture != FoldPlayerPosture.STANDARD) {
        if (wide) ImmersiveBars()
        FoldPosturePlayerScreen(
            decision = foldDecision,
            wide = wide,
            controlsVisible = portraitControlsVisible,
            playerView = persistentPlayerView,
            state = state,
            viewModel = viewModel,
            exoPlayer = exoPlayer,
            onBack = onBack,
            onRequestToggleOrientation = onRequestToggleOrientation,
            onEnterPip = onEnterPip,
            onOpenCast = { showCastPicker = true; viewModel.scanCastDevices() },
            picker = picker,
            showPicker = showPicker,
            panel = panel,
            comparisonScrollVertical = comparisonScrollVertical,
            onToggleComparisonAxis = viewModel::toggleComparisonScrollAxis,
            onVideoTap = {
                portraitControlInteraction++
                if (state.isSeeking) {
                    viewModel.endSeekView()
                    portraitControlsVisible = true
                } else {
                    portraitControlsVisible = !portraitControlsVisible
                }
            },
            onGestureSeek = { portraitControlsVisible = false },
            onInteraction = { portraitControlInteraction++ },
            onPressedChanged = { pressed ->
                portraitPointerDown = pressed
                if (!pressed) portraitControlInteraction++
            },
            modifier = modifier,
        )
    } else if (wide) {
        Landscape(state, viewModel, exoPlayer, persistentPlayerView, onBack, onRequestToggleOrientation,
            picker, showPicker, closePicker, panel, perksOpen, { perksOpen = it }, modifier, onEnterPip,
            { showCastPicker = true; viewModel.scanCastDevices() }, castState,
            state.gestureSettings, comparisonScrollVertical, viewModel::toggleComparisonScrollAxis,
            dialogOpen = showCastPicker)
    } else {
        val sideBySide = layout.useSideBySidePlayerInPortrait
        val controlsBelow = sideBySide || LocalConfiguration.current.screenWidthDp < MIN_OVERLAY_CONTROLS_WIDTH_DP
        // Unfolded foldables split down the middle so the video does not run across the hinge.
        val videoPane = if (layout.formFactor == DeviceFormFactor.FOLDABLE_UNFOLDED) 0.5f else 0.62f
        val selected = picker
        val controls: @Composable () -> Unit = {
            Title(state.playback, Modifier.padding(top = 14.dp))
        }
        val upNext: @Composable (Modifier) -> Unit = { pane ->
            var lastPanel by remember { mutableStateOf(selected) }
            if (selected != null) SideEffect { lastPanel = selected }
            Box(pane) {
                if (selected == null) {
                    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(top = 10.dp)) {
                        if (!sideBySide) controls()
                        Row(
                            Modifier.fillMaxWidth().padding(top = 14.dp, bottom = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text("Up next", Modifier.weight(1f), p.textPrimary, fontWeight = FontWeight.SemiBold)
                            TextButton(onClick = viewModel::toggleQueueDrawer, enabled = !state.isControlsLocked) {
                                Text("Playlist · ${state.queue.items.size}")
                            }
                        }
                        state.queue.nextItem?.let { next ->
                            Row(
                                Modifier.fillMaxWidth()
                                    .rcSurface(interaction = Modifier.clickable(enabled = !state.isControlsLocked, onClick = viewModel::playNext))
                                    .padding(10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                Frame(state.upNextThumbnail, Modifier.size(72.dp, 42.dp))
                                Column(Modifier.weight(1f)) {
                                    Text(next.title, color = p.textPrimary, fontSize = 14.sp,
                                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text(source(next), color = p.textMuted, fontSize = 11.sp,
                                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                                Pill("NEXT")
                            }
                        } ?: Text("No upcoming videos", color = p.textMuted, fontSize = 12.sp)
                    }
                }
                AnimatedVisibility(
                    visible = selected != null,
                    modifier = Modifier.fillMaxSize(),
                    enter = slideInVertically(tween(style.transitionDurationMillis)) { it / 10 } +
                        fadeIn(tween(style.transitionDurationMillis)) +
                        scaleIn(tween(style.transitionDurationMillis), initialScale = 0.975f),
                    exit = slideOutVertically(tween(style.transitionDurationMillis)) { it / 10 } +
                        fadeOut(tween(style.transitionDurationMillis)) +
                        scaleOut(tween(style.transitionDurationMillis), targetScale = 0.985f),
                ) {
                    val panelRotation by transition.animateFloat(
                        transitionSpec = { tween(style.transitionDurationMillis) },
                        label = "portrait panel depth turn",
                    ) { visible -> if (visible == EnterExitState.Visible) 0f else -3f }
                    Box(
                        Modifier.fillMaxSize().graphicsLayer {
                            rotationY = panelRotation
                            cameraDistance = 28f * density
                        },
                    ) {
                        (selected ?: lastPanel)?.let { panel(it, Modifier.fillMaxSize()) }
                    }
                }
            }
        }
        Column(modifier.fillMaxSize().rcBackdrop()
            // Remotes and keyboards cannot tap the video, so any arrow press brings the controls back.
            .onPreviewKeyEvent { event ->
                if (event.type == KeyEventType.KeyDown && event.key in DirectionKeys) {
                    portraitControlsVisible = true
                    portraitControlInteraction++
                }
                false
            }
            .safeDrawingPadding()) {
            // Locking covers the whole screen, not just the video. System Back still unlocks.
            val unlocked = !state.isControlsLocked
            Row(verticalAlignment = Alignment.CenterVertically) {
                Action(Icons.AutoMirrored.Filled.ArrowBack, "Back", onBack, unlocked)
                Text("Now Playing", Modifier.weight(1f), p.textPrimary, fontWeight = FontWeight.Bold)
                onEnterPip?.let { Action(Icons.Default.PictureInPictureAlt, "Picture in picture", it, unlocked) }
                CastAction(unlocked) { showCastPicker = true; viewModel.scanCastDevices() }
                Action(Icons.Default.Fullscreen, "Landscape", onRequestToggleOrientation, unlocked)
            }
            if (unlocked) CastControlBar(castState, viewModel::toggleCastPlayback, viewModel::seekCastTo, viewModel::stopCasting,
                viewModel::dismissCastError)
            val padding = layout.contentHorizontalPadding
            Row(Modifier.fillMaxWidth().weight(1f).padding(horizontal = if (sideBySide) padding else 0.dp),
                horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                Column(Modifier.weight(if (sideBySide) videoPane else 1f).fillMaxHeight()) {
                    var portraitControlsHeightPx by remember { mutableIntStateOf(0) }
                    var portraitComparisonHeightPx by remember { mutableIntStateOf(0) }
                    var portraitVideoHeightPx by remember { mutableIntStateOf(0) }
                    var portraitStatusHeightPx by remember { mutableIntStateOf(0) }
                    val portraitOverlayAllowed = !controlsBelow && selected == null &&
                        !perksOpen && state.playback.errorMessage == null && !state.isControlsLocked
                    val portraitOverlayControlsVisible = portraitOverlayAllowed &&
                        (portraitControlsVisible || state.seekView)
                    val portraitComparisonVisible = state.playback.comparisonMode != ComparisonMode.OFF &&
                        !state.isControlsLocked && selected == null
                    val showComparisonOverVideo = portraitComparisonVisible && sideBySide
                    val densityObj = LocalDensity.current
                    val portraitComparisonBottomDp = 8.dp
                    val targetPortraitSubtitleInsetPx = with(densityObj) {
                        val gapPx = 6.dp.toPx()
                        when {
                            showComparisonOverVideo ->
                                portraitComparisonBottomDp.toPx() + portraitComparisonHeightPx + gapPx
                            portraitOverlayControlsVisible && portraitControlsHeightPx > 0 ->
                                portraitControlsHeightPx.toFloat() + gapPx
                            else -> 0f
                        }
                    }
                    val animatedPortraitSubtitleInsetPx by animateFloatAsState(
                        targetValue = targetPortraitSubtitleInsetPx,
                        animationSpec = tween(style.transitionDurationMillis),
                        label = "portrait subtitle clearance",
                    )
                    // The comparison dividers stay between the status row and the controls or strip over the video.
                    // The badges would sit on top of the error message in a short video box.
                    val portraitStatusVisible = portraitControlsVisible && !state.seekView && selected == null &&
                        !perksOpen && !state.isControlsLocked && state.playback.errorMessage == null
                    val portraitCompareTopDp = with(densityObj) {
                        if (portraitStatusVisible && portraitStatusHeightPx > 0) portraitStatusHeightPx.toDp() else 0.dp
                    }
                    val portraitCompareBottomDp = with(densityObj) {
                        when {
                            showComparisonOverVideo -> (portraitComparisonBottomDp.toPx() + portraitComparisonHeightPx).toDp()
                            portraitOverlayControlsVisible -> portraitControlsHeightPx.toDp()
                            else -> 0.dp
                        }
                    }
                    Box(Modifier.fillMaxWidth().aspectRatio(16f / 9f)
                        .clip(RcTheme.style.corner(if (sideBySide) 14.dp else 0.dp)).background(Color.Black)
                        .onSizeChanged { portraitVideoHeightPx = it.height }
                        .observeInteraction(
                            onInteraction = { portraitControlInteraction++ },
                            onPressedChanged = { pressed ->
                                portraitPointerDown = pressed
                                if (!pressed) portraitControlInteraction++
                            },
                        )) {
                        PlayerVideoSurface(persistentPlayerView, exoPlayer, state, viewModel, wide = false, locked = state.isControlsLocked,
                            drawer = state.isQueueDrawerOpen, panelOpen = selected != null,
                            gestureSettings = state.gestureSettings, scrollVertical = comparisonScrollVertical,
                            controlsBottomInsetPx = animatedPortraitSubtitleInsetPx,
                            comparisonTopInset = portraitCompareTopDp,
                            comparisonBottomInset = portraitCompareBottomDp,
                            showBuffering = controlsBelow || !portraitControlsVisible || selected != null || perksOpen ||
                                state.isControlsLocked,
                            onSingleTap = {
                                portraitControlInteraction++
                                if (state.isSeeking) {
                                    viewModel.endSeekView()
                                    portraitControlsVisible = true
                                } else {
                                    portraitControlsVisible = !portraitControlsVisible
                                }
                            },
                            onGestureSeek = { portraitControlsVisible = false })
                        // Status row stays below the transport controls in z-order so the seek bar always gets touches on short phones.
                        PortraitCinemaStatus(
                            state = state,
                            vm = viewModel,
                            visible = portraitStatusVisible,
                            onPick = showPicker,
                            onHeightChanged = { portraitStatusHeightPx = it },
                        )
                        if (!controlsBelow) {
                            PortraitPlaybackControls(
                                state = state,
                                vm = viewModel,
                                exoPlayer = exoPlayer,
                                allowed = portraitOverlayAllowed,
                                open = portraitControlsVisible,
                                pick = showPicker,
                                modifier = Modifier.align(Alignment.BottomCenter)
                                    .onSizeChanged { if (it.height > 0) portraitControlsHeightPx = it.height },
                            )
                        }
                        if (showComparisonOverVideo) {
                            ComparisonStrip(
                                mode = state.playback.comparisonMode,
                                onModeChange = { mode -> chooseComparisonMode(viewModel, mode, state.playback.comparisonDivider) },
                                vertical = comparisonScrollVertical,
                                onFlipAxis = viewModel::toggleComparisonScrollAxis,
                                modifier = Modifier.align(Alignment.BottomCenter)
                                    .padding(bottom = portraitComparisonBottomDp)
                                    .faded({ if (state.seekView) 0f else 1f })
                                    .onSizeChanged { if (it.height > 0) portraitComparisonHeightPx = it.height },
                            )
                        }
                    }
                    if (portraitComparisonVisible && !sideBySide) {
                        // Placed below the video so it never covers the seek bar or picture in portrait.
                        ComparisonStrip(
                            mode = state.playback.comparisonMode,
                            onModeChange = { mode -> chooseComparisonMode(viewModel, mode, state.playback.comparisonDivider) },
                            vertical = comparisonScrollVertical,
                            onFlipAxis = viewModel::toggleComparisonScrollAxis,
                            modifier = Modifier.align(Alignment.CenterHorizontally)
                                .padding(top = 6.dp, start = padding, end = padding),
                        )
                    }
                    if (sideBySide) {
                        // A tablet or foldable pane is too short to hold the controls on top of the video.
                        Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
                            PortraitPlaybackControls(
                                state = state,
                                vm = viewModel,
                                exoPlayer = exoPlayer,
                                allowed = state.playback.errorMessage == null && !state.isControlsLocked,
                                open = true,
                                pick = showPicker,
                                scrim = false,
                            )
                            controls()
                        }
                    } else {
                        if (controlsBelow && selected == null) {
                            PortraitPlaybackControls(
                                state = state,
                                vm = viewModel,
                                exoPlayer = exoPlayer,
                                allowed = state.playback.errorMessage == null && !state.isControlsLocked,
                                open = true,
                                pick = showPicker,
                                scrim = false,
                                modifier = Modifier.padding(horizontal = padding),
                            )
                        }
                        upNext(Modifier.fillMaxWidth().weight(1f).padding(horizontal = padding))
                    }
                }
                if (sideBySide) upNext(Modifier.weight(1f - videoPane).fillMaxHeight())
            }
        }
    }
    if (!wide && foldDecision.posture == FoldPlayerPosture.STANDARD && state.isQueueDrawerOpen) {
        Dialog(
            onDismissRequest = viewModel::toggleQueueDrawer,
            properties = DialogProperties(usePlatformDefaultWidth = false),
        ) {
            Column(
                Modifier.fillMaxWidth().fillMaxHeight(0.78f).safeDrawingPadding().padding(horizontal = 16.dp)
                    .rcOverlaySurface(RcTheme.style.corner(22.dp), backing = 0.96f).padding(14.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Playlist", Modifier.weight(1f), p.textPrimary, fontWeight = FontWeight.Bold)
                    Action(Icons.Default.Close, "Close playlist", viewModel::toggleQueueDrawer)
                }
                LazyColumn(
                    Modifier.weight(1f),
                    state = rememberLazyListState(state.queue.currentIndex.coerceAtLeast(0)),
                    contentPadding = PaddingValues(bottom = 8.dp),
                ) {
                    queueRows(state, viewModel, upcomingFirst = false)
                }
            }
        }
    }
}

/** While true the timeline is the only control over the picture. */
internal val PlayerUiState.seekView: Boolean get() = isSeeking || scrubPositionMs != null

private const val SEEK_FADE_MS = 150

/**
 * Keeps its room in the layout, so nothing moves around it. At zero [amount] it is neither drawn nor
 * touchable, unless [keep] holds it in place for a finger or for focus.
 */
internal fun Modifier.faded(amount: () -> Float, keep: Boolean = false): Modifier =
    layout { measurable, constraints ->
        val placeable = measurable.measure(constraints)
        layout(placeable.width, placeable.height) {
            if (keep || amount() > 0f) placeable.placeWithLayer(0, 0) { alpha = amount() }
        }
    }

private val DirectionKeys = setOf(
    Key.DirectionLeft, Key.DirectionRight, Key.DirectionUp, Key.DirectionDown, Key.DirectionCenter,
)

@Composable
private fun rememberInPictureInPicture(): Boolean {
    var context: Context = LocalContext.current
    while (context !is ComponentActivity && context is ContextWrapper) context = context.baseContext
    val activity = context as? ComponentActivity ?: return false
    var inPip by remember(activity) { mutableStateOf(activity.isInPictureInPictureMode) }
    DisposableEffect(activity) {
        val listener = Consumer<PictureInPictureModeChangedInfo> { inPip = it.isInPictureInPictureMode }
        activity.addOnPictureInPictureModeChangedListener(listener)
        onDispose { activity.removeOnPictureInPictureModeChangedListener(listener) }
    }
    return inPip
}

@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
@Composable
private fun Video(
    playerView: PlayerView,
    exo: ExoPlayer?,
    mode: ResizeMode,
    subtitleStyle: SubtitleStyleConfig,
    zoomScale: Float = 1f,
    panX: Float = 0f,
    panY: Float = 0f,
    controlsBottomInsetPx: Float = 0f,
) {
    val inPip = rememberInPictureInPicture()
    BoxWithConstraints(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        val subtitleStyleApplication = remember { SubtitleStyleApplication() }
        val containerHeightPx = with(LocalDensity.current) { maxHeight.toPx() }
        DisposableEffect(subtitleStyleApplication) {
            onDispose { subtitleStyleApplication.clear() }
        }
        val video = rememberVideoShape(exo)
        val container = with(LocalDensity.current) { PixelSize(maxWidth.roundToPx(), maxHeight.roundToPx()) }
        // The surface is sized for the chosen mode. The PlayerView around it covers only the part on
        // screen, so subtitles stay over the visible picture.
        val surfaceSize = video?.let { resizedVideoSize(mode, container, it) }
        // Every mode names its buffer size: handing a fixed-size surface back to its layout can leave
        // it at the old height (seen going from Stretch to Crop).
        val bufferSize = if (video == null || surfaceSize == null) null else {
            stretchedBufferSize(surfaceSize, video) ?: surfaceSize
        }
        val playerModifier = if (surfaceSize == null) {
            Modifier.fillMaxSize()
        } else {
            with(LocalDensity.current) {
                Modifier.size(
                    minOf(surfaceSize.width, container.width).toDp(),
                    minOf(surfaceSize.height, container.height).toDp(),
                )
            }
        }
        AndroidView(
            modifier = playerModifier.clipToBounds(),
            // PlayerView's default surface_type is surface_view, required for HDR output.
            factory = { playerView },
            onRelease = {
                subtitleStyleApplication.clear()
            },
            update = { view ->
                if (view.player !== exo) {
                    view.player = exo
                    subtitleStyleApplication.clear()
                }
                // The content frame fills the PlayerView; the surface inside it carries the size.
                view.resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FILL
                view.videoSurfaceView?.let { surface ->
                    applySurfaceSize(surface, surfaceSize, bufferSize)
                    surface.scaleX = zoomScale.coerceAtLeast(1f)
                    surface.scaleY = zoomScale.coerceAtLeast(1f)
                    surface.translationX = panX
                    surface.translationY = panY
                }
                view.subtitleView?.let { subtitles ->
                    if (subtitleStyleApplication.needsApply(subtitles, subtitleStyle, inPip)) {
                        // Default white keeps italics and authored colours; a chosen colour overrides them.
                        subtitles.setApplyEmbeddedStyles(subtitleStyle.textColorArgb == 0xFFFFFFFFL)
                        subtitles.setApplyEmbeddedFontSizes(false)
                        // A fixed size covers much of a picture-in-picture window, so scale with it there.
                        if (inPip) {
                            subtitles.setFractionalTextSize(pictureInPictureTextFraction(subtitleStyle.sizePreset))
                        } else {
                            subtitles.setFixedTextSize(TypedValue.COMPLEX_UNIT_SP, subtitleStyle.sizePreset.textSizeSp)
                        }
                        subtitles.setStyle(
                            CaptionStyleCompat(
                                subtitleStyle.textColorArgb.toInt(),
                                PlatformColor.argb((subtitleStyle.backgroundOpacity * 255).roundToInt(), 0, 0, 0),
                                PlatformColor.TRANSPARENT,
                                if (subtitleStyle.edgeOutline) CaptionStyleCompat.EDGE_TYPE_OUTLINE else CaptionStyleCompat.EDGE_TYPE_NONE,
                                PlatformColor.BLACK,
                                null,
                            ),
                        )
                        subtitleStyleApplication.markApplied(subtitles, subtitleStyle, inPip, view, containerHeightPx, controlsBottomInsetPx)
                    } else {
                        subtitleStyleApplication.updateControlsInset(view, containerHeightPx, controlsBottomInsetPx)
                    }
                }
            },
        )
    }
}

/** Subtitle height as a share of the video in picture-in-picture; Medium uses Media3's default. */
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
internal fun pictureInPictureTextFraction(preset: com.rcplayer.app.core.model.SubtitleSizePreset): Float =
    androidx.media3.ui.SubtitleView.DEFAULT_TEXT_SIZE_FRACTION *
        (preset.textSizeSp / com.rcplayer.app.core.model.SubtitleSizePreset.MEDIUM.textSizeSp)

internal fun computeSubtitleTranslationY(
    viewHeightPx: Int,
    defaultBottomPaddingFraction: Float,
    styleBottomPaddingFraction: Float,
    controlsClearancePx: Float,
): Float {
    if (viewHeightPx <= 0) return 0f
    val defaultMarginPx = defaultBottomPaddingFraction * viewHeightPx
    val userMarginPx = styleBottomPaddingFraction.coerceIn(0f, 0.85f) * viewHeightPx
    val maxMarginPx = viewHeightPx * 0.82f
    val effectiveMarginPx = maxOf(userMarginPx, controlsClearancePx.coerceAtLeast(0f)).coerceAtMost(maxMarginPx)
    return defaultMarginPx - effectiveMarginPx
}

@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
private class SubtitleStyleApplication {
    private var appliedView: androidx.media3.ui.SubtitleView? = null
    private var appliedPlayerView: PlayerView? = null
    private var appliedStyle: SubtitleStyleConfig? = null
    private var appliedInPip = false
    private var containerHeightPx: Float = 0f
    private var controlsBottomInsetPx: Float = 0f
    private var layoutListener: android.view.View.OnLayoutChangeListener? = null
    private var playerLayoutListener: android.view.View.OnLayoutChangeListener? = null
    private val pvLocation = IntArray(2)
    private val svLocation = IntArray(2)

    fun needsApply(view: androidx.media3.ui.SubtitleView, style: SubtitleStyleConfig, inPip: Boolean) =
        appliedView !== view || appliedStyle != style || appliedInPip != inPip

    fun markApplied(
        view: androidx.media3.ui.SubtitleView,
        style: SubtitleStyleConfig,
        inPip: Boolean,
        playerView: PlayerView,
        containerHeightPx: Float,
        controlsBottomInsetPx: Float,
    ) {
        if (appliedView !== view) {
            appliedView?.let { oldView -> layoutListener?.let(oldView::removeOnLayoutChangeListener) }
            layoutListener = android.view.View.OnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> applyPosition() }
            view.addOnLayoutChangeListener(checkNotNull(layoutListener))
        }
        if (appliedPlayerView !== playerView) {
            appliedPlayerView?.let { oldPv -> playerLayoutListener?.let(oldPv::removeOnLayoutChangeListener) }
            playerLayoutListener = android.view.View.OnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> applyPosition() }
            playerView.addOnLayoutChangeListener(checkNotNull(playerLayoutListener))
        }
        appliedView = view
        appliedPlayerView = playerView
        appliedStyle = style
        appliedInPip = inPip
        this.containerHeightPx = containerHeightPx
        this.controlsBottomInsetPx = controlsBottomInsetPx
        // Keep Media3's default padding; translation moves text and bitmap cues alike.
        view.setBottomPaddingFraction(SubtitleViewDefaultBottomPadding)
        applyPosition()
    }

    fun updateControlsInset(playerView: PlayerView, containerHeightPx: Float, controlsBottomInsetPx: Float) {
        if (appliedPlayerView === playerView &&
            this.containerHeightPx == containerHeightPx &&
            this.controlsBottomInsetPx == controlsBottomInsetPx
        ) {
            return
        }
        appliedPlayerView = playerView
        this.containerHeightPx = containerHeightPx
        this.controlsBottomInsetPx = controlsBottomInsetPx
        applyPosition()
    }

    fun clear() {
        appliedView?.let { view -> layoutListener?.let(view::removeOnLayoutChangeListener) }
        appliedPlayerView?.let { pv -> playerLayoutListener?.let(pv::removeOnLayoutChangeListener) }
        appliedView = null
        appliedPlayerView = null
        appliedStyle = null
        layoutListener = null
        playerLayoutListener = null
        containerHeightPx = 0f
        controlsBottomInsetPx = 0f
    }

    private fun applyPosition() {
        val view = appliedView ?: return
        val style = appliedStyle ?: return
        val controlsClearancePx = computeControlsClearanceAboveSubtitleBottom(view)
        view.translationY = computeSubtitleTranslationY(
            viewHeightPx = view.height,
            defaultBottomPaddingFraction = SubtitleViewDefaultBottomPadding,
            styleBottomPaddingFraction = style.bottomPaddingFraction,
            controlsClearancePx = controlsClearancePx,
        )
    }

    private fun computeControlsClearanceAboveSubtitleBottom(view: androidx.media3.ui.SubtitleView): Float {
        if (controlsBottomInsetPx <= 0f || view.height <= 0) return 0f
        val playerView = appliedPlayerView ?: return controlsBottomInsetPx
        if (playerView.height <= 0) return controlsBottomInsetPx
        playerView.getLocationInWindow(pvLocation)
        view.getLocationInWindow(svLocation)
        val untranslatedSubtitleBottom = svLocation[1] - view.translationY + view.height
        val playerViewBottom = pvLocation[1] + playerView.height
        val letterboxInsidePlayerView = (playerViewBottom - untranslatedSubtitleBottom).coerceAtLeast(0f)
        val letterboxBelowPlayerView = ((containerHeightPx - playerView.height) / 2f).coerceAtLeast(0f)
        return (controlsBottomInsetPx - letterboxInsidePlayerView - letterboxBelowPlayerView).coerceAtLeast(0f)
    }

    private companion object {
        const val SubtitleViewDefaultBottomPadding = 0.08f
    }
}

/** The current video's shape, taken from the decoder input so effects and resizing cannot change it. */
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
@Composable
private fun rememberVideoShape(exo: ExoPlayer?): VideoShape? {
    var shape by remember(exo) { mutableStateOf(exo?.let(::videoShapeOf)) }
    DisposableEffect(exo) {
        val listener = object : Player.Listener {
            override fun onEvents(player: Player, events: Player.Events) {
                // Between items the format is briefly unknown; keeping the last shape avoids a jump.
                videoShapeOf(exo ?: return)?.let { shape = it }
            }
        }
        exo?.addListener(listener)
        onDispose { exo?.removeListener(listener) }
    }
    return shape
}

@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
private fun videoShapeOf(exo: ExoPlayer): VideoShape? {
    val format = exo.videoFormat ?: return null
    if (format.width <= 0 || format.height <= 0) return null
    val pixelRatio = format.pixelWidthHeightRatio.takeIf { it > 0f } ?: 1f
    var width = (format.width * pixelRatio).roundToInt()
    var height = format.height
    if (format.rotationDegrees % 180 != 0) width = height.also { height = width }
    return VideoShape(width.toFloat() / height, width, height)
}

private fun applySurfaceSize(surface: android.view.View, size: PixelSize?, buffer: PixelSize?) {
    val width = size?.width ?: android.view.ViewGroup.LayoutParams.MATCH_PARENT
    val height = size?.height ?: android.view.ViewGroup.LayoutParams.MATCH_PARENT
    val params = surface.layoutParams as? android.widget.FrameLayout.LayoutParams
    if (params != null && (params.width != width || params.height != height || params.gravity != android.view.Gravity.CENTER)) {
        params.width = width
        params.height = height
        params.gravity = android.view.Gravity.CENTER
        surface.layoutParams = params
    }
    val holder = (surface as? android.view.SurfaceView)?.holder ?: return
    if (buffer == null) holder.setSizeFromLayout() else holder.setFixedSize(buffer.width, buffer.height)
}

@Composable
internal fun PlayerVideoSurface(
    playerView: PlayerView,
    exoPlayer: ExoPlayer?,
    state: PlayerUiState,
    vm: PlayerViewModel,
    wide: Boolean,
    locked: Boolean,
    drawer: Boolean,
    onSingleTap: () -> Unit,
    panelOpen: Boolean = false,
    gestureSettings: PlayerSettings = PlayerSettings(),
    scrollVertical: Boolean = false,
    /** False while the transport controls are over the video; their play button already spins. */
    showBuffering: Boolean = true,
    controlsBottomInsetPx: Float = 0f,
    /** Chrome over the picture that the comparison dividers must stay clear of. */
    comparisonTopInset: androidx.compose.ui.unit.Dp = 0.dp,
    comparisonBottomInset: androidx.compose.ui.unit.Dp = 0.dp,
    /** A swipe or double tap started seeking: the controls should leave the picture. */
    onGestureSeek: () -> Unit = {},
) {
    val zoomScale by vm.zoomScale.collectAsStateWithLifecycle()
    val panOffset by vm.panOffset.collectAsStateWithLifecycle()

    val comparing = state.playback.comparisonMode != ComparisonMode.OFF
    var announcedResize by remember { mutableStateOf<ResizeMode?>(null) }
    var previousResize by remember { mutableStateOf(state.playback.resizeMode) }
    LaunchedEffect(state.playback.resizeMode) {
        if (state.playback.resizeMode == previousResize) return@LaunchedEffect
        previousResize = state.playback.resizeMode
        announcedResize = state.playback.resizeMode
        delay(1_200)
        announcedResize = null
    }

    val keyMessage = vm.keyboard.message
    LaunchedEffect(keyMessage) {
        if (keyMessage == null) return@LaunchedEffect
        delay(1_200)
        vm.keyboard.clearMessage()
    }
    val announcement = announcedResize?.let { if (comparing) "${it.label} applies after comparing" else it.label }
        ?: keyMessage?.text

    Box(Modifier.fillMaxSize()) {
        // Comparison dividers are placed against a fitted picture, so it stays fitted while comparing.
        Video(playerView, exoPlayer, if (comparing) ResizeMode.FIT else state.playback.resizeMode, state.subtitleStyle,
            zoomScale, panOffset.first, panOffset.second, controlsBottomInsetPx)
        PlayerGestureOverlay(
            enabled = gestureSettings.gesturesEnabled && !locked && !drawer && !panelOpen,
            settings = gestureSettings,
            durationMs = state.playback.durationMs,
            currentPositionProvider = { vm.positionMs.value },
            isPlaying = state.playback.isPlaying,
            isWideLayout = wide,
            sessionBrightnessProvider = { vm.sessionBrightness.value },
            currentAudioBoostDb = state.playback.audioBoostDb,
            zoomScale = zoomScale,
            panX = panOffset.first,
            panY = panOffset.second,
            onSingleTap = onSingleTap,
            onTogglePlayPause = vm::togglePlayPause,
            onDoubleTapSeek = { delta -> onGestureSeek(); vm.seekBy(delta) },
            onScrubStart = { onGestureSeek(); vm.beginScrub(thumbnails = false) },
            onScrubUpdate = { vm.updateScrub(it) },
            onScrubFinish = { vm.finishScrub(it) },
            onScrubCancel = { vm.cancelScrub() },
            onBrightnessChange = vm::setSessionBrightness,
            onAudioBoostChange = vm::setAudioBoostDb,
            onSpeedBoostStart = vm::startSpeedBoost,
            onSpeedBoostEnd = { vm.stopSpeedBoost() },
            onZoomPanChange = vm::setZoomPan,
            modifier = Modifier.matchParentSize(),
        )
        if (state.playback.comparisonMode != ComparisonMode.OFF && !locked) {
            ComparisonOverlay(
                // Only the landscape panel covers the picture; elsewhere it sits below or beside it.
                state.playback, vm, panelOpen && wide, scrollVertical, Modifier.matchParentSize(),
                // What the enhanced quadrant is running: the stand-in shader, else the chosen model.
                enhancedName = state.playback.aiStandInName
                    ?: state.installedAiModels.firstOrNull { it.spec.id == state.playback.activeAiModelId }?.spec?.shortName
                    ?: "Current",
                topInset = comparisonTopInset,
                bottomInset = comparisonBottomInset,
            )
        }

        announcement?.let { text ->
            Text(
                text,
                color = Color.White,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.align(BiasAlignment(0f, -0.5f))
                    .rcOverlaySurface(RcTheme.style.corner(20.dp), backing = 0.8f)
                    .padding(horizontal = 18.dp, vertical = 10.dp),
            )
        }
        // Each seek buffers for a moment; a spinner blinking over the pictures is noise.
        Status(state, vm, showBuffering && !state.seekView)
        if (locked) LockShield(vm::toggleControlsLock)
    }
}

@Composable
private fun ComparisonOverlay(
    playback: PlaybackState,
    vm: PlayerViewModel,
    panelOpen: Boolean,
    scrollVertical: Boolean,
    modifier: Modifier = Modifier,
    enhancedName: String,
    // Player chrome over the picture: the header above, the transport or comparison strip below.
    topInset: androidx.compose.ui.unit.Dp = 0.dp,
    bottomInset: androidx.compose.ui.unit.Dp = 0.dp,
) {
    val mode = playback.comparisonMode
    val dividerX = playback.comparisonDivider.coerceIn(.04f, .96f)
    val dividerY = playback.comparisonDividerY.coerceIn(.04f, .96f)
    val latestDividerX by rememberUpdatedState(dividerX)
    val latestDividerY by rememberUpdatedState(dividerY)
    val panelWidth = if (panelOpen) 336.dp else 0.dp
    BoxWithConstraints(modifier) {
        val compactOverlay = maxHeight < 320.dp
        // Below the header, and with the drag handles clear of the transport buttons in the middle.
        val labelTop = if (compactOverlay) 44.dp else 84.dp
        val quadBottomPadding = if (compactOverlay) 12.dp else 122.dp
        val density = androidx.compose.ui.platform.LocalDensity.current
        val widthPx = with(density) { maxWidth.toPx() }.coerceAtLeast(1f)
        // The part of the picture between the chrome. Dividers, handles and drags stay inside it.
        val bandHeight = (maxHeight - topInset - bottomInset).coerceAtLeast(1.dp)
        val bandHeightPx = with(density) { bandHeight.toPx() }.coerceAtLeast(1f)
        // Read here: the band below is a nested scope that cannot see the constraints.
        val fullWidth = maxWidth
        val xLimit = if (panelOpen) ((maxWidth - panelWidth - 28.dp) / maxWidth).coerceIn(.08f, .92f) else .96f
        when (mode) {
            ComparisonMode.OFF -> Unit
            ComparisonMode.SPLIT_VERTICAL -> {
                // A label disappears when its side is too narrow to hold it.
                if (maxWidth * dividerX >= 96.dp) {
                    ComparisonLabel("ORIGINAL", Modifier.offset(x = maxWidth * dividerX - 94.dp, y = labelTop))
                }
                if (maxWidth * (1f - dividerX) >= 120.dp) {
                    ComparisonLabel("ENHANCED", Modifier.offset(x = maxWidth * dividerX + 26.dp, y = labelTop))
                }
                ComparisonBand(topInset, bandHeight) {
                    Box(
                        Modifier.offset(x = fullWidth * dividerX - 24.dp).width(48.dp).fillMaxHeight()
                            .adjustableDivider("Comparison divider", dividerX, xLimit, vertical = false, vm::setComparisonDivider)
                            .pointerInput(widthPx, xLimit) {
                                var dragX = latestDividerX
                                detectDragGestures(onDragStart = { dragX = latestDividerX }) { change, drag ->
                                    change.consume()
                                    dragX = (dragX + drag.x / widthPx).coerceIn(.04f, xLimit)
                                    vm.setComparisonDivider(dragX)
                                }
                            },
                        contentAlignment = Alignment.Center,
                    ) {
                        Box(Modifier.width(2.dp).fillMaxHeight().background(Color.White.copy(alpha = .82f)))
                        Box(Modifier.align(BiasAlignment(0f, -0.5f))) { ComparisonHandle() }
                    }
                }
            }
            ComparisonMode.SIDE_BY_SIDE -> {
                ComparisonLabel("ORIGINAL", Modifier.align(Alignment.TopStart).padding(start = 10.dp, top = labelTop))
                ComparisonLabel("ENHANCED", Modifier.align(Alignment.TopEnd).padding(end = panelWidth + 10.dp, top = labelTop))
                ComparisonBand(topInset, bandHeight) {
                    Box(Modifier.align(Alignment.Center).width(1.dp).fillMaxHeight(.8f).background(Color.White.copy(alpha = .45f)))
                }
            }
            ComparisonMode.SCROLL_SWIPE -> {
                if (scrollVertical) {
                    ComparisonBand(topInset, bandHeight) {
                        Box(Modifier.offset(y = bandHeight * dividerY - 24.dp).fillMaxWidth().height(48.dp)
                            .adjustableDivider("Vertical wipe", dividerY, .96f, vertical = true, vm::setComparisonDividerY)
                            .pointerInput(bandHeightPx) {
                                var dragY = latestDividerY
                                detectDragGestures(onDragStart = { dragY = latestDividerY }) { change, drag ->
                                    change.consume()
                                    dragY = (dragY + drag.y / bandHeightPx).coerceIn(.04f, .96f)
                                    vm.setComparisonDividerY(dragY)
                                }
                            }, contentAlignment = Alignment.Center) {
                            Box(Modifier.fillMaxWidth().height(2.dp).background(Color.White.copy(alpha = .82f)))
                            Box(Modifier.align(BiasAlignment(-0.7f, 0f))) { ComparisonHandle() }
                        }
                    }
                } else {
                    ComparisonBand(topInset, bandHeight) {
                        Box(Modifier.offset(x = fullWidth * dividerX - 24.dp).width(48.dp).fillMaxHeight()
                            .adjustableDivider("Horizontal wipe", dividerX, xLimit, vertical = false, vm::setComparisonDivider)
                            .pointerInput(widthPx, xLimit) {
                                var dragX = latestDividerX
                                detectDragGestures(onDragStart = { dragX = latestDividerX }) { change, drag ->
                                    change.consume()
                                    dragX = (dragX + drag.x / widthPx).coerceIn(.04f, xLimit)
                                    vm.setComparisonDivider(dragX)
                                }
                            }, contentAlignment = Alignment.Center) {
                            Box(Modifier.width(2.dp).fillMaxHeight().background(Color.White.copy(alpha = .82f)))
                            Box(Modifier.align(BiasAlignment(0f, -0.5f))) { ComparisonHandle() }
                        }
                    }
                }
                ComparisonLabel("ORIGINAL", Modifier.align(Alignment.TopStart).padding(start = 10.dp, top = labelTop))
                ComparisonLabel("ENHANCED", Modifier.align(Alignment.TopEnd).padding(end = panelWidth + 10.dp, top = labelTop))
            }
            ComparisonMode.QUAD_VIEW -> {
                ComparisonBand(topInset, bandHeight) {
                    Box(
                        Modifier.offset(x = fullWidth * dividerX - 1.dp).width(2.dp).fillMaxHeight()
                            .adjustableDivider("Quad comparison, horizontal", dividerX, xLimit, vertical = false, vm::setComparisonDivider)
                            .background(Color.White.copy(alpha = .74f)),
                    )
                    Box(
                        Modifier.offset(y = bandHeight * dividerY - 1.dp).fillMaxWidth().height(2.dp)
                            .adjustableDivider("Quad comparison, vertical", dividerY, .96f, vertical = true, vm::setComparisonDividerY)
                            .background(Color.White.copy(alpha = .74f)),
                    )
                    Box(
                        Modifier.offset(x = fullWidth * dividerX - 28.dp, y = bandHeight * dividerY - 28.dp).size(56.dp)
                            .pointerInput(widthPx, bandHeightPx, xLimit) {
                                var dragX = latestDividerX
                                var dragY = latestDividerY
                                detectDragGestures(onDragStart = {
                                    dragX = latestDividerX
                                    dragY = latestDividerY
                                }) { change, drag ->
                                    change.consume()
                                    dragX = (dragX + drag.x / widthPx).coerceIn(.04f, xLimit)
                                    dragY = (dragY + drag.y / bandHeightPx).coerceIn(.04f, .96f)
                                    vm.setComparisonDivider(dragX)
                                    vm.setComparisonDividerY(dragY)
                                }
                            },
                        contentAlignment = Alignment.Center,
                    ) { ComparisonHandle() }
                }
                val labels = playback.quadVariantLabels
                ComparisonLabel(labels.getOrElse(0) { "Original" }, Modifier.align(Alignment.TopStart).padding(start = 16.dp, top = labelTop))
                ComparisonLabel(labels.getOrElse(1) { "CAS Detail" }, Modifier.align(Alignment.TopEnd).padding(end = panelWidth + 16.dp, top = labelTop))
                ComparisonLabel(labels.getOrElse(2) { "Vivid+Detail" }, Modifier.align(Alignment.BottomStart).padding(start = 16.dp, bottom = quadBottomPadding))
                ComparisonLabel(enhancedName, Modifier.align(Alignment.BottomEnd).padding(end = panelWidth + 16.dp, bottom = quadBottomPadding))
            }
        }
    }
}

/** Clips the dividers to the picture band between the player chrome, so they never draw over the header or toolbar. */
@Composable
private fun BoxScope.ComparisonBand(
    top: androidx.compose.ui.unit.Dp,
    height: androidx.compose.ui.unit.Dp,
    content: @Composable BoxScope.() -> Unit,
) {
    Box(Modifier.offset(y = top).fillMaxWidth().height(height).clipToBounds(), content = content)
}

/** Makes a drag handle usable without touch: TalkBack sees a slider and arrow keys move it. */
private fun Modifier.adjustableDivider(
    label: String,
    value: Float,
    max: Float,
    vertical: Boolean,
    onChange: (Float) -> Unit,
): Modifier {
    fun move(to: Float) = onChange(to.coerceIn(.04f, max))
    return onKeyEvent { event ->
        val direction = when (event.key) {
            if (vertical) Key.DirectionUp else Key.DirectionLeft -> -1
            if (vertical) Key.DirectionDown else Key.DirectionRight -> 1
            else -> return@onKeyEvent false
        }
        if (event.type == KeyEventType.KeyDown) move(value + direction * .05f)
        true
    }
        .focusable()
        .semantics {
            contentDescription = label
            progressBarRangeInfo = ProgressBarRangeInfo(value, .04f..max)
            setProgress { target -> move(target); true }
        }
}

@Composable
private fun ComparisonHandle() {
    Surface(Modifier.size(44.dp), RoundedCornerShape(50), color = RcTheme.palette.accent,
        shadowElevation = 6.dp, border = androidx.compose.foundation.BorderStroke(1.dp, Color.White.copy(alpha = .6f))) {
        Box(contentAlignment = Alignment.Center) {
            // Dark glyph: the accent disc is light on every theme, so white lacked contrast.
            Icon(Icons.Default.DragHandle, null, tint = Color.Black.copy(alpha = .85f))
        }
    }
}

@Composable
private fun ComparisonLabel(label: String, modifier: Modifier = Modifier) {
    Text(label.uppercase(Locale.ROOT), modifier.background(Color.Black.copy(alpha = .72f), RcTheme.style.corner(8.dp))
        .padding(horizontal = 8.dp, vertical = 5.dp), color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Bold,
        maxLines = 1, overflow = TextOverflow.Ellipsis)
}

@Composable
internal fun ComparisonStrip(
    mode: ComparisonMode,
    onModeChange: (ComparisonMode) -> Unit,
    vertical: Boolean,
    onFlipAxis: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val p = RcTheme.palette
    Row(modifier.rcOverlaySurface(RcTheme.style.corner(18.dp))
        .horizontalScroll(rememberScrollState()).padding(horizontal = 5.dp, vertical = 3.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(3.dp)) {
        ComparisonMode.entries.forEach { option ->
            FilterChip(selected = mode == option, onClick = { onModeChange(option) },
                label = { Text(option.label, fontSize = 11.sp) },
                colors = FilterChipDefaults.filterChipColors(selectedContainerColor = p.accent.copy(alpha = .24f)))
        }
        if (mode == ComparisonMode.SCROLL_SWIPE) {
            TextButton(onClick = onFlipAxis, contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp)) {
                Text(if (vertical) "V" else "H", color = p.accent, fontWeight = FontWeight.Bold)
            }
        }
    }
}

private fun activeChapterTitle(positionMs: Long, chapters: List<ChapterMarker>): String? =
    chapters.filter { it.startMs <= positionMs }.maxByOrNull { it.startMs }?.title

internal fun chooseComparisonMode(vm: PlayerViewModel, mode: ComparisonMode, currentDivider: Float) {
    if (mode != ComparisonMode.OFF && currentDivider <= 0f) vm.setComparisonDivider(0.5f)
    vm.setComparisonMode(mode)
}
@Composable
private fun EnhancementToggle(
    label: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    enabled: Boolean = true,
) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f), color = RcTheme.palette.textPrimary, fontSize = 13.sp)
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            enabled = enabled,
        )
    }
}

@Composable
private fun ImmersiveBars() {
    val activity = LocalActivity.current
    val window = activity?.window ?: return
    val view = LocalView.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val configuration = LocalConfiguration.current
    val inMultiWindow = activity.isInMultiWindowMode
    DisposableEffect(
        window,
        view,
        lifecycleOwner,
        configuration.orientation,
        inMultiWindow,
    ) {
        if (inMultiWindow) return@DisposableEffect onDispose {}
        val controller = WindowCompat.getInsetsController(window, view)
        val previous = controller.systemBarsBehavior
        controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        // Returning to the app or closing a dialog brings the bars back, so hide them again.
        fun hideBars() = controller.hide(WindowInsetsCompat.Type.systemBars())
        val lifecycleObserver = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) hideBars()
        }
        val focusListener = ViewTreeObserver.OnWindowFocusChangeListener { hasFocus ->
            if (hasFocus) hideBars()
        }
        val treeObserver = view.viewTreeObserver
        if (treeObserver.isAlive) treeObserver.addOnWindowFocusChangeListener(focusListener)
        lifecycleOwner.lifecycle.addObserver(lifecycleObserver)
        hideBars()
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(lifecycleObserver)
            if (treeObserver.isAlive) treeObserver.removeOnWindowFocusChangeListener(focusListener)
            controller.systemBarsBehavior = previous
            controller.show(WindowInsetsCompat.Type.systemBars())
        }
    }
}

@Composable
private fun Landscape(
    state: PlayerUiState,
    vm: PlayerViewModel,
    exo: ExoPlayer?,
    playerView: PlayerView,
    back: () -> Unit,
    rotate: () -> Unit,
    picker: Picker?,
    pick: (Picker) -> Unit,
    closePicker: () -> Unit,
    panel: @Composable (Picker, Modifier) -> Unit,
    perksOpen: Boolean,
    setPerksOpen: (Boolean) -> Unit,
    modifier: Modifier,
    onEnterPip: (() -> Unit)?,
    onOpenCast: () -> Unit,
    castState: com.rcplayer.app.data.network.cast.DlnaCastState,
    gestureSettings: PlayerSettings,
    scrollVertical: Boolean,
    onFlipScrollAxis: () -> Unit,
    dialogOpen: Boolean = false,
) {
    ImmersiveBars()
    val p = RcTheme.palette
    val density = LocalDensity.current.density
    val style = RcTheme.style
    val playback = state.playback
    var visible by remember { mutableStateOf(true) }
    var pointerDown by remember { mutableStateOf(false) }
    val picking = picker != null
    val changeTray: (Boolean) -> Unit = {
        visible = true
        setPerksOpen(it)
    }
    var interaction by remember { mutableIntStateOf(0) }
    val hiddenControlsFocusRequester = remember { FocusRequester() }
    val playFocusRequester = remember { FocusRequester() }
    val locked = state.isControlsLocked
    val drawer = state.isQueueDrawerOpen
    val canHide = playback.isPlaying && playback.errorMessage == null && !locked &&
        !drawer && !picking && !perksOpen && !LocalOverflowMenuOpen.current.value &&
        !state.seekView && !pointerDown && !dialogOpen
    LaunchedEffect(visible, canHide, interaction) {
        if (visible && canHide) {
            delay(3500)
            visible = false
        }
    }
    LaunchedEffect(visible, locked, drawer, picking, perksOpen, playback.errorMessage) {
        if (visible && !locked && !drawer && !picking && !perksOpen && playback.errorMessage == null) {
            runCatching { playFocusRequester.requestFocus() }
        } else if (!visible && !locked && !drawer && !picking && !perksOpen) {
            runCatching { hiddenControlsFocusRequester.requestFocus() }
        }
    }
    LaunchedEffect(vm.keyboard.wakes) {
        visible = true
        interaction++
    }
    LaunchedEffect(visible) {
        if (!visible) vm.keyboard.browsing = false
    }
    val dismissalsAtEntry = remember(vm) { vm.keyboard.dismissals }
    LaunchedEffect(vm.keyboard.dismissals) {
        if (vm.keyboard.dismissals != dismissalsAtEntry) visible = false
    }
    val hiddenControlsKeys = Modifier
        .focusRequester(hiddenControlsFocusRequester)
        .onPreviewKeyEvent { event ->
            val keyCode = event.nativeKeyEvent.keyCode
            if (event.type == KeyEventType.KeyUp && (keyCode == AndroidKeyEvent.KEYCODE_DPAD_LEFT ||
                    keyCode == AndroidKeyEvent.KEYCODE_DPAD_RIGHT)
            ) {
                vm.stopHoldSeek()
            }
            val isDpadKey = keyCode in setOf(
                AndroidKeyEvent.KEYCODE_DPAD_LEFT,
                AndroidKeyEvent.KEYCODE_DPAD_RIGHT,
                AndroidKeyEvent.KEYCODE_DPAD_UP,
                AndroidKeyEvent.KEYCODE_DPAD_DOWN,
                AndroidKeyEvent.KEYCODE_DPAD_CENTER,
                AndroidKeyEvent.KEYCODE_ENTER,
                AndroidKeyEvent.KEYCODE_NUMPAD_ENTER,
            )
            if (visible) {
                if ((isDpadKey || keyCode == AndroidKeyEvent.KEYCODE_TAB) && event.type == KeyEventType.KeyDown) {
                    interaction++
                }
                return@onPreviewKeyEvent false
            }
            if (!isDpadKey || locked || drawer || picking || perksOpen) return@onPreviewKeyEvent false
            when (keyCode) {
                // Seeking leaves the controls away, so the arrows go on seeking.
                AndroidKeyEvent.KEYCODE_DPAD_LEFT, AndroidKeyEvent.KEYCODE_DPAD_RIGHT -> {
                    val tapMs = if (keyCode == AndroidKeyEvent.KEYCODE_DPAD_RIGHT) 10_000L else -10_000L
                    when {
                        event.type != KeyEventType.KeyDown -> Unit
                        event.nativeKeyEvent.repeatCount == 0 -> vm.seekBy(tapMs)
                        else -> vm.startHoldSeek(forward = tapMs > 0)
                    }
                }
                AndroidKeyEvent.KEYCODE_DPAD_CENTER,
                AndroidKeyEvent.KEYCODE_ENTER,
                AndroidKeyEvent.KEYCODE_NUMPAD_ENTER -> if (event.type == KeyEventType.KeyUp) {
                    vm.togglePlayPause()
                    visible = true
                }
                else -> if (event.type == KeyEventType.KeyUp) visible = true
            }
            true
        }
        .focusable(enabled = !visible && !locked && !drawer && !picking && !perksOpen)
    val densityObj = LocalDensity.current
    var landscapeControlsHeightPx by remember { mutableIntStateOf(0) }
    var landscapeComparisonHeightPx by remember { mutableIntStateOf(0) }
    var landscapeHeaderHeightPx by remember { mutableIntStateOf(0) }
    val landscapeControlsVisible = !locked && (visible || state.seekView) && !picking
    // Everything but the timeline.
    val chromeShown = visible && !state.seekView
    val chrome = animateFloatAsState(
        targetValue = if (chromeShown) 1f else 0f,
        animationSpec = tween(SEEK_FADE_MS),
        label = "controls during seek",
    )
    val landscapeComparisonVisible = playback.comparisonMode != ComparisonMode.OFF && !locked && !picking
    val safeBottomPx = WindowInsets.safeDrawing.getBottom(densityObj).toFloat()
    val landscapeControlsInsetPx = if (landscapeControlsVisible && landscapeControlsHeightPx > 0) {
        landscapeControlsHeightPx + with(densityObj) { 10.dp.toPx() } + safeBottomPx
    } else {
        0f
    }
    val landscapeComparisonBottomDp = if (landscapeControlsVisible && landscapeControlsHeightPx > 0) {
        with(densityObj) {
            (landscapeControlsHeightPx + 16.dp.toPx()).toDp()
        }
    } else {
        20.dp
    }
    val targetLandscapeSubtitleInsetPx = with(densityObj) {
        val gapPx = 8.dp.toPx()
        when {
            landscapeComparisonVisible -> {
                val comparisonFromBottomPx = landscapeComparisonBottomDp.toPx() + safeBottomPx + landscapeComparisonHeightPx
                maxOf(comparisonFromBottomPx, landscapeControlsInsetPx) + gapPx
            }
            landscapeControlsInsetPx > 0f -> landscapeControlsInsetPx + gapPx
            else -> 0f
        }
    }
    val animatedLandscapeSubtitleInsetPx by animateFloatAsState(
        targetValue = targetLandscapeSubtitleInsetPx,
        animationSpec = tween(style.transitionDurationMillis),
        label = "landscape subtitle clearance",
    )
    // The comparison dividers stay between the header and the bottom chrome or comparison strip.
    val landscapeCompareTopDp = with(densityObj) {
        if (landscapeControlsVisible && landscapeHeaderHeightPx > 0) {
            (WindowInsets.safeDrawing.getTop(densityObj) + 10.dp.toPx() + landscapeHeaderHeightPx + 8.dp.toPx()).toDp()
        } else {
            0.dp
        }
    }
    val landscapeCompareBottomDp = with(densityObj) {
        if (landscapeComparisonVisible) {
            (landscapeComparisonBottomDp.toPx() + safeBottomPx + landscapeComparisonHeightPx).toDp()
        } else {
            landscapeControlsInsetPx.toDp()
        }
    }
    Box(modifier.fillMaxSize().background(Color.Black).then(hiddenControlsKeys)
        .observeInteraction(
            onInteraction = { interaction++ },
            onPressedChanged = { pressed ->
                pointerDown = pressed
                if (!pressed) interaction++
            },
        )) {
        PlayerVideoSurface(
            playerView = playerView,
            exoPlayer = exo,
            state = state,
            vm = vm,
            wide = true,
            locked = locked,
            drawer = drawer,
            panelOpen = picking,
            gestureSettings = gestureSettings,
            scrollVertical = scrollVertical,
            showBuffering = locked || !visible || picking,
            controlsBottomInsetPx = animatedLandscapeSubtitleInsetPx,
            comparisonTopInset = landscapeCompareTopDp,
            comparisonBottomInset = landscapeCompareBottomDp,
            onSingleTap = {
                when {
                    picking -> closePicker()
                    perksOpen -> changeTray(false)
                    drawer -> vm.toggleQueueDrawer()
                    !locked && state.isSeeking -> {
                        vm.endSeekView()
                        visible = true
                    }
                    !locked -> visible = !visible
                }
            },
            onGestureSeek = { visible = false },
        )
        AnimatedVisibility(
            visible = landscapeControlsVisible,
            modifier = Modifier.fillMaxSize(),
            enter = fadeIn(tween(style.transitionDurationMillis)) +
                scaleIn(tween(style.transitionDurationMillis), initialScale = 0.985f),
            exit = fadeOut(tween(style.transitionDurationMillis)) +
                scaleOut(tween(style.transitionDurationMillis), targetScale = 0.99f),
        ) {
            val chromeRotationX by transition.animateFloat(
                transitionSpec = { tween(style.transitionDurationMillis) },
                label = "cinema HUD tilt",
            ) { shown -> if (shown == EnterExitState.Visible) 0f else -1.5f }
            Column(Modifier.fillMaxSize().graphicsLayer {
                rotationX = chromeRotationX
                cameraDistance = 30f * density
            }.drawBehind {
                drawRect(
                    Brush.verticalGradient(
                        0f to Color.Black.copy(alpha = .56f * chrome.value),
                        0.24f to Color.Transparent,
                        0.68f to Color.Transparent,
                        1f to Color.Black.copy(alpha = .74f),
                    ),
                )
            }.safeDrawingPadding().padding(horizontal = 16.dp, vertical = 10.dp)) {
                Row(
                    Modifier.faded({ chrome.value }, chromeShown)
                        .onSizeChanged { if (it.height > 0) landscapeHeaderHeightPx = it.height },
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Box(Modifier.rcOverlaySurface(CircleShape, backing = 0.62f)) {
                        Action(Icons.AutoMirrored.Filled.ArrowBack, "Back", back)
                    }
                    Title(playback, Modifier.weight(1f), wide = true)
                    if (playback.activeAiModelId != null || playback.aiErrorMessage != null) {
                        val aiTone = when {
                            playback.aiStandInName != null -> p.accent
                            playback.aiInferenceSlow -> p.warning
                            playback.aiErrorMessage != null -> p.error
                            else -> p.accent
                        }
                        Pill(playback.aiStatusBadge, tone = aiTone, onClick = { pick(Picker.AI) },
                            modifier = Modifier.widthIn(max = HEADER_BADGE_MAX_WIDTH))
                    } else if (playback.hdrUiState.statusBadge != "SDR VIDEO") {
                        Pill(playback.hdrUiState.statusBadge, onClick = { pick(Picker.HDR) },
                            modifier = Modifier.widthIn(max = HEADER_BADGE_MAX_WIDTH))
                    }
                    Row(
                        Modifier.rcOverlaySurface(RoundedCornerShape(24.dp), backing = 0.62f)
                            .padding(horizontal = 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        onEnterPip?.let { Action(Icons.Rounded.PictureInPictureAlt, "Picture in picture", it) }
                        CastAction(onClick = onOpenCast)
                        Action(Icons.Rounded.Lock, "Lock controls", { changeTray(false); vm.toggleControlsLock() })
                        Action(Icons.Rounded.FullscreenExit, "Portrait", rotate)
                    }
                }
                Box(Modifier.faded({ chrome.value }, chromeShown)) {
                    CastControlBar(castState, vm::toggleCastPlayback, vm::seekCastTo, vm::stopCasting, vm::dismissCastError)
                }
                Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                    if (playback.errorMessage == null) Transport(state, vm, chrome, chromeShown, playFocusRequester)
                }
                Column(Modifier.fillMaxWidth().onSizeChanged { if (it.height > 0) landscapeControlsHeightPx = it.height }) {
                    Timeline(state, vm, exo, compact = true)
                    Box(Modifier.faded({ chrome.value }, chromeShown)) { Tools(state, vm, pick, true, perksOpen, changeTray) }
                }
            }
        }
        if (!castState.isCasting && !castState.errorMessage.isNullOrBlank() && !locked && !picking && !visible) {
            CastControlBar(
                state = castState,
                onTogglePlayback = vm::toggleCastPlayback,
                onSeek = vm::seekCastTo,
                onStop = vm::stopCasting,
                onDismissError = vm::dismissCastError,
                modifier = Modifier.align(Alignment.TopCenter)
                    .safeDrawingPadding()
                    .padding(horizontal = 16.dp, vertical = 10.dp),
            )
        }
        // Retain the outgoing content until the slide-out finishes.
        var lastPicker by remember { mutableStateOf(picker) }
        if (picker != null) SideEffect { lastPicker = picker }
        AnimatedVisibility(
            picking,
            Modifier.align(Alignment.CenterEnd),
            enter = slideInHorizontally(tween(style.transitionDurationMillis)) { it / 12 } +
                fadeIn(tween(style.transitionDurationMillis)) +
                scaleIn(tween(style.transitionDurationMillis), initialScale = 0.975f),
            exit = slideOutHorizontally(tween(style.transitionDurationMillis)) { it / 12 } +
                fadeOut(tween(style.transitionDurationMillis)) +
                scaleOut(tween(style.transitionDurationMillis), targetScale = 0.985f),
        ) {
            val panelRotation by transition.animateFloat(
                transitionSpec = { tween(style.transitionDurationMillis) },
                label = "landscape panel depth turn",
            ) { visible -> if (visible == EnterExitState.Visible) 0f else -3f }
            val width = 336.dp
            Box(
                Modifier.width(width).fillMaxHeight().graphicsLayer {
                    rotationY = panelRotation
                    cameraDistance = 28f * density
                },
            ) {
                (picker ?: lastPicker)?.let { panel(it, Modifier.fillMaxSize()) }
            }
        }
        if (landscapeComparisonVisible) {
            ComparisonStrip(
                mode = playback.comparisonMode,
                onModeChange = { mode -> chooseComparisonMode(vm, mode, playback.comparisonDivider) },
                vertical = scrollVertical,
                onFlipAxis = onFlipScrollAxis,
                modifier = Modifier.align(Alignment.BottomCenter)
                    .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal))
                    .padding(bottom = landscapeComparisonBottomDp)
                    .faded({ if (state.seekView) 0f else 1f })
                    .onSizeChanged { if (it.height > 0) landscapeComparisonHeightPx = it.height },
            )
        }
        if (drawer) {
            Box(Modifier.matchParentSize().background(Color.Black.copy(alpha = .3f))
                .pointerInput(Unit) { detectTapGestures { vm.toggleQueueDrawer() } })
        }
        AnimatedVisibility(
            drawer,
            Modifier.align(Alignment.CenterEnd),
            enter = slideInHorizontally(tween(style.transitionDurationMillis)) { it / 10 } +
                fadeIn(tween(style.transitionDurationMillis)) +
                scaleIn(tween(style.transitionDurationMillis), initialScale = 0.97f),
            exit = slideOutHorizontally(tween(style.transitionDurationMillis)) { it / 10 } +
                fadeOut(tween(style.transitionDurationMillis)) +
                scaleOut(tween(style.transitionDurationMillis), targetScale = 0.985f),
        ) {
            val drawerRotation by transition.animateFloat(
                transitionSpec = { tween(style.transitionDurationMillis) },
                label = "playlist depth turn",
            ) { visible -> if (visible == EnterExitState.Visible) 0f else -2.5f }
            val drawerWidth = rememberDeviceLayoutProfile().landscapeQueueDrawerWidth
            Box(
                Modifier.fillMaxHeight().width(drawerWidth).graphicsLayer {
                    rotationY = drawerRotation
                    cameraDistance = 28f * density
                },
            ) {
                Column(Modifier.fillMaxSize().rcOverlaySurface(RcTheme.style.corner(0.dp), backing = 0.96f)
                    // Taps on the heading and margins must not reach the tap-to-close layer behind.
                    .pointerInput(Unit) { detectTapGestures {} }
                    .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Vertical + WindowInsetsSides.End))
                    .padding(horizontal = 12.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        QueueHeading("Playlist", state.queue.items.size, Modifier.weight(1f))
                        Action(Icons.Default.Close, "Close playlist", vm::toggleQueueDrawer)
                    }
                    LazyColumn(state = rememberLazyListState(state.queue.currentIndex.coerceAtLeast(0))) {
                        queueRows(state, vm, upcomingFirst = false)
                    }
                }
            }
        }
    }
}

internal fun canSkipNextOnError(state: PlayerUiState): Boolean =
    state.queue.hasNext || loopsQueue(state)

@Composable
private fun BoxScope.Status(state: PlayerUiState, vm: PlayerViewModel, showBuffering: Boolean = true) {
    val p = RcTheme.palette
    val error = state.playback.errorMessage
    if (error != null) {
        val canSkipNext = canSkipNextOnError(state)
        Column(Modifier.align(Alignment.Center).padding(horizontal = 20.dp).widthIn(max = 380.dp)
            .rcOverlaySurface(RcTheme.style.corner(16.dp), backing = 0.94f).padding(12.dp),
            horizontalAlignment = Alignment.CenterHorizontally) {
            Text(error, color = p.error, maxLines = 3, overflow = TextOverflow.Ellipsis)
            Row {
                TextButton(onClick = vm::retryPlayback) { Text("Retry", color = p.accent) }
                TextButton(onClick = vm::playNext, enabled = canSkipNext) {
                    Text("Skip Next", color = if (canSkipNext) p.accent else p.textMuted)
                }
            }
        }
    } else if (showBuffering && state.playback.isBuffering) {
        CircularProgressIndicator(Modifier.align(Alignment.Center).size(32.dp), color = p.accent)
    }
}

@Composable
internal fun BoxScope.PortraitCinemaStatus(
    state: PlayerUiState,
    vm: PlayerViewModel,
    visible: Boolean,
    onPick: (Picker) -> Unit = {},
    onHeightChanged: (Int) -> Unit = {},
) {
    val p = RcTheme.palette
    val playback = state.playback
    AnimatedVisibility(
        visible = visible,
        modifier = Modifier.align(Alignment.TopStart).fillMaxWidth().onSizeChanged { if (it.height > 0) onHeightChanged(it.height) },
        enter = fadeIn(tween(140)),
        exit = fadeOut(tween(120)),
    ) {
        Row(
            Modifier.fillMaxWidth().background(Brush.verticalGradient(listOf(Color.Black.copy(alpha = .76f), Color.Transparent)))
                .padding(start = 8.dp, end = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            // The title is already shown under the video; over it, only the badges and lock are needed.
            Row(
                Modifier.weight(1f).horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(5.dp, Alignment.End),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Pill(playback.hdrUiState.statusBadge, onClick = { onPick(Picker.HDR) })
                if (playback.activeAiModelId != null || playback.aiErrorMessage != null) {
                    val aiTone = when {
                        playback.aiStandInName != null -> p.accent
                        playback.aiInferenceSlow -> p.warning
                        playback.aiErrorMessage != null -> p.error
                        else -> p.accent
                    }
                    Pill(playback.aiStatusBadge, tone = aiTone, onClick = { onPick(Picker.AI) })
                }
            }
            Action(Icons.Default.Lock, "Lock controls", vm::toggleControlsLock)
        }
    }
}

@Composable
private fun BoxScope.LockShield(onUnlock: () -> Unit) {
    var messageVisible by remember { mutableStateOf(false) }
    LaunchedEffect(messageVisible) {
        if (messageVisible) {
            delay(2_500)
            messageVisible = false
        }
    }
    Box(
        Modifier.fillMaxSize().background(Color.Black.copy(alpha = .035f))
            .pointerInput(Unit) { detectTapGestures { messageVisible = true } },
    )
    AnimatedVisibility(
        visible = messageVisible,
        modifier = Modifier.align(Alignment.Center),
        enter = fadeIn(tween(120)),
        exit = fadeOut(tween(220)),
    ) {
        // The whole pill is the unlock target, at least 48dp tall.
        Box(
            Modifier.rcOverlaySurface(RcTheme.style.corner(24.dp), backing = 0.9f)
                .heightIn(min = 48.dp).clickable(onClick = onUnlock).padding(horizontal = 18.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                "Screen Locked · Tap to unlock",
                color = Color.White,
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
            )
        }
    }
}

internal fun Modifier.observeInteraction(
    onInteraction: () -> Unit,
    onPressedChanged: (Boolean) -> Unit = {},
): Modifier = composed {
    val currentAction by rememberUpdatedState(onInteraction)
    val currentPressed by rememberUpdatedState(onPressedChanged)
    pointerInput(Unit) {
        awaitEachGesture {
            awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Final)
            currentPressed(true)
            currentAction()
            try {
                while (true) {
                    val event = awaitPointerEvent(PointerEventPass.Final)
                    if (event.changes.none { it.pressed }) break
                }
            } finally {
                currentPressed(false)
            }
        }
    }
}

internal fun source(item: VideoItem) = listOfNotNull(item.resolutionLabel, item.sourceType.name).joinToString(" · ")

@Composable
internal fun Title(playback: PlaybackState, modifier: Modifier, wide: Boolean = false) {
    val p = RcTheme.palette
    Column(modifier) {
        Text(playback.currentItem?.title.orEmpty(), color = p.textPrimary, fontSize = if (wide) 16.sp else 19.sp,
            fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
        val details = listOfNotNull(playback.currentItem?.let(::source),
            "PREFETCHED NEXT".takeIf { !wide && playback.isNextPrefetched })
        Text(details.joinToString(" · "), color = p.textMuted, fontSize = 11.sp, maxLines = 1)
    }
}

private val HEADER_BADGE_MAX_WIDTH = 220.dp

/** Below this width the 16:9 picture is shorter than the controls, so they go under it. */
private const val MIN_OVERLAY_CONTROLS_WIDTH_DP = 352

@Composable
internal fun Pill(
    label: String,
    tone: Color = RcTheme.palette.accent,
    onClick: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    val p = RcTheme.palette
    val shape = RcTheme.style.corner(10.dp)
    val badge: @Composable () -> Unit = {
        Text(
            label,
            Modifier
                .clip(shape)
                .background(p.card.copy(alpha = .92f), shape)
                .border(0.75.dp, tone.copy(alpha = 0.35f), shape)
                .padding(horizontal = 9.dp, vertical = 5.dp),
            tone,
            fontSize = chromeSp(11f),
            // The theme's line height would still follow the full font scale and grow the badge.
            lineHeight = chromeSp(15f),
            fontWeight = FontWeight.Bold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
    if (onClick != null) {
        // The badge is only about 26dp tall; the tappable row keeps the 48dp touch target.
        Box(modifier.heightIn(min = 48.dp).clickable(onClick = onClick), contentAlignment = Alignment.Center) { badge() }
    } else {
        Box(modifier) { badge() }
    }
}

@Composable
internal fun Action(
    icon: ImageVector,
    label: String,
    click: () -> Unit,
    enabled: Boolean = true,
    source: MutableInteractionSource? = null,
) {
    val p = RcTheme.palette
    IconButton(onClick = click, enabled = enabled, interactionSource = source) {
        Icon(icon, label, tint = if (enabled) p.textPrimary else p.textMuted.copy(alpha = .45f))
    }
}

@Composable
internal fun PortraitPlaybackControls(
    state: PlayerUiState,
    vm: PlayerViewModel,
    exoPlayer: ExoPlayer?,
    /** Whether anything here may show at all; the timeline also shows by itself during a seek. */
    allowed: Boolean,
    /** The person has the controls up. */
    open: Boolean,
    pick: (Picker) -> Unit,
    modifier: Modifier = Modifier,
    scrim: Boolean = true,
) {
    val chromeShown = open && !state.seekView
    val chrome = animateFloatAsState(
        targetValue = if (chromeShown) 1f else 0f,
        animationSpec = tween(SEEK_FADE_MS),
        label = "controls during seek",
    )
    AnimatedVisibility(
        visible = allowed && (open || state.seekView),
        modifier = modifier,
        enter = fadeIn(tween(150)) + slideInVertically(tween(180)) { it / 8 },
        exit = fadeOut(tween(120)) + slideOutVertically(tween(120)) { it / 12 },
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .then(
                    if (scrim) {
                        Modifier.background(
                            Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.88f))),
                        )
                    } else {
                        Modifier
                    },
                )
                .padding(horizontal = if (scrim) 10.dp else 0.dp, vertical = if (scrim) 2.dp else 8.dp),
            verticalArrangement = Arrangement.spacedBy(0.dp),
            // The transport row stops at a phone-like width, so centre it under a wide video.
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Timeline(state, vm, exoPlayer, compact = true)
            Transport(state, vm, chrome, chromeShown, inVideoOverlay = true)
            Box(Modifier.faded({ chrome.value }, chromeShown)) {
                Tools(state, vm, pick, wide = scrim, perksOpen = false, setPerksOpen = {})
            }
        }
    }
}

@Composable
private fun Transport(
    state: PlayerUiState,
    vm: PlayerViewModel,
    chrome: State<Float>,
    chromeShown: Boolean,
    playFocusRequester: FocusRequester? = null,
    inVideoOverlay: Boolean = playFocusRequester != null,
) {
    val p = RcTheme.palette
    val haptics = LocalHapticFeedback.current
    val overlayStyle = inVideoOverlay || playFocusRequester != null
    val layout = rememberDeviceLayoutProfile()
    val isLandscapeOverlay = playFocusRequester != null
    val profileButtonSize = layout.playerControlButtonSize
    val buttonSize = when {
        isLandscapeOverlay && layout.widthDp >= 600 -> (profileButtonSize + 2.dp).coerceAtLeast(70.dp)
        isLandscapeOverlay -> (profileButtonSize - 4.dp).coerceAtLeast(62.dp)
        inVideoOverlay -> (profileButtonSize - 8.dp).coerceAtLeast(50.dp)
        else -> profileButtonSize
    }
    val secondarySize = if (isLandscapeOverlay && layout.widthDp >= 600) 54.dp else 48.dp
    val secondaryIconSize = if (isLandscapeOverlay && layout.widthDp >= 600) 25.dp else 22.dp
    val style = RcTheme.style
    val look = transportLook(style.surface, p)
    @Composable
    fun Secondary(
        icon: ImageVector,
        label: String,
        click: () -> Unit,
        enabled: Boolean = true,
        source: MutableInteractionSource? = null,
        placement: Modifier = Modifier.faded({ chrome.value }, chromeShown),
    ) {
        Box(placement) {
            if (overlayStyle) {
                FilledIconButton(
                    onClick = {
                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        click()
                    },
                    enabled = enabled,
                    interactionSource = source,
                    modifier = Modifier
                        .size(secondarySize)
                        .border(0.75.dp, Color.White.copy(alpha = if (enabled) 0.22f else 0.08f), look.secondaryShape),
                    shape = look.secondaryShape,
                    colors = IconButtonDefaults.filledIconButtonColors(
                        containerColor = look.secondaryContainer,
                        contentColor = Color.White,
                        disabledContainerColor = look.secondaryContainer.copy(alpha = look.secondaryContainer.alpha / 2f),
                        disabledContentColor = Color.White.copy(alpha = .4f),
                    ),
                ) { Icon(icon, label, Modifier.size(secondaryIconSize)) }
            } else {
                Action(icon, label, click, enabled, source)
            }
        }
    }
    // A skip button in use stays touchable while unseen, so it can be held or tapped again.
    var skipInUse by remember { mutableStateOf(false) }
    LaunchedEffect(state.seekView) { if (!state.seekView) skipInUse = false }
    // A tap skips 10 s; holding the button runs through the video until the finger lifts.
    @Composable
    fun Skip(icon: ImageVector, label: String, forward: Boolean) {
        val source = remember { MutableInteractionSource() }
        var holding by remember { mutableStateOf(false) }
        val holdDelayMs = LocalViewConfiguration.current.longPressTimeoutMillis
        LaunchedEffect(source, vm) {
            source.interactions.filterIsInstance<PressInteraction>().collectLatest { press ->
                if (press is PressInteraction.Cancel) holding = false
                if (press !is PressInteraction.Press) return@collectLatest
                holding = false
                skipInUse = true
                delay(holdDelayMs)
                holding = true
                haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                try {
                    vm.startHoldSeek(forward)
                    awaitCancellation()
                } finally {
                    vm.stopHoldSeek()
                }
            }
        }
        Secondary(icon, label, {
            // The release that ends a hold must not also skip.
            if (holding) holding = false else vm.seekBy(if (forward) 10_000 else -10_000)
        }, source = source, placement = Modifier.faded({ chrome.value }, chromeShown || skipInUse))
    }
    val rowModifier = if (isLandscapeOverlay) {
        Modifier
            .fillMaxWidth(0.78f)
            .widthIn(max = 860.dp)
            .heightIn(min = 72.dp)
            .focusGroup()
    } else {
        Modifier
            .widthIn(max = 520.dp)
            .fillMaxWidth()
            .heightIn(min = if (overlayStyle) 56.dp else 64.dp)
            .focusGroup()
    }
    Row(
        modifier = rowModifier,
        horizontalArrangement = if (isLandscapeOverlay) Arrangement.SpaceBetween else Arrangement.SpaceEvenly,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Skip(Icons.Rounded.Replay10, "Back 10 seconds", forward = false)
        Secondary(Icons.Rounded.SkipPrevious, "Previous", vm::playPrevious, state.queue.hasPrevious || loopsQueue(state))
        var playButtonModifier: Modifier = Modifier.size(buttonSize)
        if (playFocusRequester != null) playButtonModifier = playButtonModifier.focusRequester(playFocusRequester)
        if (style.surface == RcSurfaceKind.NEUMORPHIC) {
            playButtonModifier = playButtonModifier.rcSoftShadow(look.playShape)
        }
        val ring = look.ring ?: if (playFocusRequester != null) Color.White.copy(alpha = .28f) else null
        if (ring != null) playButtonModifier = playButtonModifier.border(1.dp, ring, look.playShape)
        Box(Modifier.faded({ chrome.value }, chromeShown)) {
            FilledIconButton(
                onClick = {
                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    vm.togglePlayPause()
                },
                modifier = playButtonModifier,
                shape = look.playShape,
                colors = IconButtonDefaults.filledIconButtonColors(containerColor = look.playContainer, contentColor = look.playContent),
            ) {
                val glyph = if (look.playContainer == Color.Transparent) 36.dp else 30.dp
                AnimatedContent(
                    targetState = when {
                        state.playback.isBuffering -> 0
                        state.playback.isPlaying -> 1
                        else -> 2
                    },
                    transitionSpec = {
                        (scaleIn(spring(dampingRatio = 0.6f, stiffness = 600f), initialScale = 0.4f) + fadeIn(tween(90))) togetherWith
                            (scaleOut(tween(90), targetScale = 0.4f) + fadeOut(tween(90)))
                    },
                    contentAlignment = Alignment.Center,
                    label = "play pause",
                ) { face ->
                    when (face) {
                        0 -> CircularProgressIndicator(
                            modifier = Modifier.size(26.dp),
                            color = look.playContent,
                            strokeWidth = 2.5.dp,
                        )
                        1 -> Icon(Icons.Rounded.Pause, "Pause", Modifier.size(glyph))
                        else -> Icon(Icons.Rounded.PlayArrow, "Play", Modifier.size(glyph))
                    }
                }
            }
        }
        Secondary(Icons.Rounded.SkipNext, "Next", vm::playNext, state.queue.hasNext || loopsQueue(state))
        Skip(Icons.Rounded.Forward10, "Forward 10 seconds", forward = true)
    }
}

private class TransportLook(
    val playShape: Shape,
    val playContainer: Color,
    val playContent: Color,
    val ring: Color?,
    val secondaryShape: Shape,
    val secondaryContainer: Color,
)

private fun transportLook(kind: RcSurfaceKind, p: RcPalette): TransportLook {
    val dim = Color(0x990A0D14)
    val round = CircleShape
    return when (kind) {
        RcSurfaceKind.FROSTED -> TransportLook(round, Color(0xA6141926), Color.White, Color.White.copy(alpha = .34f), round, Color(0x8A0E121C))
        RcSurfaceKind.LIQUID -> TransportLook(round, Color.White.copy(alpha = .22f), Color.White, Color.White.copy(alpha = .48f), round, Color.White.copy(alpha = .13f))
        RcSurfaceKind.TONAL -> TransportLook(RoundedCornerShape(30), p.accent, p.onAccent, null, RoundedCornerShape(35), p.card.copy(alpha = .85f))
        RcSurfaceKind.ONE_UI -> TransportLook(round, p.accent, p.onAccent, null, round, dim)
        RcSurfaceKind.SOFT -> TransportLook(RoundedCornerShape(38), p.accent, p.onAccent, null, RoundedCornerShape(38), dim)
        RcSurfaceKind.GROUPED -> TransportLook(round, Color(0x880B0E14), Color.White, Color.White.copy(alpha = .26f), round, Color(0x660B0E14))
        RcSurfaceKind.FLAT -> TransportLook(round, Color(0x88000000), p.accent, p.accent.copy(alpha = .7f), round, Color(0x55000000))
        RcSurfaceKind.HUD -> TransportLook(CutCornerShape(28), p.accent, p.onAccent, null, CutCornerShape(28), dim)
        RcSurfaceKind.CINEMA -> TransportLook(round, Color.White, Color.Black, null, round, Color(0x72000000))
        RcSurfaceKind.NEUMORPHIC -> TransportLook(round, p.cardElevated, p.accent, null, round, p.card)
    }
}

private fun shortTimestamp(ms: Long): String {
    val seconds = ms.coerceAtLeast(0) / 1_000
    return if (seconds >= 3_600) {
        String.format(Locale.ROOT, "%02d:%02d:%02d", seconds / 3_600, seconds / 60 % 60, seconds % 60)
    } else {
        String.format(Locale.ROOT, "%02d:%02d", seconds / 60, seconds % 60)
    }
}

private fun signedDelta(ms: Long): String {
    val value = shortTimestamp(kotlin.math.abs(ms))
    return if (ms < 0) "−$value" else "+$value"
}

@Composable
internal fun Frame(bytes: ByteArray?, modifier: Modifier) {
    val image by produceState<androidx.compose.ui.graphics.ImageBitmap?>(null, bytes) {
        if (bytes == null) {
            value = null
        } else {
            value = withContext(Dispatchers.Default) {
                BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap()
            }
        }
    }
    Box(modifier.clip(RcTheme.style.corner(6.dp)).background(RcTheme.palette.cardElevated),
        contentAlignment = Alignment.Center) {
        image?.let { Image(it, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
            ?: Icon(Icons.Default.Movie, null, tint = RcTheme.palette.textMuted)
    }
}

@Composable
private fun Timeline(
    state: PlayerUiState,
    vm: PlayerViewModel,
    exoPlayer: ExoPlayer?,
    compact: Boolean = false,
) {
    IsolatedPlayerTimeline(
        positionMsFlow = vm.positionMs,
        durationMs = state.playback.durationMs,
        chapters = state.playback.chapters,
        abLoopStartMs = state.playback.abLoopStartMs,
        abLoopEndMs = state.playback.abLoopEndMs,
        scrubPreviewEnabled = state.scrubPreviewEnabled,
        scrubPreviewBytes = state.scrubPreviewBytes,
        scrubOriginMs = state.scrubOriginMs,
        exoPlayer = exoPlayer,
        isBuffering = state.playback.isBuffering,
        compact = compact,
        onSeek = vm::seekTo,
        onScrubStart = vm::beginScrub,
        onScrubMove = vm::updateScrub,
        onScrubFinish = vm::finishScrub,
        onScrubCancel = vm::cancelScrub,
    )
}

@Composable
private fun IsolatedPlayerTimeline(
    positionMsFlow: StateFlow<Long>,
    durationMs: Long,
    chapters: List<ChapterMarker>,
    abLoopStartMs: Long?,
    abLoopEndMs: Long?,
    scrubPreviewEnabled: Boolean,
    scrubPreviewBytes: ByteArray?,
    scrubOriginMs: Long?,
    exoPlayer: ExoPlayer?,
    isBuffering: Boolean,
    compact: Boolean,
    onSeek: (Long) -> Unit,
    onScrubStart: () -> Unit,
    onScrubMove: (Long) -> Unit,
    onScrubFinish: (Long) -> Unit,
    onScrubCancel: () -> Unit,
) {
    val positionMs by positionMsFlow.collectAsStateWithLifecycle()
    val bufferedPositionMs = remember(positionMs, durationMs, isBuffering, exoPlayer) {
        (exoPlayer?.bufferedPosition ?: 0L).coerceAtLeast(0L)
    }
    val p = RcTheme.palette
    val loopRange = if (abLoopStartMs != null && abLoopEndMs != null && abLoopEndMs > abLoopStartMs) {
        abLoopStartMs..abLoopEndMs
    } else null
    CinemaSeekBar(
        positionMs = positionMs,
        durationMs = durationMs,
        compact = compact,
        bufferedPositionMs = bufferedPositionMs,
        loopRange = loopRange,
        chapters = chapters,
        onSeek = onSeek,
        onScrubStart = onScrubStart,
        onScrubMove = onScrubMove,
        onScrubFinish = onScrubFinish,
        onScrubCancel = onScrubCancel,
    ) { target ->
        Column(
            Modifier.rcOverlaySurface(RcTheme.style.corner(10.dp), backing = 0.92f).padding(5.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            if (scrubPreviewEnabled) Frame(scrubPreviewBytes, Modifier.size(120.dp, 68.dp))
            activeChapterTitle(target, chapters)?.let { title ->
                Text(title, color = p.accent, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            val deltaBaseMs = scrubOriginMs ?: positionMs
            Text(
                "${shortTimestamp(target)}  (${signedDelta(target - deltaBaseMs)})",
                color = p.textPrimary,
                fontWeight = FontWeight.SemiBold,
                fontSize = 12.sp,
                style = LocalTextStyle.current.copy(fontFeatureSettings = "tnum"),
            )
        }
    }
}
/** Whether the toolbar's "More" menu is open; the auto-hide timers wait while it is. */
private val LocalOverflowMenuOpen = compositionLocalOf { mutableStateOf(false) }

@Composable
private fun Tools(
    state: PlayerUiState,
    vm: PlayerViewModel,
    pick: (Picker) -> Unit,
    wide: Boolean,
    perksOpen: Boolean,
    setPerksOpen: (Boolean) -> Unit,
) {
    val playback = state.playback
    val overflowMenu = LocalOverflowMenuOpen.current
    DisposableEffect(overflowMenu) { onDispose { overflowMenu.value = false } }
    val tools = listOf(
        PlayerTool("speed", "Speed", Icons.Rounded.Speed, playback.speed != 1f),
        PlayerTool("audio", "Audio", Icons.Rounded.Audiotrack,
            playback.eqPreset != EqPreset.FLAT || playback.audioDelayMs != 0 || playback.audioBoostDb > 0),
        PlayerTool("subs", "Subs", Icons.Rounded.Subtitles,
            playback.subtitleTracks.any { it.selected } || playback.externalSubtitleUri != null),
        PlayerTool(
            "resize", playback.resizeMode.shortLabel, Icons.Rounded.AspectRatio, playback.resizeMode != ResizeMode.FIT,
            choices = ResizeMode.entries.map {
                PlayerTool("resize:${it.name}", it.label, Icons.Rounded.AspectRatio, playback.resizeMode == it)
            },
        ),
        PlayerTool("compare", "Compare", Icons.Rounded.CompareArrows, playback.comparisonMode != ComparisonMode.OFF),
        PlayerTool("picture", "Picture", Icons.Rounded.Tune,
            playback.vividEnabled || playback.sharpenEnabled || playback.upscaleEnabled),
        PlayerTool("ai", "AI", Icons.Rounded.AutoAwesome, playback.activeAiModelId != null),
        PlayerTool("playlist", "Playlist", Icons.AutoMirrored.Rounded.QueueMusic, state.isQueueDrawerOpen),
    )
    FloatingPlayerToolbar(
        tools = tools,
        onToolSelected = { id ->
            if (id.startsWith("resize:")) {
                vm.setResizeMode(ResizeMode.valueOf(id.removePrefix("resize:")))
            } else when (id) {
                "resize" -> vm.cycleResizeMode()
                "compare" -> chooseComparisonMode(
                    vm,
                    if (playback.comparisonMode == ComparisonMode.OFF) ComparisonMode.SPLIT_VERTICAL else ComparisonMode.OFF,
                    playback.comparisonDivider,
                )
                "playlist" -> {
                    setPerksOpen(false)
                    vm.toggleQueueDrawer()
                }
                else -> pick(Picker.valueOf(id.uppercase(Locale.ROOT)))
            }
        },
        // Choice menus keep the controls on screen.
        onChoicesOpenChange = { overflowMenu.value = it },
        modifier = Modifier.fillMaxWidth().padding(top = if (wide) 2.dp else 8.dp),
    )
}
@Composable
internal fun QueueHeading(title: String, count: Int, modifier: Modifier = Modifier) {
    Row(modifier.fillMaxWidth().padding(vertical = 14.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(title, Modifier.weight(1f), RcTheme.palette.textPrimary, fontWeight = FontWeight.Bold)
        Pill("PLAYLIST · $count")
    }
}

internal fun LazyListScope.queueRows(state: PlayerUiState, vm: PlayerViewModel, upcomingFirst: Boolean) {
    val queue = state.queue
    if (queue.items.isEmpty()) {
        item(key = "empty_queue") {
            Text("Playlist empty", color = RcTheme.palette.textMuted, fontSize = 13.sp)
        }
        return
    }
    val start = if (upcomingFirst) (queue.currentIndex + 1).coerceAtLeast(0) else 0
    items(
        count = queue.items.size,
        key = { offset ->
            val index = (start + offset) % queue.items.size
            "${index}_${queue.items[index].id}"
        },
    ) { offset ->
        val index = (start + offset) % queue.items.size
        val item = queue.items[index]
        val p = RcTheme.palette
        val next = index == queue.currentIndex + 1 && queue.hasNext
        val error = queue.failedItemReasons[item.id]
        Row(Modifier.fillMaxWidth()
            .rcSurface(
                highlighted = index == queue.currentIndex,
                interaction = Modifier.clickable { vm.selectQueueIndex(index) },
            ).padding(9.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            if (next && state.upNextThumbnail != null) {
                Frame(state.upNextThumbnail, Modifier.size(72.dp, 42.dp))
            } else {
                // Every queued video gets its own frame, not only the next one.
                PosterVideoThumbnail(
                    videoUri = item.uri,
                    sourceType = item.sourceType,
                    modifier = Modifier.size(72.dp, 42.dp).clip(RcTheme.style.corner(6.dp)),
                )
            }
            Column(Modifier.weight(1f)) {
                Text(item.title, color = p.textPrimary, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(error ?: if (next && state.playback.isNextPrefetched) "Prefetched" else source(item),
                    color = if (error != null) p.error else p.textMuted, fontSize = 11.sp,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            if (next) Pill("NEXT") else if (index == queue.currentIndex) Pill("CURRENT")
        }
        Spacer(Modifier.height(6.dp))
    }
}

@Composable
private fun LivePanel(
    picker: Picker,
    state: PlayerUiState,
    vm: PlayerViewModel,
    onOpenSettingsLab: () -> Unit,
    onPickExternalSubtitle: (() -> Unit)?,
    onPickLocalSubtitleFolder: (() -> Unit)?,
    pick: (Picker) -> Unit,
    close: () -> Unit,
    modifier: Modifier,
    gesturesEnabled: Boolean,
    onToggleGestures: () -> Unit,
    subtitleQuery: String,
    onSubtitleQueryChange: (String) -> Unit,
) {
    val playback = state.playback
    val p = RcTheme.palette
    val casting = vm.castState.collectAsStateWithLifecycle().value.isCasting
    PanelFrame(picker.title, close, modifier) {
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            val logicalTabs = listOf(
                "Picture" to Picker.PICTURE,
                "AI" to Picker.AI,
                "Audio" to Picker.AUDIO,
                "Subtitles" to Picker.SUBS,
                "Playback" to Picker.SPEED,
            )
            logicalTabs.forEach { (label, destination) ->
                val selected = when (label) {
                    "Picture" -> picker == Picker.PICTURE || picker == Picker.HDR
                    "Playback" -> picker in setOf(Picker.SPEED, Picker.DECODER, Picker.SLEEP, Picker.LOOP, Picker.STATS)
                    else -> picker == destination
                }
                // The strip is wider than the panel, so the open tab has to scroll itself into view.
                val intoView = remember { BringIntoViewRequester() }
                LaunchedEffect(selected) { if (selected) intoView.bringIntoView() }
                FilterChip(
                    selected = selected,
                    onClick = { pick(destination) },
                    label = { Text(label) },
                    modifier = Modifier.bringIntoViewRequester(intoView),
                )
            }
        }
        key(picker) {
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(bottom = 16.dp)) {
                when (picker) {
                    Picker.SPEED -> {
                        Text("Playback speed", color = p.textPrimary, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                        if (casting) {
                            CastUnavailableNote("Speed can't be changed while casting.")
                        } else {
                            PlayerViewModel.speeds.forEach { speed ->
                                Option("$speed×", playback.speed == speed) { vm.setSpeed(speed) }
                            }
                        }
                        Text("Decoder mode", Modifier.padding(top = 12.dp), p.textPrimary, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                        DecoderMode.entries.forEach { decoder ->
                            Option(decoder.label, playback.decoderMode == decoder) { vm.setDecoderMode(decoder) }
                        }
                        Row(Modifier.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text("Gesture mode", color = p.textPrimary, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                                Text("Seek, adjust brightness and volume, and zoom with gestures.", color = p.textMuted, fontSize = 11.sp)
                            }
                            Switch(checked = gesturesEnabled, onCheckedChange = { onToggleGestures() })
                        }
                        var seekSensitivitySlider by remember(state.gestureSettings.seekSensitivityPercent) {
                            mutableFloatStateOf(state.gestureSettings.seekSensitivityPercent.toFloat())
                        }
                        Column(Modifier.fillMaxWidth().padding(top = 8.dp)) {
                            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                Text("Seek sensitivity", Modifier.weight(1f), p.textPrimary, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold)
                                Text(
                                    "${seekSensitivitySlider.roundToInt()}%",
                                    color = p.accent,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Bold,
                                )
                            }
                            Slider(
                                value = seekSensitivitySlider,
                                onValueChange = { raw ->
                                    seekSensitivitySlider = ((raw / 5f).roundToInt() * 5).coerceIn(25, 300).toFloat()
                                },
                                onValueChangeFinished = {
                                    vm.setSeekSensitivityPercent(seekSensitivitySlider.roundToInt())
                                },
                                valueRange = 25f..300f,
                            )
                            Text(
                                "Scales finger swipe speed and accelerating keyboard / hold seek.",
                                color = p.textMuted,
                                fontSize = 11.sp,
                            )
                        }
                        Column(Modifier.fillMaxWidth().padding(top = 8.dp)
                            .rcSurface(RcTheme.style.corner(12.dp)).padding(10.dp)) {
                            Text("GESTURE MAP", color = p.accent, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                            Text("Double tap left / right · seek ${state.gestureSettings.doubleTapSeekSeconds} sec", color = p.textPrimary, fontSize = 11.sp, modifier = Modifier.padding(top = 4.dp))
                            Text("Swipe vertically · brightness / volume", color = p.textPrimary, fontSize = 11.sp)
                            Text("Swipe horizontally · velocity-sensitive scrub", color = p.textPrimary, fontSize = 11.sp)
                            Text("Hold skip or ← / → · accelerates the longer you hold", color = p.textPrimary, fontSize = 11.sp)
                        }
                        Text("MKV chapters", Modifier.padding(top = 14.dp), p.textPrimary, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                        if (playback.chapters.isEmpty()) {
                            Text("No chapters in this file", color = p.textMuted, fontSize = 11.sp, modifier = Modifier.padding(vertical = 6.dp))
                        } else {
                            playback.chapters.forEach { chapter ->
                                Row(Modifier.fillMaxWidth().clickable { vm.seekTo(chapter.startMs) }
                                    .heightIn(min = 48.dp).padding(horizontal = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                                    Text(shortTimestamp(chapter.startMs), color = p.accent, fontSize = 11.sp,
                                        style = LocalTextStyle.current.copy(fontFeatureSettings = "tnum"), modifier = Modifier.width(58.dp))
                                    Text(chapter.title.ifBlank { "Chapter" }, color = p.textPrimary, fontSize = 12.sp,
                                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                            }
                        }
                        Text("Repeat", Modifier.padding(top = 12.dp), p.textPrimary, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                        RepeatMode.entries.forEach { mode ->
                            Option(mode.label, playback.repeatMode == mode) { vm.setRepeatMode(mode) }
                        }
                        if (casting) CastUnavailableNote("A–B loop isn't available while casting.")
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            // The default padding leaves no room for the words in a narrow panel.
                            val tight = PaddingValues(horizontal = 6.dp, vertical = 8.dp)
                            OutlinedButton(onClick = vm::setAbLoopStart, enabled = !casting, modifier = Modifier.weight(1f),
                                contentPadding = tight) { Text("Set A", maxLines = 1) }
                            OutlinedButton(onClick = vm::setAbLoopEnd, enabled = !casting, modifier = Modifier.weight(1f),
                                contentPadding = tight) { Text("Set B", maxLines = 1) }
                            OutlinedButton(onClick = vm::clearAbLoop, modifier = Modifier.weight(1f),
                                contentPadding = tight) { Text("Clear", maxLines = 1) }
                        }
                        StatRow("A / B", "${playback.abLoopStartMs?.let(::shortTimestamp) ?: "—"} / ${playback.abLoopEndMs?.let(::shortTimestamp) ?: "—"}")
                        Text("Sleep timer", Modifier.padding(top = 12.dp), p.textPrimary, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            FilterChip(selected = state.sleepTimerRemainingSec == null && !state.sleepTimerEndOfVideo,
                                onClick = { vm.setSleepTimerMinutes(null) }, label = { Text("Off") })
                            listOf(15, 30, 45, 60).forEach { minutes ->
                                FilterChip(selected = state.sleepTimerDurationMinutes == minutes,
                                    onClick = { vm.setSleepTimerMinutes(minutes) }, label = { Text("$minutes min") })
                            }
                            FilterChip(selected = state.sleepTimerEndOfVideo, onClick = vm::setSleepTimerEndOfVideo,
                                label = { Text("End of video") })
                        }
                        state.sleepTimerRemainingSec?.let { StatRow("Timer remaining", shortTimestamp(it * 1_000L)) }
                        Text("Stats for nerds", Modifier.padding(top = 14.dp), p.textPrimary, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                        val stats = playback.mediaStats
                        val sourceResolution = if (stats.width > 0 && stats.height > 0) "${stats.width} × ${stats.height}" else "Unknown"
                        val outputWidth = stats.outputWidth.takeIf { it > 0 } ?: stats.width
                        val outputHeight = stats.outputHeight.takeIf { it > 0 } ?: stats.height
                        val outputResolution = if (outputWidth > 0 && outputHeight > 0) "$outputWidth × $outputHeight" else "Unknown"
                        StatRow("Video codec", stats.videoCodec ?: "Unknown")
                        StatRow("Resolution", "$sourceResolution → $outputResolution")
                        StatRow("Frame rate", if (stats.frameRate > 0f) String.format(Locale.ROOT, "%.2f fps", stats.frameRate) else "Unknown")
                        StatRow("Dropped / rendered", "${stats.droppedFrames} / ${stats.renderedFrames}")
                        StatRow("Bitrate", if (stats.videoBitrateKbps > 0) "${stats.videoBitrateKbps} kbps" else "Unknown")
                        StatRow("SMB / network", if (stats.networkBandwidthKbps > 0) String.format(Locale.ROOT, "%.2f Mbps", stats.networkBandwidthKbps / 1_000f) else "Unknown")
                        StatRow("Audio format", listOfNotNull(stats.audioCodec,
                            "${stats.audioChannels} ch".takeIf { stats.audioChannels > 0 },
                            "${stats.audioSampleRateHz / 1_000} kHz".takeIf { stats.audioSampleRateHz > 0 }).joinToString(" · ").ifBlank { "Unknown" })
                        StatRow("Color space", stats.colorSpace ?: playback.hdrUiState.statusBadge)
                        StatRow("Active decoder", "${playback.activeDecoderLabel} · ${playback.decoderMode.label}")
                        StatRow("Shader submit", stats.shaderPassMs?.let { String.format(Locale.ROOT, "%.2f ms", it) } ?: "Unknown")
                    }
                    Picker.HDR -> {
                        playback.hdrUiState.availablePreferences.forEach { pref ->
                            Option(pref.label, playback.hdrUiState.selectedPreference == pref) {
                                vm.setHdrPreference(pref)
                            }
                        }
                        when {
                            shouldShowHdrRemasterStrengthControl(playback.hdrUiState) -> {
                                val remasterUnavailable = shouldWarnHdrRemasterUnavailable(playback.hdrUiState)
                                if (remasterUnavailable) {
                                    val outputSummary = when {
                                        playback.hdrUiState.statusBadge.contains("UNCONFIRMED", ignoreCase = true) ||
                                            playback.hdrUiState.statusBadge.contains("WAITING", ignoreCase = true) ->
                                            "This HDR source's output is unconfirmed."
                                        playback.hdrUiState.activeFormat == HdrFormat.SDR ->
                                            "This HDR source decoded to SDR."
                                        else -> "This track is ${playback.hdrUiState.activeFormat.label}."
                                    }
                                    Text(
                                        "$outputSummary HDR Remaster stays off for HDR sources; it only processes SDR source tracks.",
                                        color = p.textMuted,
                                        fontSize = 11.5.sp,
                                        modifier = Modifier.padding(top = 6.dp),
                                    )
                                }
                                if (!remasterUnavailable || state.hdrRemasterStrengthPercent == 0) {
                                    Text(
                                        hdrRemasterStatusCopy(
                                            playback.hdrUiState.remasterActive,
                                            state.hdrRemasterStrengthPercent,
                                            playback.hdrUiState.activeFormat,
                                        ),
                                        color = p.textMuted,
                                        fontSize = 11.5.sp,
                                        modifier = Modifier.padding(top = 6.dp),
                                    )
                                }
                                var hdrRemasterStrength by remember(state.hdrRemasterStrengthPercent) {
                                    mutableFloatStateOf(state.hdrRemasterStrengthPercent.toFloat())
                                }
                                Text(
                                    "Remaster strength · ${hdrRemasterStrength.roundToInt()}%",
                                    color = p.textPrimary,
                                    fontSize = 12.sp,
                                    modifier = Modifier.padding(top = 8.dp),
                                )
                                Slider(
                                    value = hdrRemasterStrength,
                                    onValueChange = { hdrRemasterStrength = it },
                                    onValueChangeFinished = {
                                        vm.setHdrRemasterStrength(hdrRemasterStrength.roundToInt())
                                    },
                                    valueRange = 0f..100f,
                                )
                            }
                            else -> {
                                Text(
                                    "Auto passes supported HDR tracks through untouched and falls back to SDR only when the display/decoder cannot present the format.",
                                    color = p.textMuted,
                                    fontSize = 11.5.sp,
                                    modifier = Modifier.padding(top = 6.dp),
                                )
                            }
                        }
                    }
                    Picker.AUDIO -> if (casting) {
                        CastUnavailableNote("Audio tracks, equalizer and boost only affect this device, so they can't change the TV.")
                    } else {
                        if (playback.audioTracks.isEmpty()) Text("No audio tracks", color = p.textMuted)
                        playback.audioTracks.forEach { track ->
                            Option(track.label, track.selected) { vm.selectAudioTrack(track) }
                        }
                        if (playback.spatialAudioSupported) {
                            Pill(if (playback.spatialAudioActive) "SPATIAL ACTIVE" else "SPATIAL READY")
                            Spacer(Modifier.height(8.dp))
                        }
                        Text("5-Band Equalizer", Modifier.padding(top = 8.dp), p.textPrimary, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                        Row(
                            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            EqPreset.entries.filter { it != EqPreset.CUSTOM }.forEach { preset ->
                                FilterChip(
                                    selected = playback.eqPreset == preset,
                                    onClick = { vm.selectEqPreset(preset) },
                                    label = { Text(preset.label) },
                                )
                            }
                        }
                        listOf("60Hz", "230Hz", "910Hz", "3.6kHz", "14kHz").forEachIndexed { index, band ->
                            val levelMb = playback.eqBandLevelsMb.getOrElse(index) { 0 }.coerceIn(-600, 600)
                            Text("$band  ·  ${if (levelMb > 0) "+" else ""}${levelMb / 100f} dB", color = p.textPrimary, fontSize = 11.sp)
                            Slider(
                                value = levelMb.toFloat(),
                                onValueChange = { vm.setEqBand(index, it.roundToInt()) },
                                valueRange = -600f..600f,
                            )
                        }
                        Text("Audio delay sync", Modifier.padding(top = 8.dp), p.textPrimary, fontSize = 12.sp)
                        DelaySyncRow(
                            delayMs = playback.audioDelayMs,
                            onMinus = { vm.adjustAudioDelay(-50) },
                            onReset = vm::resetAudioDelay,
                            onPlus = { vm.adjustAudioDelay(50) },
                        )
                        var audioDelay by remember(playback.audioDelayMs) { mutableFloatStateOf(playback.audioDelayMs.toFloat()) }
                        Text("Audio delay · ${audioDelay.roundToInt()} ms", color = p.textMuted, fontSize = 11.sp)
                        Slider(
                            value = audioDelay,
                            onValueChange = { audioDelay = it },
                            onValueChangeFinished = { vm.adjustAudioDelay(audioDelay.roundToInt() - playback.audioDelayMs) },
                            valueRange = -5_000f..5_000f,
                        )
                        Spacer(Modifier.height(12.dp))
                        Text(
                            if (playback.audioBoostDb > 0) "Audio booster · +${playback.audioBoostDb} dB" else "Audio booster · Off",
                            color = p.textPrimary,
                            fontSize = 12.sp,
                        )
                        Slider(
                            value = playback.audioBoostDb.coerceIn(0, 15).toFloat(),
                            onValueChange = { vm.setAudioBoostDb(it.roundToInt()) },
                            valueRange = 0f..15f,
                        )
                        Text(
                            when {
                                !playback.audioEffectsSupported -> "Audio boost unsupported by this output."
                                playback.audioBoostApplied && playback.audioBoostDb > 0 -> "Boost applied to the active audio track."
                                playback.audioBoostDb > 0 -> "Boost requested but not applied."
                                else -> "Audio boost is off."
                            },
                            color = if (playback.audioBoostApplied || playback.audioBoostDb == 0) p.textMuted else p.accent,
                            fontSize = 11.sp,
                        )
                        Row(
                            Modifier.fillMaxWidth().padding(top = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text("Background audio", Modifier.weight(1f), color = p.textPrimary, fontSize = 13.sp)
                            Switch(
                                checked = state.backgroundAudioEnabled,
                                onCheckedChange = vm::setBackgroundAudioEnabled,
                            )
                        }
                    }
                    Picker.DECODER -> DecoderMode.entries.forEach { mode ->
                        Option(mode.label, playback.decoderMode == mode) { vm.setDecoderMode(mode) }
                    }
                    Picker.PICTURE -> {
                        Text("HDR mode", color = p.textPrimary, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                        playback.hdrUiState.availablePreferences.forEach { preference ->
                            Option(preference.label, playback.hdrUiState.selectedPreference == preference) {
                                vm.setHdrPreference(preference)
                            }
                        }
                        if (shouldShowHdrRemasterStrengthControl(playback.hdrUiState)) {
                            var remasterStrength by remember(state.hdrRemasterStrengthPercent) {
                                mutableFloatStateOf(state.hdrRemasterStrengthPercent.toFloat())
                            }
                            Text("HDR Remaster · ${remasterStrength.roundToInt()}%", color = p.textPrimary, fontSize = 12.sp)
                            Slider(
                                value = remasterStrength,
                                onValueChange = { remasterStrength = it },
                                onValueChangeFinished = { vm.setHdrRemasterStrength(remasterStrength.roundToInt()) },
                                valueRange = 0f..100f,
                            )
                        }
                        EnhancementToggle("Vivid enhancement", playback.vividEnabled, vm::setVividEnabled)
                        Text("Color boost for SDR video. Vivid does not create or indicate HDR.", color = p.textMuted, fontSize = 11.sp)
                        EnhancementToggle("Sharpen", playback.sharpenEnabled, vm::setSharpenEnabled)
                        var sharpness by remember(playback.sharpnessPercent) { mutableFloatStateOf(playback.sharpnessPercent.toFloat()) }
                        Text("AMD CAS strength · ${sharpness.roundToInt()}%", color = p.textPrimary, fontSize = 12.sp)
                        Slider(
                            value = sharpness,
                            onValueChange = { sharpness = it },
                            onValueChangeFinished = { vm.setSharpnessPercent(sharpness.roundToInt()) },
                            enabled = playback.sharpenEnabled,
                            valueRange = 0f..100f,
                        )
                        EnhancementToggle("Upscale", playback.upscaleEnabled, vm::setUpscaleEnabled)
                        Text("Upscale renders at a higher output resolution when the device supports it.", color = p.textMuted, fontSize = 11.sp)
                        Text("Comparison mode", Modifier.padding(top = 8.dp), p.textPrimary, fontSize = 12.sp)
                        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            ComparisonMode.entries.forEach { mode ->
                                FilterChip(selected = playback.comparisonMode == mode,
                                    onClick = { chooseComparisonMode(vm, mode, playback.comparisonDivider) },
                                    label = { Text(mode.label, fontSize = 11.sp) })
                            }
                        }
                        playback.enhancementsBlockedReason?.let {
                            Text(it, color = p.accent, fontSize = 11.sp, modifier = Modifier.padding(top = 6.dp))
                        }
                    }
                    Picker.SUBS -> {
                        val bitmapTrackSelected = playback.subtitleTracks.any { it.selected && it.isBitmapSubtitle }
                        if (casting) {
                            CastUnavailableNote("Subtitles built into the video aren't sent to the TV. A loaded subtitle file is.")
                        }
                        Option("Off", playback.subtitleTracks.none { it.selected }) { vm.selectSubtitleTrack(null) }
                        playback.subtitleTracks.forEach { track ->
                            Option(track.label, track.selected) { vm.selectSubtitleTrack(track) }
                        }
                        if (bitmapTrackSelected) {
                            Text("Bitmap subtitles keep their authored size and colours.", Modifier.padding(top = 10.dp), color = p.textMuted, fontSize = 11.sp)
                        } else {
                            Text("Subtitle size", Modifier.padding(top = 12.dp), p.textPrimary, fontSize = 12.sp)
                            Row(
                                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                SubtitleSizePreset.entries.forEach { preset ->
                                    FilterChip(
                                        selected = state.subtitleSize == preset,
                                        onClick = { vm.setSubtitleSize(preset) },
                                        label = { Text(preset.label) },
                                    )
                                }
                            }
                        }
                        TextButton(
                            enabled = onPickExternalSubtitle != null,
                            onClick = { onPickExternalSubtitle?.invoke(); close() },
                        ) { Text("Load .SRT / .VTT / .ASS / .SSA / .SUP", color = p.accent) }
                        if (playback.currentItem?.sourceType == MediaSourceType.LOCAL) {
                            TextButton(
                                enabled = onPickLocalSubtitleFolder != null,
                                onClick = { onPickLocalSubtitleFolder?.invoke(); close() },
                            ) { Text("Enable sidecars in a local folder", color = p.accent) }
                            Text(
                                "Android needs folder access to find local sidecars automatically.",
                                color = p.textMuted,
                                fontSize = 11.sp,
                            )
                        }
                        if (!bitmapTrackSelected) {
                            Text("Text color", Modifier.padding(top = 10.dp), p.textPrimary, fontSize = 12.sp)
                            Row(Modifier.fillMaxWidth().padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                listOf(
                                    "White" to PlatformColor.WHITE,
                                    "Yellow" to PlatformColor.YELLOW,
                                    "Cyan" to PlatformColor.CYAN,
                                    "Green" to PlatformColor.GREEN,
                                ).forEach { (name, color) ->
                                    val argb = color.toLong() and 0xFFFFFFFFL
                                    Column(
                                        Modifier.weight(1f)
                                            .rcFocusableRing(addFocusable = false)
                                            .selectable(state.subtitleStyle.textColorArgb == argb, role = Role.RadioButton) {
                                                vm.updateSubtitleStyle(
                                                    argb,
                                                    state.subtitleStyle.backgroundOpacity,
                                                    state.subtitleStyle.edgeOutline,
                                                    state.subtitleStyle.bottomPaddingFraction,
                                                )
                                            }
                                            .sizeIn(minWidth = 48.dp, minHeight = 48.dp),
                                        horizontalAlignment = Alignment.CenterHorizontally,
                                    ) {
                                        Box(
                                            Modifier.size(30.dp).clip(RoundedCornerShape(50)).background(Color(color))
                                                .border(if (state.subtitleStyle.textColorArgb == argb) 2.dp else 1.dp,
                                                    if (state.subtitleStyle.textColorArgb == argb) p.accent else p.border,
                                                    RoundedCornerShape(50)),
                                        )
                                        Text(name, color = p.textMuted, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 3.dp))
                                    }
                                }
                            }
                            Text("Background opacity · ${(state.subtitleStyle.backgroundOpacity * 100).roundToInt()}%", Modifier.padding(top = 10.dp), p.textPrimary, fontSize = 12.sp)
                            Slider(
                                value = state.subtitleStyle.backgroundOpacity,
                                onValueChange = {
                                    vm.previewSubtitleStyle(state.subtitleStyle.textColorArgb, it, state.subtitleStyle.edgeOutline, state.subtitleStyle.bottomPaddingFraction)
                                },
                                onValueChangeFinished = vm::commitSubtitleStyle,
                                valueRange = 0f..1f,
                            )
                            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                Text("Outline edge", Modifier.weight(1f), color = p.textPrimary, fontSize = 12.sp)
                                Switch(
                                    checked = state.subtitleStyle.edgeOutline,
                                    onCheckedChange = {
                                        vm.updateSubtitleStyle(state.subtitleStyle.textColorArgb, state.subtitleStyle.backgroundOpacity, it, state.subtitleStyle.bottomPaddingFraction)
                                    },
                                )
                            }
                        }
                        Text("Vertical position · ${(state.subtitleStyle.bottomPaddingFraction * 100).roundToInt()}%", color = p.textPrimary, fontSize = 12.sp)
                        Slider(
                            value = state.subtitleStyle.bottomPaddingFraction,
                            onValueChange = {
                                vm.previewSubtitleStyle(state.subtitleStyle.textColorArgb, state.subtitleStyle.backgroundOpacity, state.subtitleStyle.edgeOutline, it)
                            },
                            onValueChangeFinished = vm::commitSubtitleStyle,
                            valueRange = 0f..0.3f,
                        )
                        Text("Subtitle delay sync", Modifier.padding(top = 4.dp), p.textPrimary, fontSize = 12.sp)
                        DelaySyncRow(
                            delayMs = playback.subtitleDelayMs,
                            onMinus = { vm.adjustSubtitleDelay(-50) },
                            onReset = vm::resetSubtitleDelay,
                            onPlus = { vm.adjustSubtitleDelay(50) },
                        )
                        var subtitleDelay by remember(playback.subtitleDelayMs) { mutableFloatStateOf(playback.subtitleDelayMs.toFloat()) }
                        Text("Subtitle delay · ${subtitleDelay.roundToInt()} ms", color = p.textMuted, fontSize = 11.sp)
                        Slider(
                            value = subtitleDelay,
                            onValueChange = { subtitleDelay = it },
                            onValueChangeFinished = { vm.adjustSubtitleDelay(subtitleDelay.roundToInt() - playback.subtitleDelayMs) },
                            valueRange = -5_000f..5_000f,
                        )
                        Text("Online subtitle search", Modifier.padding(top = 12.dp), p.textPrimary, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                        OutlinedTextField(
                            value = subtitleQuery,
                            onValueChange = onSubtitleQueryChange,
                            modifier = Modifier.fillMaxWidth(),
                            singleLine = true,
                            label = { Text("Title") },
                        )
                        Button(
                            onClick = { vm.searchOnlineSubtitles(subtitleQuery) },
                            enabled = subtitleQuery.isNotBlank() && !state.isSearchingSubtitles,
                            modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
                        ) { Text("Search Online") }
                        if (state.isSearchingSubtitles) {
                            LinearProgressIndicator(Modifier.fillMaxWidth().padding(top = 8.dp), color = p.accent, trackColor = p.border)
                        }
                        state.subtitleSearchError?.let { error ->
                            Text(error, Modifier.padding(top = 6.dp), color = p.error, fontSize = 11.sp)
                        }
                        if (state.subtitleSearchEmpty) {
                            Text("No subtitles found for this title.", Modifier.padding(top = 6.dp), color = p.textMuted,
                                fontSize = 11.sp)
                        }
                        state.onlineSubtitles.forEach { candidate ->
                            TextButton(
                                onClick = { vm.applyOnlineSubtitle(candidate) },
                                enabled = state.downloadingSubtitleId == null,
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Column(Modifier.fillMaxWidth()) {
                                    Text(candidate.title, color = p.textPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text(
                                        if (state.downloadingSubtitleId == candidate.id) "Downloading…"
                                        else "${candidate.language} · ${candidate.format.uppercase(Locale.ROOT)} · ${candidate.sourceName}",
                                        color = p.textMuted,
                                        fontSize = 11.sp,
                                    )
                                }
                            }
                        }
                    }
                    Picker.AI -> {
                        Pill(playback.aiStatusBadge)
                        playback.enhancementsBlockedReason?.let {
                            Text(it, color = p.accent, fontSize = 11.sp, modifier = Modifier.padding(bottom = 6.dp))
                        }
                        Option("Off (Native Video)", state.activeAiModelId == null) {
                            vm.selectAiModel(null)
                        }
                        if (state.installedAiModels.isEmpty()) {
                            Text(
                                "No AI models downloaded yet. Install Anime4K, FSRCNN, or NNEDI3 shaders or the Real-ESRGAN and Real-CUGAN NCNN models in Settings.",
                                color = p.textMuted,
                                fontSize = 12.sp,
                                modifier = Modifier.padding(vertical = 8.dp),
                            )
                        } else {
                            state.installedAiModels.forEach { installed ->
                                Option(
                                    "${installed.spec.shortName} · ${installed.spec.scaleFactor}× · ${if (installed.spec.runtime == AiModelRuntime.NCNN) "Neural, heavy" else "Real-time GPU"}",
                                    state.activeAiModelId == installed.spec.id,
                                ) { vm.selectAiModel(installed.spec.id) }
                            }
                            Text(
                                "Enhancement runs on SDR video. Real-time GPU models are made for live playback. A neural model that cannot keep up hands over to a real-time model, so playback stays smooth. To compare, use Picture → Comparison mode → Split and set Strength to 100%.",
                                color = p.textMuted,
                                fontSize = 11.sp,
                                modifier = Modifier.padding(top = 4.dp),
                            )
                            if (state.activeAiModelId != null) {
                                var strengthPercent by remember(state.aiStrengthPercent) {
                                    mutableIntStateOf(state.aiStrengthPercent)
                                }
                                Text(
                                    "Strength · ${strengthPercent}%",
                                    color = p.textPrimary,
                                    fontSize = 12.sp,
                                    modifier = Modifier.padding(top = 8.dp),
                                )
                                Slider(
                                    value = strengthPercent.toFloat(),
                                    onValueChange = { strengthPercent = it.roundToInt() },
                                    onValueChangeFinished = { vm.setAiStrength(strengthPercent) },
                                    valueRange = 0f..100f,
                                )
                            }
                        }
                        playback.aiErrorMessage?.let { err ->
                            val statusColor = when {
                                playback.aiStandInName != null -> p.textMuted
                                playback.aiInferenceSlow -> p.warning
                                else -> p.error
                            }
                            Text(err, color = statusColor, fontSize = 11.sp, modifier = Modifier.padding(top = 6.dp))
                        }
                        TextButton(
                            onClick = {
                                close()
                                onOpenSettingsLab()
                            },
                            modifier = Modifier.padding(top = 4.dp),
                        ) {
                            Text("Download / Manage AI Models in Settings", color = p.accent)
                        }
                    }
                    Picker.SLEEP -> {
                        Option("Off", state.sleepTimerRemainingSec == null && !state.sleepTimerEndOfVideo) {
                            vm.setSleepTimerMinutes(null)
                        }
                        listOf(15, 30, 45, 60).forEach { minutes ->
                            Option("$minutes min", state.sleepTimerDurationMinutes == minutes) {
                                vm.setSleepTimerMinutes(minutes)
                            }
                        }
                        Option("End of Video", state.sleepTimerEndOfVideo, vm::setSleepTimerEndOfVideo)
                        state.sleepTimerRemainingSec?.let { remaining ->
                            Text("${shortTimestamp(remaining * 1_000L)} remaining", color = p.accent,
                                modifier = Modifier.padding(start = 10.dp, top = 4.dp))
                        }
                    }
                    Picker.LOOP -> {
                        RepeatMode.entries.forEach { mode ->
                            Option(mode.label, playback.repeatMode == mode) { vm.setRepeatMode(mode) }
                        }
                        Spacer(Modifier.height(8.dp))
                        if (casting) CastUnavailableNote("A–B loop isn't available while casting.")
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(onClick = vm::setAbLoopStart, enabled = !casting, modifier = Modifier.weight(1f)) {
                                Text("Set A", color = p.accent)
                            }
                            OutlinedButton(onClick = vm::setAbLoopEnd, enabled = !casting, modifier = Modifier.weight(1f)) {
                                Text("Set B", color = p.accent)
                            }
                            OutlinedButton(onClick = vm::clearAbLoop, modifier = Modifier.weight(1f)) {
                                Text("Clear", color = p.accent)
                            }
                        }
                        StatRow("A", playback.abLoopStartMs?.let(::shortTimestamp) ?: "—")
                        StatRow("B", playback.abLoopEndMs?.let(::shortTimestamp) ?: "—")
                    }
                    Picker.STATS -> {
                        val stats = playback.mediaStats
                        val resolution = if (stats.width > 0 && stats.height > 0) "${stats.width} × ${stats.height}" else "Unknown"
                        StatRow("Video codec", stats.videoCodec ?: "Unknown")
                        StatRow("Resolution", resolution)
                        StatRow("Frame rate", if (stats.frameRate > 0f) String.format(Locale.ROOT, "%.2f fps", stats.frameRate) else "Unknown")
                        StatRow("Bitrate", if (stats.videoBitrateKbps > 0) "${stats.videoBitrateKbps} kbps" else "Unknown")
                        StatRow("HDR / color", stats.colorSpace ?: playback.hdrUiState.statusBadge)
                        StatRow("AI model", playback.activeAiModelId ?: "Off")
                        StatRow("Decoder", "${playback.activeDecoderLabel} · ${playback.decoderMode.label}")
                        StatRow(
                            "Audio",
                            listOfNotNull(
                                stats.audioCodec,
                                "${stats.audioChannels} ch".takeIf { stats.audioChannels > 0 },
                                "${stats.audioSampleRateHz / 1_000} kHz".takeIf { stats.audioSampleRateHz > 0 },
                            ).joinToString(" · ").ifBlank { "Unknown" },
                        )
                        StatRow("Audio boost", "+${playback.audioBoostDb} dB")
                        StatRow("Source", playback.currentItem?.let(::source) ?: "Unknown")
                    }
                }
            }
        }
    }
}

@Composable
private fun DelaySyncRow(delayMs: Int, onMinus: () -> Unit, onReset: () -> Unit, onPlus: () -> Unit) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
        OutlinedButton(onClick = onMinus, modifier = Modifier.weight(1f), contentPadding = PaddingValues(horizontal = 4.dp)) {
            Text("-50ms", fontSize = 11.sp, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis)
        }
        OutlinedButton(onClick = onReset, modifier = Modifier.weight(1.35f), contentPadding = PaddingValues(horizontal = 2.dp)) {
            Text("Reset", fontSize = 11.sp, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis)
        }
        OutlinedButton(onClick = onPlus, modifier = Modifier.weight(1f), contentPadding = PaddingValues(horizontal = 4.dp)) {
            Text("+50ms", fontSize = 11.sp, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun StatRow(label: String, value: String) {
    val p = RcTheme.palette
    Row(
        Modifier.fillMaxWidth().padding(vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, Modifier.weight(0.42f), color = p.textMuted, fontSize = 12.sp)
        Text(value, Modifier.weight(0.58f), color = p.textPrimary, fontSize = 12.sp,
            style = LocalTextStyle.current.copy(fontFeatureSettings = "tnum"))
    }
}

internal fun shouldWarnHdrRemasterUnavailable(hdrUiState: HdrUiState): Boolean =
    !(hdrUiState.activeFormat == HdrFormat.HLG &&
        hdrUiState.statusBadge.contains("SDR TO HLG", ignoreCase = true)) &&
        (hdrUiState.activeFormat != HdrFormat.SDR ||
            hdrUiState.statusBadge.contains("OUTPUT", ignoreCase = true) ||
            hdrUiState.statusBadge.contains("CONVERSION", ignoreCase = true))

internal fun shouldShowHdrRemasterStrengthControl(hdrUiState: HdrUiState): Boolean =
    hdrUiState.selectedPreference == HdrModePreference.HDR_REMASTER

internal fun hdrRemasterStatusCopy(
    remasterActive: Boolean,
    strengthPercent: Int,
    outputFormat: HdrFormat = HdrFormat.SDR,
): String = when {
    remasterActive && outputFormat == HdrFormat.HLG ->
        "Real-time SDR → HLG output is active. The decoder reports HLG frames for the HLG-capable display."
    strengthPercent <= 0 -> "HDR Remaster is selected at 0% strength; no remaster is applied."
    remasterActive ->
        "SDR → HDR-style look active: inverse tone mapping, highlight expansion, local contrast and wide-chroma color. Output is still SDR (not a 10-bit PQ/HLG HDR signal)."
    else -> "HDR Remaster is selected, but no remaster is currently applied."
}

internal fun formatSpeedBoostLabel(speed: Float): String =
    String.format(Locale.ROOT, "%.1f× SPEED", speed.coerceIn(1f, 4f))

@Composable
private fun Option(label: String, selected: Boolean, choose: () -> Unit) {
    val p = RcTheme.palette
    Row(Modifier.fillMaxWidth().selectable(selected, role = Role.RadioButton) {
        choose()
    }.heightIn(min = 48.dp).padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        RadioButton(selected, null, colors = RadioButtonDefaults.colors(p.accent, p.textMuted))
        Text(label, Modifier.padding(start = 12.dp), p.textPrimary)
    }
}

private fun loopsQueue(state: PlayerUiState) =
    state.playback.repeatMode == RepeatMode.ALL && state.queue.items.size > 1

@Composable
private fun CastUnavailableNote(message: String) {
    Text(message, color = RcTheme.palette.textMuted, fontSize = 11.sp, modifier = Modifier.padding(vertical = 6.dp))
}
