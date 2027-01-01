package com.rcplayer.app.ui.components

import androidx.compose.ui.unit.LayoutDirection
import android.graphics.Paint as NativePaint
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonColors
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SelectableChipColors
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.addOutline
import androidx.compose.ui.graphics.asAndroidPath
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.rcplayer.app.core.contracts.RcHeaderStyle
import com.rcplayer.app.core.contracts.RcPalette
import com.rcplayer.app.core.contracts.RcSeekStyle
import com.rcplayer.app.core.contracts.RcStyleTokens
import com.rcplayer.app.core.contracts.RcSurfaceKind
import com.rcplayer.app.core.contracts.RcSwitchStyle
import com.rcplayer.app.core.contracts.RcTheme
import java.util.Locale

// region Surfaces

/**
 * The one way cards, rows and panels are painted, so that changing the UI style restyles them all.
 * [interaction] (clicks, focus) is inserted after the clip so ripples follow the style's shape.
 */
@Composable
fun Modifier.rcSurface(
    shape: Shape = RcTheme.style.cardShape,
    highlighted: Boolean = false,
    interaction: Modifier = Modifier,
): Modifier {
    val p = RcTheme.palette
    val kind = RcTheme.style.surface
    val raised = if (kind == RcSurfaceKind.NEUMORPHIC && !highlighted) rcSoftShadow(shape) else this
    val base = raised.clip(shape).then(interaction)
    return when (kind) {
        RcSurfaceKind.FROSTED -> base
            .background(p.card.copy(alpha = GLASS_TINT))
            .background(Brush.verticalGradient(listOf(Color.White.copy(alpha = FROST_TOP), Color.White.copy(alpha = FROST_BOTTOM))))
            .background(if (highlighted) p.accent.copy(alpha = FROST_HIGHLIGHT) else Color.Transparent)
            .border(
                1.dp,
                Brush.linearGradient(
                    listOf(
                        Color.White.copy(alpha = 0.36f),
                        Color.White.copy(alpha = 0.06f),
                        p.accent.copy(alpha = if (highlighted) 0.75f else 0.22f),
                    ),
                ),
                shape,
            )

        RcSurfaceKind.LIQUID -> base
            .background(p.card.copy(alpha = GLASS_TINT))
            .background(Color.White.copy(alpha = LIQUID_BASE))
            .background(if (highlighted) p.accent.copy(alpha = LIQUID_HIGHLIGHT) else Color.Transparent)
            .background(
                Brush.verticalGradient(
                    0f to Color.White.copy(alpha = LIQUID_SHEEN),
                    0.45f to Color.Transparent,
                    1f to Color.White.copy(alpha = 0.03f),
                ),
            )
            .border(
                1.2.dp,
                Brush.linearGradient(
                    listOf(Color.White.copy(alpha = 0.62f), Color.White.copy(alpha = 0.04f), Color.White.copy(alpha = 0.34f)),
                ),
                shape,
            )

        RcSurfaceKind.TONAL -> base.background(if (highlighted) lerp(p.cardElevated, p.accent, 0.2f) else p.card)

        RcSurfaceKind.ONE_UI, RcSurfaceKind.SOFT, RcSurfaceKind.GROUPED -> base
            .background(if (highlighted) p.cardElevated else p.card)
            .then(if (highlighted) Modifier.border(1.dp, p.accent.copy(alpha = 0.55f), shape) else Modifier)

        RcSurfaceKind.FLAT -> base.drawWithContent {
            drawContent()
            val hairline = 1.dp.toPx()
            drawRect(p.border.copy(alpha = 0.7f), Offset(0f, size.height - hairline), Size(size.width, hairline))
            if (highlighted) drawRect(p.accent, Offset.Zero, Size(3.dp.toPx(), size.height))
        }

        RcSurfaceKind.HUD -> base
            .background(if (highlighted) p.cardElevated else p.card)
            .border(1.dp, p.accent.copy(alpha = if (highlighted) 0.9f else 0.38f), shape)
            .drawWithContent {
                drawContent()
                val arm = 10.dp.toPx()
                val w = 2.dp.toPx()
                drawRect(p.accent, Offset(size.width - arm, 0f), Size(arm, w))
                drawRect(p.accent, Offset(size.width - w, 0f), Size(w, arm))
                drawRect(p.accent, Offset(0f, size.height - w), Size(arm, w))
                drawRect(p.accent, Offset(0f, size.height - arm), Size(w, arm))
            }

        RcSurfaceKind.CINEMA -> base
            .background(Brush.verticalGradient(listOf(p.cardElevated, p.card)))
            .drawWithContent {
                drawContent()
                if (highlighted) {
                    val bar = 3.dp.toPx()
                    drawRect(p.accent, Offset(0f, size.height - bar), Size(size.width, bar))
                }
            }

        RcSurfaceKind.NEUMORPHIC -> base
            .background(
                // Selected surfaces read as pressed in: shaded at the top-left, lit at the bottom-right.
                if (highlighted) {
                    Brush.linearGradient(listOf(lerp(p.card, Color.Black, 0.28f), lerp(p.card, Color.White, 0.05f)))
                } else {
                    Brush.linearGradient(listOf(lerp(p.card, Color.White, 0.04f), lerp(p.card, Color.Black, 0.06f)))
                },
            )
            .border(1.dp, if (highlighted) p.accent.copy(alpha = 0.45f) else Color.White.copy(alpha = 0.045f), shape)
    }
}

/** Paired light and shade cast from [shape]. Platform versions before 9 draw the fill without blur. */
@Composable
fun Modifier.rcSoftShadow(shape: Shape, offset: Dp = 5.dp, blur: Dp = 11.dp): Modifier {
    val fill = RcTheme.palette.card
    return drawWithCache {
        val path = Path().apply { addOutline(shape.createOutline(size, layoutDirection, this@drawWithCache)) }.asAndroidPath()
        val shift = offset.toPx()
        val shade = NativePaint(NativePaint.ANTI_ALIAS_FLAG).apply {
            color = fill.toArgb()
            setShadowLayer(blur.toPx(), shift, shift, Color.Black.copy(alpha = 0.55f).toArgb())
        }
        val light = NativePaint(NativePaint.ANTI_ALIAS_FLAG).apply {
            color = fill.toArgb()
            setShadowLayer(blur.toPx(), -shift * 0.8f, -shift * 0.8f, Color.White.copy(alpha = 0.075f).toArgb())
        }
        onDrawBehind {
            drawIntoCanvas {
                it.nativeCanvas.drawPath(path, shade)
                it.nativeCanvas.drawPath(path, light)
            }
        }
    }
}

// Glass cards carry a dark tint, like real frosted glass: glows stay bright around them
// while text on them keeps 4.5:1 contrast.
private const val GLASS_TINT = 0.72f
private const val FROST_TOP = 0.075f
private const val FROST_BOTTOM = 0.04f
private const val FROST_HIGHLIGHT = 0.10f
private const val LIQUID_BASE = 0.05f
private const val LIQUID_HIGHLIGHT = 0.125f
private const val LIQUID_SHEEN = 0.07f

/** One radial glow on the screen canvas; position and radius are fractions of the screen. */
internal data class BackdropGlow(val color: Color, val x: Float, val y: Float, val radius: Float)

internal fun backdropGlows(kind: RcSurfaceKind, p: RcPalette): List<BackdropGlow> = when (kind) {
    RcSurfaceKind.FROSTED -> listOf(
        BackdropGlow(p.accent.copy(alpha = 0.30f), 0.05f, 0.08f, 0.42f),
        BackdropGlow(p.secondaryAccent.copy(alpha = 0.24f), 1.0f, 0.42f, 0.46f),
        BackdropGlow(p.accent.copy(alpha = 0.14f), 0.2f, 0.98f, 0.40f),
    )
    RcSurfaceKind.LIQUID -> listOf(
        BackdropGlow(p.secondaryAccent.copy(alpha = 0.40f), 0.92f, 0.04f, 0.40f),
        BackdropGlow(Color(0xFFFF5FA8).copy(alpha = 0.22f), 0.0f, 0.45f, 0.38f),
        BackdropGlow(p.accent.copy(alpha = 0.34f), 0.75f, 0.95f, 0.45f),
    )
    RcSurfaceKind.CINEMA -> listOf(BackdropGlow(p.accent.copy(alpha = 0.13f), 0.5f, -0.05f, 0.55f))
    RcSurfaceKind.SOFT -> listOf(BackdropGlow(p.accent.copy(alpha = 0.10f), 0.15f, -0.05f, 0.42f))
    else -> emptyList()
}

/** The lightest each see-through surface gets: its fill layers, bottom first. Solid surfaces have none. */
internal fun brightestFills(kind: RcSurfaceKind, p: RcPalette, highlighted: Boolean): List<Color> = when (kind) {
    RcSurfaceKind.FROSTED -> listOfNotNull(
        p.card.copy(alpha = GLASS_TINT),
        Color.White.copy(alpha = FROST_TOP),
        p.accent.copy(alpha = FROST_HIGHLIGHT).takeIf { highlighted },
    )
    RcSurfaceKind.LIQUID -> listOfNotNull(
        p.card.copy(alpha = GLASS_TINT),
        Color.White.copy(alpha = LIQUID_BASE),
        p.accent.copy(alpha = LIQUID_HIGHLIGHT).takeIf { highlighted },
        Color.White.copy(alpha = LIQUID_SHEEN),
    )
    else -> emptyList()
}

/** Screen canvas. Everything here is static and cached, so it costs nothing while idle. */
@Composable
fun Modifier.rcBackdrop(): Modifier {
    val p = RcTheme.palette
    val kind = RcTheme.style.surface
    return drawWithCache {
        val base = Brush.verticalGradient(listOf(p.canvasStart, p.canvasEnd))
        val glows = backdropGlows(kind, p).map { glow ->
            Brush.radialGradient(
                listOf(glow.color, Color.Transparent),
                center = Offset(size.width * glow.x, size.height * glow.y),
                radius = (size.maxDimension * glow.radius).coerceAtLeast(1f),
            )
        }
        onDrawBehind {
            drawRect(base)
            glows.forEach { drawRect(it) }
            if (kind == RcSurfaceKind.HUD) {
                val step = 28.dp.toPx()
                val line = p.accent.copy(alpha = 0.065f)
                var x = 0f
                while (x <= size.width) {
                    drawRect(line, Offset(x, 0f), Size(1f, size.height))
                    x += step
                }
                var y = 0f
                while (y <= size.height) {
                    drawRect(line, Offset(0f, y), Size(size.width, 1f))
                    y += step
                }
            }
        }
    }
}

// endregion

// region Header

/** Screen title and actions, laid out in the current style's header language. */
@Composable
fun RcScreenHeader(
    title: String,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    leading: (@Composable () -> Unit)? = null,
    onTitleClick: (() -> Unit)? = null,
    actions: @Composable RowScope.() -> Unit = {},
) {
    val p = RcTheme.palette
    val s = RcTheme.style
    val shownTitle = if (s.uppercaseTitles) title.uppercase(Locale.getDefault()) else title
    val roomy = LocalConfiguration.current.screenHeightDp >= 640
    val type = MaterialTheme.typography

    @Composable
    fun Titles(size: androidx.compose.ui.text.TextStyle, titleModifier: Modifier = Modifier) {
        Column(titleModifier) {
            Row(
                if (onTitleClick != null) {
                    Modifier.clip(s.buttonShape).clickable(onClickLabel = "Switch", onClick = onTitleClick).heightIn(min = 48.dp)
                } else {
                    Modifier
                },
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    shownTitle,
                    Modifier.weight(1f, fill = false).semantics { heading() },
                    color = p.textPrimary,
                    style = size,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (onTitleClick != null) Icon(Icons.Rounded.ExpandMore, null, Modifier.size(20.dp), tint = p.textMuted)
            }
            if (!subtitle.isNullOrBlank()) {
                Text(subtitle, color = p.textMuted, style = type.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }

    @Composable
    fun Line(titleStyle: androidx.compose.ui.text.TextStyle, lineModifier: Modifier = Modifier, height: Dp = 52.dp) {
        Row(lineModifier.fillMaxWidth().heightIn(min = height), verticalAlignment = Alignment.CenterVertically) {
            leading?.invoke()
            Titles(titleStyle, Modifier.weight(1f).padding(start = if (leading != null) 8.dp else 0.dp))
            actions()
        }
    }

    when (s.header) {
        RcHeaderStyle.PANEL -> Line(
            type.titleLarge,
            modifier.padding(top = 4.dp).rcSurface().padding(start = 12.dp, end = 4.dp, top = 2.dp, bottom = 2.dp),
        )

        RcHeaderStyle.CAPSULE -> Row(
            modifier.fillMaxWidth().padding(vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
                Row(
                    Modifier.rcSurface(s.corner(s.buttonCornerRadius)).heightIn(min = 48.dp).padding(horizontal = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    leading?.invoke()
                    Titles(type.titleMedium)
                }
            }
            Row(
                Modifier.rcSurface(s.corner(s.buttonCornerRadius)),
                verticalAlignment = Alignment.CenterVertically,
                content = actions,
            )
        }

        RcHeaderStyle.STANDARD -> Line(type.headlineSmall, modifier, 64.dp)

        RcHeaderStyle.TALL -> Column(modifier.fillMaxWidth()) {
            // A tall title area pushes the actions down to where a thumb can reach them.
            Titles(
                if (roomy) type.headlineLarge.copy(fontSize = 34.sp, lineHeight = 40.sp) else type.titleLarge,
                Modifier.padding(start = 8.dp, top = if (roomy) 36.dp else 8.dp, bottom = if (roomy) 8.dp else 0.dp),
            )
            Row(Modifier.fillMaxWidth().heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
                leading?.invoke()
                Box(Modifier.weight(1f))
                actions()
            }
        }

        RcHeaderStyle.SOFT_LARGE -> Line(
            if (roomy) type.headlineLarge.copy(fontSize = 32.sp, lineHeight = 38.sp) else type.titleLarge,
            modifier.padding(top = if (roomy) 14.dp else 0.dp, bottom = 4.dp),
        )

        RcHeaderStyle.LARGE_TITLE -> Column(modifier.fillMaxWidth()) {
            Row(Modifier.fillMaxWidth().heightIn(min = 44.dp), verticalAlignment = Alignment.CenterVertically) {
                leading?.invoke()
                Box(Modifier.weight(1f))
                actions()
            }
            Titles(if (roomy) type.headlineLarge.copy(fontSize = 34.sp, lineHeight = 40.sp) else type.titleLarge)
        }

        RcHeaderStyle.COMPACT -> Line(
            type.titleMedium,
            modifier.drawWithContent {
                drawContent()
                drawRect(p.border, Offset(0f, size.height - 1.dp.toPx()), Size(size.width, 1.dp.toPx()))
            },
            48.dp,
        )

        RcHeaderStyle.HUD -> Line(
            type.titleLarge,
            modifier.drawWithContent {
                drawContent()
                val line = 1.dp.toPx()
                drawRect(p.accent.copy(alpha = 0.45f), Offset(0f, size.height - line), Size(size.width, line))
                drawRect(p.accent, Offset(0f, size.height - 3.dp.toPx()), Size(size.width * 0.18f, 3.dp.toPx()))
            },
        )

        RcHeaderStyle.MARQUEE -> Line(
            type.headlineMedium,
            modifier.padding(top = 4.dp).drawWithContent {
                drawContent()
                drawRect(p.accent, Offset(0f, size.height - 3.dp.toPx()), Size(36.dp.toPx(), 3.dp.toPx()))
            },
            56.dp,
        )

        RcHeaderStyle.RAISED -> Row(
            modifier.fillMaxWidth().heightIn(min = 64.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            leading?.invoke()
            Titles(type.headlineSmall, Modifier.weight(1f))
            Row(
                Modifier.rcSurface(s.corner(s.buttonCornerRadius)),
                verticalAlignment = Alignment.CenterVertically,
                content = actions,
            )
        }
    }
}

// endregion

// region Buttons and chips

@Composable
private fun Modifier.rcControlDepth(shape: Shape): Modifier =
    if (RcTheme.style.surface == RcSurfaceKind.NEUMORPHIC) rcSoftShadow(shape, 3.dp, 6.dp) else this

@Composable
fun RcButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    colors: ButtonColors = ButtonDefaults.buttonColors(),
    contentPadding: PaddingValues = ButtonDefaults.ContentPadding,
    content: @Composable RowScope.() -> Unit,
) {
    val shape = RcTheme.style.buttonShape
    Button(onClick, modifier.rcControlDepth(shape), enabled, shape, colors, contentPadding = contentPadding, content = content)
}

@Composable
fun RcFilledTonalButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    colors: ButtonColors = ButtonDefaults.filledTonalButtonColors(),
    contentPadding: PaddingValues = ButtonDefaults.ContentPadding,
    content: @Composable RowScope.() -> Unit,
) {
    val shape = RcTheme.style.buttonShape
    FilledTonalButton(
        onClick, modifier.rcControlDepth(shape), enabled, shape, colors,
        contentPadding = contentPadding, content = content,
    )
}

@Composable
fun RcOutlinedButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    contentPadding: PaddingValues = ButtonDefaults.ContentPadding,
    content: @Composable RowScope.() -> Unit,
) {
    val p = RcTheme.palette
    val s = RcTheme.style
    val shape = s.buttonShape
    val border = when (s.surface) {
        RcSurfaceKind.FROSTED, RcSurfaceKind.LIQUID ->
            BorderStroke(1.dp, Brush.linearGradient(listOf(Color.White.copy(alpha = 0.55f), p.accent.copy(alpha = 0.3f))))
        RcSurfaceKind.HUD -> BorderStroke(1.dp, p.accent.copy(alpha = 0.65f))
        RcSurfaceKind.CINEMA -> BorderStroke(1.dp, p.textPrimary.copy(alpha = 0.45f))
        RcSurfaceKind.FLAT, RcSurfaceKind.NEUMORPHIC -> null
        RcSurfaceKind.TONAL -> ButtonDefaults.outlinedButtonBorder(enabled)
        RcSurfaceKind.ONE_UI, RcSurfaceKind.SOFT, RcSurfaceKind.GROUPED -> null
    }
    val container = when (s.surface) {
        RcSurfaceKind.FROSTED, RcSurfaceKind.LIQUID -> Color.White.copy(alpha = 0.07f)
        RcSurfaceKind.ONE_UI, RcSurfaceKind.SOFT, RcSurfaceKind.GROUPED -> p.cardElevated
        RcSurfaceKind.NEUMORPHIC -> p.card
        else -> Color.Transparent
    }
    OutlinedButton(
        onClick = onClick,
        modifier = modifier.rcControlDepth(shape),
        enabled = enabled,
        shape = shape,
        colors = ButtonDefaults.outlinedButtonColors(containerColor = container),
        border = border,
        contentPadding = contentPadding,
        content = content,
    )
}

@Composable
fun RcTextButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    contentPadding: PaddingValues = ButtonDefaults.TextButtonContentPadding,
    content: @Composable RowScope.() -> Unit,
) {
    TextButton(
        onClick, modifier, enabled, RcTheme.style.buttonShape,
        contentPadding = contentPadding, content = content,
    )
}

@Composable
fun RcFilterChip(
    selected: Boolean,
    onClick: () -> Unit,
    label: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    colors: SelectableChipColors = FilterChipDefaults.filterChipColors(),
) {
    FilterChip(
        selected = selected,
        onClick = onClick,
        label = label,
        modifier = modifier,
        shape = RcTheme.style.corner(RcTheme.style.buttonCornerRadius.coerceAtMost(14.dp)),
        colors = colors,
    )
}

// endregion

// region Switch

@Composable
fun RcSwitch(
    checked: Boolean,
    onCheckedChange: ((Boolean) -> Unit)?,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    val p = RcTheme.palette
    val s = RcTheme.style
    if (s.switchStyle == RcSwitchStyle.MATERIAL) {
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            modifier = modifier,
            enabled = enabled,
            thumbContent = if (checked) {
                { Icon(Icons.Rounded.Check, null, Modifier.size(SwitchDefaults.IconSize)) }
            } else {
                null
            },
            colors = SwitchDefaults.colors(
                checkedThumbColor = p.onAccent,
                checkedTrackColor = p.accent,
                checkedIconColor = p.accent,
            ),
        )
        return
    }
    val progress by animateFloatAsState(if (checked) 1f else 0f, tween(160), label = "switch thumb")
    val width = if (s.switchStyle == RcSwitchStyle.IOS) 51.dp else 48.dp
    val height = if (s.switchStyle == RcSwitchStyle.IOS) 31.dp else 27.dp
    // A null callback means the enclosing row is the toggle target.
    val toggle = if (onCheckedChange == null) {
        Modifier
    } else {
        Modifier.minimumInteractiveComponentSize()
            .toggleable(value = checked, enabled = enabled, role = Role.Switch, onValueChange = onCheckedChange)
    }
    Box(
        modifier.then(toggle),
        contentAlignment = Alignment.Center,
    ) {
        Canvas(Modifier.size(width, height)) {
            val alpha = if (enabled) 1f else 0.4f
            val h = size.height
            val off = Color.White.copy(alpha = 0.20f)
            val track = lerp(off, p.accent, progress)
            val centerX = switchThumbCenterX(size.width, h, progress, layoutDirection == LayoutDirection.Rtl)
            val center = Offset(centerX, h / 2f)
            val round = CornerRadius(h / 2f)
            when (s.switchStyle) {
                RcSwitchStyle.IOS -> {
                    drawRoundRect(track, cornerRadius = round, alpha = alpha)
                    drawCircle(Color.White, h / 2f - 2.dp.toPx(), center, alpha = alpha)
                }
                RcSwitchStyle.ONE_UI, RcSwitchStyle.MATERIAL -> {
                    drawRoundRect(track, cornerRadius = round, alpha = alpha)
                    drawCircle(Color.White, h / 2f - 3.dp.toPx(), center, alpha = alpha)
                }
                RcSwitchStyle.HUD -> {
                    drawRect(track, alpha = alpha * 0.28f)
                    drawRect(lerp(p.border, p.accent, progress), style = Stroke(1.dp.toPx()), alpha = alpha)
                    val side = h - 8.dp.toPx()
                    drawRect(
                        lerp(p.textMuted, p.accent, progress),
                        Offset(centerX - side / 2f, 4.dp.toPx()),
                        Size(side, side),
                        alpha = alpha,
                    )
                }
                RcSwitchStyle.NEUMORPHIC -> {
                    drawRoundRect(lerp(Color.Black.copy(alpha = 0.38f), p.accent.copy(alpha = 0.55f), progress), cornerRadius = round, alpha = alpha)
                    drawCircle(Color.Black.copy(alpha = 0.35f), h / 2f - 2.dp.toPx(), center + Offset(1.5.dp.toPx(), 2.dp.toPx()), alpha = alpha)
                    drawCircle(lerp(p.cardElevated, Color.White, 0.15f + 0.6f * progress), h / 2f - 3.dp.toPx(), center, alpha = alpha)
                }
                RcSwitchStyle.OUTLINE -> {
                    val stroke = 1.5.dp.toPx()
                    drawRoundRect(
                        lerp(p.textMuted, p.accent, progress),
                        topLeft = Offset(stroke / 2f, stroke / 2f),
                        size = Size(size.width - stroke, h - stroke),
                        cornerRadius = round,
                        style = Stroke(stroke),
                        alpha = alpha,
                    )
                    drawCircle(lerp(p.textMuted, p.accent, progress), h / 2f - 6.dp.toPx(), center, alpha = alpha)
                }
            }
        }
    }
}

// endregion

// region Seek track

/**
 * Draws the played, buffered and remaining track. [startX] is where time zero sits and [endX] the
 * end, so right-to-left layouts simply pass them swapped.
 */
fun DrawScope.drawRcTrack(
    kind: RcSeekStyle,
    p: RcPalette,
    startX: Float,
    endX: Float,
    thumbX: Float,
    centerY: Float,
    grow: Float,
    bufferedX: Float? = null,
) {
    val thickness = androidx.compose.ui.unit.lerp(rcTrackThickness(kind, false), rcTrackThickness(kind, true), grow).toPx()
    val left = minOf(startX, endX)
    val width = (maxOf(startX, endX) - left).coerceAtLeast(0f)
    val radius = when (kind) {
        RcSeekStyle.SEGMENTED -> CornerRadius.Zero
        else -> CornerRadius(thickness / 2f)
    }
    fun segment(from: Float, to: Float, brush: Brush) {
        val x = minOf(from, to)
        val w = kotlin.math.abs(to - from)
        if (w > 0f) drawRoundRect(brush, Offset(x, centerY - thickness / 2f), Size(w, thickness), radius)
    }
    val rest = when (kind) {
        RcSeekStyle.MATERIAL -> Color.White.copy(alpha = 0.24f)
        RcSeekStyle.GROOVE -> Color.Black.copy(alpha = 0.42f)
        RcSeekStyle.HAIRLINE -> Color.White.copy(alpha = 0.22f)
        RcSeekStyle.LIQUID -> Color.White.copy(alpha = 0.18f)
        else -> Color.White.copy(alpha = 0.22f)
    }
    val played: Brush = when (kind) {
        RcSeekStyle.GLOW -> Brush.horizontalGradient(listOf(p.secondaryAccent, p.accent), left, left + width.coerceAtLeast(1f))
        RcSeekStyle.LIQUID -> Brush.horizontalGradient(listOf(p.accent, Color.White), left, left + width.coerceAtLeast(1f))
        RcSeekStyle.CAPSULE, RcSeekStyle.SCRUBBER -> Brush.linearGradient(listOf(Color.White.copy(alpha = 0.94f), Color.White.copy(alpha = 0.94f)))
        else -> Brush.linearGradient(listOf(p.accent, p.accent))
    }

    if (kind == RcSeekStyle.SEGMENTED) {
        val block = 4.dp.toPx()
        val gap = 2.dp.toPx()
        var x = left
        while (x < left + width) {
            val w = minOf(block, left + width - x)
            val mid = x + w / 2f
            fun covers(edge: Float) = mid in minOf(startX, edge)..maxOf(startX, edge)
            val color = when {
                covers(thumbX) -> p.accent
                bufferedX != null && covers(bufferedX) -> p.accent.copy(alpha = 0.4f)
                else -> rest
            }
            drawRect(color, Offset(x, centerY - thickness / 2f), Size(w, thickness))
            x += block + gap
        }
        return
    }

    // Material leaves a clear gap around its bar-shaped thumb.
    val gap = if (kind == RcSeekStyle.MATERIAL) 6.dp.toPx() else 0f
    val toward = if (endX >= startX) 1f else -1f
    val restFrom = if (gap == 0f) startX else thumbX + gap * toward
    if ((endX - restFrom) * toward > 0f) segment(restFrom, endX, Brush.linearGradient(listOf(rest, rest)))
    if (bufferedX != null) {
        val bufferedFrom = if (gap == 0f) startX else restFrom
        if ((bufferedX - bufferedFrom) * toward > 0f) {
            val tint = p.secondaryAccent.copy(alpha = 0.42f)
            segment(bufferedFrom, bufferedX, Brush.linearGradient(listOf(tint, tint)))
        }
    }
    val playedTo = thumbX - gap * toward
    if ((playedTo - startX) * toward > 0f) segment(startX, playedTo, played)
    if (kind == RcSeekStyle.GROOVE) {
        drawRect(Color.White.copy(alpha = 0.10f), Offset(left + thickness / 2f, centerY + thickness / 2f), Size((width - thickness).coerceAtLeast(0f), 1.dp.toPx()))
    }
}

fun rcTrackThickness(kind: RcSeekStyle, active: Boolean): Dp = when (kind) {
    RcSeekStyle.GLOW -> if (active) 7.dp else 4.dp
    RcSeekStyle.LIQUID -> if (active) 12.dp else 8.dp
    RcSeekStyle.MATERIAL -> if (active) 12.dp else 10.dp
    RcSeekStyle.THICK -> if (active) 13.dp else 9.dp
    RcSeekStyle.CAPSULE -> if (active) 18.dp else 12.dp
    RcSeekStyle.SCRUBBER -> if (active) 12.dp else 6.dp
    RcSeekStyle.HAIRLINE -> if (active) 4.dp else 2.dp
    RcSeekStyle.SEGMENTED -> if (active) 13.dp else 8.dp
    RcSeekStyle.CINEMA -> if (active) 7.dp else 4.dp
    RcSeekStyle.GROOVE -> if (active) 12.dp else 9.dp
}

fun DrawScope.drawRcThumb(kind: RcSeekStyle, p: RcPalette, center: Offset, active: Boolean) {
    fun dp(value: Int) = value.dp.toPx()
    when (kind) {
        RcSeekStyle.GLOW -> {
            drawCircle(p.accent.copy(alpha = 0.28f), if (active) dp(15) else dp(11), center)
            drawCircle(Color.White, if (active) dp(8) else dp(6), center)
            drawCircle(p.accent, if (active) dp(8) else dp(6), center, style = Stroke(dp(2)))
        }
        RcSeekStyle.LIQUID -> {
            val w = if (active) dp(30) else dp(22)
            val h = if (active) dp(20) else dp(14)
            drawRoundRect(Color.White.copy(alpha = if (active) 0.75f else 0.95f), center - Offset(w / 2f, h / 2f), Size(w, h), CornerRadius(h / 2f))
            drawRoundRect(p.accent.copy(alpha = 0.7f), center - Offset(w / 2f, h / 2f), Size(w, h), CornerRadius(h / 2f), style = Stroke(dp(1)))
        }
        RcSeekStyle.MATERIAL -> {
            val h = if (active) dp(32) else dp(26)
            val w = if (active) dp(3) else dp(4)
            drawRoundRect(p.accent, center - Offset(w / 2f, h / 2f), Size(w, h), CornerRadius(w / 2f))
        }
        RcSeekStyle.THICK -> {
            drawCircle(Color.White, if (active) dp(11) else dp(9), center)
            drawCircle(p.accent, if (active) dp(11) else dp(9), center, style = Stroke(dp(3)))
        }
        RcSeekStyle.CAPSULE -> if (active) drawCircle(p.accent, dp(6), center)
        RcSeekStyle.SCRUBBER -> Unit
        RcSeekStyle.HAIRLINE -> drawCircle(p.accent, if (active) dp(8) else dp(5), center)
        RcSeekStyle.SEGMENTED -> {
            val h = if (active) dp(24) else dp(18)
            drawRect(Color.White, center - Offset(dp(2), h / 2f), Size(dp(4), h))
        }
        RcSeekStyle.CINEMA -> {
            drawCircle(p.accent, if (active) dp(10) else dp(7), center)
            drawCircle(p.onAccent, if (active) dp(3) else dp(2), center)
        }
        RcSeekStyle.GROOVE -> {
            val r = if (active) dp(12) else dp(10)
            drawCircle(Color.Black.copy(alpha = 0.42f), r, center + Offset(dp(2), dp(3)))
            drawCircle(Brush.linearGradient(listOf(lerp(p.cardElevated, Color.White, 0.35f), p.cardElevated), center - Offset(r, r), center + Offset(r, r)), r, center)
            drawCircle(p.accent, dp(3), center)
        }
    }
}

/** Material slider behaviour with the current style's track and thumb. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RcSlider(
    value: Float,
    onValueChange: (Float) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    valueRange: ClosedFloatingPointRange<Float> = 0f..1f,
    onValueChangeFinished: (() -> Unit)? = null,
) {
    val p = RcTheme.palette
    val kind = RcTheme.style.seek
    val interaction = remember { MutableInteractionSource() }
    val dragged by interaction.collectIsDraggedAsState()
    val pressed by interaction.collectIsPressedAsState()
    val active = dragged || pressed
    val alpha = if (enabled) 1f else 0.4f
    Slider(
        value = value,
        onValueChange = onValueChange,
        modifier = modifier,
        enabled = enabled,
        valueRange = valueRange,
        onValueChangeFinished = onValueChangeFinished,
        interactionSource = interaction,
        thumb = {
            Canvas(Modifier.size(30.dp, 34.dp)) {
                drawRcThumb(kind, p.copy(accent = p.accent.copy(alpha = alpha)), center, active)
            }
        },
        track = { slider ->
            val span = slider.valueRange.endInclusive - slider.valueRange.start
            val fraction = if (span > 0f) ((slider.value - slider.valueRange.start) / span).coerceIn(0f, 1f) else 0f
            val rtl = androidx.compose.ui.platform.LocalLayoutDirection.current == androidx.compose.ui.unit.LayoutDirection.Rtl
            val grow by animateFloatAsState(if (active) 1f else 0f, tween(120), label = "slider track")
            Canvas(Modifier.fillMaxWidth().height(22.dp)) {
                val start = if (rtl) size.width else 0f
                val end = if (rtl) 0f else size.width
                drawRcTrack(
                    kind, p.copy(accent = p.accent.copy(alpha = alpha)),
                    start, end, start + (end - start) * fraction, size.height / 2f, grow,
                )
            }
        },
    )
}

// endregion

/** [rcSurface] for panels floating over video: a dark backing keeps them legible on bright frames. */
@Composable
fun Modifier.rcOverlaySurface(
    shape: Shape = RcTheme.style.cardShape,
    backing: Float = 0.78f,
): Modifier = clip(shape).background(Color(0xFF0B0D12).copy(alpha = backing)).rcSurface(shape)

/** Where the thumb sits: it travels from the start edge, which is the right one in RTL layouts. */
internal fun switchThumbCenterX(width: Float, height: Float, progress: Float, rtl: Boolean): Float {
    val fromStart = height / 2f + (width - height) * progress
    return if (rtl) width - fromStart else fromStart
}
