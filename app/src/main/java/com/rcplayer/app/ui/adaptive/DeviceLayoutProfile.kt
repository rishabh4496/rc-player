package com.rcplayer.app.ui.adaptive

import android.content.res.Configuration
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

enum class DeviceFormFactor(
    val displayName: String,
    val exampleDevices: String,
) {
    COMPACT_PHONE(
        displayName = "Compact Phone / Fold Cover",
        exampleDevices = "Galaxy Z Fold 7/8 Cover · Z Flip Cover · Compact Phones",
    ),
    TALL_FLAGSHIP(
        displayName = "Ultra Tall Flagship",
        exampleDevices = "Galaxy S26 Ultra · Nothing Phone (2) · Galaxy Z Flip (20:9–22:9)",
    ),
    FOLDABLE_UNFOLDED(
        displayName = "Foldable Inner Display",
        exampleDevices = "Samsung Galaxy Z Fold 7 / Fold 8 Unfolded (~6:5 / Square-Wide)",
    ),
    TABLET_MEDIUM(
        displayName = "Android Tablet (3:2 & 16:10)",
        exampleDevices = "Xiaomi Pad 7 / Pad 8 · OnePlus Pad / Pad 2 / Pad Go · Redmi Pad · Realme Pad",
    ),
    TABLET_LARGE(
        displayName = "Large Android Tablet",
        exampleDevices = "Lenovo Tab Extreme / P12 · Galaxy Tab Ultra · Xiaomi Pad Ultra",
    ),
}

data class DeviceLayoutProfile(
    val formFactor: DeviceFormFactor,
    val widthDp: Int,
    val heightDp: Int,
    val isLandscape: Boolean,
    val aspectRatio: Float,
    val gridColumns: Int,
    val useNavigationRail: Boolean,
    val contentHorizontalPadding: Dp,
    val cardSpacing: Dp,
    val iconSize: Dp,
    val playerControlButtonSize: Dp,
    val landscapeQueueDrawerWidth: Dp,
    val useSideBySidePlayerInPortrait: Boolean,
) {
    val aspectRatioLabel: String
        get() {
            val longEdge = maxOf(widthDp, heightDp).toFloat()
            val shortEdge = minOf(widthDp, heightDp).coerceAtLeast(1).toFloat()
            val ratio = longEdge / shortEdge
            return when {
                ratio >= 2.15f -> "22:9"
                ratio >= 1.98f -> "20:9"
                ratio >= 1.88f -> "19.5:9"
                ratio >= 1.72f -> "16:9"
                ratio >= 1.55f -> "16:10"
                ratio >= 1.42f -> "3:2"
                ratio >= 1.25f -> "4:3"
                else -> "6:5"
            }
        }
}

object DeviceLayoutClassifier {
    val supportedDeviceCatalog: List<Pair<String, String>> = listOf(
        "Samsung Galaxy S26 Ultra" to "19.5:9 Ultra Tall · Cutout-safe edge-to-edge · 21:9 Cinema fit",
        "Nothing Phone (2) / (2a)" to "20:9 Tall Flagship · Symmetric punch-hole HUD padding",
        "Samsung Galaxy Z Fold 7 / Fold 8" to "22:9 Cover + 6:5 Unfolded Split-Pane & Centered Navigation Rail",
        "Samsung Galaxy Z Flip" to "22:9 Tall Cinema Aspect · Compact Portrait & Fullscreen HUD",
        "Xiaomi Pad 7 / Pad 8" to "3:2 Tablet Ratio · 3-Column Grid · 350dp Queue Drawer",
        "Redmi Pad / Pad Pro" to "16:10 Tablet Ratio · Adaptive Navigation Rail & Multi-Column",
        "Realme Pad / Pad 2" to "5:3 / 16:10 Tablet · Scaled Icons & Wide Player Controls",
        "Lenovo Tab / Legion Tab" to "16:10 Tablet & Gaming Slate · High-Density Multi-Column",
        "OnePlus Pad / Pad 2 / Pad Go" to "7:5 ReadFit Tablet · Balanced Split Layout & Wide Controls",
        "Samsung Galaxy Tab Series" to "16:10 Tablet & Ultra 14.6\" · 3-4 Column Adaptive Grid",
    )

    fun classify(widthDp: Int, heightDp: Int, isLandscape: Boolean): DeviceLayoutProfile {
        val safeW = widthDp.coerceAtLeast(320)
        val safeH = heightDp.coerceAtLeast(320)
        val minEdge = minOf(safeW, safeH)
        val maxEdge = maxOf(safeW, safeH)
        val ratio = maxEdge.toFloat() / minEdge.toFloat()

        val formFactor = when {
            minEdge >= 840 -> DeviceFormFactor.TABLET_LARGE
            minEdge >= 600 && ratio <= 1.28f -> DeviceFormFactor.FOLDABLE_UNFOLDED
            minEdge >= 600 -> DeviceFormFactor.TABLET_MEDIUM
            ratio >= 1.92f -> DeviceFormFactor.TALL_FLAGSHIP
            else -> DeviceFormFactor.COMPACT_PHONE
        }

        val useNavRail = isLandscape || formFactor == DeviceFormFactor.FOLDABLE_UNFOLDED ||
            formFactor == DeviceFormFactor.TABLET_MEDIUM || formFactor == DeviceFormFactor.TABLET_LARGE

        val gridColumns = when (formFactor) {
            DeviceFormFactor.TABLET_LARGE -> if (isLandscape) 4 else 3
            DeviceFormFactor.TABLET_MEDIUM -> if (isLandscape) 3 else 2
            DeviceFormFactor.FOLDABLE_UNFOLDED -> 2
            DeviceFormFactor.TALL_FLAGSHIP -> if (isLandscape) 2 else 1
            DeviceFormFactor.COMPACT_PHONE -> if (isLandscape) 2 else 1
        }

        return DeviceLayoutProfile(
            formFactor = formFactor,
            widthDp = safeW,
            heightDp = safeH,
            isLandscape = isLandscape,
            aspectRatio = ratio,
            gridColumns = gridColumns,
            useNavigationRail = useNavRail,
            contentHorizontalPadding = when (formFactor) {
                DeviceFormFactor.TABLET_LARGE -> 24.dp
                DeviceFormFactor.TABLET_MEDIUM -> 20.dp
                DeviceFormFactor.FOLDABLE_UNFOLDED -> 18.dp
                else -> 14.dp
            },
            cardSpacing = when (formFactor) {
                DeviceFormFactor.TABLET_LARGE, DeviceFormFactor.TABLET_MEDIUM -> 12.dp
                else -> 10.dp
            },
            iconSize = when (formFactor) {
                DeviceFormFactor.TABLET_LARGE -> 26.dp
                DeviceFormFactor.TABLET_MEDIUM, DeviceFormFactor.FOLDABLE_UNFOLDED -> 24.dp
                else -> 22.dp
            },
            playerControlButtonSize = when (formFactor) {
                DeviceFormFactor.TABLET_LARGE -> 68.dp
                DeviceFormFactor.TABLET_MEDIUM, DeviceFormFactor.FOLDABLE_UNFOLDED -> 62.dp
                else -> 56.dp
            },
            landscapeQueueDrawerWidth = when (formFactor) {
                DeviceFormFactor.TABLET_LARGE -> 380.dp
                DeviceFormFactor.TABLET_MEDIUM -> 350.dp
                DeviceFormFactor.FOLDABLE_UNFOLDED -> 330.dp
                else -> 310.dp
            },
            // A tablet held upright is tall enough to give the video its full width. Splitting it
            // into two panes left the video small and the lower half of the screen empty.
            useSideBySidePlayerInPortrait = formFactor == DeviceFormFactor.FOLDABLE_UNFOLDED,
        )
    }
}

@Composable
fun rememberDeviceLayoutProfile(): DeviceLayoutProfile {
    val config = LocalConfiguration.current
    val widthDp = config.screenWidthDp
    val heightDp = config.screenHeightDp
    val isLandscape = config.orientation == Configuration.ORIENTATION_LANDSCAPE || widthDp > heightDp
    return remember(widthDp, heightDp, isLandscape) {
        DeviceLayoutClassifier.classify(widthDp, heightDp, isLandscape)
    }
}
