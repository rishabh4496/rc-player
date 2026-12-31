package com.rcplayer.app.ui.components.cinema

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.material3.LocalTextStyle
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.focusable
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.foundation.clickable
import com.rcplayer.app.core.contracts.RcTheme
import com.rcplayer.app.core.model.ChapterMarker
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.roundToLong

/**
 * Playback seek control for the cinema player surface.
 *
 * The value is controlled by [positionMs]. [onSeekPreview] follows taps and drags, and
 * [onSeek] commits a requested position. Compose's animation duration scale controls
 * the small track expansion, so system reduced-motion settings take effect automatically.
 */
@Composable
fun CinemaSeekBar(
    positionMs: Long,
    durationMs: Long,
    onSeek: (Long) -> Unit,
    modifier: Modifier = Modifier,
    compact: Boolean = false,
    bufferedPositionMs: Long = 0L,
    loopRange: LongRange? = null,
    chapters: List<ChapterMarker> = emptyList(),
    onSeekPreview: (Long) -> Unit = {},
    onSeekCancel: () -> Unit = {},
    onScrubStart: (() -> Unit)? = null,
    onScrubMove: ((Long) -> Unit)? = null,
    onScrubFinish: ((Long) -> Unit)? = null,
    onScrubCancel: (() -> Unit)? = null,
    preview: @Composable (positionMs: Long) -> Unit = {},
) {
    val palette = RcTheme.palette
    val density = LocalDensity.current
    val haptics = LocalHapticFeedback.current
    val isRtl = androidx.compose.ui.platform.LocalLayoutDirection.current == LayoutDirection.Rtl
    val currentPosition = positionMs.coerceIn(0L, durationMs.coerceAtLeast(0L))
    val onSeekState by rememberUpdatedState(onSeek)
    val onPreviewState by rememberUpdatedState(onSeekPreview)
    val onCancelState by rememberUpdatedState(onSeekCancel)
    val onScrubStartState by rememberUpdatedState(onScrubStart)
    val onScrubMoveState by rememberUpdatedState(onScrubMove)
    val onScrubFinishState by rememberUpdatedState(onScrubFinish)
    val onScrubCancelState by rememberUpdatedState(onScrubCancel)
    var isFocused by remember { mutableStateOf(false) }
    var isDragging by remember { mutableStateOf(false) }
    var dragPositionMs by remember { mutableLongStateOf(currentPosition) }
    var showRemaining by remember { mutableStateOf(false) }

    val active = isFocused || isDragging
    val trackThickness by animateDpAsState(
        targetValue = if (active) 7.dp else 3.dp,
        label = "cinema seek track thickness",
    )
    val thumbRadius by animateDpAsState(
        targetValue = if (active) 9.dp else 6.dp,
        label = "cinema seek thumb radius",
    )
    val displayedPosition = if (isDragging) dragPositionMs else currentPosition
    val shownPosition = displayedPosition.coerceIn(0L, durationMs.coerceAtLeast(0L))
    val remainingMs = (durationMs.coerceAtLeast(0L) - shownPosition).coerceAtLeast(0L)

    Column(modifier = modifier.fillMaxWidth()) {
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val trackWidth = maxWidth
            val trackWidthPx = with(density) { trackWidth.toPx() }
            val trackInsetPx = with(density) { 9.dp.toPx() }
            if (isDragging && durationMs > 0L) {
                val thumbX = cinemaXForPosition(
                    shownPosition, durationMs, isRtl, trackInsetPx, trackWidthPx - trackInsetPx,
                )
                Popup(popupPositionProvider = ThumbPreviewPosition(thumbX.roundToInt())) {
                    preview(shownPosition)
                }
            }

            Box(
                Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .onFocusChanged { isFocused = it.isFocused || it.hasFocus }
                    .onKeyEvent { event ->
                        if (event.type != KeyEventType.KeyDown || durationMs <= 0L) {
                            false
                        } else {
                            val direction = when (event.key) {
                                Key.DirectionLeft -> -1
                                Key.DirectionRight -> 1
                                else -> 0
                            }
                            if (direction == 0) {
                                false
                            } else {
                                val logicalDirection = if (isRtl) -direction else direction
                                val target = (currentPosition + logicalDirection * 5_000L)
                                    .coerceIn(0L, durationMs)
                                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                onPreviewState(target)
                                onSeekState(target)
                                true
                            }
                        }
                    }
                    .focusable()
                    .semantics {
                        contentDescription = "Playback position"
                        progressBarRangeInfo = ProgressBarRangeInfo(
                            current = if (durationMs > 0L) currentPosition.toFloat() / durationMs.toFloat() else 0f,
                            range = 0f..1f,
                        )
                        stateDescription = "${formatCinemaTime(currentPosition)} of ${formatCinemaTime(durationMs)}"
                        setProgress { fraction ->
                            if (durationMs <= 0L) {
                                false
                            } else {
                                val target = cinemaPositionFromFraction(durationMs, fraction)
                                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                onPreviewState(target)
                                onSeekState(target)
                                true
                            }
                        }
                    }
                    .pointerInput(durationMs, trackWidthPx, trackInsetPx, isRtl) {
                        if (durationMs <= 0L) return@pointerInput
                        try {
                            awaitEachGesture {
                                val down = awaitFirstDown(
                                    requireUnconsumed = false,
                                    pass = PointerEventPass.Initial,
                                )
                                var totalMovement = Offset.Zero
                                var isDrag = false
                                var finishedNormally = false

                                while (true) {
                                    val event = awaitPointerEvent(PointerEventPass.Initial)
                                    val change = event.changes.firstOrNull { it.id == down.id } ?: break
                                    if (change.isConsumed && !isDrag) break

                                    val delta = change.positionChange()
                                    var startedNow = false
                                    if (delta.x != 0f || delta.y != 0f) {
                                        totalMovement += delta
                                        if (!isDrag && totalMovement.getDistance() > viewConfiguration.touchSlop) {
                                            if (kotlin.math.abs(totalMovement.y) > kotlin.math.abs(totalMovement.x)) {
                                                // Let vertical scroll containers handle vertical swipes.
                                                break
                                            }
                                            isDrag = true
                                            startedNow = true
                                            dragPositionMs = cinemaPositionFromX(
                                                xPx = down.position.x,
                                                widthPx = trackWidthPx,
                                                durationMs = durationMs,
                                                isRtl = isRtl,
                                                insetPx = trackInsetPx,
                                            )
                                            isDragging = true
                                            onScrubStartState?.invoke()
                                            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                        }

                                        if (isDrag) {
                                            dragPositionMs = cinemaPositionAfterDrag(
                                                currentPositionMs = dragPositionMs,
                                                deltaXPx = if (startedNow) totalMovement.x else delta.x,
                                                widthPx = trackWidthPx,
                                                durationMs = durationMs,
                                                upwardDragPx = (-totalMovement.y).coerceAtLeast(0f),
                                                isRtl = isRtl,
                                                insetPx = trackInsetPx,
                                            )
                                            if (onScrubMoveState != null) onScrubMoveState?.invoke(dragPositionMs)
                                            else onPreviewState(dragPositionMs)
                                            change.consume()
                                        }
                                    }

                                    if (!change.pressed) {
                                        finishedNormally = true
                                        if (isDrag) {
                                            isDragging = false
                                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                            if (onScrubFinishState != null) onScrubFinishState?.invoke(dragPositionMs)
                                            else onSeekState(dragPositionMs)
                                        } else if (!change.isConsumed) {
                                            val target = cinemaPositionFromX(
                                                xPx = change.position.x,
                                                widthPx = trackWidthPx,
                                                durationMs = durationMs,
                                                isRtl = isRtl,
                                                insetPx = trackInsetPx,
                                            )
                                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                            onPreviewState(target)
                                            onSeekState(target)
                                        }
                                        break
                                    }
                                }

                                if (isDrag && !finishedNormally) {
                                    isDragging = false
                                    if (onScrubCancelState != null) onScrubCancelState?.invoke() else onCancelState()
                                }
                            }
                        } finally {
                            if (isDragging) {
                                isDragging = false
                                if (onScrubCancelState != null) onScrubCancelState?.invoke() else onCancelState()
                            }
                        }
                    },
            ) {
                Canvas(Modifier.matchParentSize()) {
                    val centerY = if (compact) with(density) { 15.dp.toPx() } else size.height / 2f
                    val inset = min(trackInsetPx, size.width / 2f)
                    val leftX = inset
                    val rightX = size.width - inset
                    val effectiveDuration = durationMs.coerceAtLeast(0L)
                    val shown = displayedPosition.coerceIn(0L, effectiveDuration)
                    val playedX = cinemaXForPosition(shown, effectiveDuration, isRtl, leftX, rightX)
                    val bufferedX = cinemaXForPosition(
                        bufferedPositionMs.coerceIn(0L, effectiveDuration),
                        effectiveDuration,
                        isRtl,
                        leftX,
                        rightX,
                    )
                    val thicknessPx = trackThickness.toPx()
                    val radiusPx = thumbRadius.toPx()
                    val trackTop = centerY - thicknessPx / 2f
                    val trackSize = rightX - leftX

                    drawRoundRect(
                        color = palette.border,
                        topLeft = Offset(leftX, trackTop),
                        size = androidx.compose.ui.geometry.Size(trackSize.coerceAtLeast(0f), thicknessPx),
                        cornerRadius = CornerRadius(thicknessPx / 2f),
                    )
                    drawTrackSegment(leftX, rightX, bufferedX, centerY, thicknessPx, palette.secondaryAccent.copy(alpha = 0.55f), isRtl)
                    drawTrackSegment(leftX, rightX, playedX, centerY, thicknessPx, palette.accent, isRtl)

                    if (effectiveDuration > 0L) {
                        chapters.forEach { chapter ->
                            val x = cinemaXForPosition(chapter.startMs, effectiveDuration, isRtl, leftX, rightX)
                            drawLine(
                                color = Color.White.copy(alpha = 0.78f),
                                start = Offset(x, centerY - 5.dp.toPx()),
                                end = Offset(x, centerY + 5.dp.toPx()),
                                strokeWidth = 1.dp.toPx(),
                            )
                        }
                    }

                    loopRange?.let { range ->
                        if (!range.isEmpty() && effectiveDuration > 0L) {
                            val start = range.first.coerceIn(0L, effectiveDuration)
                            val end = range.last.coerceIn(0L, effectiveDuration)
                            drawLoopMark(cinemaXForPosition(start, effectiveDuration, isRtl, leftX, rightX), centerY, thicknessPx, palette.warning)
                            drawLoopMark(cinemaXForPosition(end, effectiveDuration, isRtl, leftX, rightX), centerY, thicknessPx, palette.warning)
                        }
                    }

                    if (isFocused) {
                        drawCircle(palette.accent.copy(alpha = 0.20f), radiusPx + 5.dp.toPx(), Offset(playedX, centerY))
                    }
                    drawCircle(palette.accent, radiusPx, Offset(playedX, centerY))
                    drawCircle(palette.onAccent, (radiusPx * 0.32f).coerceAtLeast(1.dp.toPx()), Offset(playedX, centerY))
                }
                if (compact) {
                    Row(
                        Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(18.dp).padding(horizontal = 2.dp),
                        verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
                    ) {
                        Text(
                            text = formatCinemaTime(shownPosition),
                            modifier = Modifier.weight(1f),
                            color = palette.textPrimary,
                            fontFamily = FontFamily.Monospace,
                            style = LocalTextStyle.current.copy(fontFeatureSettings = "tnum"),
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Medium,
                            textAlign = TextAlign.Start,
                            maxLines = 1,
                        )
                        Text(
                            text = if (showRemaining) "−${formatCinemaTime(remainingMs)}" else formatCinemaTime(durationMs),
                            modifier = Modifier
                                .clip(RoundedCornerShape(4.dp))
                                .clickable(role = Role.Button) {
                                    showRemaining = !showRemaining
                                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                }
                                .padding(horizontal = 6.dp, vertical = 1.dp),
                            color = palette.textMuted,
                            fontFamily = FontFamily.Monospace,
                            style = LocalTextStyle.current.copy(fontFeatureSettings = "tnum"),
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Medium,
                            textAlign = TextAlign.End,
                            maxLines = 1,
                        )
                    }
                }
            }
        }

        if (!compact) {
            Row(
                Modifier.fillMaxWidth().heightIn(min = 48.dp).padding(horizontal = 2.dp),
                verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
            ) {
                Text(
                    text = formatCinemaTime(shownPosition),
                    modifier = Modifier.weight(1f),
                    color = palette.textPrimary,
                    fontFamily = FontFamily.Monospace,
                    style = LocalTextStyle.current.copy(fontFeatureSettings = "tnum"),
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium,
                    textAlign = TextAlign.Start,
                    maxLines = 1,
                )
                Text(
                    text = if (showRemaining) "−${formatCinemaTime(remainingMs)}" else formatCinemaTime(durationMs),
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .clip(RoundedCornerShape(4.dp))
                        .clickable(role = Role.Button) {
                            showRemaining = !showRemaining
                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        }
                        .padding(horizontal = 6.dp, vertical = 6.dp),
                    color = palette.textMuted,
                    fontFamily = FontFamily.Monospace,
                    style = LocalTextStyle.current.copy(fontFeatureSettings = "tnum"),
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium,
                    textAlign = TextAlign.End,
                    maxLines = 1,
                )
            }
        }
    }
}

private data class ThumbPreviewPosition(val thumbX: Int) : PopupPositionProvider {
    override fun calculatePosition(
        anchorBounds: IntRect,
        windowSize: IntSize,
        layoutDirection: LayoutDirection,
        popupContentSize: IntSize,
    ): IntOffset {
        // The thumb coordinate already accounts for RTL and the track insets.
        val left = anchorBounds.left + thumbX - popupContentSize.width / 2
        val maxLeft = (anchorBounds.right - popupContentSize.width).coerceAtLeast(anchorBounds.left)
        return IntOffset(
            left.coerceIn(anchorBounds.left, maxLeft),
            (anchorBounds.top - popupContentSize.height).coerceAtLeast(0),
        )
    }
}

internal fun cinemaPositionFromX(
    xPx: Float,
    widthPx: Float,
    durationMs: Long,
    isRtl: Boolean,
    insetPx: Float = 0f,
): Long {
    if (durationMs <= 0L) return 0L
    val availableWidth = widthPx - 2f * insetPx
    if (availableWidth <= 0f) return 0L
    val fraction = ((xPx - insetPx) / availableWidth).coerceIn(0f, 1f)
    return cinemaPositionFromFraction(durationMs, if (isRtl) 1f - fraction else fraction)
}

internal fun cinemaPositionFromFraction(durationMs: Long, fraction: Float): Long {
    if (durationMs <= 0L) return 0L
    return (durationMs.toDouble() * fraction.coerceIn(0f, 1f).toDouble())
        .roundToLong()
        .coerceIn(0L, durationMs)
}

internal fun cinemaPositionAfterDrag(
    currentPositionMs: Long,
    deltaXPx: Float,
    widthPx: Float,
    durationMs: Long,
    upwardDragPx: Float,
    isRtl: Boolean,
    insetPx: Float = 0f,
): Long {
    if (durationMs <= 0L) return 0L
    val availableWidth = widthPx - 2f * insetPx
    if (availableWidth <= 0f) return currentPositionMs.coerceIn(0L, durationMs)
    val fineScrubAmount = (upwardDragPx.coerceAtLeast(0f) / 120f).coerceIn(0f, 1f)
    val sensitivity = 1f - 0.9f * fineScrubAmount
    val logicalDelta = if (isRtl) -deltaXPx else deltaXPx
    val deltaMs = durationMs.toDouble() * logicalDelta.toDouble() * sensitivity.toDouble() / availableWidth.toDouble()
    return (currentPositionMs.coerceIn(0L, durationMs).toDouble() + deltaMs)
        .roundToLong()
        .coerceIn(0L, durationMs)
}

private fun cinemaPositionFraction(positionMs: Long, durationMs: Long, isRtl: Boolean): Float {
    if (durationMs <= 0L) return 0f
    val fraction = positionMs.coerceIn(0L, durationMs).toDouble() / durationMs.toDouble()
    return if (isRtl) (1.0 - fraction).toFloat() else fraction.toFloat()
}

private fun cinemaXForPosition(
    positionMs: Long,
    durationMs: Long,
    isRtl: Boolean,
    leftX: Float,
    rightX: Float,
): Float {
    val fraction = cinemaPositionFraction(positionMs, durationMs, isRtl)
    return leftX + (rightX - leftX) * fraction
}

private fun DrawScope.drawTrackSegment(
    leftX: Float,
    rightX: Float,
    positionX: Float,
    centerY: Float,
    thicknessPx: Float,
    color: Color,
    isRtl: Boolean,
) {
    val segmentLeft = if (isRtl) positionX else leftX
    val segmentRight = if (isRtl) rightX else positionX
    val segmentWidth = (segmentRight - segmentLeft).coerceAtLeast(0f)
    drawRoundRect(
        color = color,
        topLeft = Offset(segmentLeft, centerY - thicknessPx / 2f),
        size = androidx.compose.ui.geometry.Size(segmentWidth, thicknessPx),
        cornerRadius = CornerRadius(thicknessPx / 2f),
    )
}

private fun DrawScope.drawLoopMark(x: Float, centerY: Float, thicknessPx: Float, color: Color) {
    val markHeight = max(thicknessPx * 2.7f, 10.dp.toPx())
    drawRoundRect(
        color = color,
        topLeft = Offset(x - 1.dp.toPx(), centerY - markHeight / 2f),
        size = androidx.compose.ui.geometry.Size(2.dp.toPx(), markHeight),
        cornerRadius = CornerRadius(1.dp.toPx()),
    )
}

private fun formatCinemaTime(milliseconds: Long): String {
    val totalSeconds = milliseconds.coerceAtLeast(0L) / 1_000L
    val seconds = totalSeconds % 60L
    val totalMinutes = totalSeconds / 60L
    val minutes = totalMinutes % 60L
    val hours = totalMinutes / 60L
    return if (hours > 0L) {
        "$hours:${minutes.toString().padStart(2, '0')}:${seconds.toString().padStart(2, '0')}"
    } else {
        "$totalMinutes:${seconds.toString().padStart(2, '0')}"
    }
}
