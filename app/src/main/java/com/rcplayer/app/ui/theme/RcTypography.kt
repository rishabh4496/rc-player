package com.rcplayer.app.ui.theme

import androidx.compose.material3.Typography
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.DeviceFontFamilyName
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.rcplayer.app.core.contracts.RcFontKind
import com.rcplayer.app.core.contracts.RcHeaderStyle
import com.rcplayer.app.core.contracts.RcStyleTokens

/**
 * True-Black OLED Cinema typography scale.
 * Every text slot enforces an 11.sp minimum floor so badges and metadata stay crisp on high-DPI OLED panels.
 */
val RcMaterialTypography: Typography = Typography(
    displaySmall = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Bold,
        fontSize = 32.sp,
        lineHeight = 38.sp,
        letterSpacing = (-0.5).sp,
    ),
    headlineLarge = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Bold,
        fontSize = 28.sp,
        lineHeight = 34.sp,
        letterSpacing = (-0.4).sp,
    ),
    headlineMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Bold,
        fontSize = 26.sp,
        lineHeight = 32.sp,
        letterSpacing = (-0.35).sp,
    ),
    headlineSmall = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Bold,
        fontSize = 24.sp,
        lineHeight = 30.sp,
        letterSpacing = (-0.3).sp,
    ),
    titleLarge = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 20.sp,
        lineHeight = 26.sp,
        letterSpacing = (-0.2).sp,
    ),
    titleMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 16.sp,
        lineHeight = 22.sp,
        letterSpacing = 0.sp,
    ),
    titleSmall = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 14.sp,
        lineHeight = 20.sp,
        letterSpacing = 0.1.sp,
    ),
    bodyLarge = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Normal,
        fontSize = 16.sp,
        lineHeight = 24.sp,
        letterSpacing = 0.sp,
    ),
    bodyMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Normal,
        fontSize = 14.sp,
        lineHeight = 20.sp,
        letterSpacing = 0.1.sp,
    ),
    bodySmall = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Normal,
        fontSize = 12.sp,
        lineHeight = 16.sp,
        letterSpacing = 0.15.sp,
    ),
    labelLarge = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 14.sp,
        lineHeight = 20.sp,
        letterSpacing = 0.1.sp,
    ),
    labelMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 12.sp,
        lineHeight = 16.sp,
        letterSpacing = 0.2.sp,
    ),
    labelSmall = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 11.sp,
        lineHeight = 15.sp,
        letterSpacing = 0.3.sp,
    ),
)

/** The same scale re-voiced per style: font family, title weight and tracking. */
fun rcTypography(style: RcStyleTokens): Typography {
    val family = rcFontFamily(style.font)
    val titleWeight = when (style.header) {
        RcHeaderStyle.SOFT_LARGE -> FontWeight.Medium
        RcHeaderStyle.LARGE_TITLE, RcHeaderStyle.MARQUEE -> FontWeight.ExtraBold
        RcHeaderStyle.COMPACT, RcHeaderStyle.RAISED, RcHeaderStyle.STANDARD -> FontWeight.SemiBold
        else -> FontWeight.Bold
    }
    // Monospace runs wide, so it is set a step smaller to keep titles on one line.
    val scale = when (style.font) {
        RcFontKind.MONO -> 0.9f
        RcFontKind.CONDENSED -> 1.06f
        else -> 1f
    }
    fun TextStyle.voiced(title: Boolean): TextStyle = copy(
        fontFamily = family,
        fontWeight = if (title) titleWeight else fontWeight,
        fontSize = (fontSize * scale).let { if (it.value < 11f) 11.sp else it },
        letterSpacing = when (style.font) {
            RcFontKind.MONO -> 0.sp
            RcFontKind.CONDENSED -> if (title) 0.6.sp else 0.2.sp
            else -> letterSpacing
        },
    )
    val base = RcMaterialTypography
    return Typography(
        displayLarge = base.displayLarge.voiced(true),
        displayMedium = base.displayMedium.voiced(true),
        displaySmall = base.displaySmall.voiced(true),
        headlineLarge = base.headlineLarge.voiced(true),
        headlineMedium = base.headlineMedium.voiced(true),
        headlineSmall = base.headlineSmall.voiced(true),
        titleLarge = base.titleLarge.voiced(true),
        titleMedium = base.titleMedium.voiced(true),
        titleSmall = base.titleSmall.voiced(false),
        bodyLarge = base.bodyLarge.voiced(false),
        bodyMedium = base.bodyMedium.voiced(false),
        bodySmall = base.bodySmall.voiced(false),
        labelLarge = base.labelLarge.voiced(false),
        labelMedium = base.labelMedium.voiced(false),
        labelSmall = base.labelSmall.voiced(false),
    )
}

private val CondensedFamily = deviceFamily("sans-serif-condensed")
private val MediumFamily = deviceFamily("sans-serif-medium")

private fun deviceFamily(name: String) = FontFamily(
    listOf(FontWeight.Normal, FontWeight.Medium, FontWeight.SemiBold, FontWeight.Bold, FontWeight.ExtraBold)
        .map { Font(DeviceFontFamilyName(name), weight = it) },
)

fun rcFontFamily(kind: RcFontKind): FontFamily = when (kind) {
    RcFontKind.SANS -> FontFamily.SansSerif
    RcFontKind.SANS_MEDIUM -> MediumFamily
    RcFontKind.CONDENSED -> CondensedFamily
    RcFontKind.MONO -> FontFamily.Monospace
}

/** Tabular-numeral text style for timers, durations, bitrates, IPs, and slider readouts. */
val RcNumericStyle: TextStyle = TextStyle(
    fontFamily = FontFamily.SansSerif,
    fontWeight = FontWeight.Medium,
    fontSize = 12.sp,
    lineHeight = 16.sp,
    letterSpacing = 0.2.sp,
    fontFeatureSettings = "tnum",
)

/** Applies OpenType tabular numerals (`tnum`) so live counters never jitter horizontally. */
fun TextStyle.tabular(): TextStyle = copy(fontFeatureSettings = "tnum")

/** Consistent 4.dp-grid spacing scale across cinema surfaces and chrome. */
object RcSpacing {
    val xxs: Dp = 4.dp
    val xs: Dp = 8.dp
    val sm: Dp = 12.dp
    val md: Dp = 16.dp
    val lg: Dp = 20.dp
    val xl: Dp = 24.dp
}

/** Semantic elevation tokens calibrated for OLED true-black surfaces. */
object RcElevation {
    val none: Dp = 0.dp
    val card: Dp = 0.dp
    val chrome: Dp = 4.dp
    val sheet: Dp = 8.dp
    val overlay: Dp = 12.dp
    val dialog: Dp = 16.dp
}
