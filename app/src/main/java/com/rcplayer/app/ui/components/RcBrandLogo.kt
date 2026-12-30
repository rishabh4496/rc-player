package com.rcplayer.app.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.rcplayer.app.core.contracts.RcTheme

/**
 * Custom geometric futuristic prism-crest emblem for RC Player.
 * Adapts live to the active RcTheme palette accent & secondaryAccent.
 */
@Composable
fun RcBrandLogo(
    modifier: Modifier = Modifier,
    size: Dp = 36.dp,
    accentOverride: Color? = null,
    secondaryOverride: Color? = null,
) {
    val p = RcTheme.palette
    val accent = accentOverride ?: p.accent
    val secondary = secondaryOverride ?: p.secondaryAccent

    Canvas(modifier = modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val cx = w / 2f
        val cy = h / 2f
        val r = minOf(w, h) * 0.46f

        // Outer hexagonal futuristic shield
        val hex = Path().apply {
            moveTo(cx, cy - r)
            lineTo(cx + r * 0.87f, cy - r * 0.5f)
            lineTo(cx + r * 0.87f, cy + r * 0.5f)
            lineTo(cx, cy + r)
            lineTo(cx - r * 0.87f, cy + r * 0.5f)
            lineTo(cx - r * 0.87f, cy - r * 0.5f)
            close()
        }
        drawPath(
            path = hex,
            brush = Brush.linearGradient(
                colors = listOf(accent.copy(alpha = 0.24f), secondary.copy(alpha = 0.14f)),
                start = Offset.Zero,
                end = Offset(w, h),
            ),
        )
        drawPath(
            path = hex,
            brush = Brush.linearGradient(
                colors = listOf(accent, secondary),
                start = Offset(0f, 0f),
                end = Offset(w, h),
            ),
            style = Stroke(width = w * 0.055f, join = StrokeJoin.Round),
        )

        // Kinetic chevron wing on left
        val wing = Path().apply {
            moveTo(cx - r * 0.52f, cy - r * 0.26f)
            lineTo(cx - r * 0.30f, cy)
            lineTo(cx - r * 0.52f, cy + r * 0.26f)
        }
        drawPath(
            path = wing,
            color = accent,
            style = Stroke(width = w * 0.065f, cap = StrokeCap.Round, join = StrokeJoin.Round),
        )

        // Glowing faceted play prism
        val prism = Path().apply {
            moveTo(cx - r * 0.20f, cy - r * 0.44f)
            lineTo(cx + r * 0.56f, cy)
            lineTo(cx - r * 0.20f, cy + r * 0.44f)
            lineTo(cx - r * 0.02f, cy)
            close()
        }
        drawPath(
            path = prism,
            brush = Brush.linearGradient(
                colors = listOf(accent, secondary),
                start = Offset(cx - r * 0.2f, cy - r * 0.44f),
                end = Offset(cx + r * 0.56f, cy + r * 0.44f),
            ),
        )

        // Core bright highlight facet
        val core = Path().apply {
            moveTo(cx - r * 0.08f, cy - r * 0.22f)
            lineTo(cx + r * 0.32f, cy)
            lineTo(cx - r * 0.08f, cy + r * 0.22f)
            lineTo(cx + r * 0.02f, cy)
            close()
        }
        drawPath(path = core, color = Color.White.copy(alpha = 0.85f))
    }
}
