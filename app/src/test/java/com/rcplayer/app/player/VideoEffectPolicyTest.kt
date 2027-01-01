package com.rcplayer.app.player

import com.rcplayer.app.core.model.HdrFormat
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class VideoEffectPolicyTest {
    @Test fun noRequestsMeansNoEffects() {
        val plan = VideoEffectPolicy.resolve(HdrFormat.SDR, null, false, false, false, 0f)
        assertFalse(plan.hasEffects)
        assertEquals(VideoEffectPlan(), plan)
    }

    @Test fun plainPlaybackNeverAttachesTheEffectGraph() {
        assertFalse(VideoEffectPolicy.needsGraph(graphAttached = false, next = VideoEffectPlan()))
        assertTrue(VideoEffectPolicy.needsGraph(false, VideoEffectPlan(attachEnhance = true)))
        // Once attached it has to be told that the effects are gone.
        assertTrue(VideoEffectPolicy.needsGraph(true, VideoEffectPlan()))
    }

    @Test fun dividerAloneDoesNotAttachAnEffect() {
        val plan = VideoEffectPolicy.resolve(HdrFormat.SDR, null, false, false, false, 0.5f)
        assertFalse(plan.hasEffects)
    }

    @Test fun activeComparisonAttachesCaptureEvenWhenEnhancementIsOff() {
        val plan = VideoEffectPolicy.resolve(
            HdrFormat.SDR, null, false, false, false, comparisonDivider = 0f, comparisonActive = true,
        )
        assertTrue(plan.hasEffects)
        assertTrue(plan.attachComparison)
        assertFalse(plan.attachEnhance)
    }

    @Test fun sdrEnhancementSkipsComparisonOverheadWhenComparisonModeIsOff() {
        val offPlan = VideoEffectPolicy.resolve(
            HdrFormat.SDR, "model", false, false, false, comparisonDivider = 0f, comparisonActive = false,
        )
        assertFalse(offPlan.attachComparison)

        val activePlan = VideoEffectPolicy.resolve(
            HdrFormat.SDR, "model", false, false, false, comparisonDivider = 0.5f, comparisonActive = true,
        )
        assertTrue(activePlan.attachComparison)
    }

    @Test fun hdrInputBlocksEveryEnhancementIncludingRemaster() {
        val plan = VideoEffectPolicy.resolve(
            HdrFormat.HDR10, "model", true, true, true, 0.5f, hdrRemasterEnabled = true,
        )
        assertEquals(VideoEffectPlan(), plan)
        val dolby = VideoEffectPolicy.resolve(
            HdrFormat.DOLBY_VISION, null, false, false, false, 0f, hdrRemasterEnabled = true,
        )
        assertEquals(VideoEffectPlan(), dolby)
    }

    @Test fun sdrRemasterAttachesEnhanceWithoutOtherEffects() {
        val plan = VideoEffectPolicy.resolve(
            HdrFormat.SDR, null, false, false, false, 0f, hdrRemasterEnabled = true,
        )
        assertTrue(plan.hasEffects)
        assertTrue(plan.attachEnhance)
        assertTrue(plan.remaster)
        assertFalse(plan.upscale)
    }

    @Test fun unrelatedSdrEffectsNeverEnableRemasterByThemselves() {
        val plan = VideoEffectPolicy.resolve(
            HdrFormat.SDR, null, vividEnabled = true, sharpenEnabled = false,
            upscaleEnabled = false, comparisonDivider = 0f, hdrRemasterEnabled = false,
        )
        assertTrue(plan.attachEnhance)
        assertFalse(plan.remaster)
    }

    @Test fun liveStrengthAndDividerChangesDoNotChangePipelineShape() {
        val first = VideoEffectPolicy.resolve(HdrFormat.SDR, "model", true, true, false, 0.2f)
        val second = VideoEffectPolicy.resolve(HdrFormat.SDR, "model", true, true, false, 0.8f)
        assertFalse(VideoEffectPolicy.needsRebuild(first, second))
    }

    @Test fun effectSetAndUpscaleChangesRequireRebuild() {
        val empty = VideoEffectPlan()
        val vivid = VideoEffectPolicy.resolve(HdrFormat.SDR, null, true, false, false, 0f)
        val upscale = VideoEffectPolicy.resolve(HdrFormat.SDR, null, true, false, true, 0f)
        val remaster = VideoEffectPolicy.resolve(
            HdrFormat.SDR, null, false, false, false, 0f, hdrRemasterEnabled = true,
        )
        assertTrue(VideoEffectPolicy.needsRebuild(empty, vivid))
        assertTrue(VideoEffectPolicy.needsRebuild(vivid, upscale))
        assertTrue(VideoEffectPolicy.needsRebuild(empty, remaster))
    }
}
