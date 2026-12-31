package com.rcplayer.app.ui.player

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
import androidx.compose.foundation.*
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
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
import com.rcplayer.app.core.contracts.styleSurfaceBrush
import androidx.lifecycle.compose.collectAsStateWithLifecycle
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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withContext
import java.util.Locale
import kotlin.math.roundToInt

private enum class Picker(val title: String) {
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
) {
    val nonTickUiState = remember(viewModel) {
        viewModel.uiState.map { ui -> ui.copy(playback = ui.playback.copy(positionMs = 0L)) }
            .distinctUntilChanged()
    }
    val initialUiState = remember(viewModel) {
        val initial = viewModel.uiState.value
        initial.copy(playback = initial.playback.copy(positionMs = 0L))
    }
    val state by nonTickUiState.collectAsStateWithLifecycle(initialValue = initialUiState)
    val layout = rememberDeviceLayoutProfile()
    val wide = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE
    val p = RcTheme.palette
    val density = LocalDensity.current.density
    val style = RcTheme.style
    var picker by remember { mutableStateOf<Picker?>(null) }
    var perksOpen by remember(wide) { mutableStateOf(false) }
    var portraitControlsVisible by remember { mutableStateOf(true) }
    var portraitControlInteraction by remember { mutableIntStateOf(0) }
    var comparisonScrollVertical by remember { mutableStateOf(false) }
    val showPicker: (Picker) -> Unit = {
        perksOpen = false
        picker = it
    }
    val closePicker = { picker = null }
    val panel: @Composable (Picker, Modifier) -> Unit = { selected, panelModifier ->
        LivePanel(selected, state, viewModel, onOpenSettingsLab, onPickExternalSubtitle,
            showPicker, closePicker, panelModifier, state.gesturesEnabled, viewModel::toggleGesturesEnabled)
    }
    BackHandler(enabled = picker != null || perksOpen || state.isQueueDrawerOpen || state.isControlsLocked) {
        when {
            picker != null -> closePicker()
            perksOpen -> perksOpen = false
            state.isQueueDrawerOpen -> viewModel.toggleQueueDrawer()
            state.isControlsLocked -> viewModel.toggleControlsLock()
        }
    }
    if (wide) {
        Landscape(state, viewModel, exoPlayer, onBack, onRequestToggleOrientation,
            picker, showPicker, closePicker, panel, perksOpen, { perksOpen = it }, modifier, onEnterPip,
            state.gestureSettings, comparisonScrollVertical, {
                comparisonScrollVertical = !comparisonScrollVertical
                viewModel.toggleComparisonScrollAxis()
            })
    } else {
        val sideBySide = layout.useSideBySidePlayerInPortrait
        val selected = picker
        val controls: @Composable () -> Unit = {
            Title(state.playback, Modifier.padding(top = 14.dp))
        }
        LaunchedEffect(
            portraitControlsVisible,
            portraitControlInteraction,
            state.playback.isPlaying,
            state.playback.errorMessage,
            state.scrubPositionMs,
            selected,
            perksOpen,
            state.isControlsLocked,
        ) {
            if (
                portraitControlsVisible && state.playback.isPlaying && state.playback.errorMessage == null &&
                state.scrubPositionMs == null && selected == null && !perksOpen && !state.isControlsLocked
            ) {
                delay(3_500)
                portraitControlsVisible = false
            }
        }
        val upNext: @Composable (Modifier) -> Unit = { pane ->
            var lastPanel by remember { mutableStateOf(selected) }
            if (selected != null) SideEffect { lastPanel = selected }
            if (selected != null || lastPanel != null) {
                AnimatedVisibility(
                    visible = selected != null,
                    modifier = pane,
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
                        lastPanel?.let { panel(it, Modifier.fillMaxSize()) }
                    }
                }
            } else {
                Column(pane.padding(top = 10.dp)) {
                    if (!sideBySide) controls()
                    Row(
                        Modifier.fillMaxWidth().padding(top = 14.dp, bottom = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text("Up next", Modifier.weight(1f), p.textPrimary, fontWeight = FontWeight.SemiBold)
                        TextButton(onClick = viewModel::toggleQueueDrawer) {
                            Text("Queue · ${state.queue.items.size}")
                        }
                    }
                    state.queue.nextItem?.let { next ->
                        Row(
                            Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(p.card)
                                .clickable(onClick = viewModel::playNext).padding(10.dp),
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
        }
        Column(modifier.fillMaxSize().background(styleSurfaceBrush(style, p))
            .safeDrawingPadding()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Action(Icons.AutoMirrored.Filled.ArrowBack, "Back", onBack)
                Text("Now Playing", Modifier.weight(1f), p.textPrimary, fontWeight = FontWeight.Bold)
                onEnterPip?.let { Action(Icons.Default.PictureInPictureAlt, "Picture in picture", it) }
                Action(Icons.Default.Fullscreen, "Landscape", onRequestToggleOrientation)
            }
            val padding = layout.contentHorizontalPadding
            Row(Modifier.fillMaxWidth().weight(1f).padding(horizontal = if (sideBySide) padding else 0.dp),
                horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                Column(Modifier.weight(if (sideBySide) 0.62f else 1f).fillMaxHeight()) {
                    Box(Modifier.fillMaxWidth().aspectRatio(16f / 9f)
                        .clip(RoundedCornerShape(if (sideBySide) 14.dp else 0.dp)).background(Color.Black)
                        .observeInteraction { portraitControlInteraction++ }) {
                        PlayerVideoSurface(exoPlayer, state, viewModel, wide = false, locked = state.isControlsLocked,
                            drawer = state.isQueueDrawerOpen, panelOpen = selected != null,
                            gestureSettings = state.gestureSettings, scrollVertical = comparisonScrollVertical,
                            onSingleTap = {
                                portraitControlInteraction++
                                portraitControlsVisible = !portraitControlsVisible
                            })
                        PortraitPlaybackControls(
                            state = state,
                            vm = viewModel,
                            exoPlayer = exoPlayer,
                            visible = portraitControlsVisible && selected == null && !perksOpen &&
                                state.playback.errorMessage == null && !state.isControlsLocked,
                            pick = showPicker,
                        )
                        PortraitCinemaStatus(state, viewModel,
                            portraitControlsVisible && selected == null && !perksOpen && !state.isControlsLocked)
                        if (state.playback.comparisonMode != ComparisonMode.OFF && !state.isControlsLocked && selected == null) {
                            ComparisonStrip(
                                mode = state.playback.comparisonMode,
                                onModeChange = { mode -> chooseComparisonMode(viewModel, mode, state.playback.comparisonDivider) },
                                vertical = comparisonScrollVertical,
                                onFlipAxis = { comparisonScrollVertical = !comparisonScrollVertical; viewModel.toggleComparisonScrollAxis() },
                                modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 112.dp),
                            )
                        }
                    }
                    if (sideBySide) {
                        Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) { controls() }
                    } else {
                        upNext(Modifier.fillMaxWidth().weight(1f).padding(horizontal = padding))
                    }
                }
                if (sideBySide) upNext(Modifier.weight(0.38f).fillMaxHeight())
            }
        }
    }
    if (!wide && state.isQueueDrawerOpen) {
        Dialog(
            onDismissRequest = viewModel::toggleQueueDrawer,
            properties = DialogProperties(usePlatformDefaultWidth = false),
        ) {
            Column(
                Modifier.fillMaxWidth().fillMaxHeight(0.78f).padding(horizontal = 16.dp)
                    .clip(RoundedCornerShape(22.dp)).background(p.card).padding(14.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Playlist", Modifier.weight(1f), p.textPrimary, fontWeight = FontWeight.Bold)
                    Action(Icons.Default.Close, "Close playlist", viewModel::toggleQueueDrawer)
                }
                LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(bottom = 8.dp)) {
                    queueRows(state, viewModel, upcomingFirst = false)
                }
            }
        }
    }
}

@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
@Composable
private fun Video(
    exo: ExoPlayer?,
    mode: ResizeMode,
    subtitleStyle: SubtitleStyleConfig,
    zoomScale: Float = 1f,
    panX: Float = 0f,
    panY: Float = 0f,
) {
    BoxWithConstraints(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        val outputResizeMode = remember(mode) { playerViewResizeMode(mode) }
        val subtitleStyleApplication = remember { SubtitleStyleApplication() }
        val cinema = mode == ResizeMode.CINEMA_21_9
        val cinemaRatio = 21f / 9f
        val playerModifier = if (cinema) {
            val width = cinema21_9PlayerWidth(maxWidth, maxHeight)
            Modifier.width(width).aspectRatio(cinemaRatio)
        } else {
            Modifier.fillMaxSize()
        }
        AndroidView(
            modifier = playerModifier.clipToBounds(),
            factory = { context ->
                // PlayerView's default surface_type is surface_view, required for HDR output.
                PlayerView(context).apply {
                    useController = false
                    isClickable = false
                    isFocusable = false
                }
            },
            onRelease = { it.player = null },
            update = { view ->
                if (view.player !== exo) {
                    view.player = exo
                    subtitleStyleApplication.clear()
                }
                if (view.resizeMode != outputResizeMode) view.resizeMode = outputResizeMode
                view.videoSurfaceView?.let { surface ->
                    surface.scaleX = zoomScale.coerceAtLeast(1f)
                    surface.scaleY = zoomScale.coerceAtLeast(1f)
                    surface.translationX = panX
                    surface.translationY = panY
                }
                view.subtitleView?.let { subtitles ->
                    if (subtitleStyleApplication.needsApply(subtitles, subtitleStyle)) {
                        subtitles.setFixedTextSize(TypedValue.COMPLEX_UNIT_SP, subtitleStyle.sizePreset.textSizeSp)
                        subtitles.setStyle(
                            CaptionStyleCompat(
                                subtitleStyle.textColorArgb.toInt(),
                                PlatformColor.argb((subtitleStyle.backgroundOpacity * 255).roundToInt(), 0, 0, 0),
                                PlatformColor.TRANSPARENT,
                                if (subtitleStyle.edgeOutline) CaptionStyleCompat.EDGE_TYPE_OUTLINE else CaptionStyleCompat.EDGE_TYPE_NONE,
                                subtitleStyle.textColorArgb.toInt(),
                                null,
                            ),
                        )
                        subtitles.setBottomPaddingFraction(subtitleStyle.bottomPaddingFraction)
                        subtitleStyleApplication.markApplied(subtitles, subtitleStyle)
                    }
                }
            },
        )
    }
}

@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
private class SubtitleStyleApplication {
    private var appliedView: androidx.media3.ui.SubtitleView? = null
    private var appliedStyle: SubtitleStyleConfig? = null

    fun needsApply(view: androidx.media3.ui.SubtitleView, style: SubtitleStyleConfig) =
        appliedView !== view || appliedStyle != style

    fun markApplied(view: androidx.media3.ui.SubtitleView, style: SubtitleStyleConfig) {
        appliedView = view
        appliedStyle = style
    }

    fun clear() {
        appliedView = null
        appliedStyle = null
    }
}

internal fun cinema21_9PlayerWidth(maxWidth: androidx.compose.ui.unit.Dp, maxHeight: androidx.compose.ui.unit.Dp) =
    minOf(maxWidth, maxHeight * (21f / 9f))

@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
internal fun playerViewResizeMode(mode: ResizeMode): Int = when (mode) {
    ResizeMode.FIT -> AspectRatioFrameLayout.RESIZE_MODE_FIT
    ResizeMode.FILL, ResizeMode.CINEMA_21_9, ResizeMode.ZOOM -> AspectRatioFrameLayout.RESIZE_MODE_ZOOM
    ResizeMode.STRETCH -> AspectRatioFrameLayout.RESIZE_MODE_FILL
}

private data class GestureHint(
    val label: String,
    val progress: Float? = null,
    val isScrub: Boolean = false,
)

@Composable
private fun PlayerVideoSurface(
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
) {
    val p = RcTheme.palette
    var hint by remember { mutableStateOf<GestureHint?>(null) }
    val zoomScale by vm.zoomScale.collectAsStateWithLifecycle()
    val panOffset by vm.panOffset.collectAsStateWithLifecycle()
    val sessionBrightness by vm.sessionBrightness.collectAsStateWithLifecycle()
    LaunchedEffect(hint) {
        val shown = hint ?: return@LaunchedEffect
        delay(1_250)
        if (hint == shown) hint = null
    }

    Box(Modifier.fillMaxSize()) {
        Video(exoPlayer, state.playback.resizeMode, state.subtitleStyle, zoomScale, panOffset.first, panOffset.second)
        PlayerGestureOverlay(
            enabled = gestureSettings.gesturesEnabled && !locked && !drawer && !panelOpen,
            settings = gestureSettings,
            durationMs = state.playback.durationMs,
            currentPositionProvider = { vm.positionMs.value },
            isPlaying = state.playback.isPlaying,
            isWideLayout = wide,
            sessionBrightness = sessionBrightness,
            currentAudioBoostDb = state.playback.audioBoostDb,
            zoomScale = zoomScale,
            panX = panOffset.first,
            panY = panOffset.second,
            onSingleTap = onSingleTap,
            onTogglePlayPause = vm::togglePlayPause,
            onDoubleTapSeek = { delta -> vm.seekBy(delta); hint = GestureHint(signedDelta(delta)) },
            onScrubStart = { vm.beginScrub(); hint = GestureHint("", isScrub = true) },
            onScrubUpdate = { vm.updateScrub(it); hint = GestureHint("", isScrub = true) },
            onScrubFinish = { vm.finishScrub(it); hint = null },
            onScrubCancel = { vm.cancelScrub(); hint = null },
            onBrightnessChange = vm::setSessionBrightness,
            onAudioBoostChange = vm::setAudioBoostDb,
            onSpeedBoostStart = { vm.startSpeedBoost() },
            onSpeedBoostEnd = { vm.stopSpeedBoost() },
            onZoomPanChange = vm::setZoomPan,
            modifier = Modifier.matchParentSize(),
        )
        if (state.playback.comparisonMode != ComparisonMode.OFF && !locked) {
            ComparisonOverlay(state.playback, vm, panelOpen, scrollVertical, Modifier.matchParentSize())
        }

        if (state.isSpeedBoosted) {
            Text(
                "2.0× SPEED",
                Modifier.align(Alignment.TopCenter).padding(top = 18.dp)
                    .background(p.accent.copy(alpha = 0.18f), RoundedCornerShape(24.dp))
                    .border(1.dp, p.accent.copy(alpha = 0.8f), RoundedCornerShape(24.dp))
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                color = p.accent,
                fontSize = 13.sp,
                fontWeight = FontWeight.ExtraBold,
            )
        } else if (hint?.isScrub == true && state.scrubPositionMs != null) {
            val livePos by vm.positionMs.collectAsStateWithLifecycle()
            val delta = state.scrubPositionMs - livePos
            Column(
                Modifier.align(if (wide) Alignment.BottomCenter else Alignment.Center)
                    .padding(bottom = if (wide) 74.dp else 8.dp)
                    .background(p.card.copy(alpha = 0.92f), RoundedCornerShape(12.dp))
                    .padding(8.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                if (state.scrubPreviewEnabled) Frame(state.scrubPreviewBytes, Modifier.size(128.dp, 72.dp))
                activeChapterTitle(state.scrubPositionMs, state.playback.chapters)?.let { title ->
                    Text(title, color = p.accent, fontSize = 10.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                Text(
                    "${shortTimestamp(state.scrubPositionMs)} (${signedDelta(delta)})",
                    color = p.textPrimary,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold,
                    style = LocalTextStyle.current.copy(fontFeatureSettings = "tnum"),
                )
            }
        } else if (hint != null) {
            val currentHint = hint!!
            if (currentHint.progress != null) {
                Column(
                    Modifier.align(Alignment.Center).background(p.card.copy(alpha = 0.94f), RoundedCornerShape(14.dp))
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text(currentHint.label, color = p.textPrimary, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.height(8.dp))
                    LinearProgressIndicator(
                        progress = { currentHint.progress.coerceIn(0f, 1f) },
                        Modifier.width(116.dp),
                        color = p.accent,
                        trackColor = p.border,
                    )
                }
            } else {
                Text(
                    currentHint.label,
                    Modifier.align(Alignment.Center).background(p.card.copy(alpha = 0.94f), RoundedCornerShape(28.dp))
                        .padding(horizontal = 20.dp, vertical = 12.dp),
                    color = p.textPrimary,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold,
                )
            }
        }
        Status(state, vm)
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
) {
    val mode = playback.comparisonMode
    val dividerX = playback.comparisonDivider.coerceIn(.04f, .96f)
    val dividerY = playback.comparisonDividerY.coerceIn(.04f, .96f)
    val latestDividerX by rememberUpdatedState(dividerX)
    val latestDividerY by rememberUpdatedState(dividerY)
    val panelWidth = if (panelOpen) 336.dp else 0.dp
    BoxWithConstraints(modifier) {
        val density = androidx.compose.ui.platform.LocalDensity.current
        val widthPx = with(density) { maxWidth.toPx() }.coerceAtLeast(1f)
        val heightPx = with(density) { maxHeight.toPx() }.coerceAtLeast(1f)
        val xLimit = if (panelOpen) ((maxWidth - panelWidth - 28.dp) / maxWidth).coerceIn(.08f, .92f) else .96f
        when (mode) {
            ComparisonMode.OFF -> Unit
            ComparisonMode.SPLIT_VERTICAL -> {
                ComparisonLabel("ORIGINAL", Modifier.offset(x = maxWidth * dividerX - 94.dp, y = 48.dp))
                ComparisonLabel("ENHANCED", Modifier.offset(x = maxWidth * dividerX + 26.dp, y = 48.dp))
                Box(
                    Modifier.offset(x = maxWidth * dividerX - 24.dp).width(48.dp).fillMaxHeight()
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
                    ComparisonHandle("Drag comparison divider")
                }
            }
            ComparisonMode.SIDE_BY_SIDE -> {
                ComparisonLabel("ORIGINAL", Modifier.align(Alignment.TopStart).padding(start = 10.dp, top = 46.dp))
                ComparisonLabel("ENHANCED", Modifier.align(Alignment.TopEnd).padding(end = 10.dp, top = 46.dp))
                Box(Modifier.align(Alignment.Center).width(1.dp).fillMaxHeight(.8f).background(Color.White.copy(alpha = .45f)))
            }
            ComparisonMode.SCROLL_SWIPE -> {
                if (scrollVertical) {
                    Box(Modifier.offset(y = maxHeight * dividerY - 24.dp).fillMaxWidth().height(48.dp)
                        .pointerInput(heightPx) {
                            var dragY = latestDividerY
                            detectDragGestures(onDragStart = { dragY = latestDividerY }) { change, drag ->
                                change.consume()
                                dragY = (dragY + drag.y / heightPx).coerceIn(.04f, .96f)
                                vm.setComparisonDividerY(dragY)
                            }
                        }, contentAlignment = Alignment.Center) {
                        Box(Modifier.fillMaxWidth().height(2.dp).background(Color.White.copy(alpha = .82f)))
                        ComparisonHandle("Drag vertical wipe")
                    }
                } else {
                    Box(Modifier.offset(x = maxWidth * dividerX - 24.dp).width(48.dp).fillMaxHeight()
                        .pointerInput(widthPx, xLimit) {
                            var dragX = latestDividerX
                            detectDragGestures(onDragStart = { dragX = latestDividerX }) { change, drag ->
                                change.consume()
                                dragX = (dragX + drag.x / widthPx).coerceIn(.04f, xLimit)
                                vm.setComparisonDivider(dragX)
                            }
                        }, contentAlignment = Alignment.Center) {
                        Box(Modifier.width(2.dp).fillMaxHeight().background(Color.White.copy(alpha = .82f)))
                        ComparisonHandle("Drag horizontal wipe")
                    }
                }
                ComparisonLabel("ORIGINAL", Modifier.align(Alignment.TopStart).padding(start = 10.dp, top = 46.dp))
                ComparisonLabel("ENHANCED", Modifier.align(Alignment.TopEnd).padding(end = 10.dp, top = 46.dp))
            }
            ComparisonMode.QUAD_VIEW -> {
                Box(Modifier.offset(x = maxWidth * dividerX - 1.dp).width(2.dp).fillMaxHeight().background(Color.White.copy(alpha = .74f)))
                Box(Modifier.offset(y = maxHeight * dividerY - 1.dp).fillMaxWidth().height(2.dp).background(Color.White.copy(alpha = .74f)))
                val labels = playback.quadVariantLabels.toMutableList().also { labels ->
                    playback.activeAiModelId?.let { model ->
                        if (labels.size > 3) labels[3] = model
                    }
                }
                ComparisonLabel(labels.getOrElse(0) { "Original" }, Modifier.align(Alignment.TopStart).padding(start = 16.dp, top = 58.dp))
                ComparisonLabel(labels.getOrElse(1) { "CAS Detail" }, Modifier.align(Alignment.TopEnd).padding(end = 16.dp, top = 58.dp))
                ComparisonLabel(labels.getOrElse(2) { "Vivid+Detail" }, Modifier.align(Alignment.BottomStart).padding(start = 16.dp, bottom = 122.dp))
                ComparisonLabel(labels.getOrElse(3) { "AI Model" }, Modifier.align(Alignment.BottomEnd).padding(end = 16.dp, bottom = 122.dp))
                Box(
                    Modifier.offset(x = maxWidth * dividerX - 28.dp, y = maxHeight * dividerY - 28.dp).size(56.dp)
                        .pointerInput(widthPx, heightPx, xLimit) {
                            var dragX = latestDividerX
                            var dragY = latestDividerY
                            detectDragGestures(onDragStart = {
                                dragX = latestDividerX
                                dragY = latestDividerY
                            }) { change, drag ->
                                change.consume()
                                dragX = (dragX + drag.x / widthPx).coerceIn(.04f, xLimit)
                                dragY = (dragY + drag.y / heightPx).coerceIn(.04f, .96f)
                                vm.setComparisonDivider(dragX)
                                vm.setComparisonDividerY(dragY)
                            }
                        },
                    contentAlignment = Alignment.Center,
                ) { ComparisonHandle("Adjust quad comparison") }
            }
        }
    }
}

@Composable
private fun ComparisonHandle(description: String) {
    Surface(Modifier.size(44.dp), RoundedCornerShape(50), color = RcTheme.palette.accent,
        shadowElevation = 6.dp, border = androidx.compose.foundation.BorderStroke(1.dp, Color.White.copy(alpha = .6f))) {
        Box(contentAlignment = Alignment.Center) {
            Icon(Icons.Default.DragHandle, description, tint = Color.White)
        }
    }
}

@Composable
private fun ComparisonLabel(label: String, modifier: Modifier = Modifier) {
    Text(label.uppercase(Locale.ROOT), modifier.background(Color.Black.copy(alpha = .72f), RoundedCornerShape(8.dp))
        .padding(horizontal = 8.dp, vertical = 5.dp), color = Color.White, fontSize = 10.sp, fontWeight = FontWeight.Bold,
        maxLines = 1, overflow = TextOverflow.Ellipsis)
}

@Composable
private fun ComparisonStrip(
    mode: ComparisonMode,
    onModeChange: (ComparisonMode) -> Unit,
    vertical: Boolean,
    onFlipAxis: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val p = RcTheme.palette
    Row(modifier.clip(RoundedCornerShape(18.dp)).background(Color(0xFF0D0F14).copy(alpha = .88f))
        .border(1.dp, p.border.copy(alpha = .72f), RoundedCornerShape(18.dp))
        .horizontalScroll(rememberScrollState()).padding(horizontal = 5.dp, vertical = 3.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(3.dp)) {
        ComparisonMode.entries.forEach { option ->
            FilterChip(selected = mode == option, onClick = { onModeChange(option) },
                label = { Text(option.label, fontSize = 10.sp) },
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

private fun chooseComparisonMode(vm: PlayerViewModel, mode: ComparisonMode, currentDivider: Float) {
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
            colors = SwitchDefaults.colors(checkedThumbColor = RcTheme.palette.onAccent, checkedTrackColor = RcTheme.palette.accent),
        )
    }
}

@Composable
private fun ImmersiveBars() {
    val window = LocalActivity.current?.window ?: return
    val view = LocalView.current
    DisposableEffect(window, view) {
        val controller = WindowCompat.getInsetsController(window, view)
        val previous = controller.systemBarsBehavior
        controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        controller.hide(WindowInsetsCompat.Type.systemBars())
        onDispose {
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
    gestureSettings: PlayerSettings,
    scrollVertical: Boolean,
    onFlipScrollAxis: () -> Unit,
) {
    ImmersiveBars()
    val p = RcTheme.palette
    val density = LocalDensity.current.density
    val style = RcTheme.style
    val playback = state.playback
    var visible by remember { mutableStateOf(true) }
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
        !drawer && !picking && !perksOpen && state.scrubPositionMs == null
    LaunchedEffect(visible, canHide, interaction) {
        if (visible && canHide) {
            delay(3500)
            visible = false
        }
    }
    LaunchedEffect(visible, locked, drawer, picking, perksOpen, playback.errorMessage) {
        if (visible && !locked && !drawer && !picking && !perksOpen && playback.errorMessage == null) {
            playFocusRequester.requestFocus()
        } else if (!visible) {
            hiddenControlsFocusRequester.requestFocus()
        }
    }
    val hiddenControlsKeys = Modifier
        .focusRequester(hiddenControlsFocusRequester)
        .onPreviewKeyEvent { event ->
            val keyCode = event.nativeKeyEvent.keyCode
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
                if (isDpadKey && event.type == KeyEventType.KeyDown) interaction++
                return@onPreviewKeyEvent false
            }
            if (!isDpadKey) return@onPreviewKeyEvent false
            if (event.type == KeyEventType.KeyUp) {
                when (keyCode) {
                    AndroidKeyEvent.KEYCODE_DPAD_LEFT -> vm.seekBy(-10_000)
                    AndroidKeyEvent.KEYCODE_DPAD_RIGHT -> vm.seekBy(10_000)
                    AndroidKeyEvent.KEYCODE_DPAD_CENTER,
                    AndroidKeyEvent.KEYCODE_ENTER,
                    AndroidKeyEvent.KEYCODE_NUMPAD_ENTER -> vm.togglePlayPause()
                }
                visible = true
            }
            true
        }
        .focusable(enabled = !visible)
    Box(modifier.fillMaxSize().background(Color.Black).then(hiddenControlsKeys)
        .observeInteraction { interaction++ }) {
        PlayerVideoSurface(
            exoPlayer = exo,
            state = state,
            vm = vm,
            wide = true,
            locked = locked,
            drawer = drawer,
            panelOpen = picking,
            gestureSettings = gestureSettings,
            scrollVertical = scrollVertical,
            onSingleTap = {
                when {
                    picking -> closePicker()
                    perksOpen -> changeTray(false)
                    drawer -> vm.toggleQueueDrawer()
                    !locked -> visible = !visible
                }
            },
        )
        AnimatedVisibility(
            visible = !locked && visible && !picking,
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
            }.background(Brush.verticalGradient(listOf(
                Color.Black.copy(alpha = .72f), Color.Transparent, Color.Black.copy(alpha = .84f),
            ))).displayCutoutPadding().padding(horizontal = 12.dp, vertical = 6.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                    Action(Icons.AutoMirrored.Filled.ArrowBack, "Back", back)
                    Title(playback, Modifier.weight(1f), wide = true)
                    if (playback.activeAiModelId != null || playback.aiErrorMessage != null) {
                        Pill(playback.aiStatusBadge)
                    } else if (playback.hdrUiState.statusBadge != "SDR VIDEO") {
                        Pill(playback.hdrUiState.statusBadge)
                    }
                    onEnterPip?.let { Action(Icons.Default.PictureInPictureAlt, "Picture in picture", it) }
                    Action(Icons.Default.Lock, "Lock controls", { changeTray(false); vm.toggleControlsLock() })
                    Action(Icons.Default.FullscreenExit, "Portrait", rotate)
                }
                Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                    if (playback.errorMessage == null) Transport(state, vm, playFocusRequester)
                }
                Timeline(state, vm, exo, compact = true)
                Tools(state, vm, pick, true, perksOpen, changeTray)
            }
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
        if (playback.comparisonMode != ComparisonMode.OFF && !locked && !picking) {
            ComparisonStrip(
                mode = playback.comparisonMode,
                onModeChange = { mode -> chooseComparisonMode(vm, mode, playback.comparisonDivider) },
                vertical = scrollVertical,
                onFlipAxis = onFlipScrollAxis,
                modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = if (visible) 124.dp else 20.dp),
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
                Column(Modifier.fillMaxSize().background(p.card.copy(alpha = .97f))
                    .displayCutoutPadding().padding(horizontal = 12.dp)) {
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

@Composable
private fun BoxScope.Status(state: PlayerUiState, vm: PlayerViewModel, showBuffering: Boolean = true) {
    val p = RcTheme.palette
    val error = state.playback.errorMessage
    if (error != null) {
        Column(Modifier.align(Alignment.Center).padding(horizontal = 20.dp).widthIn(max = 380.dp)
            .background(p.card, RoundedCornerShape(16.dp)).padding(12.dp),
            horizontalAlignment = Alignment.CenterHorizontally) {
            Text(error, color = p.error, maxLines = 3, overflow = TextOverflow.Ellipsis)
            Row {
                TextButton(onClick = vm::retryPlayback) { Text("Retry", color = p.accent) }
                TextButton(onClick = vm::playNext, enabled = state.queue.hasNext) {
                    Text("Skip Next", color = if (state.queue.hasNext) p.accent else p.textMuted)
                }
            }
        }
    } else if (showBuffering && state.playback.isBuffering) {
        CircularProgressIndicator(Modifier.align(Alignment.Center).size(32.dp), color = p.accent)
    }
}

@Composable
private fun BoxScope.PortraitCinemaStatus(state: PlayerUiState, vm: PlayerViewModel, visible: Boolean) {
    val playback = state.playback
    AnimatedVisibility(
        visible = visible,
        modifier = Modifier.align(Alignment.TopStart).fillMaxWidth(),
        enter = fadeIn(tween(140)),
        exit = fadeOut(tween(120)),
    ) {
        Row(
            Modifier.fillMaxWidth().background(Brush.verticalGradient(listOf(Color.Black.copy(alpha = .76f), Color.Transparent)))
                .padding(start = 8.dp, end = 4.dp, top = 4.dp, bottom = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            Text(playback.currentItem?.title.orEmpty(), Modifier.weight(1f), color = Color.White,
                fontSize = 12.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Pill(playback.hdrUiState.statusBadge)
            if (playback.activeAiModelId != null || playback.aiErrorMessage != null) Pill(playback.aiStatusBadge)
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
        Text(
            "Screen Locked · Tap to unlock",
            Modifier.clip(RoundedCornerShape(24.dp)).background(Color(0xFF0D0F14).copy(alpha = .94f))
                .border(1.dp, Color.White.copy(alpha = .22f), RoundedCornerShape(24.dp))
                .clickable(onClick = onUnlock).padding(horizontal = 18.dp, vertical = 12.dp),
            color = Color.White,
            fontSize = 13.sp,
            fontWeight = FontWeight.SemiBold,
        )
    }
}

private fun Modifier.observeInteraction(onInteraction: () -> Unit): Modifier = composed {
    val currentAction by rememberUpdatedState(onInteraction)
    pointerInput(Unit) {
        awaitEachGesture {
            awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Final)
            currentAction()
            while (true) {
                val event = awaitPointerEvent(PointerEventPass.Final)
                if (event.changes.none { it.pressed }) break
            }
        }
    }
}

private fun source(item: VideoItem) = listOfNotNull(item.resolutionLabel, item.sourceType.name).joinToString(" · ")

@Composable
private fun Title(playback: PlaybackState, modifier: Modifier, wide: Boolean = false) {
    val p = RcTheme.palette
    Column(modifier) {
        Text(playback.currentItem?.title.orEmpty(), color = p.textPrimary, fontSize = if (wide) 16.sp else 19.sp,
            fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
        val details = listOfNotNull(playback.currentItem?.let(::source),
            "PREFETCHED NEXT".takeIf { !wide && playback.isNextPrefetched })
        Text(details.joinToString(" · "), color = p.textMuted, fontSize = 11.sp, maxLines = 1)
    }
}

@Composable
private fun Pill(label: String) {
    val p = RcTheme.palette
    Text(label, Modifier.background(p.card.copy(alpha = .9f), RoundedCornerShape(8.dp))
        .padding(horizontal = 8.dp, vertical = 5.dp), p.accent, fontSize = 10.sp, fontWeight = FontWeight.Bold)
}

@Composable
private fun Action(icon: ImageVector, label: String, click: () -> Unit, enabled: Boolean = true) {
    val p = RcTheme.palette
    IconButton(onClick = click, enabled = enabled) {
        Icon(icon, label, tint = if (enabled) p.textPrimary else p.textMuted.copy(alpha = .45f))
    }
}

@Composable
private fun BoxScope.PortraitPlaybackControls(
    state: PlayerUiState,
    vm: PlayerViewModel,
    exoPlayer: ExoPlayer?,
    visible: Boolean,
    pick: (Picker) -> Unit,
) {
    AnimatedVisibility(
        visible = visible,
        modifier = Modifier.align(Alignment.BottomCenter),
        enter = fadeIn(tween(150)) + slideInVertically(tween(180)) { it / 8 },
        exit = fadeOut(tween(120)) + slideOutVertically(tween(120)) { it / 12 },
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .background(
                    Brush.verticalGradient(
                        listOf(Color.Transparent, Color.Black.copy(alpha = 0.88f)),
                    ),
                )
                .padding(horizontal = 10.dp, vertical = 2.dp),
            verticalArrangement = Arrangement.spacedBy(0.dp),
        ) {
            Timeline(state, vm, exoPlayer, compact = true)
            Transport(state, vm, inVideoOverlay = true)
            Tools(state, vm, pick, wide = false, perksOpen = false, setPerksOpen = {})
        }
    }
}

@Composable
private fun Transport(
    state: PlayerUiState,
    vm: PlayerViewModel,
    playFocusRequester: FocusRequester? = null,
    inVideoOverlay: Boolean = playFocusRequester != null,
) {
    val p = RcTheme.palette
    val overlayStyle = inVideoOverlay || playFocusRequester != null
    val profileButtonSize = rememberDeviceLayoutProfile().playerControlButtonSize
    val buttonSize = when {
        playFocusRequester != null -> (profileButtonSize - 10.dp).coerceAtLeast(56.dp)
        inVideoOverlay -> (profileButtonSize - 8.dp).coerceAtLeast(48.dp)
        else -> profileButtonSize
    }
    @Composable
    fun Secondary(icon: ImageVector, label: String, click: () -> Unit, enabled: Boolean = true) {
        if (overlayStyle) {
            FilledIconButton(
                onClick = click,
                enabled = enabled,
                modifier = Modifier.size(40.dp),
                colors = IconButtonDefaults.filledIconButtonColors(
                    containerColor = Color.Black.copy(alpha = .42f),
                    contentColor = Color.White,
                    disabledContainerColor = Color.Black.copy(alpha = .24f),
                    disabledContentColor = Color.White.copy(alpha = .4f),
                ),
            ) { Icon(icon, label, Modifier.size(20.dp)) }
        } else {
            Action(icon, label, click, enabled)
        }
    }
    Row(Modifier.widthIn(max = 440.dp).fillMaxWidth()
        .heightIn(min = if (overlayStyle) 52.dp else 60.dp).focusGroup(),
        horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically) {
        Secondary(Icons.Default.Replay10, "Back 10 seconds", { vm.seekBy(-10000) })
        Secondary(Icons.Default.SkipPrevious, "Previous", vm::playPrevious, state.queue.hasPrevious)
        val playButtonModifier = if (playFocusRequester == null) {
            Modifier.size(buttonSize)
        } else {
            Modifier.size(buttonSize).focusRequester(playFocusRequester)
                .border(2.dp, Color.White.copy(alpha = .32f), androidx.compose.foundation.shape.CircleShape)
        }
        FilledIconButton(onClick = vm::togglePlayPause, modifier = playButtonModifier,
            colors = IconButtonDefaults.filledIconButtonColors(containerColor = p.accent, contentColor = p.onAccent)) {
            when {
                state.playback.isBuffering -> CircularProgressIndicator(
                    modifier = Modifier.size(26.dp),
                    color = p.onAccent,
                    strokeWidth = 2.5.dp,
                )
                state.playback.isPlaying -> Icon(Icons.Default.Pause, "Pause", Modifier.size(26.dp))
                else -> Icon(Icons.Default.PlayArrow, "Play", Modifier.size(26.dp))
            }
        }
        Secondary(Icons.Default.SkipNext, "Next", vm::playNext, state.queue.hasNext)
        Secondary(Icons.Default.Forward10, "Forward 10 seconds", { vm.seekBy(10000) })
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
private fun Frame(bytes: ByteArray?, modifier: Modifier) {
    val image by produceState<androidx.compose.ui.graphics.ImageBitmap?>(null, bytes) {
        if (bytes == null) {
            value = null
        } else {
            value = withContext(Dispatchers.Default) {
                BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap()
            }
        }
    }
    Box(modifier.clip(RoundedCornerShape(6.dp)).background(RcTheme.palette.cardElevated),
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
        bufferedPositionMs = (exoPlayer?.bufferedPosition ?: 0L).coerceAtLeast(0L),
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
    bufferedPositionMs: Long,
    compact: Boolean,
    onSeek: (Long) -> Unit,
    onScrubStart: () -> Unit,
    onScrubMove: (Long) -> Unit,
    onScrubFinish: (Long) -> Unit,
    onScrubCancel: () -> Unit,
) {
    val positionMs by positionMsFlow.collectAsStateWithLifecycle()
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
            Modifier.background(p.card, RoundedCornerShape(10.dp)).padding(5.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            if (scrubPreviewEnabled) Frame(scrubPreviewBytes, Modifier.size(120.dp, 68.dp))
            activeChapterTitle(target, chapters)?.let { title ->
                Text(title, color = p.accent, fontSize = 10.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Text(
                "${shortTimestamp(target)}  (${signedDelta(target - positionMs)})",
                color = p.textPrimary,
                fontWeight = FontWeight.SemiBold,
                fontSize = 12.sp,
                style = LocalTextStyle.current.copy(fontFeatureSettings = "tnum"),
            )
        }
    }
}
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
    var overflowExpanded by remember { mutableStateOf(false) }
    val tools = listOf(
        PlayerTool("speed", "Speed", Icons.Default.Speed, playback.speed != 1f),
        PlayerTool("audio", "Audio", Icons.Default.Audiotrack,
            playback.eqPreset != EqPreset.FLAT || playback.audioDelayMs != 0),
        PlayerTool("subs", "Subs", Icons.Default.Subtitles,
            playback.subtitleTracks.any { it.selected } || playback.externalSubtitleUri != null),
        PlayerTool("compare", "Compare", Icons.Default.CompareArrows, playback.comparisonMode != ComparisonMode.OFF),
        PlayerTool("more", "More", Icons.Default.MoreVert, overflowExpanded),
    )
    val overflowTools = listOf(
        PlayerTool("resize", "Resize", Icons.Default.AspectRatio, playback.resizeMode != ResizeMode.FIT),
        PlayerTool("picture", "Picture", Icons.Default.Tune,
            playback.vividEnabled || playback.sharpenEnabled || playback.upscaleEnabled),
        PlayerTool("ai", "AI", Icons.Default.AutoAwesome, playback.activeAiModelId != null),
        PlayerTool("queue", "Queue", Icons.Default.Queue, state.isQueueDrawerOpen),
    )
    FloatingPlayerToolbar(
        tools = tools,
        overflowTools = overflowTools,
        onToolSelected = { id ->
            when (id) {
                "resize" -> vm.cycleResizeMode()
                "compare" -> chooseComparisonMode(
                    vm,
                    if (playback.comparisonMode == ComparisonMode.OFF) ComparisonMode.SPLIT_VERTICAL else ComparisonMode.OFF,
                    playback.comparisonDivider,
                )
                "queue" -> {
                    setPerksOpen(false)
                    vm.toggleQueueDrawer()
                }
                else -> pick(Picker.valueOf(id.uppercase(Locale.ROOT)))
            }
        },
        overflowExpanded = overflowExpanded,
        onOverflowExpandedChange = { overflowExpanded = it },
        modifier = Modifier.fillMaxWidth().padding(top = if (wide) 2.dp else 8.dp),
    )
}
@Composable
private fun QueueHeading(title: String, count: Int, modifier: Modifier = Modifier) {
    Row(modifier.fillMaxWidth().padding(vertical = 14.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(title, Modifier.weight(1f), RcTheme.palette.textPrimary, fontWeight = FontWeight.Bold)
        Pill("QUEUE · $count")
    }
}

private fun LazyListScope.queueRows(state: PlayerUiState, vm: PlayerViewModel, upcomingFirst: Boolean) {
    val queue = state.queue
    if (queue.items.isEmpty()) {
        item(key = "empty_queue") {
            Text("Queue empty", color = RcTheme.palette.textMuted, fontSize = 13.sp)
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
        Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(p.card)
            .clickable { vm.selectQueueIndex(index) }.padding(9.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Frame(if (next) state.upNextThumbnail else null, Modifier.size(72.dp, 42.dp))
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
    pick: (Picker) -> Unit,
    close: () -> Unit,
    modifier: Modifier,
    gesturesEnabled: Boolean,
    onToggleGestures: () -> Unit,
) {
    val playback = state.playback
    val p = RcTheme.palette
    var subtitleQuery by remember(playback.currentItem?.id) { mutableStateOf(playback.currentItem?.title.orEmpty()) }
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
                FilterChip(
                    selected = selected,
                    onClick = { pick(destination) },
                    label = { Text(label) },
                )
            }
        }
        key(picker) {
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(bottom = 16.dp)) {
                when (picker) {
                    Picker.SPEED -> {
                        Text("Playback speed", color = p.textPrimary, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                        listOf(.5f, .75f, 1f, 1.25f, 1.5f, 2f, 3f, 4f).forEach { speed ->
                            Option("$speed×", playback.speed == speed) { vm.setSpeed(speed) }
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
                            Switch(checked = gesturesEnabled, onCheckedChange = { onToggleGestures() },
                                colors = SwitchDefaults.colors(checkedThumbColor = p.onAccent, checkedTrackColor = p.accent))
                        }
                        Column(Modifier.fillMaxWidth().padding(top = 8.dp).clip(RoundedCornerShape(12.dp))
                            .background(Color(0xFF171A20)).border(1.dp, p.border.copy(alpha = .72f), RoundedCornerShape(12.dp)).padding(10.dp)) {
                            Text("GESTURE MAP", color = p.accent, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                            Text("Double tap left / right · seek 10 sec", color = p.textPrimary, fontSize = 11.sp, modifier = Modifier.padding(top = 4.dp))
                            Text("Swipe vertically · brightness / volume", color = p.textPrimary, fontSize = 11.sp)
                            Text("Swipe horizontally · scrub · pinch / drag · zoom", color = p.textPrimary, fontSize = 11.sp)
                        }
                        Text("MKV chapters", Modifier.padding(top = 14.dp), p.textPrimary, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                        if (playback.chapters.isEmpty()) {
                            Text("No chapters in this file", color = p.textMuted, fontSize = 11.sp, modifier = Modifier.padding(vertical = 6.dp))
                        } else {
                            playback.chapters.forEach { chapter ->
                                Row(Modifier.fillMaxWidth().clickable { vm.seekTo(chapter.startMs) }
                                    .heightIn(min = 42.dp).padding(horizontal = 6.dp), verticalAlignment = Alignment.CenterVertically) {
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
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(onClick = vm::setAbLoopStart, modifier = Modifier.weight(1f)) { Text("Set A") }
                            OutlinedButton(onClick = vm::setAbLoopEnd, modifier = Modifier.weight(1f)) { Text("Set B") }
                            OutlinedButton(onClick = vm::clearAbLoop, modifier = Modifier.weight(1f)) { Text("Clear") }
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
                        StatRow("GPU shader pass", stats.shaderPassMs?.let { String.format(Locale.ROOT, "%.2f ms", it) } ?: "Unknown")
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
                                    colors = SliderDefaults.colors(
                                        thumbColor = p.accent,
                                        activeTrackColor = p.accent,
                                        inactiveTrackColor = p.border,
                                    ),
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
                    Picker.AUDIO -> {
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
                                colors = SliderDefaults.colors(thumbColor = p.accent, activeTrackColor = p.accent, inactiveTrackColor = p.border),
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
                            colors = SliderDefaults.colors(thumbColor = p.accent, activeTrackColor = p.accent, inactiveTrackColor = p.border),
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
                            colors = SliderDefaults.colors(
                                thumbColor = p.accent,
                                activeTrackColor = p.accent,
                                inactiveTrackColor = p.border,
                            ),
                        )
                        Text(
                            when {
                                !playback.audioEffectsSupported -> "Audio boost unsupported by this output."
                                playback.audioBoostApplied -> "Boost applied to the active audio track."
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
                                colors = SwitchDefaults.colors(checkedThumbColor = p.onAccent, checkedTrackColor = p.accent),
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
                                colors = SliderDefaults.colors(thumbColor = p.accent, activeTrackColor = p.accent, inactiveTrackColor = p.border),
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
                            colors = SliderDefaults.colors(thumbColor = p.accent, activeTrackColor = p.accent, inactiveTrackColor = p.border),
                        )
                        EnhancementToggle("Upscale", playback.upscaleEnabled, vm::setUpscaleEnabled)
                        Text("Upscale renders at a higher output resolution when the device supports it.", color = p.textMuted, fontSize = 11.sp)
                        Text("Comparison mode", Modifier.padding(top = 8.dp), p.textPrimary, fontSize = 12.sp)
                        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            ComparisonMode.entries.forEach { mode ->
                                FilterChip(selected = playback.comparisonMode == mode,
                                    onClick = { chooseComparisonMode(vm, mode, playback.comparisonDivider) },
                                    label = { Text(mode.label, fontSize = 10.sp) })
                            }
                        }
                        playback.enhancementsBlockedReason?.let {
                            Text(it, color = p.accent, fontSize = 11.sp, modifier = Modifier.padding(top = 6.dp))
                        }
                    }
                    Picker.SUBS -> {
                        Option("Off", playback.subtitleTracks.none { it.selected }) { vm.selectSubtitleTrack(null) }
                        playback.subtitleTracks.forEach { track ->
                            Option(track.label, track.selected) { vm.selectSubtitleTrack(track) }
                        }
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
                        TextButton(
                            enabled = onPickExternalSubtitle != null,
                            onClick = { onPickExternalSubtitle?.invoke(); close() },
                        ) { Text("Load .SRT / .VTT / .ASS", color = p.accent) }
                        Text("Text color", Modifier.padding(top = 10.dp), p.textPrimary, fontSize = 12.sp)
                        Row(Modifier.fillMaxWidth().padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                            listOf(
                                "White" to PlatformColor.WHITE,
                                "Yellow" to PlatformColor.YELLOW,
                                "Cyan" to PlatformColor.CYAN,
                                "Green" to PlatformColor.GREEN,
                            ).forEach { (name, color) ->
                                val argb = color.toLong() and 0xFFFFFFFFL
                                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                    Box(
                                        Modifier.size(30.dp).clip(RoundedCornerShape(50)).background(Color(color))
                                            .border(if (state.subtitleStyle.textColorArgb == argb) 2.dp else 1.dp,
                                                if (state.subtitleStyle.textColorArgb == argb) p.accent else p.border,
                                                RoundedCornerShape(50))
                                            .clickable {
                                                vm.updateSubtitleStyle(
                                                    argb,
                                                    state.subtitleStyle.backgroundOpacity,
                                                    state.subtitleStyle.edgeOutline,
                                                    state.subtitleStyle.bottomPaddingFraction,
                                                )
                                            },
                                    )
                                    Text(name, color = p.textMuted, fontSize = 10.sp, modifier = Modifier.padding(top = 3.dp))
                                }
                            }
                        }
                        Text("Background opacity · ${(state.subtitleStyle.backgroundOpacity * 100).roundToInt()}%", Modifier.padding(top = 10.dp), p.textPrimary, fontSize = 12.sp)
                        Slider(
                            value = state.subtitleStyle.backgroundOpacity,
                            onValueChange = {
                                vm.updateSubtitleStyle(state.subtitleStyle.textColorArgb, it, state.subtitleStyle.edgeOutline, state.subtitleStyle.bottomPaddingFraction)
                            },
                            valueRange = 0f..1f,
                            colors = SliderDefaults.colors(thumbColor = p.accent, activeTrackColor = p.accent, inactiveTrackColor = p.border),
                        )
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Text("Outline edge", Modifier.weight(1f), color = p.textPrimary, fontSize = 12.sp)
                            Switch(
                                checked = state.subtitleStyle.edgeOutline,
                                onCheckedChange = {
                                    vm.updateSubtitleStyle(state.subtitleStyle.textColorArgb, state.subtitleStyle.backgroundOpacity, it, state.subtitleStyle.bottomPaddingFraction)
                                },
                                colors = SwitchDefaults.colors(checkedThumbColor = p.onAccent, checkedTrackColor = p.accent),
                            )
                        }
                        Text("Vertical position · ${(state.subtitleStyle.bottomPaddingFraction * 100).roundToInt()}%", color = p.textPrimary, fontSize = 12.sp)
                        Slider(
                            value = state.subtitleStyle.bottomPaddingFraction,
                            onValueChange = {
                                vm.updateSubtitleStyle(state.subtitleStyle.textColorArgb, state.subtitleStyle.backgroundOpacity, state.subtitleStyle.edgeOutline, it)
                            },
                            valueRange = 0f..0.3f,
                            colors = SliderDefaults.colors(thumbColor = p.accent, activeTrackColor = p.accent, inactiveTrackColor = p.border),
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
                            colors = SliderDefaults.colors(thumbColor = p.accent, activeTrackColor = p.accent, inactiveTrackColor = p.border),
                        )
                        Text("Online subtitle search", Modifier.padding(top = 12.dp), p.textPrimary, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                        OutlinedTextField(
                            value = subtitleQuery,
                            onValueChange = { subtitleQuery = it },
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
                        state.onlineSubtitles.forEach { candidate ->
                            TextButton(
                                onClick = { vm.applyOnlineSubtitle(candidate) },
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Column(Modifier.fillMaxWidth()) {
                                    Text(candidate.title, color = p.textPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text("${candidate.language} · ${candidate.format.uppercase(Locale.ROOT)} · ${candidate.sourceName}", color = p.textMuted, fontSize = 10.sp)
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
                                    "${installed.spec.displayName} · ${if (installed.spec.runtime == AiModelRuntime.NCNN) "NCNN frame inference" else "GPU shader"} (${installed.spec.scaleFactor}×)",
                                    state.activeAiModelId == installed.spec.id,
                                ) { vm.selectAiModel(installed.spec.id) }
                            }
                            Text(
                                "Enhancements run on SDR video. Real-ESRGAN AnimeVideo-v3 and Real-CUGAN run in the background. If inference falls behind, AI pauses and original playback continues. Frame readback can briefly stall. Use Before / after split in Picture to compare.",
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
                                    colors = SliderDefaults.colors(
                                        thumbColor = p.accent,
                                        activeTrackColor = p.accent,
                                        inactiveTrackColor = p.border,
                                    ),
                                )
                            }
                        }
                        playback.aiErrorMessage?.let { err ->
                            Text(err, color = p.error, fontSize = 11.sp, modifier = Modifier.padding(top = 6.dp))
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
                            Text("zz ${shortTimestamp(remaining * 1_000L)} remaining", color = p.accent,
                                modifier = Modifier.padding(start = 10.dp, top = 4.dp))
                        }
                    }
                    Picker.LOOP -> {
                        RepeatMode.entries.forEach { mode ->
                            Option(mode.label, playback.repeatMode == mode) { vm.setRepeatMode(mode) }
                        }
                        Spacer(Modifier.height(8.dp))
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(onClick = vm::setAbLoopStart, modifier = Modifier.weight(1f)) {
                                Text("Set A", color = p.accent)
                            }
                            OutlinedButton(onClick = vm::setAbLoopEnd, modifier = Modifier.weight(1f)) {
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
            Text("-50ms", fontSize = 11.sp, maxLines = 1)
        }
        OutlinedButton(onClick = onReset, modifier = Modifier.weight(1.35f), contentPadding = PaddingValues(horizontal = 2.dp)) {
            Text(if (delayMs == 0) "0ms (Reset)" else "${delayMs}ms (Reset)", fontSize = 11.sp, maxLines = 1)
        }
        OutlinedButton(onClick = onPlus, modifier = Modifier.weight(1f), contentPadding = PaddingValues(horizontal = 4.dp)) {
            Text("+50ms", fontSize = 11.sp, maxLines = 1)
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

@Composable
private fun Option(label: String, selected: Boolean, choose: () -> Unit) {
    val p = RcTheme.palette
    Row(Modifier.fillMaxWidth().selectable(selected, role = Role.RadioButton) {
        choose()
    }.heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
        RadioButton(selected, null, colors = RadioButtonDefaults.colors(p.accent, p.textMuted))
        Text(label, Modifier.padding(start = 12.dp), p.textPrimary)
    }
}
