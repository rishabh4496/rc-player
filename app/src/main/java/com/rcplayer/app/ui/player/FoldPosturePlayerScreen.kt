package com.rcplayer.app.ui.player

import androidx.compose.foundation.clickable
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Fullscreen
import androidx.compose.material.icons.filled.FullscreenExit
import androidx.compose.material.icons.filled.PictureInPictureAlt
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import com.rcplayer.app.core.contracts.RcTheme
import com.rcplayer.app.core.model.ComparisonMode
import com.rcplayer.app.ui.components.RcTextButton as TextButton
import com.rcplayer.app.ui.components.rcBackdrop
import com.rcplayer.app.ui.components.rcOverlaySurface
import com.rcplayer.app.ui.components.rcSurface

@Composable
internal fun FoldPosturePlayerScreen(
    decision: FoldPlayerLayoutDecision,
    wide: Boolean,
    controlsVisible: Boolean,
    playerView: PlayerView,
    state: PlayerUiState,
    viewModel: PlayerViewModel,
    exoPlayer: ExoPlayer?,
    onBack: () -> Unit,
    onRequestToggleOrientation: () -> Unit,
    onEnterPip: (() -> Unit)?,
    onOpenCast: () -> Unit,
    picker: Picker?,
    showPicker: (Picker) -> Unit,
    panel: @Composable (Picker, Modifier) -> Unit,
    comparisonScrollVertical: Boolean,
    onToggleComparisonAxis: () -> Unit,
    onVideoTap: () -> Unit,
    onGestureSeek: () -> Unit = {},
    onInteraction: () -> Unit = {},
    onPressedChanged: (Boolean) -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val palette = RcTheme.palette
    val castState by viewModel.castState.collectAsStateWithLifecycle()
    FoldPlayerLayout(
        decision = decision,
        modifier = modifier.fillMaxSize().rcBackdrop().safeDrawingPadding()
            .observeInteraction(onInteraction = onInteraction, onPressedChanged = onPressedChanged),
        header = { headerModifier ->
            Row(headerModifier, verticalAlignment = Alignment.CenterVertically) {
                Action(Icons.AutoMirrored.Filled.ArrowBack, "Back", onBack, !state.isControlsLocked)
                Text("Now Playing", Modifier.weight(1f), palette.textPrimary, fontWeight = FontWeight.Bold)
                onEnterPip?.let { Action(Icons.Default.PictureInPictureAlt, "Picture in picture", it, !state.isControlsLocked) }
                CastAction(!state.isControlsLocked, onOpenCast)
                Action(
                    if (wide) Icons.Default.FullscreenExit else Icons.Default.Fullscreen,
                    if (wide) "Portrait" else "Landscape",
                    onRequestToggleOrientation,
                    !state.isControlsLocked,
                )
            }
        },
        video = { videoModifier ->
            var comparisonHeightPx by remember { mutableIntStateOf(0) }
            var statusHeightPx by remember { mutableIntStateOf(0) }
            val comparisonVisible = state.playback.comparisonMode != ComparisonMode.OFF &&
                !state.isControlsLocked && picker == null
            val statusVisible = controlsVisible && !state.seekView && !state.isControlsLocked && picker == null &&
                state.playback.errorMessage == null
            val density = LocalDensity.current
            val comparisonTopInset = if (statusVisible && statusHeightPx > 0) {
                with(density) { statusHeightPx.toDp() }
            } else {
                0.dp
            }
            val comparisonBottomInset = if (comparisonVisible && comparisonHeightPx > 0) {
                with(density) { comparisonHeightPx.toDp() }
            } else {
                0.dp
            }
            val subtitleBottomInsetPx = if (comparisonVisible && comparisonHeightPx > 0) {
                comparisonHeightPx.toFloat() + with(density) { 14.dp.toPx() }
            } else {
                0f
            }
            Box(videoModifier.background(Color.Black)) {
                PlayerVideoSurface(
                    playerView = playerView,
                    exoPlayer = exoPlayer,
                    state = state,
                    vm = viewModel,
                    wide = wide,
                    locked = state.isControlsLocked,
                    drawer = state.isQueueDrawerOpen,
                    panelOpen = picker != null,
                    gestureSettings = state.gestureSettings,
                    scrollVertical = comparisonScrollVertical,
                    controlsBottomInsetPx = subtitleBottomInsetPx,
                    comparisonTopInset = comparisonTopInset,
                    comparisonBottomInset = comparisonBottomInset,
                    onSingleTap = onVideoTap,
                    onGestureSeek = onGestureSeek,
                )
                PortraitCinemaStatus(
                    state = state,
                    vm = viewModel,
                    visible = statusVisible,
                    onPick = showPicker,
                    onHeightChanged = { statusHeightPx = it },
                )
                if (comparisonVisible) {
                    ComparisonStrip(
                        mode = state.playback.comparisonMode,
                        onModeChange = { mode ->
                            chooseComparisonMode(viewModel, mode, state.playback.comparisonDivider)
                        },
                        vertical = comparisonScrollVertical,
                        onFlipAxis = onToggleComparisonAxis,
                        modifier = Modifier.align(Alignment.BottomCenter)
                            .padding(8.dp)
                            .faded({ if (state.seekView) 0f else 1f })
                            .onSizeChanged { if (it.height > 0) comparisonHeightPx = it.height },
                    )
                }
            }
        },
        details = { detailsModifier -> Column(detailsModifier) {
            if (controlsVisible && !state.isControlsLocked) CastControlBar(castState, viewModel::toggleCastPlayback, viewModel::seekCastTo, viewModel::stopCasting,
                viewModel::dismissCastError)
            val rest = Modifier.weight(1f).fillMaxWidth()
            if (state.isQueueDrawerOpen) {
                Column(
                    rest.padding(horizontal = 12.dp, vertical = 8.dp)
                        .rcOverlaySurface(RcTheme.style.corner(16.dp), backing = 0.96f)
                        .padding(12.dp),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        QueueHeading("Playlist", state.queue.items.size, Modifier.weight(1f))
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
            } else if (picker != null) {
                panel(picker, rest)
            } else {
                Column(
                    rest.padding(horizontal = 12.dp, vertical = 8.dp)
                        .verticalScroll(rememberScrollState()),
                ) {
                    PortraitPlaybackControls(
                        state = state,
                        vm = viewModel,
                        exoPlayer = exoPlayer,
                        allowed = state.playback.errorMessage == null && !state.isControlsLocked,
                        open = controlsVisible,
                        pick = showPicker,
                        modifier = Modifier.fillMaxWidth(),
                        scrim = false,
                    )
                    Title(state.playback, Modifier.padding(top = 10.dp))
                    Row(
                        Modifier.fillMaxWidth().padding(top = 10.dp, bottom = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text("Up next", Modifier.weight(1f), palette.textPrimary, fontWeight = FontWeight.SemiBold)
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
                                Text(next.title, color = palette.textPrimary, fontSize = 14.sp,
                                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(source(next), color = palette.textMuted, fontSize = 11.sp,
                                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                            Pill("NEXT")
                        }
                    } ?: Text("No upcoming videos", color = palette.textMuted, fontSize = 12.sp)
                }
            }
        } },
    )
}
