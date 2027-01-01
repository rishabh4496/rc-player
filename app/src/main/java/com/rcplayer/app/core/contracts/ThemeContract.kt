package com.rcplayer.app.core.contracts

import androidx.compose.foundation.shape.CornerBasedShape
import androidx.compose.foundation.shape.CutCornerShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.coerceAtMost
import androidx.compose.ui.unit.coerceIn
import androidx.compose.ui.unit.dp
import com.rcplayer.app.core.model.RcThemeId
import com.rcplayer.app.core.model.RcUiStyle

/** How cards, rows and panels are drawn. */
enum class RcSurfaceKind { FROSTED, LIQUID, TONAL, ONE_UI, SOFT, GROUPED, FLAT, HUD, CINEMA, NEUMORPHIC }

/** Layout of the main navigation. */
enum class RcNavStyle {
    FLOATING_DOCK, FLOATING_CAPSULE, PILL_INDICATOR, TEXT_TABS, SOFT_DOCK,
    TAB_BAR, ICON_ONLY, HUD_SEGMENTS, TOP_TABS, NEU_DOCK,
}

/** Layout of screen headers. */
enum class RcHeaderStyle { PANEL, CAPSULE, STANDARD, TALL, SOFT_LARGE, LARGE_TITLE, COMPACT, HUD, MARQUEE, RAISED }

/** Drawing of the playback seek bar and sliders. */
enum class RcSeekStyle { GLOW, LIQUID, MATERIAL, THICK, CAPSULE, SCRUBBER, HAIRLINE, SEGMENTED, CINEMA, GROOVE }

/** Look of switches. */
enum class RcSwitchStyle { MATERIAL, IOS, ONE_UI, HUD, NEUMORPHIC, OUTLINE }

/** Motion used between screens. */
enum class RcTransition { DEPTH, SPRING, SHARED_AXIS, RISE, PUSH_SOFT, PUSH, FADE_FAST, WIPE, DISSOLVE, FADE_SCALE }

enum class RcFontKind { SANS, SANS_MEDIUM, CONDENSED, MONO }

data class RcStyleTokens(
    val style: RcUiStyle,
    val surface: RcSurfaceKind,
    val nav: RcNavStyle,
    val header: RcHeaderStyle,
    val seek: RcSeekStyle,
    val switchStyle: RcSwitchStyle,
    val transition: RcTransition,
    val font: RcFontKind,
    val cardCornerRadius: Dp,
    val buttonCornerRadius: Dp,
    val cardPadding: Dp = 12.dp,
    val itemSpacing: Dp = 12.dp,
    val cutCorners: Boolean = false,
    val uppercaseTitles: Boolean = false,
    val forceTrueBlackCanvas: Boolean = false,
    val largePosterThumbnails: Boolean = false,
    val compactDensity: Boolean = false,
    val cardElevation: Dp = 0.dp,
    val pressTiltDegrees: Float = 0f,
    val transitionDurationMillis: Int = 200,
) {
    /** A shape of [radius] in this style's corner language. */
    fun corner(radius: Dp): CornerBasedShape =
        if (cutCorners) CutCornerShape(topStart = radius, bottomEnd = radius, topEnd = 0.dp, bottomStart = 0.dp)
        else RoundedCornerShape(radius)

    val cardShape: CornerBasedShape get() = corner(cardCornerRadius)
    val buttonShape: CornerBasedShape get() = corner(buttonCornerRadius)

    /** Small elements nested in a card: thumbnails, badges, inner tiles. */
    val innerShape: CornerBasedShape get() = corner((cardCornerRadius * 0.6f).coerceIn(0.dp, 16.dp))
}

fun styleTokensFor(style: RcUiStyle): RcStyleTokens = when (style) {
    RcUiStyle.GLASSMORPHISM -> RcStyleTokens(
        style, RcSurfaceKind.FROSTED, RcNavStyle.FLOATING_DOCK, RcHeaderStyle.PANEL, RcSeekStyle.GLOW,
        RcSwitchStyle.MATERIAL, RcTransition.DEPTH, RcFontKind.SANS,
        cardCornerRadius = 20.dp, buttonCornerRadius = 14.dp,
        pressTiltDegrees = 1.2f, transitionDurationMillis = 240,
    )
    RcUiStyle.LIQUID_GLASS -> RcStyleTokens(
        style, RcSurfaceKind.LIQUID, RcNavStyle.FLOATING_CAPSULE, RcHeaderStyle.CAPSULE, RcSeekStyle.LIQUID,
        RcSwitchStyle.IOS, RcTransition.SPRING, RcFontKind.SANS,
        cardCornerRadius = 28.dp, buttonCornerRadius = 24.dp, cardPadding = 14.dp,
        transitionDurationMillis = 280,
    )
    RcUiStyle.MATERIAL -> RcStyleTokens(
        style, RcSurfaceKind.TONAL, RcNavStyle.PILL_INDICATOR, RcHeaderStyle.STANDARD, RcSeekStyle.MATERIAL,
        RcSwitchStyle.MATERIAL, RcTransition.SHARED_AXIS, RcFontKind.SANS_MEDIUM,
        cardCornerRadius = 16.dp, buttonCornerRadius = 24.dp, cardPadding = 14.dp, itemSpacing = 10.dp,
        transitionDurationMillis = 260,
    )
    RcUiStyle.ONE_UI -> RcStyleTokens(
        style, RcSurfaceKind.ONE_UI, RcNavStyle.TEXT_TABS, RcHeaderStyle.TALL, RcSeekStyle.THICK,
        RcSwitchStyle.ONE_UI, RcTransition.RISE, RcFontKind.SANS,
        cardCornerRadius = 26.dp, buttonCornerRadius = 22.dp, cardPadding = 16.dp, itemSpacing = 10.dp,
        forceTrueBlackCanvas = true, transitionDurationMillis = 220,
    )
    RcUiStyle.HYPER_OS -> RcStyleTokens(
        style, RcSurfaceKind.SOFT, RcNavStyle.SOFT_DOCK, RcHeaderStyle.SOFT_LARGE, RcSeekStyle.CAPSULE,
        RcSwitchStyle.ONE_UI, RcTransition.PUSH_SOFT, RcFontKind.SANS_MEDIUM,
        cardCornerRadius = 22.dp, buttonCornerRadius = 16.dp, cardPadding = 16.dp, itemSpacing = 14.dp,
        largePosterThumbnails = true, transitionDurationMillis = 250,
    )
    RcUiStyle.CUPERTINO -> RcStyleTokens(
        style, RcSurfaceKind.GROUPED, RcNavStyle.TAB_BAR, RcHeaderStyle.LARGE_TITLE, RcSeekStyle.SCRUBBER,
        RcSwitchStyle.IOS, RcTransition.PUSH, RcFontKind.SANS,
        cardCornerRadius = 12.dp, buttonCornerRadius = 10.dp, itemSpacing = 8.dp,
        forceTrueBlackCanvas = true, transitionDurationMillis = 280,
    )
    RcUiStyle.AMOLED_OBSIDIAN -> RcStyleTokens(
        style, RcSurfaceKind.FLAT, RcNavStyle.ICON_ONLY, RcHeaderStyle.COMPACT, RcSeekStyle.HAIRLINE,
        RcSwitchStyle.OUTLINE, RcTransition.FADE_FAST, RcFontKind.SANS,
        cardCornerRadius = 4.dp, buttonCornerRadius = 8.dp, cardPadding = 8.dp, itemSpacing = 4.dp,
        forceTrueBlackCanvas = true, compactDensity = true, transitionDurationMillis = 100,
    )
    RcUiStyle.CYBER_HUD -> RcStyleTokens(
        style, RcSurfaceKind.HUD, RcNavStyle.HUD_SEGMENTS, RcHeaderStyle.HUD, RcSeekStyle.SEGMENTED,
        RcSwitchStyle.HUD, RcTransition.WIPE, RcFontKind.MONO,
        cardCornerRadius = 12.dp, buttonCornerRadius = 8.dp, cardPadding = 10.dp, itemSpacing = 8.dp,
        cutCorners = true, uppercaseTitles = true, forceTrueBlackCanvas = true, compactDensity = true,
        transitionDurationMillis = 160,
    )
    RcUiStyle.CINEMA_THEATER -> RcStyleTokens(
        style, RcSurfaceKind.CINEMA, RcNavStyle.TOP_TABS, RcHeaderStyle.MARQUEE, RcSeekStyle.CINEMA,
        RcSwitchStyle.MATERIAL, RcTransition.DISSOLVE, RcFontKind.CONDENSED,
        cardCornerRadius = 8.dp, buttonCornerRadius = 6.dp, cardPadding = 12.dp, itemSpacing = 14.dp,
        uppercaseTitles = true, largePosterThumbnails = true, cardElevation = 8.dp,
        pressTiltDegrees = 1.25f, transitionDurationMillis = 280,
    )
    RcUiStyle.NEUMORPHISM -> RcStyleTokens(
        style, RcSurfaceKind.NEUMORPHIC, RcNavStyle.NEU_DOCK, RcHeaderStyle.RAISED, RcSeekStyle.GROOVE,
        RcSwitchStyle.NEUMORPHIC, RcTransition.FADE_SCALE, RcFontKind.SANS_MEDIUM,
        cardCornerRadius = 22.dp, buttonCornerRadius = 18.dp, cardPadding = 14.dp, itemSpacing = 18.dp,
        transitionDurationMillis = 220,
    )
}

/**
 * The colour theme supplies accents and text; each style decides how its canvas and surfaces are
 * toned, so the same theme still reads as a different app under a different style.
 */
fun RcPalette.adaptedTo(style: RcStyleTokens): RcPalette = when (style.surface) {
    RcSurfaceKind.FROSTED -> copy(
        canvasStart = lerp(Color(0xFF0A0E18), accent, 0.05f),
        canvasEnd = Color(0xFF05060B),
        card = Color(0xFF121622), cardElevated = Color(0xFF1C2233),
        textMuted = lerp(textMuted, Color.White, 0.55f),
    )
    RcSurfaceKind.LIQUID -> copy(
        canvasStart = lerp(Color(0xFF0C0E1B), secondaryAccent, 0.06f),
        canvasEnd = Color(0xFF04050A),
        card = Color(0xFF131624), cardElevated = Color(0xFF1E2236),
        textMuted = lerp(textMuted, Color.White, 0.55f),
    )
    RcSurfaceKind.TONAL -> copy(
        canvasStart = lerp(Color(0xFF121216), accent, 0.05f),
        canvasEnd = lerp(Color(0xFF121216), accent, 0.05f),
        card = lerp(Color(0xFF1D1D22), accent, 0.09f),
        cardElevated = lerp(Color(0xFF29292F), accent, 0.13f),
        border = lerp(Color(0xFF47474F), accent, 0.20f),
    )
    RcSurfaceKind.ONE_UI -> copy(
        canvasStart = Color.Black, canvasEnd = Color.Black,
        card = Color(0xFF17171A), cardElevated = Color(0xFF252529), border = Color(0xFF3A3A40),
    )
    RcSurfaceKind.SOFT -> copy(
        canvasStart = Color(0xFF0D0E12), canvasEnd = Color(0xFF0A0B0E),
        card = Color(0xFF1B1C22), cardElevated = Color(0xFF282A32), border = Color(0xFF353844),
    )
    RcSurfaceKind.GROUPED -> copy(
        canvasStart = Color.Black, canvasEnd = Color.Black,
        card = Color(0xFF1C1C1E), cardElevated = Color(0xFF2C2C2E), border = Color(0xFF38383A),
        textMuted = Color(0xFF9E9EA6),
    )
    RcSurfaceKind.FLAT -> copy(
        canvasStart = Color.Black, canvasEnd = Color.Black,
        card = Color(0xFF0B0C10), cardElevated = Color(0xFF15181F), border = Color(0xFF2A303C),
    )
    RcSurfaceKind.HUD -> copy(
        canvasStart = Color.Black, canvasEnd = Color.Black,
        card = lerp(Color(0xFF05080A), accent, 0.06f),
        cardElevated = lerp(Color(0xFF0A1013), accent, 0.14f),
        border = lerp(Color.Black, accent, 0.45f),
    )
    RcSurfaceKind.CINEMA -> copy(
        canvasStart = Color(0xFF120E10), canvasEnd = Color(0xFF050405),
        card = Color(0xFF17141A), cardElevated = Color(0xFF242029), border = Color(0xFF3B3440),
    )
    RcSurfaceKind.NEUMORPHIC -> {
        val base = lerp(Color(0xFF242932), accent, 0.04f)
        copy(
            canvasStart = base, canvasEnd = base,
            card = base, cardElevated = lerp(base, Color.White, 0.07f), border = lerp(base, Color.White, 0.14f),
            textMuted = lerp(textMuted, Color.White, 0.12f),
        )
    }
}

data class RcPalette(
    val id: RcThemeId,
    val label: String,
    val canvasStart: Color,
    val canvasEnd: Color,
    val card: Color,
    val cardElevated: Color,
    val border: Color,
    val accent: Color,
    val onAccent: Color,
    val secondaryAccent: Color,
    val textPrimary: Color,
    val textMuted: Color,
    val success: Color,
    val warning: Color,
    val error: Color,
)

val DefaultPulsePalette = RcPalette(
    id = RcThemeId.PULSE,
    label = "Pulse",
    canvasStart = Color(0xFF0C1420),
    canvasEnd = Color(0xFF080F19),
    card = Color(0xFF101927),
    cardElevated = Color(0xFF152234),
    border = Color(0xFF243449),
    accent = Color(0xFF5AE2D1),
    onAccent = Color(0xFF06141B),
    secondaryAccent = Color(0xFF63B3FF),
    textPrimary = Color(0xFFF0F6FF),
    textMuted = Color(0xFF8FA0B8),
    success = Color(0xFF6FE5AB),
    warning = Color(0xFFEFB96B),
    error = Color(0xFFFF7286),
)

val LocalRcPalette = staticCompositionLocalOf { DefaultPulsePalette }
val LocalRcStyle = staticCompositionLocalOf { styleTokensFor(RcUiStyle.GLASSMORPHISM) }

object RcTheme {
    val palette: RcPalette
        @Composable
        @ReadOnlyComposable
        get() = LocalRcPalette.current

    val style: RcStyleTokens
        @Composable
        @ReadOnlyComposable
        get() = LocalRcStyle.current
}
