package com.rcplayer.app.ui.player

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.media.AudioManager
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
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

private enum class GestureMode {
    PENDING_DOWN,
    HORIZONTAL_SEEK,
    VERTICAL_BRIGHTNESS,
    VERTICAL_VOLUME,
    LONG_PRESS_SPEED,
    PINCH_ZOOM_PAN,
    IGNORED,
}

private enum class HudKind { NONE, SEEK, BRIGHTNESS, VOLUME, SPEED, ZOOM }

private data class HudReadout(
    val kind: HudKind = HudKind.NONE,
    val label: String = "",
    val fraction: Float = 0.5f,
    val isBoost: Boolean = false,
    val badge: String = "",
    val badgeZone: PlayerGestureMath.GestureZone = PlayerGestureMath.GestureZone.CENTER,
)

@Composable
fun PlayerGestureOverlay(
    enabled: Boolean,
    settings: PlayerSettings,
    durationMs: Long,
    currentPositionProvider: () -> Long,
    isPlaying: Boolean,
    isWideLayout: Boolean,
    sessionBrightness: Float?,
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
    val currentSessionBrightness by rememberUpdatedState(sessionBrightness)
    val currentAudioBoost by rememberUpdatedState(currentAudioBoostDb)
    val currentPlaying by rememberUpdatedState(isPlaying)

    var readout by remember { mutableStateOf(HudReadout()) }
    var hudVisible by remember { mutableStateOf(false) }
    var fingerDown by remember { mutableStateOf(false) }
    var fadeJob by remember { mutableStateOf<Job?>(null) }
    var pendingTapJob by remember { mutableStateOf<Job?>(null) }
    var pendingTapZone by remember { mutableStateOf(PlayerGestureMath.GestureZone.CENTER) }
    var pendingTapCount by remember { androidx.compose.runtime.mutableIntStateOf(0) }

    fun showHud() {
        fadeJob?.cancel()
        hudVisible = true
    }

    fun fadeHudAfterRelease() {
        fadeJob?.cancel()
        fadeJob = coroutineScope.launch {
            delay(800)
            if (!fingerDown) {
                hudVisible = false
                readout = readout.copy(kind = HudKind.NONE, badge = "")
            }
        }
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
            // Reveal the HUD on the first tap. The timeout only reserves a second tap
            // for a double-tap command, so basic controls respond immediately.
            currentOnSingleTap()
        } else {
            pendingTapCount += 1
            when (zone) {
                PlayerGestureMath.GestureZone.CENTER -> {
                    currentOnTogglePlayPause()
                    pendingTapCount = 0
                }
                PlayerGestureMath.GestureZone.LEFT,
                PlayerGestureMath.GestureZone.RIGHT -> {
                    val seconds = currentSettings.doubleTapSeekSeconds.coerceAtLeast(1)
                    val magnitudeMs = seconds * (pendingTapCount - 1L) * 1_000L
                    val deltaMs = if (zone == PlayerGestureMath.GestureZone.LEFT) -magnitudeMs else magnitudeMs
                    currentOnDoubleTapSeek(deltaMs)
                    readout = readout.copy(
                        kind = HudKind.NONE,
                        badge = if (zone == PlayerGestureMath.GestureZone.LEFT) "\u00AB ${magnitudeMs / 1_000}s" else "${magnitudeMs / 1_000}s \u00BB",
                        badgeZone = zone,
                    )
                    showHud()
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
                durationMs,
                isPlaying,
            ) {
                if (!effectiveGestures) return@pointerInput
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
                    val gestureSessionBrightness = currentSessionBrightness
                    val gestureAudioBoost = currentAudioBoost
                    val gesturePlaying = currentPlaying
                    var mode = GestureMode.PENDING_DOWN
                    val downId = down.id
                    val startX = down.position.x
                    val startY = down.position.y
                    val startPosition = currentPosition().coerceAtLeast(0L)
                    val verticalZone = PlayerGestureMath.verticalSwipeZone(startX, size.width.toFloat())
                    val tapZone = PlayerGestureMath.doubleTapZone(startX, size.width.toFloat())
                    val longPressAllowed = gestureSettings.longPressSpeedEnabled && gesturePlaying &&
                        tapZone == PlayerGestureMath.GestureZone.CENTER
                    val longPressDeadlineMs = System.currentTimeMillis() + viewConfiguration.longPressTimeoutMillis
                    var latestPosition = down.position
                    var targetPosition = startPosition
                    var startBrightness = gestureSessionBrightness
                        ?: window?.attributes?.screenBrightness?.takeIf { it >= 0f }
                        ?: 0.5f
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
                                currentOnSpeedBoostStart(gestureSettings.longPressSpeed.coerceIn(1f, 4f))
                                readout = HudReadout(HudKind.SPEED, "${gestureSettings.longPressSpeed.coerceIn(1f, 4f)}\u00D7 SPEED")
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
                            if (gestureSettings.pinchZoomEnabled) {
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
                                GestureMode.PENDING_DOWN -> recordTap(tapZone)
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
                                horizontal && gestureSettings.seekGestureEnabled && currentDuration > 0L -> GestureMode.HORIZONTAL_SEEK
                                horizontal -> GestureMode.IGNORED
                                verticalZone == PlayerGestureMath.GestureZone.LEFT && gestureSettings.brightnessGestureEnabled -> {
                                    startBrightness = gestureSessionBrightness
                                        ?: window?.attributes?.screenBrightness?.takeIf { it >= 0f }
                                        ?: 0.5f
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
                                currentOnScrubStart()
                                scrubActive = true
                                val fineScrub = fineScrubFraction(dy, minSweepPx)
                                targetPosition = PlayerGestureMath.horizontalSeekTargetMs(
                                    startPosition,
                                    dx,
                                    size.width.toFloat(),
                                    gestureSettings.seekSensitivity,
                                    currentDuration,
                                    fineScrub,
                                )
                                currentOnScrubUpdate(targetPosition)
                                readout = HudReadout(HudKind.SEEK, formatSeekReadout(startPosition, targetPosition, fineScrub))
                            }
                            if (mode == GestureMode.VERTICAL_BRIGHTNESS) {
                                val brightness = PlayerGestureMath.brightnessForSwipe(startBrightness, dy, size.height.toFloat(), minSweepPx)
                                currentOnBrightnessChange(brightness)
                                window?.let { target ->
                                    target.attributes = target.attributes.apply { screenBrightness = brightness ?: -1f }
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
                                    targetPosition = PlayerGestureMath.horizontalSeekTargetMs(
                                        startPosition,
                                        dx,
                                        size.width.toFloat(),
                                        gestureSettings.seekSensitivity,
                                        currentDuration,
                                        fineScrub,
                                    )
                                    currentOnScrubUpdate(targetPosition)
                                    readout = HudReadout(HudKind.SEEK, formatSeekReadout(startPosition, targetPosition, fineScrub))
                                }
                                GestureMode.VERTICAL_BRIGHTNESS -> {
                                    val brightness = PlayerGestureMath.brightnessForSwipe(startBrightness, dy, size.height.toFloat(), minSweepPx)
                                    currentOnBrightnessChange(brightness)
                                    window?.let { target ->
                                        target.attributes = target.attributes.apply { screenBrightness = brightness ?: -1f }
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
                        if (mode != GestureMode.PENDING_DOWN) change.consume()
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
            enter = fadeIn(tween(100)),
            exit = fadeOut(tween(220)),
            modifier = Modifier.align(Alignment.TopCenter).padding(top = 24.dp),
        ) {
            when (readout.kind) {
                HudKind.SEEK, HudKind.SPEED, HudKind.ZOOM -> GesturePill(readout.label)
                else -> Unit
            }
        }

        AnimatedVisibility(
            visible = hudVisible && readout.kind == HudKind.BRIGHTNESS,
            enter = fadeIn(tween(100)),
            exit = fadeOut(tween(220)),
            modifier = Modifier.align(Alignment.CenterStart).padding(start = 24.dp),
        ) {
            VerticalFaderPill("☼", readout.label, readout.fraction, false)
        }

        AnimatedVisibility(
            visible = hudVisible && readout.kind == HudKind.VOLUME,
            enter = fadeIn(tween(100)),
            exit = fadeOut(tween(220)),
            modifier = Modifier.align(Alignment.CenterEnd).padding(end = 24.dp),
        ) {
            VerticalFaderPill("♪", readout.label, readout.fraction, readout.isBoost)
        }

        AnimatedVisibility(
            visible = hudVisible && readout.badge.isNotEmpty(),
            enter = fadeIn(tween(140)) + scaleIn(initialScale = 0.86f, animationSpec = tween(180)),
            exit = fadeOut(tween(180)) + scaleOut(targetScale = 0.82f, animationSpec = tween(180)),
            modifier = Modifier
                .align(if (readout.badgeZone == PlayerGestureMath.GestureZone.LEFT) Alignment.CenterStart else Alignment.CenterEnd)
                .padding(horizontal = 76.dp),
        ) {
            GesturePill(readout.badge)
        }
    }
}

@Composable
private fun GesturePill(label: String) {
    val palette = RcTheme.palette
    val style = RcTheme.style
    val density = LocalDensity.current.density
    val tilt by animateFloatAsState(
        targetValue = style.pressTiltDegrees * 0.22f,
        animationSpec = spring(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = Spring.StiffnessMedium),
        label = "gesture HUD spatial settle",
    )
    Row(
        modifier = Modifier
            .graphicsLayer {
                rotationY = tilt
                rotationX = -tilt * 0.25f
                cameraDistance = 26f * density
            }
            .shadow(style.cardElevation.coerceAtLeast(12.dp), RoundedCornerShape(24.dp))
            .clip(RoundedCornerShape(24.dp))
            .background(palette.card.copy(alpha = 0.96f))
            .border(1.dp, palette.accent.copy(alpha = 0.34f), RoundedCornerShape(24.dp))
            .padding(horizontal = 17.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, color = palette.textPrimary, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, fontFamily = FontFamily.Monospace)
    }
}

@Composable
private fun VerticalFaderPill(icon: String, label: String, fraction: Float, boost: Boolean) {
    val tint = if (boost) Color(0xFFFFB24A) else Color(0xFFB8D9FF)
    Column(
        modifier = Modifier
            .shadow(12.dp, RoundedCornerShape(24.dp))
            .clip(RoundedCornerShape(24.dp))
            .background(Color(0xD914171B))
            .border(1.dp, Color.White.copy(alpha = 0.13f), RoundedCornerShape(24.dp))
            .padding(horizontal = 12.dp, vertical = 13.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Text(icon, color = tint, fontSize = 18.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(10.dp))
        Canvas(Modifier.width(8.dp).height(76.dp)) {
            val corner = androidx.compose.ui.geometry.CornerRadius(size.width / 2f)
            drawRoundRect(Color.White.copy(alpha = 0.13f), cornerRadius = corner)
            val fillHeight = size.height * fraction.coerceIn(0f, 1f)
            drawRoundRect(
                tint,
                topLeft = androidx.compose.ui.geometry.Offset(0f, size.height - fillHeight),
                size = androidx.compose.ui.geometry.Size(size.width, fillHeight),
                cornerRadius = corner,
            )
        }
        Spacer(Modifier.height(10.dp))
        Text(label, color = tint, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, fontFamily = FontFamily.Monospace)
    }
}

private fun Context.findWindow(): Window? = when (this) {
    is Activity -> window
    is ContextWrapper -> baseContext.findWindow()
    else -> null
}

private fun fineScrubFraction(dy: Float, minSweepPx: Float): Float =
    (-dy / minSweepPx.coerceAtLeast(1f)).coerceIn(0f, 1f)

private fun formatSeekReadout(startMs: Long, targetMs: Long, fineScrubFraction: Float = 0f): String {
    fun format(value: Long): String {
        val seconds = (value.coerceAtLeast(0L) / 1_000L)
        return "%02d:%02d".format(seconds / 60L, seconds % 60L)
    }
    val delta = targetMs - startMs
    val sign = if (delta < 0) "-" else "+"
    val deltaSeconds = abs(delta / 1_000L)
    val precisionLabel = if (fineScrubFraction >= 0.5f) " · FINE" else ""
    return "${format(targetMs)} ($sign%02d:%02d)$precisionLabel".format(deltaSeconds / 60L, deltaSeconds % 60L)
}
