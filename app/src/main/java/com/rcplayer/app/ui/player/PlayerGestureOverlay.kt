package com.rcplayer.app.ui.player

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.media.AudioManager
import android.provider.Settings
import android.view.Window
import com.rcplayer.app.core.model.PlayerSettings
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Brightness6
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.VolumeOff
import androidx.compose.material.icons.rounded.VolumeUp
import androidx.compose.material.icons.rounded.ZoomIn
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.rcplayer.app.core.contracts.RcTheme
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlin.math.roundToLong

private enum class GestureMode {
    PENDING_DOWN,
    HORIZONTAL_SEEK,
    VERTICAL_BRIGHTNESS,
    VERTICAL_VOLUME,
    LONG_PRESS_SPEED,
    PINCH_ZOOM_PAN,
    IGNORED,
}

// Seeking has no readout of its own: the timeline shows where it is going.
private enum class HudKind { NONE, BRIGHTNESS, VOLUME, SPEED, ZOOM }

private data class HudReadout(
    val kind: HudKind = HudKind.NONE,
    val label: String = "",
    val fraction: Float = 0.5f,
    val isBoost: Boolean = false,
)

@Composable
fun PlayerGestureOverlay(
    enabled: Boolean,
    settings: PlayerSettings,
    durationMs: Long,
    currentPositionProvider: () -> Long,
    isPlaying: Boolean,
    isWideLayout: Boolean,
    sessionBrightnessProvider: () -> Float?,
    currentAudioBoostDb: Int,
    zoomScale: Float,
    panX: Float,
    panY: Float,
    onSingleTap: () -> Unit,
    onTogglePlayPause: () -> Unit,
    onDoubleTapSeek: (deltaMs: Long) -> Unit,
    onScrubStart: () -> Unit,
    onScrubUpdate: (targetMs: Long) -> Unit,
    onScrubFinish: (targetMs: Long) -> Unit,
    onScrubCancel: () -> Unit,
    onBrightnessChange: (Float?) -> Unit,
    onAudioBoostChange: (Int) -> Unit,
    onSpeedBoostStart: (Float) -> Unit,
    onSpeedBoostEnd: () -> Unit,
    onZoomPanChange: (scale: Float, panX: Float, panY: Float) -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val window = remember(context) { context.findWindow() }
    val audioManager = remember(context) { context.applicationContext.getSystemService(Context.AUDIO_SERVICE) as AudioManager }
    val density = LocalDensity.current
    val haptics = LocalHapticFeedback.current
    val viewConfiguration = LocalViewConfiguration.current
    val coroutineScope = rememberCoroutineScope()
    val currentOnSingleTap by rememberUpdatedState(onSingleTap)
    val currentOnTogglePlayPause by rememberUpdatedState(onTogglePlayPause)
    val currentOnDoubleTapSeek by rememberUpdatedState(onDoubleTapSeek)
    val currentOnScrubStart by rememberUpdatedState(onScrubStart)
    val currentOnScrubUpdate by rememberUpdatedState(onScrubUpdate)
    val currentOnScrubFinish by rememberUpdatedState(onScrubFinish)
    val currentOnScrubCancel by rememberUpdatedState(onScrubCancel)
    val currentOnBrightnessChange by rememberUpdatedState(onBrightnessChange)
    val currentOnAudioBoostChange by rememberUpdatedState(onAudioBoostChange)
    val currentOnSpeedBoostStart by rememberUpdatedState(onSpeedBoostStart)
    val currentOnSpeedBoostEnd by rememberUpdatedState(onSpeedBoostEnd)
    val currentOnZoomPanChange by rememberUpdatedState(onZoomPanChange)
    val currentPosition by rememberUpdatedState(currentPositionProvider)
    val currentDuration by rememberUpdatedState(durationMs)
    val currentSettings by rememberUpdatedState(settings)
    val currentZoomScale by rememberUpdatedState(zoomScale)
    val currentPanX by rememberUpdatedState(panX)
    val currentPanY by rememberUpdatedState(panY)
    val currentSessionBrightness by rememberUpdatedState(sessionBrightnessProvider)
    val currentAudioBoost by rememberUpdatedState(currentAudioBoostDb)
    val currentPlaying by rememberUpdatedState(isPlaying)

    var readout by remember { mutableStateOf(HudReadout()) }
    var hudVisible by remember { mutableStateOf(false) }
    var fingerDown by remember { mutableStateOf(false) }
    var fadeJob by remember { mutableStateOf<Job?>(null) }
    var pendingTapJob by remember { mutableStateOf<Job?>(null) }
    var pendingTapZone by remember { mutableStateOf(PlayerGestureMath.GestureZone.CENTER) }
    var pendingTapCount by remember { androidx.compose.runtime.mutableIntStateOf(0) }
    var heldTapJob by remember { mutableStateOf<Job?>(null) }

    fun showHud() {
        fadeJob?.cancel()
        hudVisible = true
    }

    fun fadeHudAfterRelease() {
        fadeJob?.cancel()
        fadeJob = coroutineScope.launch {
            delay(750)
            if (!fingerDown) {
                hudVisible = false
                readout = readout.copy(kind = HudKind.NONE)
            }
        }
    }

    // Shown late, a swipe or a hold after a tap would bring the controls up in the middle of it.
    fun dropHeldTap() {
        val waiting = heldTapJob ?: return
        waiting.cancel()
        heldTapJob = null
        pendingTapCount = 0
    }

    fun recordTap(zone: PlayerGestureMath.GestureZone) {
        if (!currentSettings.doubleTapSeekEnabled) {
            currentOnSingleTap()
            return
        }
        val sameTapSequence = pendingTapCount > 0 && pendingTapZone == zone
        pendingTapJob?.cancel()
        if (!sameTapSequence) {
            pendingTapZone = zone
            pendingTapCount = 1
            if (zone == PlayerGestureMath.GestureZone.CENTER) {
                currentOnSingleTap()
            } else {
                // A side tap may be the start of a double tap seek, which must not flash the
                // controls. So it waits out the double tap time first.
                heldTapJob = coroutineScope.launch {
                    delay(viewConfiguration.doubleTapTimeoutMillis)
                    heldTapJob = null
                    currentOnSingleTap()
                }
            }
        } else {
            pendingTapCount += 1
            if (pendingTapCount == 2) {
                // It is a double tap: drop the single tap, or take it back if it already happened.
                val waiting = heldTapJob
                if (waiting != null) {
                    waiting.cancel()
                    heldTapJob = null
                } else {
                    currentOnSingleTap()
                }
            }
            when (zone) {
                PlayerGestureMath.GestureZone.CENTER -> {
                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    currentOnTogglePlayPause()
                    pendingTapCount = 0
                }
                PlayerGestureMath.GestureZone.LEFT,
                PlayerGestureMath.GestureZone.RIGHT -> {
                    // Each further tap adds one step.
                    val stepMs = currentSettings.doubleTapSeekSeconds.coerceAtLeast(1) * 1_000L
                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    currentOnDoubleTapSeek(if (zone == PlayerGestureMath.GestureZone.LEFT) -stepMs else stepMs)
                }
            }
        }
        if (pendingTapCount > 0) {
            pendingTapJob = coroutineScope.launch {
                delay(650)
                pendingTapCount = 0
            }
        }
    }

    val effectiveGestures = enabled && settings.gesturesEnabled
    val edgeMargin = with(density) { (if (isWideLayout) 20 else 16).dp.toPx() }
    val minSweepPx = with(density) { 48.dp.toPx() }

    Box(
        modifier = modifier
            .fillMaxSize()
            .pointerInput(
                effectiveGestures,
                isWideLayout,
                density,
            ) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = true, pass = PointerEventPass.Main)
                    if (!PlayerGestureMath.isInsideGestureBounds(
                            down.position.x, down.position.y, size.width.toFloat(), size.height.toFloat(),
                            edgeMargin, edgeMargin, edgeMargin, edgeMargin,
                        )
                    ) return@awaitEachGesture

                    fingerDown = true
                    showHud()
                    val gestureSettings = currentSettings
                    val gestureSessionBrightness = currentSessionBrightness()
                    val gestureAudioBoost = currentAudioBoost
                    val gesturePlaying = currentPlaying
                    var mode = GestureMode.PENDING_DOWN
                    val downId = down.id
                    val startX = down.position.x
                    val startY = down.position.y
                    val verticalZone = PlayerGestureMath.verticalSwipeZone(startX, size.width.toFloat())
                    val tapZone = PlayerGestureMath.doubleTapZone(startX, size.width.toFloat())
                    val longPressAllowed = effectiveGestures && gestureSettings.longPressSpeedEnabled && gesturePlaying &&
                        tapZone == PlayerGestureMath.GestureZone.CENTER
                    val longPressDeadlineMs = System.currentTimeMillis() + viewConfiguration.longPressTimeoutMillis
                    var latestPosition = down.position
                    var targetPosition = 0L
                    var scrubPositionDouble = 0.0
                    var lastScrubX = startX
                    var lastScrubUptimeMs = down.uptimeMillis
                    var smoothedScrubSpeed = 0f
                    var lastEmittedScrubMs = 0L
                    var startBrightness = gestureSessionBrightness
                        ?: window?.attributes?.screenBrightness?.takeIf { it >= 0f }
                        ?: readSystemBrightnessFraction(context)
                    var lastAppliedBrightness: Float? = startBrightness
                    var startVolumeFraction = 0f
                    var lastStreamStep = audioManager.getStreamVolume(AudioManager.STREAM_MUSIC)
                    var lastBoostDb = gestureAudioBoost.coerceIn(0, 15)
                    var pinchStartDistance = 1f
                    var pinchStartScale = zoomScale
                    var pinchStartX = panX
                    var pinchStartY = panY
                    var pinchStartCentroidX = startX
                    var pinchStartCentroidY = startY
                    var scrubActive = false
                    var speedBoostActive = false
                    var keepReading = true

                    try {
                        while (keepReading) {
                        val timeoutMs = if (mode == GestureMode.PENDING_DOWN && longPressAllowed) {
                            (longPressDeadlineMs - System.currentTimeMillis()).coerceAtLeast(1L)
                        } else Long.MAX_VALUE
                        val event = if (timeoutMs == Long.MAX_VALUE) {
                            awaitPointerEvent(PointerEventPass.Main)
                        } else {
                            withTimeoutOrNull(timeoutMs) { awaitPointerEvent(PointerEventPass.Main) }
                        }

                        if (event == null) {
                            if (mode == GestureMode.PENDING_DOWN && longPressAllowed) {
                                mode = GestureMode.LONG_PRESS_SPEED
                                speedBoostActive = true
                                haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                val boostSpeed = gestureSettings.longPressSpeed.coerceIn(1f, 4f)
                                currentOnSpeedBoostStart(boostSpeed)
                                readout = HudReadout(HudKind.SPEED, formatSpeedBoostLabel(boostSpeed))
                                showHud()
                            }
                            continue
                        }

                        val pressed = event.changes.filter { it.pressed }
                        if (mode == GestureMode.PINCH_ZOOM_PAN) {
                            if (pressed.size >= 2) {
                                val first = pressed[0].position
                                val second = pressed[1].position
                                val distance = hypot((second.x - first.x).toDouble(), (second.y - first.y).toDouble()).toFloat()
                                val centroidX = (first.x + second.x) / 2f
                                val centroidY = (first.y + second.y) / 2f
                                val scale = PlayerGestureMath.pinchZoomScale(
                                    pinchStartScale,
                                    distance / pinchStartDistance.coerceAtLeast(1f),
                                )
                                val pan = PlayerGestureMath.clampZoomPan(
                                    scale,
                                    pinchStartX + centroidX - pinchStartCentroidX,
                                    pinchStartY + centroidY - pinchStartCentroidY,
                                    size.width.toFloat(),
                                    size.height.toFloat(),
                                )
                                currentOnZoomPanChange(pan.scale, pan.panX, pan.panY)
                                readout = HudReadout(HudKind.ZOOM, "Zoom \u00B7 ${(pan.scale * 100f).roundToInt()}%")
                            } else if (pressed.isEmpty()) {
                                keepReading = false
                            }
                            event.changes.forEach { if (it.pressed) it.consume() }
                            continue
                        }

                        if (pressed.size >= 2) {
                            if (scrubActive) {
                                currentOnScrubCancel()
                                scrubActive = false
                            }
                            if (speedBoostActive) {
                                currentOnSpeedBoostEnd()
                                speedBoostActive = false
                            }
                            if (shouldAllowPinchZoom(effectiveGestures, gestureSettings.pinchZoomEnabled)) {
                                mode = GestureMode.PINCH_ZOOM_PAN
                                val first = pressed[0].position
                                val second = pressed[1].position
                                pinchStartDistance = hypot((second.x - first.x).toDouble(), (second.y - first.y).toDouble()).toFloat().coerceAtLeast(1f)
                                pinchStartCentroidX = (first.x + second.x) / 2f
                                pinchStartCentroidY = (first.y + second.y) / 2f
                                pinchStartScale = currentZoomScale
                                pinchStartX = currentPanX
                                pinchStartY = currentPanY
                                readout = HudReadout(HudKind.ZOOM, "Zoom \u00B7 ${(currentZoomScale * 100f).roundToInt()}%")
                            } else {
                                mode = GestureMode.IGNORED
                            }
                            event.changes.forEach { if (it.pressed) it.consume() }
                            dropHeldTap()
                            continue
                        }

                        val change = event.changes.firstOrNull { it.id == downId }
                        if (change == null) {
                            if (pressed.isEmpty()) keepReading = false
                            continue
                        }

                        if (!change.pressed) {
                            if (pressed.isNotEmpty()) {
                                event.changes.forEach { if (it.pressed) it.consume() }
                                continue
                            }
                            when (mode) {
                                GestureMode.PENDING_DOWN -> {
                                    if (effectiveGestures) recordTap(tapZone) else currentOnSingleTap()
                                }
                                GestureMode.HORIZONTAL_SEEK -> {
                                    currentOnScrubFinish(targetPosition)
                                    scrubActive = false
                                }
                                GestureMode.LONG_PRESS_SPEED -> {
                                    currentOnSpeedBoostEnd()
                                    speedBoostActive = false
                                }
                                else -> Unit
                            }
                            keepReading = false
                            continue
                        }

                        latestPosition = change.position
                        val dx = latestPosition.x - startX
                        val dy = latestPosition.y - startY
                        if (mode == GestureMode.PENDING_DOWN && change.isConsumed) {
                            mode = GestureMode.IGNORED
                            continue
                        }
                        if (mode == GestureMode.PENDING_DOWN && maxOf(abs(dx), abs(dy)) > viewConfiguration.touchSlop) {
                            val horizontal = PlayerGestureMath.isHorizontalSeek(dx, dy)
                            mode = when {
                                !effectiveGestures -> GestureMode.IGNORED
                                horizontal && gestureSettings.seekGestureEnabled && currentDuration > 0L -> GestureMode.HORIZONTAL_SEEK
                                horizontal -> GestureMode.IGNORED
                                verticalZone == PlayerGestureMath.GestureZone.LEFT && gestureSettings.brightnessGestureEnabled -> {
                                    startBrightness = gestureSessionBrightness
                                        ?: window?.attributes?.screenBrightness?.takeIf { it >= 0f }
                                        ?: readSystemBrightnessFraction(context)
                                    lastAppliedBrightness = startBrightness
                                    GestureMode.VERTICAL_BRIGHTNESS
                                }
                                verticalZone == PlayerGestureMath.GestureZone.RIGHT && gestureSettings.volumeGestureEnabled -> {
                                    val maxVolume = audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
                                    startVolumeFraction = PlayerGestureMath.volumeBoostFraction(
                                        audioManager.getStreamVolume(AudioManager.STREAM_MUSIC),
                                        maxVolume,
                                        gestureAudioBoost,
                                        gestureSettings.volumeBoostGestureEnabled,
                                    )
                                    GestureMode.VERTICAL_VOLUME
                                }
                                else -> GestureMode.IGNORED
                            }
                            if (mode == GestureMode.HORIZONTAL_SEEK) {
                                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                currentOnScrubStart()
                                scrubActive = true
                                val liveStart = currentPosition().coerceAtLeast(0L)
                                val fineScrub = fineScrubFraction(dy, minSweepPx)
                                val widthPx = size.width.toFloat().coerceAtLeast(1f)
                                val initialDtMs = (change.uptimeMillis - down.uptimeMillis).coerceAtLeast(16L)
                                val initialSpeed = (abs(dx) / widthPx / (initialDtMs / 1_000f)).coerceIn(0f, 6f)
                                smoothedScrubSpeed = initialSpeed
                                val initialDelta = PlayerGestureMath.incrementalHorizontalSeekDeltaMs(
                                    stepDx = dx,
                                    dtMs = initialDtMs,
                                    width = widthPx,
                                    sensitivityPercent = gestureSettings.seekSensitivityPercent,
                                    durationMs = currentDuration,
                                    fineScrubFraction = fineScrub,
                                    smoothedSpeedScreensPerSec = smoothedScrubSpeed,
                                )
                                scrubPositionDouble = (liveStart.toDouble() + initialDelta)
                                    .coerceIn(0.0, currentDuration.toDouble())
                                targetPosition = scrubPositionDouble.roundToLong().coerceIn(0L, currentDuration)
                                lastScrubX = latestPosition.x
                                lastScrubUptimeMs = change.uptimeMillis
                                lastEmittedScrubMs = targetPosition
                                currentOnScrubUpdate(targetPosition)
                            }
                            if (mode == GestureMode.VERTICAL_BRIGHTNESS) {
                                val brightness = PlayerGestureMath.brightnessForSwipe(startBrightness, dy, size.height.toFloat(), minSweepPx)
                                if (brightnessChangedEnough(lastAppliedBrightness, brightness)) {
                                    lastAppliedBrightness = brightness
                                    currentOnBrightnessChange(brightness)
                                    window?.let { target ->
                                        target.attributes = target.attributes.apply { screenBrightness = brightness ?: -1f }
                                    }
                                }
                                readout = HudReadout(
                                    HudKind.BRIGHTNESS,
                                    brightness?.let { "${(it * 100f).roundToInt()}%" } ?: "AUTO",
                                    brightness ?: 0f,
                                )
                            }
                            if (mode == GestureMode.VERTICAL_VOLUME) {
                                val fraction = (startVolumeFraction - dy / maxOf(size.height * 0.65f, minSweepPx)).coerceIn(
                                    0f, if (gestureSettings.volumeBoostGestureEnabled) 2f else 1f,
                                )
                                val value = PlayerGestureMath.volumeBoostForFraction(
                                    fraction,
                                    audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC),
                                    gestureSettings.volumeBoostGestureEnabled,
                                )
                                if (value.volumeStep != lastStreamStep) {
                                    audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, value.volumeStep, 0)
                                    lastStreamStep = value.volumeStep
                                }
                                if (gestureSettings.volumeBoostGestureEnabled) {
                                    val nextBoost = value.audioBoostDb ?: 0
                                    if (nextBoost != lastBoostDb) {
                                        currentOnAudioBoostChange(nextBoost)
                                        lastBoostDb = nextBoost
                                    }
                                }
                                val boost = fraction > 1f
                                readout = HudReadout(
                                    HudKind.VOLUME,
                                    "${(fraction * 100f).roundToInt()}%",
                                    fraction / if (gestureSettings.volumeBoostGestureEnabled) 2f else 1f,
                                    boost,
                                )
                            }
                            if (mode != GestureMode.PENDING_DOWN) showHud()
                        } else {
                            when (mode) {
                                GestureMode.HORIZONTAL_SEEK -> {
                                    val fineScrub = fineScrubFraction(dy, minSweepPx)
                                    val widthPx = size.width.toFloat().coerceAtLeast(1f)
                                    val stepDx = latestPosition.x - lastScrubX
                                    val dtMs = (change.uptimeMillis - lastScrubUptimeMs).coerceAtLeast(1L)
                                    lastScrubX = latestPosition.x
                                    lastScrubUptimeMs = change.uptimeMillis
                                    if (stepDx != 0f) {
                                        val instantSpeed = (abs(stepDx) / widthPx / (dtMs / 1_000f)).coerceIn(0f, 6f)
                                        smoothedScrubSpeed = if (smoothedScrubSpeed == 0f) {
                                            instantSpeed
                                        } else {
                                            0.65f * smoothedScrubSpeed + 0.35f * instantSpeed
                                        }
                                        val stepDelta = PlayerGestureMath.incrementalHorizontalSeekDeltaMs(
                                            stepDx = stepDx,
                                            dtMs = dtMs,
                                            width = widthPx,
                                            sensitivityPercent = gestureSettings.seekSensitivityPercent,
                                            durationMs = currentDuration,
                                            fineScrubFraction = fineScrub,
                                            smoothedSpeedScreensPerSec = smoothedScrubSpeed,
                                        )
                                        scrubPositionDouble = (scrubPositionDouble + stepDelta)
                                            .coerceIn(0.0, currentDuration.toDouble())
                                        targetPosition = scrubPositionDouble.roundToLong().coerceIn(0L, currentDuration)
                                        if (abs(targetPosition - lastEmittedScrubMs) >= 40L ||
                                            (targetPosition != lastEmittedScrubMs && (targetPosition == 0L || targetPosition == currentDuration))
                                        ) {
                                            lastEmittedScrubMs = targetPosition
                                            currentOnScrubUpdate(targetPosition)
                                        }
                                    }
                                }
                                GestureMode.LONG_PRESS_SPEED -> {
                                    if (gestureSettings.seekGestureEnabled && currentDuration > 0L &&
                                        abs(dx) > viewConfiguration.touchSlop * 2.5f &&
                                        PlayerGestureMath.isHorizontalSeek(dx, dy)
                                    ) {
                                        if (speedBoostActive) {
                                            currentOnSpeedBoostEnd()
                                            speedBoostActive = false
                                        }
                                        readout = readout.copy(kind = HudKind.NONE)
                                        mode = GestureMode.HORIZONTAL_SEEK
                                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        currentOnScrubStart()
                                        scrubActive = true
                                        val liveStart = currentPosition().coerceAtLeast(0L)
                                        scrubPositionDouble = liveStart.toDouble()
                                        targetPosition = liveStart
                                        lastScrubX = latestPosition.x
                                        lastScrubUptimeMs = change.uptimeMillis
                                        smoothedScrubSpeed = 0f
                                        lastEmittedScrubMs = liveStart
                                        currentOnScrubUpdate(liveStart)
                                    }
                                }
                                GestureMode.VERTICAL_BRIGHTNESS -> {
                                    val brightness = PlayerGestureMath.brightnessForSwipe(startBrightness, dy, size.height.toFloat(), minSweepPx)
                                    if (brightnessChangedEnough(lastAppliedBrightness, brightness)) {
                                        lastAppliedBrightness = brightness
                                        currentOnBrightnessChange(brightness)
                                        window?.let { target ->
                                            target.attributes = target.attributes.apply { screenBrightness = brightness ?: -1f }
                                        }
                                    }
                                    readout = HudReadout(
                                        HudKind.BRIGHTNESS,
                                        brightness?.let { "${(it * 100f).roundToInt()}%" } ?: "AUTO",
                                        brightness ?: 0f,
                                    )
                                }
                                GestureMode.VERTICAL_VOLUME -> {
                                    val denominator = maxOf(size.height * 0.65f, minSweepPx)
                                    val fraction = (startVolumeFraction - dy / denominator).coerceIn(
                                        0f, if (gestureSettings.volumeBoostGestureEnabled) 2f else 1f,
                                    )
                                    val value = PlayerGestureMath.volumeBoostForFraction(
                                        fraction,
                                        audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC),
                                        gestureSettings.volumeBoostGestureEnabled,
                                    )
                                    if (value.volumeStep != lastStreamStep) {
                                        audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, value.volumeStep, 0)
                                        lastStreamStep = value.volumeStep
                                    }
                                    if (gestureSettings.volumeBoostGestureEnabled) {
                                        val nextBoost = value.audioBoostDb ?: 0
                                        if (nextBoost != lastBoostDb) {
                                            currentOnAudioBoostChange(nextBoost)
                                            lastBoostDb = nextBoost
                                        }
                                    }
                                    readout = HudReadout(
                                        HudKind.VOLUME,
                                        "${(fraction * 100f).roundToInt()}%",
                                        (fraction / if (gestureSettings.volumeBoostGestureEnabled) 2f else 1f).coerceIn(0f, 1f),
                                        fraction > 1f,
                                    )
                                }
                                else -> Unit
                            }
                        }
                        if (mode != GestureMode.PENDING_DOWN) {
                            change.consume()
                            dropHeldTap()
                        }
                    }
                    } finally {
                        if (scrubActive) currentOnScrubCancel()
                        if (speedBoostActive) currentOnSpeedBoostEnd()
                        fingerDown = false
                        fadeHudAfterRelease()
                    }
                }
            },
    ) {
        AnimatedVisibility(
            visible = hudVisible && readout.kind != HudKind.NONE,
            enter = fadeIn(tween(110)) + scaleIn(initialScale = 0.92f, animationSpec = spring(stiffness = Spring.StiffnessMedium)),
            exit = fadeOut(tween(180)) + scaleOut(targetScale = 0.94f, animationSpec = tween(180)),
            modifier = Modifier.align(Alignment.TopCenter).padding(top = 24.dp),
        ) {
            when (readout.kind) {
                HudKind.SPEED -> GesturePill(readout.label, icon = Icons.Rounded.Speed)
                HudKind.ZOOM -> GesturePill(readout.label, icon = Icons.Rounded.ZoomIn)
                else -> Unit
            }
        }

        AnimatedVisibility(
            visible = hudVisible && readout.kind == HudKind.BRIGHTNESS,
            enter = fadeIn(tween(100)) + scaleIn(initialScale = 0.92f, animationSpec = spring(stiffness = Spring.StiffnessMedium)),
            exit = fadeOut(tween(200)),
            modifier = Modifier.align(Alignment.CenterStart).padding(start = 28.dp),
        ) {
            VerticalFaderPill(Icons.Rounded.Brightness6, readout.label, readout.fraction, false)
        }

        AnimatedVisibility(
            visible = hudVisible && readout.kind == HudKind.VOLUME,
            enter = fadeIn(tween(100)) + scaleIn(initialScale = 0.92f, animationSpec = spring(stiffness = Spring.StiffnessMedium)),
            exit = fadeOut(tween(200)),
            modifier = Modifier.align(Alignment.CenterEnd).padding(end = 28.dp),
        ) {
            val volIcon = if (readout.fraction <= 0.001f) Icons.Rounded.VolumeOff else Icons.Rounded.VolumeUp
            VerticalFaderPill(volIcon, readout.label, readout.fraction, readout.isBoost)
        }
    }
}

@Composable
private fun GesturePill(label: String, icon: ImageVector? = null) {
    val palette = RcTheme.palette
    val pillShape = RoundedCornerShape(28.dp)
    Row(
        modifier = Modifier
            .shadow(16.dp, pillShape, ambientColor = Color.Black.copy(alpha = 0.55f), spotColor = Color.Black.copy(alpha = 0.55f))
            .clip(pillShape)
            .background(
                Brush.verticalGradient(
                    listOf(Color(0xD6141822), Color(0xCC0A0D14)),
                ),
            )
            .border(
                0.85.dp,
                Brush.verticalGradient(
                    listOf(Color.White.copy(alpha = 0.30f), palette.accent.copy(alpha = 0.20f), Color.White.copy(alpha = 0.06f)),
                ),
                pillShape,
            )
            .padding(horizontal = 18.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (icon != null) {
            Icon(icon, contentDescription = null, tint = palette.accent, modifier = Modifier.size(19.dp))
        }
        Text(
            label,
            color = Color.White,
            fontSize = 14.sp,
            fontWeight = FontWeight.SemiBold,
            fontFamily = FontFamily.Monospace,
        )
    }
}

@Composable
private fun VerticalFaderPill(icon: ImageVector, label: String, fraction: Float, boost: Boolean) {
    val palette = RcTheme.palette
    val tint = if (boost) palette.warning else palette.accent
    val animatedFraction by animateFloatAsState(
        targetValue = fraction.coerceIn(0f, 1f),
        animationSpec = spring(stiffness = Spring.StiffnessMedium, dampingRatio = Spring.DampingRatioNoBouncy),
        label = "fader fill",
    )
    val pillShape = RoundedCornerShape(26.dp)
    Column(
        modifier = Modifier
            .shadow(16.dp, pillShape, ambientColor = Color.Black.copy(alpha = 0.55f), spotColor = Color.Black.copy(alpha = 0.55f))
            .clip(pillShape)
            .background(Brush.verticalGradient(listOf(Color(0xD6141822), Color(0xCC0A0D14))))
            .border(
                0.85.dp,
                Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.28f), Color.White.copy(alpha = 0.06f))),
                pillShape,
            )
            .padding(horizontal = 13.dp, vertical = 14.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(19.dp))
        Spacer(Modifier.height(10.dp))
        Canvas(Modifier.width(7.dp).height(88.dp)) {
            val corner = androidx.compose.ui.geometry.CornerRadius(size.width / 2f)
            drawRoundRect(Color.White.copy(alpha = 0.14f), cornerRadius = corner)
            val fillHeight = size.height * animatedFraction
            if (fillHeight > 0.5f) {
                drawRoundRect(
                    Brush.verticalGradient(listOf(Color.White, tint)),
                    topLeft = androidx.compose.ui.geometry.Offset(0f, size.height - fillHeight),
                    size = androidx.compose.ui.geometry.Size(size.width, fillHeight),
                    cornerRadius = corner,
                )
            }
        }
        Spacer(Modifier.height(10.dp))
        Text(label, color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, fontFamily = FontFamily.Monospace)
    }
}

private fun readSystemBrightnessFraction(context: Context): Float = runCatching {
    val raw = Settings.System.getInt(context.contentResolver, Settings.System.SCREEN_BRIGHTNESS, 128)
    (raw / 255f).coerceIn(0.05f, 1f)
}.getOrDefault(0.5f)

private fun brightnessChangedEnough(previous: Float?, next: Float?): Boolean = when {
    previous == null && next == null -> false
    previous == null || next == null -> true
    else -> abs(previous - next) >= 0.004f
}

private fun Context.findWindow(): Window? = when (this) {
    is Activity -> window
    is ContextWrapper -> baseContext.findWindow()
    else -> null
}

private fun fineScrubFraction(dy: Float, minSweepPx: Float): Float =
    (-dy / minSweepPx.coerceAtLeast(1f)).coerceIn(0f, 1f)

internal fun shouldAllowPinchZoom(effectiveGestures: Boolean, pinchZoomEnabled: Boolean): Boolean =
    effectiveGestures && pinchZoomEnabled
