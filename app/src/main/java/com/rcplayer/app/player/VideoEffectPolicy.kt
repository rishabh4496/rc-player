package com.rcplayer.app.player

import com.rcplayer.app.core.model.AiModelRuntime
import com.rcplayer.app.core.model.AiModelSpec
import com.rcplayer.app.core.model.HdrFormat

/** Effect-list shape. Numeric controls are deliberately excluded because their providers are read per frame. */
data class VideoEffectPlan(
    val aiModelId: String? = null,
    val attachEnhance: Boolean = false,
    val upscale: Boolean = false,
    val remaster: Boolean = false,
    val attachComparison: Boolean = false,
) {
    val hasEffects: Boolean
        get() = aiModelId != null || attachEnhance || remaster || attachComparison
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
        comparisonActive: Boolean = false,
    ): VideoEffectPlan {
        // Real HDR tracks stay untouched; the remaster only ever processes SDR tracks.
        if (videoFormat != HdrFormat.SDR) return VideoEffectPlan(attachComparison = comparisonActive)
        val remaster = hdrRemasterEnabled
        val attachEnhance = vividEnabled || sharpenEnabled || upscaleEnabled || remaster
        return VideoEffectPlan(
            aiModelId = aiModelId,
            attachEnhance = attachEnhance,
            upscale = attachEnhance && upscaleEnabled,
            remaster = remaster,
            // Only pay the raw-frame capture + comparison pass cost when Split/Quad comparison is active.
            attachComparison = comparisonActive,
        )
    }

    fun needsRebuild(previous: VideoEffectPlan, next: VideoEffectPlan): Boolean = previous != next

    /**
     * Handing the player any effect list, even an empty one, sends every frame through a GPU pass.
     * Plain playback therefore never hands it one.
     */
    fun needsGraph(graphAttached: Boolean, next: VideoEffectPlan): Boolean = graphAttached || next.hasEffects
}

/** Keep the NCNN pause visible until a different model or a playback retry can resume inference. */
internal fun shouldRetainAiSlowPause(
    slowPauseIsActive: Boolean,
    model: AiModelSpec?,
    requestedModelId: String?,
    modelFiles: List<String>,
    requestedModelFiles: List<String>,
): Boolean = slowPauseIsActive &&
    model?.runtime == AiModelRuntime.NCNN &&
    model.id == requestedModelId &&
    modelFiles == requestedModelFiles
