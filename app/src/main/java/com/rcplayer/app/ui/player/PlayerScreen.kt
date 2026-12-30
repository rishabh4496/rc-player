package com.rcplayer.app.ui.player

import android.content.res.Configuration
import android.graphics.Color as PlatformColor
import android.media.AudioManager
import android.graphics.BitmapFactory
import android.provider.Settings
import android.util.TypedValue
import android.view.KeyEvent as AndroidKeyEvent
import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivity
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Popup
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.CaptionStyleCompat
import androidx.media3.ui.PlayerView
import com.rcplayer.app.core.contracts.RcTheme
import com.rcplayer.app.core.model.*
import com.rcplayer.app.ui.adaptive.rememberDeviceLayoutProfile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.util.Locale
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.roundToInt

private enum class Picker(val title: String) {
    SPEED("Playback speed"), SUBS("Subtitles"), AUDIO("Audio"), DECODER("Decoder mode"), HDR("HDR output"),
    PICTURE("Picture enhancements"), AI("AI Enhancement"),
    SLEEP("Sleep timer"), LOOP("Repeat & A-B loop"), STATS("Media info / stream stats"),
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
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val layout = rememberDeviceLayoutProfile()
    val wide = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE
    val p = RcTheme.palette
    var picker by remember { mutableStateOf<Picker?>(null) }
    val showPicker: (Picker) -> Unit = { picker = it }
    BackHandler(enabled = picker != null || state.isQueueDrawerOpen || state.isControlsLocked) {
        when {
            picker != null -> picker = null
            state.isQueueDrawerOpen -> viewModel.toggleQueueDrawer()
            state.isControlsLocked -> viewModel.toggleControlsLock()
        }
    }
    if (wide) {
        Landscape(state, viewModel, exoPlayer, onBack, onRequestToggleOrientation, onOpenSettingsLab,
            picker != null, showPicker, modifier, onEnterPip)
    } else {
        LaunchedEffect(viewModel) {
            if (state.isControlsLocked) viewModel.toggleControlsLock()
            if (state.isQueueDrawerOpen) viewModel.toggleQueueDrawer()
        }
        Column(modifier.fillMaxSize().background(Brush.verticalGradient(listOf(p.canvasStart, p.canvasEnd)))
            .safeDrawingPadding()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Action(Icons.AutoMirrored.Filled.ArrowBack, "Back", onBack)
                Text("Now Playing", Modifier.weight(1f), p.textPrimary, fontWeight = FontWeight.Bold)
                onEnterPip?.let { Action(Icons.Default.PictureInPictureAlt, "Picture in picture", it) }
                Action(Icons.Default.Fullscreen, "Landscape", onRequestToggleOrientation)
            }
            if (layout.useSideBySidePlayerInPortrait) {
                // Unfolded foldables & portrait tablets: side-by-side video/controls + Up Next queue
                Row(
                    Modifier.fillMaxWidth().weight(1f).padding(horizontal = layout.contentHorizontalPadding),
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    Column(Modifier.weight(0.62f).fillMaxHeight().verticalScroll(rememberScrollState())) {
                        Box(Modifier.fillMaxWidth().aspectRatio(16f / 9f).clip(RoundedCornerShape(14.dp)).background(Color.Black)) {
                            PlayerVideoSurface(exoPlayer, state, viewModel, wide = false, locked = state.isControlsLocked,
                                drawer = state.isQueueDrawerOpen, onSingleTap = viewModel::togglePlayPause)
                            Row(Modifier.padding(10.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                Pill(state.playback.hdrUiState.statusBadge)
                                if (state.playback.activeAiModelId != null) Pill(state.playback.aiStatusBadge)
                                state.playback.currentItem?.let { Pill(source(it)) }
                            }
                            Status(state, viewModel)
                        }
                        Title(state.playback, Modifier.padding(top = 14.dp))
                        Timeline(state, viewModel)
                        Transport(state, viewModel)
                        Tools(state, viewModel, showPicker, false)
                    }
                    LazyColumn(Modifier.weight(0.38f).fillMaxHeight()) {
                        item { QueueHeading("Up Next", state.queue.items.size) }
                        queueRows(state, viewModel, upcomingFirst = true)
                    }
                }
            } else {
                Box(Modifier.fillMaxWidth().aspectRatio(16f / 9f).background(Color.Black)) {
                    PlayerVideoSurface(exoPlayer, state, viewModel, wide = false, locked = state.isControlsLocked,
                        drawer = state.isQueueDrawerOpen, onSingleTap = viewModel::togglePlayPause)
                    Row(Modifier.padding(10.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Pill(state.playback.hdrUiState.statusBadge)
                        if (state.playback.activeAiModelId != null) Pill(state.playback.aiStatusBadge)
                        state.playback.currentItem?.let { Pill(source(it)) }
                    }
                    Status(state, viewModel)
                }
                LazyColumn(Modifier.fillMaxWidth().weight(1f).padding(horizontal = layout.contentHorizontalPadding)) {
                    item {
                        Title(state.playback, Modifier.padding(top = 14.dp))
                        Timeline(state, viewModel)
                        Transport(state, viewModel)
                        Tools(state, viewModel, showPicker, false)
                        QueueHeading("Up Next", state.queue.items.size)
                    }
                    queueRows(state, viewModel, upcomingFirst = true)
                }
            }
        }
    }
    picker?.let { SelectionDialog(it, state, viewModel, onOpenSettingsLab, onPickExternalSubtitle) { picker = null } }
}

@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
@Composable
private fun Video(exo: ExoPlayer?, mode: ResizeMode, subtitleStyle: SubtitleStyleConfig) {
    BoxWithConstraints(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        val cinema = mode == ResizeMode.CINEMA_21_9
        val cinemaRatio = 21f / 9f
        val playerModifier = if (cinema) {
            val width = cinema21_9PlayerWidth(maxWidth, maxHeight)
            Modifier.width(width).aspectRatio(cinemaRatio)
        } else {
            Modifier.fillMaxSize()
        }
        AndroidView(
            modifier = playerModifier,
            factory = { context ->
                // PlayerView's default surface_type is surface_view, required for HDR output.
                PlayerView(context).apply { useController = false }
            },
            onRelease = { it.player = null },
            update = { view ->
                if (view.player !== exo) view.player = exo
                view.resizeMode = playerViewResizeMode(mode)
                view.subtitleView?.apply {
                    setFixedTextSize(TypedValue.COMPLEX_UNIT_SP, subtitleStyle.sizePreset.textSizeSp)
                    setStyle(
                        CaptionStyleCompat(
                            subtitleStyle.textColorArgb.toInt(),
                            PlatformColor.argb((subtitleStyle.backgroundOpacity * 255).roundToInt(), 0, 0, 0),
                            PlatformColor.TRANSPARENT,
                            if (subtitleStyle.edgeOutline) CaptionStyleCompat.EDGE_TYPE_OUTLINE else CaptionStyleCompat.EDGE_TYPE_NONE,
                            subtitleStyle.textColorArgb.toInt(),
                            null,
                        ),
                    )
                    setBottomPaddingFraction(subtitleStyle.bottomPaddingFraction)
                }
            },
        )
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
) {
    val p = RcTheme.palette
    val enabled = !locked && !drawer
    val currentState = rememberUpdatedState(state)
    val currentTap = rememberUpdatedState(onSingleTap)
    val context = LocalContext.current
    val audioManager = remember(context) { context.getSystemService(AudioManager::class.java) }
    val window = LocalActivity.current?.window
    var hint by remember { mutableStateOf<GestureHint?>(null) }
    var boostStarted by remember { mutableStateOf(false) }

    DisposableEffect(window) {
        val originalBrightness = window?.attributes?.screenBrightness
        onDispose {
            if (boostStarted) {
                vm.stopSpeedBoost()
                boostStarted = false
            }
            if (window != null && originalBrightness != null) {
                runCatching {
                    window.attributes = window.attributes.apply {
                        screenBrightness = originalBrightness
                    }
                }
            }
        }
    }

    LaunchedEffect(hint) {
        val shown = hint ?: return@LaunchedEffect
        delay(1_250)
        if (hint == shown) hint = null
    }

    Box(Modifier.fillMaxSize()) {
        Video(exoPlayer, state.playback.resizeMode, state.subtitleStyle)
        Box(
            Modifier.matchParentSize()
                .pointerInput(enabled) {
                    if (!enabled) return@pointerInput
                    detectTapGestures(
                        onTap = { currentTap.value() },
                        onDoubleTap = { position ->
                            val third = size.width / 3f
                            when {
                                position.x < third -> {
                                    vm.seekBy(-10_000)
                                    hint = GestureHint("−10s")
                                }
                                position.x > third * 2f -> {
                                    vm.seekBy(10_000)
                                    hint = GestureHint("+10s")
                                }
                                else -> vm.togglePlayPause()
                            }
                        },
                        onLongPress = {
                            boostStarted = true
                            vm.startSpeedBoost()
                        },
                        onPress = {
                            tryAwaitRelease()
                            if (boostStarted) {
                                vm.stopSpeedBoost()
                                boostStarted = false
                            }
                        },
                    )
                }
                .pointerInput(enabled) {
                    if (!enabled) return@pointerInput
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                        val startX = down.position.x
                        val startPlayback = currentState.value.playback
                        val duration = startPlayback.durationMs.coerceAtLeast(0L)
                        val width = size.width.toFloat().coerceAtLeast(1f)
                        val height = size.height.toFloat().coerceAtLeast(1f)
                        val startBrightness = window?.attributes?.screenBrightness
                            ?.takeIf { it >= 0f }
                            ?: runCatching {
                                Settings.System.getInt(context.contentResolver, Settings.System.SCREEN_BRIGHTNESS) / 255f
                            }.getOrNull()?.coerceIn(0.05f, 1f)
                            ?: 0.5f
                        val startVolume = audioManager?.getStreamVolume(AudioManager.STREAM_MUSIC) ?: 0
                        val maxVolume = audioManager?.getStreamMaxVolume(AudioManager.STREAM_MUSIC)?.coerceAtLeast(1) ?: 1
                        var drag = androidx.compose.ui.geometry.Offset.Zero
                        var axis = 0 // 0 undecided, 1 horizontal, 2 vertical
                        var targetMs = startPlayback.positionMs
                        var pinchStarted = false
                        var pinchHandled = false
                        var pinchStartDistance = 0f

                        while (true) {
                            val event = awaitPointerEvent(PointerEventPass.Initial)
                            val pressed = event.changes.filter { it.pressed }
                            if (pressed.size >= 2) {
                                val first = pressed[0].position
                                val second = pressed[1].position
                                val distance = hypot(
                                    (first.x - second.x).toDouble(),
                                    (first.y - second.y).toDouble(),
                                ).toFloat().coerceAtLeast(1f)
                                if (!pinchStarted) {
                                    pinchStarted = true
                                    pinchStartDistance = distance
                                    if (axis == 1) {
                                        vm.cancelScrub()
                                        hint = null
                                    }
                                } else if (!pinchHandled && abs(distance / pinchStartDistance - 1f) > 0.12f) {
                                    val nextMode = if (currentState.value.playback.resizeMode == ResizeMode.ZOOM) {
                                        ResizeMode.FIT
                                    } else {
                                        ResizeMode.ZOOM
                                    }
                                    vm.setResizeMode(nextMode)
                                    pinchHandled = true
                                }
                                event.changes.forEach { it.consume() }
                            } else if (pressed.isEmpty()) {
                                if (axis == 1) {
                                    if (pinchStarted) vm.cancelScrub() else vm.onScrubFinished(targetMs)
                                    hint = null
                                }
                                break
                            } else if (!pinchStarted) {
                                val change = pressed.single()
                                drag += change.position - change.previousPosition
                                if (axis == 0 && drag.getDistance() > viewConfiguration.touchSlop) {
                                    axis = if (abs(drag.x) > abs(drag.y)) 1 else 2
                                }
                                if (axis == 1) {
                                    val deltaMs = (drag.x / width * duration).toLong()
                                    targetMs = (startPlayback.positionMs + deltaMs).coerceIn(0L, duration)
                                    vm.onScrubPreview(targetMs)
                                    hint = GestureHint("", isScrub = true)
                                    change.consume()
                                } else if (axis == 2) {
                                    if (startX < width / 2f) {
                                        val brightness = (startBrightness - drag.y / height).coerceIn(0.05f, 1f)
                                        window?.let { activeWindow ->
                                            activeWindow.attributes = activeWindow.attributes.apply {
                                                screenBrightness = brightness
                                            }
                                        }
                                        hint = GestureHint("Brightness · ${(brightness * 100).roundToInt()}%", brightness)
                                    } else {
                                        val volume = (startVolume - drag.y / height * maxVolume)
                                            .roundToInt().coerceIn(0, maxVolume)
                                        runCatching { audioManager?.setStreamVolume(AudioManager.STREAM_MUSIC, volume, 0) }
                                        hint = GestureHint("Volume · ${(volume * 100 / maxVolume)}%", volume.toFloat() / maxVolume)
                                    }
                                    change.consume()
                                }
                            }
                        }
                    }
                },
        )

        ComparisonOverlay(
            divider = state.playback.comparisonDivider.takeIf {
                state.playback.enhancementsBlockedReason == null &&
                    (state.playback.vividEnabled || state.playback.sharpenEnabled ||
                        state.playback.upscaleEnabled || state.playback.activeAiModelId != null)
            } ?: 0f,
            onDividerChange = vm::setComparisonDivider,
        )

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
            val delta = state.scrubPositionMs - state.playback.positionMs
            Column(
                Modifier.align(if (wide) Alignment.BottomCenter else Alignment.Center)
                    .padding(bottom = if (wide) 74.dp else 8.dp)
                    .background(p.card.copy(alpha = 0.92f), RoundedCornerShape(12.dp))
                    .padding(8.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                if (state.scrubPreviewEnabled) Frame(state.scrubPreviewBytes, Modifier.size(128.dp, 72.dp))
                Text(
                    "${shortTimestamp(state.scrubPositionMs)} (${signedDelta(delta)})",
                    color = p.textPrimary,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold,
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
    }
}

@Composable
private fun ComparisonOverlay(divider: Float, onDividerChange: (Float) -> Unit) {
    if (divider <= 0f) return
    val p = RcTheme.palette
    val currentDivider = rememberUpdatedState(divider)
    val currentOnChange = rememberUpdatedState(onDividerChange)
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val widthPx = with(androidx.compose.ui.platform.LocalDensity.current) { maxWidth.toPx() }
        Text(
            "ORIGINAL",
            Modifier.align(Alignment.TopStart).padding(start = 10.dp, top = 46.dp)
                .background(Color.Black.copy(alpha = 0.65f), RoundedCornerShape(8.dp)).padding(6.dp),
            color = Color.White,
            fontSize = 10.sp,
            fontWeight = FontWeight.Bold,
        )
        Text(
            "ENHANCED",
            Modifier.align(Alignment.TopEnd).padding(end = 10.dp, top = 46.dp)
                .background(Color.Black.copy(alpha = 0.65f), RoundedCornerShape(8.dp)).padding(6.dp),
            color = Color.White,
            fontSize = 10.sp,
            fontWeight = FontWeight.Bold,
        )
        Box(
            Modifier
                .offset(x = maxWidth * divider - 28.dp)
                .width(56.dp)
                .fillMaxHeight()
                .pointerInput(widthPx) {
                    detectDragGestures { change, dragAmount ->
                        change.consume()
                        currentOnChange.value(
                            (currentDivider.value + dragAmount.x / widthPx.coerceAtLeast(1f)).coerceIn(0.02f, 0.98f),
                        )
                    }
                },
            contentAlignment = Alignment.Center,
        ) {
            Box(Modifier.align(Alignment.Center).width(2.dp).fillMaxHeight().background(Color.White))
            Surface(
                modifier = Modifier.size(42.dp),
                shape = RoundedCornerShape(50),
                color = RcTheme.palette.accent,
                shadowElevation = 6.dp,
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(Icons.Default.DragHandle, contentDescription = "Drag before and after divider", tint = Color.White)
                }
            }
        }
    }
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
    lab: () -> Unit,
    picking: Boolean,
    pick: (Picker) -> Unit,
    modifier: Modifier,
    onEnterPip: (() -> Unit)?,
) {
    ImmersiveBars()
    val p = RcTheme.palette
    val playback = state.playback
    var visible by remember { mutableStateOf(true) }
    var interaction by remember { mutableIntStateOf(0) }
    val hiddenControlsFocusRequester = remember { FocusRequester() }
    val playFocusRequester = remember { FocusRequester() }
    val locked = state.isControlsLocked
    val drawer = state.isQueueDrawerOpen
    val canHide = playback.isPlaying && playback.errorMessage == null && !locked &&
        !drawer && !picking && state.scrubPositionMs == null
    LaunchedEffect(visible, canHide, interaction) {
        if (visible && canHide) {
            delay(3500)
            visible = false
        }
    }
    LaunchedEffect(visible, locked, drawer, picking, playback.errorMessage) {
        if (visible && !locked && !drawer && !picking && playback.errorMessage == null) {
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
    Box(modifier.fillMaxSize().background(Color.Black).then(hiddenControlsKeys).pointerInput(Unit) {
        awaitEachGesture {
            awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            interaction++
        }
    }) {
        PlayerVideoSurface(
            exoPlayer = exo,
            state = state,
            vm = vm,
            wide = true,
            locked = locked,
            drawer = drawer,
            onSingleTap = { if (drawer) vm.toggleQueueDrawer() else if (!locked) visible = !visible },
        )
        if (locked) {
            Box(Modifier.align(Alignment.TopEnd).displayCutoutPadding().padding(8.dp)
                .background(p.card.copy(alpha = .7f), RoundedCornerShape(24.dp))) {
                Action(Icons.Default.LockOpen, "Unlock controls", vm::toggleControlsLock)
            }
        } else if (visible) {
            Column(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(
                p.canvasEnd.copy(alpha = .9f), Color.Transparent, p.canvasEnd.copy(alpha = .95f),
            ))).displayCutoutPadding().padding(horizontal = 12.dp, vertical = 6.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                    Action(Icons.AutoMirrored.Filled.ArrowBack, "Back", back)
                    Title(playback, Modifier.weight(1f), wide = true)
                    Pill(playback.hdrUiState.statusBadge)
                    if (playback.activeAiModelId != null) Pill(playback.aiStatusBadge)
                    if (playback.isNextPrefetched) Pill("PREFETCHED NEXT")
                    onEnterPip?.let { Action(Icons.Default.PictureInPictureAlt, "Picture in picture", it) }
                    Action(Icons.Default.Lock, "Lock controls", vm::toggleControlsLock)
                    Action(Icons.Default.FullscreenExit, "Portrait", rotate)
                }
                Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                    if (playback.errorMessage == null) Transport(state, vm, playFocusRequester)
                }
                Timeline(state, vm)
                Tools(state, vm, pick, true)
            }
        }
        Status(state, vm, showBuffering = !(visible && !locked))
        if (drawer) {
            Box(Modifier.matchParentSize().background(Color.Black.copy(alpha = .3f))
                .pointerInput(Unit) { detectTapGestures { vm.toggleQueueDrawer() } })
        }
        AnimatedVisibility(drawer, Modifier.align(Alignment.CenterEnd),
            enter = slideInHorizontally { it }, exit = slideOutHorizontally { it }) {
            val drawerWidth = rememberDeviceLayoutProfile().landscapeQueueDrawerWidth
            Column(Modifier.fillMaxHeight().width(drawerWidth).background(p.card.copy(alpha = .97f))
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
private fun Transport(state: PlayerUiState, vm: PlayerViewModel, playFocusRequester: FocusRequester? = null) {
    val p = RcTheme.palette
    val buttonSize = rememberDeviceLayoutProfile().playerControlButtonSize
    Row(Modifier.widthIn(max = 440.dp).fillMaxWidth().heightIn(min = 60.dp).focusGroup(),
        horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically) {
        Action(Icons.Default.Replay10, "Back 10 seconds", { vm.seekBy(-10000) })
        Action(Icons.Default.SkipPrevious, "Previous", vm::playPrevious, state.queue.hasPrevious)
        val playButtonModifier = if (playFocusRequester == null) Modifier.size(buttonSize)
            else Modifier.size(buttonSize).focusRequester(playFocusRequester)
        FilledIconButton(onClick = vm::togglePlayPause, modifier = playButtonModifier,
            colors = IconButtonDefaults.filledIconButtonColors(containerColor = p.accent, contentColor = p.onAccent)) {
            when {
                state.playback.isBuffering -> CircularProgressIndicator(
                    modifier = Modifier.size(26.dp),
                    color = p.onAccent,
                    strokeWidth = 2.5.dp,
                )
                state.playback.isPlaying -> Icon(Icons.Default.Pause, "Pause", Modifier.size(32.dp))
                else -> Icon(Icons.Default.PlayArrow, "Play", Modifier.size(32.dp))
            }
        }
        Action(Icons.Default.SkipNext, "Next", vm::playNext, state.queue.hasNext)
        Action(Icons.Default.Forward10, "Forward 10 seconds", { vm.seekBy(10000) })
    }
}

private fun timestamp(ms: Long): String {
    val seconds = ms.coerceAtLeast(0) / 1000
    return String.format(Locale.ROOT, "%02d:%02d:%02d", seconds / 3600, seconds / 60 % 60, seconds % 60)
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
private fun Timeline(state: PlayerUiState, vm: PlayerViewModel) {
    val p = RcTheme.palette
    val duration = state.playback.durationMs.coerceAtLeast(0)
    val current = state.scrubPositionMs ?: state.playback.positionMs
    var target by remember(state.playback.currentItem?.id) { mutableStateOf<Long?>(null) }
    DisposableEffect(vm) { onDispose { vm.cancelScrub() } }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(timestamp(current), color = p.textMuted, fontSize = 11.sp)
        BoxWithConstraints(Modifier.weight(1f)) {
            val fraction = (current.toFloat() / duration.coerceAtLeast(1)).coerceIn(0f, 1f)
            Slider(
                value = fraction,
                enabled = duration > 0,
                onValueChange = {
                    val ms = (duration * it.toDouble()).toLong()
                    target = ms
                    vm.onScrubPreview(ms)
                },
                onValueChangeFinished = {
                    target?.let(vm::onScrubFinished)
                    target = null
                },
                colors = SliderDefaults.colors(thumbColor = p.accent, activeTrackColor = p.accent, inactiveTrackColor = p.border),
            )
            if (state.scrubPreviewEnabled && state.scrubPositionMs != null) {
                Box(Modifier.offset(x = maxWidth * fraction).size(1.dp)) {
                    Popup(alignment = Alignment.BottomCenter) {
                        Column(Modifier.background(p.card, RoundedCornerShape(10.dp)).padding(5.dp),
                            horizontalAlignment = Alignment.CenterHorizontally) {
                            Frame(state.scrubPreviewBytes, Modifier.size(112.dp, 63.dp))
                            Text(timestamp(current), color = p.textPrimary, fontSize = 11.sp)
                        }
                    }
                }
            }
        }
        Text(timestamp(duration), color = p.textMuted, fontSize = 11.sp)
    }
}

@Composable
private fun AiChipButton(badge: String, active: Boolean, open: () -> Unit) {
    val p = RcTheme.palette
    val fg = if (active) p.success else p.accent
    Row(
        Modifier
            .clip(RoundedCornerShape(10.dp))
            .background(if (active) p.success.copy(alpha = 0.16f) else p.cardElevated)
            .border(1.dp, if (active) p.success.copy(alpha = 0.5f) else p.border, RoundedCornerShape(10.dp))
            .clickable(onClick = open)
            .padding(horizontal = 9.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(badge, color = fg, fontSize = 10.5.sp, fontWeight = FontWeight.Bold, maxLines = 1)
    }
}

@Composable
private fun Tool(label: String, icon: ImageVector, wide: Boolean, click: () -> Unit) {
    val p = RcTheme.palette
    Column(Modifier.clip(RoundedCornerShape(10.dp)).background(p.cardElevated.copy(alpha = .9f))
        .clickable(onClick = click).widthIn(min = 46.dp).heightIn(min = 38.dp).padding(5.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
        if (!wide) Icon(icon, null, Modifier.size(18.dp), tint = p.accent)
        Text(label, color = p.textPrimary, fontSize = 11.sp, lineHeight = 15.sp)
    }
}

@Composable
private fun Tools(state: PlayerUiState, vm: PlayerViewModel, pick: (Picker) -> Unit, wide: Boolean) {
    val playback = state.playback
    val sleepLabel = when {
        state.sleepTimerEndOfVideo -> "End video"
        state.sleepTimerRemainingSec != null -> "zz ${shortTimestamp(state.sleepTimerRemainingSec * 1_000L)}"
        else -> "Sleep"
    }
    Row(Modifier.fillMaxWidth().padding(vertical = 5.dp).focusGroup(), verticalAlignment = Alignment.CenterVertically) {
        Row(Modifier.weight(1f).horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(5.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Tool(playback.resizeMode.label, Icons.Default.AspectRatio, wide, vm::cycleResizeMode)
            Tool(if (wide) "${playback.speed}×" else "Speed", Icons.Default.Speed, wide) { pick(Picker.SPEED) }
            Tool("Subs", Icons.Default.Subtitles, wide) { pick(Picker.SUBS) }
            Tool("Audio", Icons.Default.Audiotrack, wide) { pick(Picker.AUDIO) }
            Tool(playback.activeDecoderLabel, Icons.Default.Memory, wide) { pick(Picker.DECODER) }
            Tool("HDR", Icons.Default.HdrOn, wide) { pick(Picker.HDR) }
            Tool("Picture", Icons.Default.Tune, wide) { pick(Picker.PICTURE) }
            AiChipButton(playback.aiStatusBadge, playback.activeAiModelId != null) { pick(Picker.AI) }
            Tool(sleepLabel, Icons.Default.Bedtime, wide) { pick(Picker.SLEEP) }
            Tool("Loop", Icons.Default.Repeat, wide) { pick(Picker.LOOP) }
            Tool("Stats", Icons.Default.Info, wide) { pick(Picker.STATS) }
        }
        if (wide) {
            Spacer(Modifier.width(6.dp))
            Tool("Queue", Icons.Default.Queue, true, vm::toggleQueueDrawer)
        }
    }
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
private fun SelectionDialog(
    picker: Picker,
    state: PlayerUiState,
    vm: PlayerViewModel,
    onOpenSettingsLab: () -> Unit,
    onPickExternalSubtitle: (() -> Unit)?,
    close: () -> Unit,
) {
    val playback = state.playback
    val p = RcTheme.palette
    var subtitleQuery by remember(playback.currentItem?.id) { mutableStateOf(playback.currentItem?.title.orEmpty()) }
    AlertDialog(
        onDismissRequest = close,
        containerColor = p.card,
        title = { Text(picker.title, color = p.textPrimary) },
        confirmButton = { TextButton(onClick = close) { Text("Close", color = p.accent) } },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                when (picker) {
                    Picker.SPEED -> PlayerViewModel.speeds.forEach { speed ->
                        Option("$speed×", playback.speed == speed, close) { vm.setSpeed(speed) }
                    }
                    Picker.HDR -> playback.hdrUiState.availablePreferences.forEach { pref ->
                        Option(pref.label, playback.hdrUiState.selectedPreference == pref, close) {
                            vm.setHdrPreference(pref)
                        }
                    }
                    Picker.AUDIO -> {
                        if (playback.audioTracks.isEmpty()) Text("No audio tracks", color = p.textMuted)
                        playback.audioTracks.forEach { track ->
                            Option(track.label, track.selected, close) { vm.selectAudioTrack(track) }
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
                        Option(mode.label, playback.decoderMode == mode, close) { vm.setDecoderMode(mode) }
                    }
                    Picker.PICTURE -> {
                        EnhancementToggle("Vivid enhancement", playback.vividEnabled, vm::setVividEnabled)
                        Text("Color boost for SDR video. Vivid does not create or indicate HDR.", color = p.textMuted, fontSize = 11.sp)
                        EnhancementToggle("Sharpen", playback.sharpenEnabled, vm::setSharpenEnabled)
                        Text("Sharpen strength · ${playback.sharpnessPercent}%", color = p.textPrimary, fontSize = 12.sp)
                        Slider(
                            value = playback.sharpnessPercent.toFloat(),
                            onValueChange = { vm.setSharpnessPercent(it.roundToInt()) },
                            enabled = playback.sharpenEnabled,
                            valueRange = 0f..100f,
                            colors = SliderDefaults.colors(thumbColor = p.accent, activeTrackColor = p.accent, inactiveTrackColor = p.border),
                        )
                        EnhancementToggle("Upscale", playback.upscaleEnabled, vm::setUpscaleEnabled)
                        Text("Upscale renders at a higher output resolution when the device supports it.", color = p.textMuted, fontSize = 11.sp)
                        val comparisonAvailable = playback.vividEnabled || playback.sharpenEnabled ||
                            playback.upscaleEnabled || playback.activeAiModelId != null
                        EnhancementToggle(
                            "Before / after split",
                            playback.comparisonDivider > 0f,
                            { enabled -> vm.setComparisonDivider(if (enabled) 0.5f else 0f) },
                            enabled = playback.enhancementsBlockedReason == null && comparisonAvailable,
                        )
                        if (playback.enhancementsBlockedReason == null && !comparisonAvailable) {
                            Text("Turn on an enhancement to compare the original and enhanced picture.", color = p.textMuted, fontSize = 11.sp)
                        }
                        playback.enhancementsBlockedReason?.let {
                            Text(it, color = p.accent, fontSize = 11.sp, modifier = Modifier.padding(top = 6.dp))
                        }
                    }
                    Picker.SUBS -> {
                        Option("Off", playback.subtitleTracks.none { it.selected }, close) { vm.selectSubtitleTrack(null) }
                        playback.subtitleTracks.forEach { track ->
                            Option(track.label, track.selected, close) { vm.selectSubtitleTrack(track) }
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
                        playback.enhancementsBlockedReason?.let {
                            Text(it, color = p.accent, fontSize = 11.sp, modifier = Modifier.padding(bottom = 6.dp))
                        }
                        Option("Off (Native Video)", state.activeAiModelId == null, close) {
                            vm.selectAiModel(null)
                        }
                        if (state.installedAiModels.isEmpty()) {
                            Text(
                                "No AI models downloaded yet. Download models in Settings to enable real-time GPU enhancement.",
                                color = p.textMuted,
                                fontSize = 12.sp,
                                modifier = Modifier.padding(vertical = 8.dp),
                            )
                        } else {
                            state.installedAiModels.forEach { installed ->
                                Option(
                                    "${installed.spec.displayName} (${installed.spec.scaleFactor}×)",
                                    state.activeAiModelId == installed.spec.id,
                                    close,
                                ) { vm.selectAiModel(installed.spec.id) }
                            }
                            if (state.activeAiModelId != null) {
                                Text(
                                    "Strength · ${state.aiStrengthPercent}%",
                                    color = p.textPrimary,
                                    fontSize = 12.sp,
                                    modifier = Modifier.padding(top = 8.dp),
                                )
                                Slider(
                                    value = state.aiStrengthPercent.toFloat(),
                                    onValueChange = { vm.setAiStrength(it.toInt()) },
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
                        Option("Off", state.sleepTimerRemainingSec == null && !state.sleepTimerEndOfVideo, close) {
                            vm.setSleepTimerMinutes(null)
                        }
                        listOf(15, 30, 45, 60).forEach { minutes ->
                            Option("$minutes min", state.sleepTimerRemainingSec == minutes * 60, close) {
                                vm.setSleepTimerMinutes(minutes)
                            }
                        }
                        Option("End of Video", state.sleepTimerEndOfVideo, close, vm::setSleepTimerEndOfVideo)
                        state.sleepTimerRemainingSec?.let { remaining ->
                            Text("zz ${shortTimestamp(remaining * 1_000L)} remaining", color = p.accent,
                                modifier = Modifier.padding(start = 10.dp, top = 4.dp))
                        }
                    }
                    Picker.LOOP -> {
                        RepeatMode.entries.forEach { mode ->
                            Option(mode.label, playback.repeatMode == mode, close) { vm.setRepeatMode(mode) }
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
                        StatRow("A", playback.abLoopStartMs?.let(::timestamp) ?: "—")
                        StatRow("B", playback.abLoopEndMs?.let(::timestamp) ?: "—")
                    }
                    Picker.STATS -> {
                        val stats = playback.mediaStats
                        val resolution = if (stats.width > 0 && stats.height > 0) "${stats.width} × ${stats.height}" else "Unknown"
                        StatRow("Video codec", stats.videoCodec ?: "Unknown")
                        StatRow("Resolution", resolution)
                        StatRow("Frame rate", if (stats.frameRate > 0f) String.format(Locale.ROOT, "%.2f fps", stats.frameRate) else "Unknown")
                        StatRow("Bitrate", if (stats.videoBitrateKbps > 0) "${stats.videoBitrateKbps} kbps" else "Unknown")
                        StatRow("HDR / color", stats.colorSpace ?: playback.hdrUiState.statusBadge)
                        StatRow("AI shader", playback.activeAiModelId ?: "Off")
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
        },
    )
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
        Text(value, Modifier.weight(0.58f), color = p.textPrimary, fontSize = 12.sp)
    }
}

@Composable
private fun Option(label: String, selected: Boolean, close: () -> Unit, choose: () -> Unit) {
    val p = RcTheme.palette
    Row(Modifier.fillMaxWidth().selectable(selected, role = Role.RadioButton) {
        choose()
        close()
    }.heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
        RadioButton(selected, null, colors = RadioButtonDefaults.colors(p.accent, p.textMuted))
        Text(label, Modifier.padding(start = 12.dp), p.textPrimary)
    }
}
