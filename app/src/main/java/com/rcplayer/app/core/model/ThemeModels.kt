package com.rcplayer.app.core.model

enum class RcThemeId(val displayName: String) {
    PULSE("Pulse"),
    AURORA("Aurora"),
    EMBER("Ember"),
    OLED_BLACK("OLED"),
    GLACIER("Glacier"),
    MATERIAL_YOU("Dynamic"),
}

enum class RcUiStyle(
    val displayName: String,
    val subtitle: String,
) {
    GLASSMORPHISM("Glassmorphism", "Frosted glass layers & luminous borders"),
    AMOLED_OBSIDIAN("AMOLED Dark", "Pitch-black #000000 & crisp neon hairlines"),
    CYBER_HUD("Cyber HUD", "Sharp telemetry bevels & compact grid"),
    CINEMA_THEATER("Cinema Theater", "Poster-first wide cards & deep vignette"),
    MINIMAL_CLEAN("Minimal Clean", "Quiet matte surfaces & refined spacing"),
    PRISMATIC("Prismatic", "Chromatic edge light & refracted glass"),
    NEBULA_DEPTH("Nebula Depth", "Layered midnight color & spatial glow"),
    TITANIUM_CONSOLE("Titanium", "Brushed metal surfaces & inset controls"),
    ANALOG_REEL("Analog Reel", "Film-frame borders & tactile transport"),
    HOLOGRAM("Hologram", "Floating translucent chrome & split light"),
    THERMAL_WAVE("Thermal Wave", "Warm spectral accents & heat-map surfaces"),
    MONOLITH("Monolith", "Architectural slabs & deliberate contrast"),
    SYNTHWAVE("Synthwave", "Night-grid color & horizon glow"),
}

enum class OrientationPreference(val label: String) {
    AUTO("Auto"),
    PORTRAIT("Portrait"),
    LANDSCAPE("Landscape"),
}

enum class AlwaysMode(val label: String) {
    ALWAYS_ON("Always On"),
    ALWAYS_OFF("Always Off"),
}

enum class GestureSensitivity(val label: String, val sweepDurationMs: Long) {
    LOW("Fine (45s)", 45_000L),
    NORMAL("Balanced (90s)", 90_000L),
    HIGH("Fast (180s)", 180_000L),
}

data class PlayerSettings(
    val themeId: RcThemeId = RcThemeId.OLED_BLACK,
    val uiStyle: RcUiStyle = RcUiStyle.CINEMA_THEATER,
    val orientationPreference: OrientationPreference = OrientationPreference.AUTO,
    val defaultHdrPreference: HdrModePreference = HdrModePreference.AUTO,
    val hdrRemasterStrengthPercent: Int = 75,
    val sdrAlwaysOn: Boolean = true,
    val aiAlwaysOn: Boolean = true,
    val vividEnabled: Boolean = false,
    val sharpenEnabled: Boolean = false,
    val sharpnessPercent: Int = 70,
    val upscaleEnabled: Boolean = false,
    val smbPrefetchEnabled: Boolean = true,
    val scrubPreviewEnabled: Boolean = true,
    val activeAiModelId: String? = null,
    val aiStrengthPercent: Int = 80,
    val subtitleSize: SubtitleSizePreset = SubtitleSizePreset.MEDIUM,
    val backgroundAudioEnabled: Boolean = false,
    val decoderMode: DecoderMode = DecoderMode.AUTO,
    val eqPreset: EqPreset = EqPreset.FLAT,
    val eqBandLevelsMb: List<Int> = EqPreset.FLAT.bandLevelsMb,
    val audioBoostDb: Int = 0,
    val audioDelayMs: Int = 0,
    val subtitleDelayMs: Int = 0,
    val subtitleTextColorArgb: Long = 0xFFFFFFFFL,
    val subtitleBgOpacity: Float = 0.55f,
    val subtitleEdgeOutline: Boolean = true,
    val subtitleVerticalOffsetFraction: Float = 0.08f,
    val homeFolderViewEnabled: Boolean = false,
    val gesturesEnabled: Boolean = true,
    val brightnessGestureEnabled: Boolean = true,
    val volumeGestureEnabled: Boolean = true,
    val volumeBoostGestureEnabled: Boolean = true,
    val seekGestureEnabled: Boolean = true,
    val doubleTapSeekEnabled: Boolean = true,
    val pinchZoomEnabled: Boolean = true,
    val longPressSpeedEnabled: Boolean = true,
    val doubleTapSeekSeconds: Int = 10,
    val longPressSpeed: Float = 2.0f,
    val seekSensitivity: GestureSensitivity = GestureSensitivity.NORMAL,
)
