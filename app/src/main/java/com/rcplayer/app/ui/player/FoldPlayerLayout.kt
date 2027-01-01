package com.rcplayer.app.ui.player

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import kotlin.math.max

@Composable
internal fun FoldPlayerLayout(
    decision: FoldPlayerLayoutDecision,
    modifier: Modifier = Modifier,
    header: @Composable (Modifier) -> Unit,
    video: @Composable (Modifier) -> Unit,
    details: @Composable (Modifier) -> Unit,
) {
    val density = LocalDensity.current
    var windowOrigin by remember { mutableStateOf(IntOffset.Zero) }
    val layoutModifier = modifier.onGloballyPositioned { coordinates ->
        windowOrigin = coordinates.positionInWindow().let { IntOffset(it.x.toInt(), it.y.toInt()) }
    }

    Layout(
        modifier = layoutModifier,
        content = {
            Box { header(Modifier.fillMaxWidth()) }
            Box { video(Modifier.fillMaxSize()) }
            Box { details(Modifier.fillMaxSize()) }
        },
    ) { measurables, constraints ->
        val width = constraints.maxWidth
        val height = constraints.maxHeight
        val headerMeasurable = measurables[0]
        val videoMeasurable = measurables[1]
        val detailsMeasurable = measurables[2]

        when (decision.posture) {
            FoldPlayerPosture.TABLETOP -> {
                val headerPlaceable = headerMeasurable.measure(
                    Constraints(maxWidth = width, maxHeight = height),
                )
                val split = hingeSplit(
                    startPx = decision.hingeStartPx ?: height / 2,
                    endPx = decision.hingeEndPx ?: height / 2,
                    originPx = windowOrigin.y,
                    available = height,
                    density = density.density,
                )
                val videoTop = headerPlaceable.height.coerceAtMost(split.first)
                val videoHeight = (split.first - videoTop).coerceAtLeast(0)
                val detailsHeight = (height - split.second).coerceAtLeast(0)
                val videoPlaceable = videoMeasurable.measure(Constraints.fixed(width, videoHeight))
                val detailsPlaceable = detailsMeasurable.measure(Constraints.fixed(width, detailsHeight))

                layout(width, height) {
                    headerPlaceable.place(0, 0)
                    videoPlaceable.place(0, videoTop)
                    detailsPlaceable.place(0, split.second)
                }
            }

            FoldPlayerPosture.BOOK -> {
                val split = hingeSplit(
                    startPx = decision.hingeStartPx ?: width / 2,
                    endPx = decision.hingeEndPx ?: width / 2,
                    originPx = windowOrigin.x,
                    available = width,
                    density = density.density,
                )
                val videoWidth = split.first.coerceAtLeast(0)
                val detailsWidth = (width - split.second).coerceAtLeast(0)
                val headerPlaceable = headerMeasurable.measure(
                    Constraints(maxWidth = videoWidth, maxHeight = height),
                )
                val videoTop = headerPlaceable.height.coerceAtMost(height)
                val videoPlaceable = videoMeasurable.measure(
                    Constraints.fixed(videoWidth, (height - videoTop).coerceAtLeast(0)),
                )
                val detailsPlaceable = detailsMeasurable.measure(Constraints.fixed(detailsWidth, height))

                layout(width, height) {
                    headerPlaceable.place(0, 0)
                    videoPlaceable.place(0, videoTop)
                    detailsPlaceable.place(split.second, 0)
                }
            }

            FoldPlayerPosture.STANDARD -> {
                val headerPlaceable = headerMeasurable.measure(
                    Constraints(maxWidth = width, maxHeight = height),
                )
                val videoTop = headerPlaceable.height.coerceAtMost(height)
                val videoPlaceable = videoMeasurable.measure(
                    Constraints.fixed(width, (height - videoTop).coerceAtLeast(0)),
                )
                val detailsPlaceable = detailsMeasurable.measure(
                    Constraints.fixed(width, (height - videoTop - videoPlaceable.height).coerceAtLeast(0)),
                )
                layout(width, height) {
                    headerPlaceable.place(0, 0)
                    videoPlaceable.place(0, videoTop)
                    detailsPlaceable.place(0, videoTop + videoPlaceable.height)
                }
            }
        }
    }
}

private fun hingeSplit(
    startPx: Int,
    endPx: Int,
    originPx: Int,
    available: Int,
    density: Float,
): Pair<Int, Int> {
    val start = startPx - originPx
    val end = endPx - originPx
    val minimumGap = (12.dp.value * density).toInt()
    val gap = max(end - start, minimumGap)
    val center = start + (end - start) / 2
    val padding = (gap - (end - start)) / 2
    return (center - padding).coerceIn(0, available) to
        (center + (gap - padding)).coerceIn(0, available)
}
