package com.rcplayer.app.ui.player

import androidx.activity.compose.LocalActivity
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.remember
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.window.layout.DisplayFeature
import androidx.window.layout.FoldingFeature
import androidx.window.layout.WindowInfoTracker
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

enum class FoldPlayerPosture {
    STANDARD,
    TABLETOP,
    BOOK,
}

data class FoldPlayerLayoutDecision(
    val posture: FoldPlayerPosture,
    val hingeStartPx: Int? = null,
    val hingeEndPx: Int? = null,
)

fun decideFoldPlayerLayout(displayFeatures: List<DisplayFeature>?): FoldPlayerLayoutDecision {
    val fold = displayFeatures.orEmpty()
        .filterIsInstance<FoldingFeature>()
        .firstOrNull { it.state == FoldingFeature.State.HALF_OPENED && it.isSeparating }
        ?: return FoldPlayerLayoutDecision(FoldPlayerPosture.STANDARD)

    return when (fold.orientation) {
        FoldingFeature.Orientation.HORIZONTAL -> FoldPlayerLayoutDecision(
            posture = FoldPlayerPosture.TABLETOP,
            hingeStartPx = fold.bounds.top,
            hingeEndPx = fold.bounds.bottom,
        )
        FoldingFeature.Orientation.VERTICAL -> FoldPlayerLayoutDecision(
            posture = FoldPlayerPosture.BOOK,
            hingeStartPx = fold.bounds.left,
            hingeEndPx = fold.bounds.right,
        )
        else -> FoldPlayerLayoutDecision(FoldPlayerPosture.STANDARD)
    }
}

@Composable
fun rememberFoldPlayerLayoutDecision(): FoldPlayerLayoutDecision {
    val activity = LocalActivity.current
    val displayFeatures: State<List<DisplayFeature>?> = if (activity == null) {
        remember { androidx.compose.runtime.mutableStateOf<List<DisplayFeature>?>(null) }
    } else {
        val featureFlow: Flow<List<DisplayFeature>?> = remember(activity) {
            WindowInfoTracker.getOrCreate(activity)
                .windowLayoutInfo(activity)
                .map { it.displayFeatures }
        }
        featureFlow.collectAsStateWithLifecycle(initialValue = null)
    }
    return remember(displayFeatures.value) { decideFoldPlayerLayout(displayFeatures.value) }
}
