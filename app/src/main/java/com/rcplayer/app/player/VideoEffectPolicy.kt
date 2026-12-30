package com.rcplayer.app.player

import com.rcplayer.app.core.model.HdrFormat

/** Effect-list shape. Numeric controls are deliberately excluded because their providers are read per frame. */
data class VideoEffectPlan(
    val aiModelId: String? = null,
    val attachEnhance: Boolean = false,
    val upscale: Boolean = false,
) {
    val hasEffects: Boolean
        get() = aiModelId != null || attachEnhance
}

object VideoEffectPolicy {
    fun resolve(
        videoFormat: HdrFormat,
        aiModelId: String?,
        vividEnabled: Boolean,
        sharpenEnabled: Boolean,
        upscaleEnabled: Boolean,
        @Suppress("UNUSED_PARAMETER")
        comparisonDivider: Float,
    ): VideoEffectPlan {
        if (videoFormat != HdrFormat.SDR) return VideoEffectPlan()
        val attachEnhance = vividEnabled || sharpenEnabled || upscaleEnabled
        return VideoEffectPlan(
            aiModelId = aiModelId,
            attachEnhance = attachEnhance,
            upscale = attachEnhance && upscaleEnabled,
        )
    }

    fun needsRebuild(previous: VideoEffectPlan, next: VideoEffectPlan): Boolean = previous != next
}
