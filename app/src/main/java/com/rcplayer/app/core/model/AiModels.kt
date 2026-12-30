package com.rcplayer.app.core.model

enum class AiModelPreset(
    val id: String,
    val displayName: String,
    val subtitle: String,
) {
    MOBILE_DETAIL(
        id = "mobile_detail",
        displayName = "Mobile Detail",
        subtitle = "Clarity · balanced",
    ),
    LOW_LIGHT_RESTORE(
        id = "low_light_restore",
        displayName = "Low-light Restore",
        subtitle = "Shadows · gentle",
    ),
    MOTION_SMOOTH(
        id = "motion_smooth",
        displayName = "Motion Smooth",
        subtitle = "Motion · experimental",
    ),
}

data class AiEnhancementUiState(
    val selectedPreset: AiModelPreset = AiModelPreset.MOBILE_DETAIL,
    val strengthPercent: Int = 58,
    val isProcessingActive: Boolean = false,
    val badgeText: String = "NOT ACTIVE",
    val itemBadgeText: String = "UI ONLY",
    val disclaimerText: String = "Prototype UI controls only",
)
