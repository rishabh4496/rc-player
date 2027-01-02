package com.rcplayer.app.ui.components

import androidx.compose.ui.input.pointer.pointerInput
import android.app.ActivityManager
import android.os.SystemClock
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.isSpecified
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

// Lightweight motion. Everything here changes only how a layer or a single draw is composited, so a
// running animation never re-measures or recomposes the screen. Compose already honours the system
// "Remove animations" setting for every animation below.

/** Decorative motion is skipped on devices that have little memory to spare. */
@Composable
fun rememberRcRichMotion(): Boolean {
    val context = LocalContext.current
    return remember(context) {
        val manager = context.getSystemService(ActivityManager::class.java) ?: return@remember true
        val memory = ActivityManager.MemoryInfo().also(manager::getMemoryInfo)
        !manager.isLowRamDevice && memory.totalMem >= MINIMUM_RICH_MOTION_BYTES
    }
}

private const val MINIMUM_RICH_MOTION_BYTES = 3_500L * 1024L * 1024L

/** Leans the element toward the finger in 3D while it is held, and springs back on release. */
fun Modifier.rcTilt3d(
    interactionSource: InteractionSource,
    maxDegrees: Float = 7f,
    pressedScale: Float = 0.965f,
): Modifier = composed {
    var point by remember { mutableStateOf(Offset.Unspecified) }
    val held = remember { Animatable(0f) }
    LaunchedEffect(interactionSource) {
        interactionSource.interactions.collect { interaction ->
            when (interaction) {
                is PressInteraction.Press -> {
                    point = interaction.pressPosition
                    launch { held.animateTo(1f, spring(stiffness = Spring.StiffnessMedium)) }
                }
                is PressInteraction.Release, is PressInteraction.Cancel -> launch {
                    held.animateTo(0f, spring(dampingRatio = 0.5f, stiffness = Spring.StiffnessMediumLow))
                }
            }
        }
    }
    graphicsLayer {
        val amount = held.value
        if (amount != 0f) {
            val touched = point.isSpecified && size.width > 0f && size.height > 0f
            val x = if (touched) (point.x / size.width * 2f - 1f).coerceIn(-1f, 1f) else 0f
            val y = if (touched) (point.y / size.height * 2f - 1f).coerceIn(-1f, 1f) else 0f
            rotationY = x * maxDegrees * amount
            rotationX = -y * maxDegrees * amount
            scaleX = 1f - (1f - pressedScale) * amount
            scaleY = scaleX
            cameraDistance = 14f * density
        }
    }
}

/** When a screen appeared, so that only its first items rise in and scrolling stays still. */
class RcEntrance internal constructor(internal val startedAtMs: Long, internal val enabled: Boolean)

@Composable
fun rememberRcEntrance(key: Any? = Unit): RcEntrance {
    val enabled = rememberRcRichMotion()
    return remember(key, enabled) { RcEntrance(SystemClock.uptimeMillis(), enabled) }
}

/** Rises and tips into place, each item a moment after the one before it. */
fun Modifier.rcEnter(entrance: RcEntrance, order: Int): Modifier = composed {
    val animate = remember {
        entrance.enabled && SystemClock.uptimeMillis() - entrance.startedAtMs < ENTRANCE_WINDOW_MS
    }
    if (!animate) return@composed Modifier
    val progress = remember { Animatable(0f) }
    LaunchedEffect(Unit) {
        delay(order.coerceIn(0, 12) * 28L)
        progress.animateTo(1f, spring(dampingRatio = 0.8f, stiffness = 280f))
    }
    graphicsLayer {
        val shown = progress.value
        if (shown != 1f) {
            alpha = shown.coerceIn(0f, 1f)
            translationY = (1f - shown) * 32.dp.toPx()
            rotationX = (1f - shown) * 16f
            transformOrigin = TransformOrigin(0.5f, 1f)
            cameraDistance = 14f * density
        }
    }
}

private const val ENTRANCE_WINDOW_MS = 500L

/** One band of light crossing the element shortly after it appears. It runs once, never in a loop. */
fun Modifier.rcSheenOnce(enabled: Boolean, tint: Color): Modifier = composed {
    if (!enabled) return@composed Modifier
    val sweep = remember { Animatable(0f) }
    LaunchedEffect(Unit) {
        delay(350)
        sweep.animateTo(1f, tween(900, easing = FastOutSlowInEasing))
    }
    drawWithContent {
        drawContent()
        val at = sweep.value
        if (at > 0f && at < 1f) {
            val band = size.width * 0.22f
            val left = at * (size.width + band) - band
            drawRect(
                Brush.horizontalGradient(
                    listOf(Color.Transparent, tint.copy(alpha = 0.14f), Color.Transparent),
                    startX = left,
                    endX = left + band,
                ),
                topLeft = Offset(left, 0f),
                size = Size(band, size.height),
            )
        }
    }
}

/** Lifts a black cover off a newly opened screen. The video surface itself cannot be faded. */
@Composable
fun RcRevealScrim(durationMillis: Int = 340) {
    val cover = remember { Animatable(1f) }
    LaunchedEffect(Unit) { cover.animateTo(0f, tween(durationMillis, easing = FastOutSlowInEasing)) }
    val visible by remember { derivedStateOf { cover.value > 0.01f } }
    if (visible) {
        Box(
            Modifier.fillMaxSize()
                .drawBehind { drawRect(Color.Black, alpha = cover.value) }
                // Controls that cannot be seen yet must not take taps.
                .pointerInput(Unit) {
                    awaitPointerEventScope {
                        while (true) awaitPointerEvent().changes.forEach { it.consume() }
                    }
                },
        )
    }
}
