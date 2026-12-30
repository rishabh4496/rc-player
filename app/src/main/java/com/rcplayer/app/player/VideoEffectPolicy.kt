package com.rcplayer.app.player

import com.rcplayer.app.core.model.HdrFormat

/** Effect-list shape. Numeric controls are deliberately excluded because their providers are read per frame. */
data class VideoEffectPlan(
    val aiModelId: String? = null,
    val attachEnhance: Boolean = false,
    val upscale: Boolean = false,
    val remaster: Boolean = false,
) {
    val hasEffects: Boolean
        get() = aiModelId != null || attachEnhance || remaster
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
        hdrRemasterEnabled: Boolean = false,
    ): VideoEffectPlan {
        // Real HDR tracks stay untouched; the remaster only ever processes SDR tracks.
        if (videoFormat != HdrFormat.SDR) return VideoEffectPlan()
        val remaster = hdrRemasterEnabled
        val attachEnhance = vividEnabled || sharpenEnabled || upscaleEnabled || remaster
        return VideoEffectPlan(
            aiModelId = aiModelId,
            attachEnhance = attachEnhance,
            upscale = attachEnhance && upscaleEnabled,
            remaster = remaster,
        )
    }

    fun needsRebuild(previous: VideoEffectPlan, next: VideoEffectPlan): Boolean = previous != next
}
