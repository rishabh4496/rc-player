package com.rcplayer.app.ui.player

import android.content.res.Configuration
import android.graphics.BitmapFactory
import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivity
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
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
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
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
import androidx.media3.ui.PlayerView
import com.rcplayer.app.core.contracts.RcTheme
import com.rcplayer.app.core.model.*
import com.rcplayer.app.ui.adaptive.rememberDeviceLayoutProfile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.util.Locale

private enum class Picker(val title: String) {
    SPEED("Playback speed"), SUBS("Subtitles"), AUDIO("Audio"), HDR("HDR output"), AI("AI Enhancement")
}

@Composable
fun PlayerScreen(
    viewModel: PlayerViewModel,
    exoPlayer: ExoPlayer?,
    onBack: () -> Unit,
    onOpenSettingsLab: () -> Unit,
    onRequestToggleOrientation: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val layout = rememberDeviceLayoutProfile()
    val wide = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE
    val p = RcTheme.palette
    var picker by remember { mutableStateOf<Picker?>(null) }
    val showPicker: (Picker) -> Unit = { picker = it }
    if (wide) {
        Landscape(state, viewModel, exoPlayer, onBack, onRequestToggleOrientation, onOpenSettingsLab,
            picker != null, showPicker, modifier)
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
                            Video(exoPlayer, state.playback.resizeMode)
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
                        Tools(state.playback, viewModel, showPicker, false)
                    }
                    LazyColumn(Modifier.weight(0.38f).fillMaxHeight()) {
                        item { QueueHeading("Up Next", state.queue.items.size) }
                        queueRows(state, viewModel, upcomingFirst = true)
                    }
                }
            } else {
                Box(Modifier.fillMaxWidth().aspectRatio(16f / 9f).background(Color.Black)) {
                    Video(exoPlayer, state.playback.resizeMode)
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
                        Tools(state.playback, viewModel, showPicker, false)
                        QueueHeading("Up Next", state.queue.items.size)
                    }
                    queueRows(state, viewModel, upcomingFirst = true)
                }
            }
        }
    }
    picker?.let { SelectionDialog(it, state, viewModel, onOpenSettingsLab) { picker = null } }
}

@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
@Composable
private fun Video(exo: ExoPlayer?, mode: ResizeMode) {
    AndroidView(
        modifier = Modifier.fillMaxSize(),
        factory = { context ->
            // PlayerView's default surface_type is surface_view, required for HDR output.
            PlayerView(context).apply { useController = false }
        },
        onRelease = { it.player = null },
        update = { view ->
            if (view.player !== exo) view.player = exo
            view.resizeMode = when (mode) {
                ResizeMode.FIT -> AspectRatioFrameLayout.RESIZE_MODE_FIT
                ResizeMode.FILL -> AspectRatioFrameLayout.RESIZE_MODE_FILL
                ResizeMode.ZOOM -> AspectRatioFrameLayout.RESIZE_MODE_ZOOM
                ResizeMode.CINEMA_21_9 -> AspectRatioFrameLayout.RESIZE_MODE_FIXED_WIDTH
                ResizeMode.STRETCH -> AspectRatioFrameLayout.RESIZE_MODE_FILL
            }
        },
    )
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
) {
    ImmersiveBars()
    val p = RcTheme.palette
    val playback = state.playback
    var visible by remember { mutableStateOf(true) }
    var interaction by remember { mutableIntStateOf(0) }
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
    BackHandler(locked || drawer) {
        if (drawer) vm.toggleQueueDrawer()
    }
    Box(modifier.fillMaxSize().background(Color.Black).pointerInput(Unit) {
        awaitEachGesture {
            awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            interaction++
        }
    }) {
        Video(exo, playback.resizeMode)
        Box(Modifier.matchParentSize().pointerInput(locked, drawer) {
            detectTapGestures {
                if (drawer) vm.toggleQueueDrawer() else if (!locked) visible = !visible
            }
        })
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
                    Action(Icons.Default.Lock, "Lock controls", vm::toggleControlsLock)
                    Action(Icons.Default.FullscreenExit, "Portrait", rotate)
                }
                Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                    if (playback.errorMessage == null) Transport(state, vm)
                }
                Timeline(state, vm)
                Tools(playback, vm, pick, true)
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
private fun Transport(state: PlayerUiState, vm: PlayerViewModel) {
    val p = RcTheme.palette
    val buttonSize = rememberDeviceLayoutProfile().playerControlButtonSize
    Row(Modifier.widthIn(max = 440.dp).fillMaxWidth().heightIn(min = 60.dp),
        horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically) {
        Action(Icons.Default.Replay10, "Back 10 seconds", { vm.seekBy(-10000) })
        Action(Icons.Default.SkipPrevious, "Previous", vm::playPrevious, state.queue.hasPrevious)
        FilledIconButton(onClick = vm::togglePlayPause, modifier = Modifier.size(buttonSize),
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
private fun Tools(playback: PlaybackState, vm: PlayerViewModel, pick: (Picker) -> Unit, wide: Boolean) {
    Row(Modifier.fillMaxWidth().padding(vertical = 5.dp), verticalAlignment = Alignment.CenterVertically) {
        Row(Modifier.weight(1f).horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(5.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Tool(playback.resizeMode.label, Icons.Default.AspectRatio, wide, vm::cycleResizeMode)
            Tool(if (wide) "${playback.speed}×" else "Speed", Icons.Default.Speed, wide) { pick(Picker.SPEED) }
            Tool("Subs", Icons.Default.Subtitles, wide) { pick(Picker.SUBS) }
            Tool("Audio", Icons.Default.Audiotrack, wide) { pick(Picker.AUDIO) }
            Tool("HDR", Icons.Default.HdrOn, wide) { pick(Picker.HDR) }
            AiChipButton(playback.aiStatusBadge, playback.activeAiModelId != null) { pick(Picker.AI) }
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
    close: () -> Unit,
) {
    val playback = state.playback
    val p = RcTheme.palette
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
                    }
                    Picker.SUBS -> {
                        Option("Off", playback.subtitleTracks.none { it.selected }, close) { vm.selectSubtitleTrack(null) }
                        playback.subtitleTracks.forEach { track ->
                            Option(track.label, track.selected, close) { vm.selectSubtitleTrack(track) }
                        }
                    }
                    Picker.AI -> {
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
                }
            }
        },
    )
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
