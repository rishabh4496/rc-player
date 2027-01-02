package com.rcplayer.app.player

import android.content.ContextWrapper
import androidx.media3.common.Format
import androidx.media3.common.Metadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.MimeTypes
import androidx.media3.common.C
import androidx.media3.common.TrackSelectionParameters
import androidx.media3.common.Player
import androidx.media3.common.VideoFrameProcessingException
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DecoderCounters
import androidx.media3.effect.BaseGlShaderProgram
import androidx.media3.extractor.metadata.id3.ChapterFrame
import androidx.media3.extractor.metadata.id3.Id3Frame
import androidx.media3.extractor.metadata.id3.TextInformationFrame
import com.rcplayer.app.core.model.AiModelCatalog
import com.rcplayer.app.core.model.AiModelRuntime
import com.rcplayer.app.core.model.DecoderMode
import com.rcplayer.app.core.model.DeviceHdrCapabilities
import com.rcplayer.app.core.model.HdrFormat
import com.rcplayer.app.core.model.HdrModePreference
import com.rcplayer.app.core.model.RepeatMode
import com.rcplayer.app.player.AudioEffectsController.Companion.clampDelayMs
import com.rcplayer.app.player.AudioEffectsController.Companion.mapFiveBandsToDevice
import com.rcplayer.app.player.ai.EnhanceEffect
import com.rcplayer.app.player.ai.MpvMultiPassGlEffect
import com.rcplayer.app.player.ai.MpvShaderParser
import androidx.media3.datasource.DataSource
import java.net.URI
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

@androidx.annotation.OptIn(UnstableApi::class)
class RcPlaybackEngineStateTest {
    @Test
    fun onlyNcnnModelsPauseWhenPlaybackIsFasterThanNormal() {
        listOf(0.25f, 0.5f, 1f).forEach { assertEquals(false, enhancementPausedForSpeed(it, AiModelRuntime.NCNN)) }
        listOf(1.25f, 2f, 4f).forEach {
            assertEquals(true, enhancementPausedForSpeed(it, AiModelRuntime.NCNN))
            assertEquals(false, enhancementPausedForSpeed(it, AiModelRuntime.GLSL_SHADER))
            assertEquals(false, enhancementPausedForSpeed(it, null))
        }
    }

    @Test fun playbackSpeedCanBeReappliedAfterQueueRetryRestartAndTransition() {
        val requested = clampPlaybackSpeed(3.25f)
        val applied = mutableListOf<Float>()
        repeat(4) { reapplyPlaybackSpeed(requested) { applied += it } }
        assertEquals(listOf(3.25f, 3.25f, 3.25f, 3.25f), applied)
        assertEquals(0.25f, clampPlaybackSpeed(0f), 0f)
        assertEquals(4f, clampPlaybackSpeed(8f), 0f)
    }

    @Test fun chapterMetadataIsSortedAndCarriesId3ChapterTitles() {
        val ending = ChapterFrame("chapter-2", 120_000, 240_000, -1, -1, emptyArray<Id3Frame>())
        val opening = ChapterFrame(
            "chapter-1",
            0,
            120_000,
            -1,
            -1,
            arrayOf<Id3Frame>(TextInformationFrame("TIT2", null, "Opening")),
        )
        val chapters = chapterMarkersFromMetadata(Metadata(ending, opening))
        assertEquals(listOf(0L, 120_000L), chapters.map { it.startMs })
        assertEquals("Opening", chapters.first().title)
        assertEquals("chapter-2", chapters.last().title)
    }

    @Test fun statsHelpersCopyDecoderCountersAndConvertBandwidthToKbps() {
        val counters = DecoderCounters().apply {
            droppedBufferCount = 7
            renderedOutputBufferCount = 143
        }
        assertEquals(7L to 143L, decoderFrameCounts(counters))
        assertEquals(12_345, bandwidthEstimateKbps(12_345_000L))
        assertEquals(0, bandwidthEstimateKbps(-1L))
    }

    @Test fun changingStrengthDoesNotHidePausedNcnnInferenceWarning() {
        val model = AiModelCatalog.models.first { it.runtime == AiModelRuntime.NCNN }
        val files = listOf("model.param", "model.bin")

        assertTrue(shouldRetainAiSlowPause(true, model, model.id, files, files))
        assertFalse(shouldRetainAiSlowPause(true, model, model.id, files, listOf("other.param", "other.bin")))
        assertFalse(shouldRetainAiSlowPause(false, model, model.id, files, files))
    }

    @Test fun onlySmbUsesShareFactory() {
        val smb = DataSource.Factory { error("Unexpected open") }
        val default = DataSource.Factory { error("Unexpected open") }
        val router = RoutingDataSourceFactory(smb, default)
        assertSame(smb, router.factoryForScheme(URI("smb://server/share/movie").scheme))
        assertSame(smb, router.factoryForScheme("SMB"))
        for (uri in listOf("content://media/1", "file:///movie", "https://host/movie", "/movie")) {
            assertSame(default, router.factoryForScheme(URI(uri).scheme))
        }
    }

    @Test fun networkFailureSuggestsReconnecting() {
        val message = formatPlaybackError(PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED, null)
        assertTrue(message.contains("network", true))
        assertTrue(message.contains("retry", true))
    }

    @Test fun missingSourceSuggestsCheckingFile() {
        val message = formatPlaybackError(PlaybackException.ERROR_CODE_IO_FILE_NOT_FOUND, null)
        assertTrue(message.contains("file", true))
        assertTrue(message.contains("check", true))
    }

    @Test fun decoderFailureSuggestsSkipping() {
        val message = formatPlaybackError(PlaybackException.ERROR_CODE_DECODING_FAILED, null)
        assertTrue(message.contains("decode", true))
        assertTrue(message.contains("skip", true))
    }

    @Test fun audioBoostIsClampedToSupportedRange() {
        assertEquals(0, clampAudioBoostDb(-5))
        assertEquals(8, clampAudioBoostDb(8))
        assertEquals(15, clampAudioBoostDb(20))
    }

    @Test fun abLoopOnlySeeksBackWhenPositionReachesValidEnd() {
        assertEquals(null, computeAbLoopSeekTarget(1_500L, 1_000L, 2_000L))
        assertEquals(1_000L, computeAbLoopSeekTarget(2_000L, 1_000L, 2_000L))
        assertEquals(null, computeAbLoopSeekTarget(2_000L, null, 2_000L))
        assertEquals(null, computeAbLoopSeekTarget(2_000L, 2_000L, 2_000L))
    }

    @Test fun externalSubtitleMimeTypeIsInferredFromUriExtension() {
        assertEquals(MimeTypes.APPLICATION_SUBRIP, inferSubtitleMimeType("content://subtitles/movie.srt"))
        assertEquals(MimeTypes.TEXT_VTT, inferSubtitleMimeType("https://host/movie.VTT?download=1"))
        assertEquals(MimeTypes.TEXT_SSA, inferSubtitleMimeType("file:///movie.ass"))
        assertEquals(MimeTypes.TEXT_SSA, inferSubtitleMimeType("file:///movie.ssa"))
        assertEquals(MimeTypes.APPLICATION_PGS, inferSubtitleMimeType("content://subtitles/movie.sup"))
        assertEquals(MimeTypes.TEXT_VTT, inferSubtitleMimeType("content://provider/document/opaque-id", "text/vtt"))
        assertEquals(MimeTypes.TEXT_SSA, inferSubtitleMimeType("content://provider/document/opaque-id", "text/x-ssa"))
        assertEquals(MimeTypes.APPLICATION_PGS, inferSubtitleMimeType("content://provider/document/opaque-id", "application/x-pgs"))
        assertEquals(MimeTypes.APPLICATION_SUBRIP, inferSubtitleMimeType("file:///movie.txt"))
    }

    @Test fun resettingSubtitleSelectionClearsOffStateForTheNextVideo() {
        val disabled = TrackSelectionParameters.DEFAULT.buildUpon()
            .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
            .build()

        val reset = resetSubtitleTrackSelection(disabled)

        assertFalse(C.TRACK_TYPE_TEXT in reset.disabledTrackTypes)
    }

    @Test fun repeatModeMapsToMedia3PlayerModes() {
        assertEquals(Player.REPEAT_MODE_OFF, repeatModeToPlayerMode(RepeatMode.OFF))
        assertEquals(Player.REPEAT_MODE_ONE, repeatModeToPlayerMode(RepeatMode.ONE))
        assertEquals(Player.REPEAT_MODE_ALL, repeatModeToPlayerMode(RepeatMode.ALL))
    }

    @Test fun fiveBandEqualizerLevelsInterpolateAcrossDeviceBandsAndClamp() {
        assertEquals(
            listOf<Short>(0, 400, 800),
            mapFiveBandsToDevice(listOf(0, 200, 400, 600, 800), 3, -1_000, 1_000),
        )
        assertEquals(
            listOf<Short>(1_000, -1_000, 0, 750, -500),
            mapFiveBandsToDevice(listOf(3_000, -1_200, 0, 750, -500), 5, -1_000, 1_000),
        )
        assertEquals(emptyList<Short>(), mapFiveBandsToDevice(listOf(0, 0, 0, 0, 0), 0, -1_000, 1_000))
    }

    @Test fun delaySyncIsClampedToFiveSecondsInEitherDirection() {
        assertEquals(-5_000, clampDelayMs(-8_000))
        assertEquals(0, clampDelayMs(0))
        assertEquals(5_000, clampDelayMs(8_000))
    }

    @Test fun decoderModeFiltersCodecChoicesAndLeavesAutoOrderAlone() {
        data class Codec(val name: String, val hardware: Boolean, val software: Boolean)
        val codecs = listOf(
            Codec("vendor.hw", hardware = true, software = false),
            Codec("c2.android.aac.decoder", hardware = false, software = true),
            Codec("vendor.unknown", hardware = false, software = false),
        )
        val hardwareOnly = listOf(codecs[0])
        val softwareOnly = listOf(codecs[1])

        fun filter(mode: DecoderMode, isAudio: Boolean, ffmpeg: Boolean, failedBefore: Boolean = false) =
            filterDecoderCandidates(
                mode, isAudio, codecs, { it.hardware }, { it.software }, ffmpeg, failedBefore,
            )

        assertEquals(codecs, filter(DecoderMode.AUTO, isAudio = false, ffmpeg = true))
        assertEquals(hardwareOnly, filter(DecoderMode.HARDWARE, isAudio = false, ffmpeg = true))
        // Software mode uses FFmpeg where it can, and Android's software decoder otherwise.
        assertEquals(emptyList<Codec>(), filter(DecoderMode.SOFTWARE_FFMPEG, isAudio = false, ffmpeg = true))
        assertEquals(softwareOnly, filter(DecoderMode.SOFTWARE_FFMPEG, isAudio = false, ffmpeg = false))
        assertEquals(emptyList<Codec>(), filter(DecoderMode.SOFTWARE_FFMPEG, isAudio = true, ffmpeg = true))
        // A track Android's decoder failed on goes to FFmpeg, if FFmpeg has a decoder for it.
        assertEquals(emptyList<Codec>(), filter(DecoderMode.AUTO, false, ffmpeg = true, failedBefore = true))
        assertEquals(codecs, filter(DecoderMode.AUTO, false, ffmpeg = false, failedBefore = true))
        assertEquals(emptyList<Codec>(), filter(DecoderMode.HARDWARE, true, ffmpeg = true, failedBefore = true))
        assertEquals(hardwareOnly, filter(DecoderMode.HARDWARE, false, ffmpeg = true, failedBefore = true))
        // A weak Android software decoder gives way to FFmpeg only when there is no hardware one.
        fun weak(candidates: List<Codec>) = filterDecoderCandidates(
            DecoderMode.AUTO, false, candidates, { it.hardware }, { it.software },
            ffmpegDecodes = true, weakSoftwareDecoder = true,
        )
        assertEquals(codecs, weak(codecs))
        assertEquals(emptyList<Codec>(), weak(softwareOnly))
    }

    @Test fun aiAndRemasterStayInactiveUntilFirstFrameDrawCallbackMatchesCurrentGeneration() {
        val state = VideoEffectGenerationState()
        val resolver = HdrModeResolver()
        val device = DeviceHdrCapabilities()
        val resolvedRemaster = resolver.resolve(device, HdrFormat.SDR, HdrModePreference.HDR_REMASTER)
        val plan = VideoEffectPolicy.resolve(
            videoFormat = HdrFormat.SDR,
            aiModelId = "fsrcnnx_x2_fast",
            vividEnabled = false,
            sharpenEnabled = false,
            upscaleEnabled = false,
            comparisonDivider = 0f,
            hdrRemasterEnabled = true,
        )

        val gen = state.beginRebuild(plan)

        assertFalse(state.firstFrameDrawn)
        assertFalse(state.isAiActive(HdrFormat.SDR, "fsrcnnx_x2_fast"))
        assertFalse(state.isRemasterActive(HdrFormat.SDR, 0.75f))
        val beforeDrawHdr = state.applyToHdrUiState(resolvedRemaster, HdrFormat.SDR, 0.75f)
        assertFalse(beforeDrawHdr.remasterActive)
        assertEquals("SDR VIDEO", beforeDrawHdr.statusBadge)

        assertTrue(state.onFirstFrameDrawn(gen, HdrFormat.SDR))
        assertFalse(state.onFirstFrameDrawn(gen, HdrFormat.SDR))
        assertTrue(state.isAiActive(HdrFormat.SDR, "fsrcnnx_x2_fast"))
        assertTrue(state.isRemasterActive(HdrFormat.SDR, 0.75f))
        val afterDrawHdr = state.applyToHdrUiState(resolvedRemaster, HdrFormat.SDR, 0.75f)
        assertTrue(afterDrawHdr.remasterActive)
        assertEquals("SDR · HDR REMASTER", afterDrawHdr.statusBadge)
    }

    @Test fun confirmedSdrToHlgOutputIsNotOverwrittenBySdrEffectState() {
        val device = DeviceHdrCapabilities(
            displaySupportedFormats = setOf(HdrFormat.HLG),
            decoderSupportedFormats = setOf(HdrFormat.HLG),
        )
        val resolved = HdrModeResolver().resolve(
            device = device,
            trackFormat = HdrFormat.SDR,
            requested = HdrModePreference.HDR_REMASTER,
            apiLevel = 35,
            decodedOutputFormat = HdrFormat.HLG,
        )
        val effective = VideoEffectGenerationState().applyToHdrUiState(
            resolved = resolved,
            videoFormat = HdrFormat.SDR,
            remasterStrength = 0.75f,
        )

        assertEquals(HdrFormat.HLG, effective.activeFormat)
        assertTrue(effective.remasterActive)
        assertTrue(effective.statusBadge.contains("SDR TO HLG OUTPUT"))
    }

    @Test fun staleCallbacksAreIgnoredAndGenerationChangeResetsConfirmation() {
        val state = VideoEffectGenerationState()
        val aiOnly = VideoEffectPlan(aiModelId = "model-a")
        val aiPlusRemaster = VideoEffectPlan(aiModelId = "model-b", attachEnhance = true, remaster = true)

        val gen1 = state.beginRebuild(aiOnly)
        assertTrue(state.onFirstFrameDrawn(gen1, HdrFormat.SDR))
        assertTrue(state.isAiActive(HdrFormat.SDR, "model-a"))

        val gen2 = state.beginRebuild(aiPlusRemaster)
        assertFalse(state.firstFrameDrawn)
        assertFalse(state.isAiActive(HdrFormat.SDR, "model-a"))
        assertFalse(state.isAiActive(HdrFormat.SDR, "model-b"))
        assertFalse(state.isRemasterActive(HdrFormat.SDR, 0.75f))

        // Stale first-frame callback from generation 1 must not activate generation 2.
        assertFalse(state.onFirstFrameDrawn(gen1, HdrFormat.SDR))
        assertFalse(state.firstFrameDrawn)
        assertFalse(state.isAiActive(HdrFormat.SDR, "model-b"))
        assertFalse(state.isRemasterActive(HdrFormat.SDR, 0.75f))

        assertTrue(state.onFirstFrameDrawn(gen2, HdrFormat.SDR))
        assertTrue(state.isAiActive(HdrFormat.SDR, "model-b"))
        assertTrue(state.isRemasterActive(HdrFormat.SDR, 0.75f))
    }

    @Test fun hdrBlockingPreventsFirstFrameActivationAndClearsActiveState() {
        val state = VideoEffectGenerationState()
        val resolver = HdrModeResolver()
        val device = DeviceHdrCapabilities(
            displaySupportedFormats = setOf(HdrFormat.HDR10),
            decoderSupportedFormats = setOf(HdrFormat.HDR10),
        )
        val plan = VideoEffectPlan(aiModelId = "model-a", attachEnhance = true, remaster = true)
        val gen1 = state.beginRebuild(plan)

        assertFalse(state.onFirstFrameDrawn(gen1, HdrFormat.HDR10))
        assertFalse(state.firstFrameDrawn)

        assertTrue(state.onFirstFrameDrawn(gen1, HdrFormat.SDR))
        assertTrue(state.isAiActive(HdrFormat.SDR, "model-a"))
        assertTrue(state.isRemasterActive(HdrFormat.SDR, 0.8f))

        // Switching to HDR immediately blocks AI/remaster reporting and preserves HDR badge.
        assertFalse(state.isAiActive(HdrFormat.HDR10, "model-a"))
        assertFalse(state.isRemasterActive(HdrFormat.HDR10, 0.8f))
        val hdrResolved = resolver.resolve(device, HdrFormat.HDR10, HdrModePreference.HDR_REMASTER)
        val effectiveHdr = state.applyToHdrUiState(hdrResolved, HdrFormat.HDR10, 0.8f)
        assertFalse(effectiveHdr.remasterActive)
        assertEquals(hdrResolved.statusBadge, effectiveHdr.statusBadge)

        // Rebuilding to empty plan for HDR invalidates prior SDR generation.
        val emptyGen = state.beginRebuild(VideoEffectPlan())
        assertFalse(state.onFirstFrameDrawn(gen1, HdrFormat.SDR))
        assertFalse(state.onFirstFrameDrawn(emptyGen, HdrFormat.SDR))
    }

    @Test fun runtimeAndApplyErrorsInvalidateStateAndIgnoreStaleErrors() {
        val state = VideoEffectGenerationState()
        val combinedPlan = VideoEffectPlan(aiModelId = "model-a", attachEnhance = true, remaster = true)

        val gen1 = state.beginRebuild(combinedPlan)
        val gen2 = state.beginRebuild(combinedPlan)
        assertTrue(state.onFirstFrameDrawn(gen2, HdrFormat.SDR))

        // Stale errors from gen1 are ignored and leave gen2 active.
        assertNull(state.onAiRuntimeError(gen1))
        assertNull(state.onEnhanceRuntimeError(gen1))
        assertTrue(state.isAiActive(HdrFormat.SDR, "model-a"))
        assertTrue(state.isRemasterActive(HdrFormat.SDR, 0.75f))

        // Current-generation AI error clears confirmation, advances generation, and keeps appliedPlan for rebuild.
        assertEquals(combinedPlan, state.onAiRuntimeError(gen2))
        assertFalse(state.firstFrameDrawn)
        assertFalse(state.isAiActive(HdrFormat.SDR, "model-a"))
        assertFalse(state.onFirstFrameDrawn(gen2, HdrFormat.SDR))
        assertEquals(combinedPlan, state.appliedPlan)

        // Current-generation Enhance error clears appliedPlan and blocks immediate loop re-attach.
        val remasterOnly = VideoEffectPlan(attachEnhance = true, remaster = true)
        val gen3 = state.beginRebuild(remasterOnly)
        assertTrue(state.onFirstFrameDrawn(gen3, HdrFormat.SDR))
        assertEquals(remasterOnly, state.onEnhanceRuntimeError(gen3))
        assertEquals(VideoEffectPlan(), state.appliedPlan)
        assertFalse(state.firstFrameDrawn)
        assertFalse(state.onFirstFrameDrawn(gen3, HdrFormat.SDR))
        assertTrue(state.isBlockedFailedPlan(remasterOnly))
        assertFalse(state.isBlockedFailedPlan(VideoEffectPlan()))

        state.clearFailedPlan()
        assertFalse(state.isBlockedFailedPlan(remasterOnly))

        // Apply failure blocks the failed plan and rejects callbacks for that generation.
        val gen4 = state.beginRebuild(remasterOnly)
        assertTrue(state.onApplyFailed(gen4, remasterOnly))
        assertFalse(state.onFirstFrameDrawn(gen4, HdrFormat.SDR))
        assertEquals(VideoEffectPlan(), state.appliedPlan)
        assertTrue(state.isBlockedFailedPlan(remasterOnly))
    }

    @Test fun remasterStrengthZeroCanTurnOffAndRecoverOnceFirstFrameWasDrawn() {
        val state = VideoEffectGenerationState()
        val resolver = HdrModeResolver()
        val resolvedRemaster = resolver.resolve(DeviceHdrCapabilities(), HdrFormat.SDR, HdrModePreference.HDR_REMASTER)
        val gen = state.beginRebuild(VideoEffectPlan(attachEnhance = true, remaster = true))
        assertTrue(state.onFirstFrameDrawn(gen, HdrFormat.SDR))

        assertTrue(state.applyToHdrUiState(resolvedRemaster, HdrFormat.SDR, 0.75f).remasterActive)
        val muted = state.applyToHdrUiState(resolvedRemaster, HdrFormat.SDR, 0f)
        assertFalse(muted.remasterActive)
        assertEquals("SDR VIDEO", muted.statusBadge)

        val restored = state.applyToHdrUiState(resolvedRemaster, HdrFormat.SDR, 0.6f)
        assertTrue(restored.remasterActive)
        assertEquals("SDR · HDR REMASTER", restored.statusBadge)
    }

    @Test fun playerErrorResetClearsConfirmationWithoutBlockingMatchingRuntimeError() {
        val state = VideoEffectGenerationState()
        val plan = VideoEffectPlan(aiModelId = "model-a")
        val gen = state.beginRebuild(plan)
        assertTrue(state.onFirstFrameDrawn(gen, HdrFormat.SDR))
        assertTrue(state.isAiActive(HdrFormat.SDR, "model-a"))

        assertTrue(state.resetFirstFrameConfirmation())
        assertFalse(state.isAiActive(HdrFormat.SDR, "model-a"))
        // Generation did not change, so a matching runtime error arriving after onPlayerError still fires.
        assertNotNull(state.onAiRuntimeError(gen))
    }

    @androidx.annotation.OptIn(UnstableApi::class)
    @Test fun buildVideoEffectChainOrdersEffectsAndWiresCallbacks() {
        val spec = AiModelCatalog.models.first()
        val parsed = MpvShaderParser.parse(
            """
            //!HOOK MAIN
            //!BIND MAIN
            //!SAVE MAIN
            vec4 hook() { return MAIN_tex(MAIN_pos); }
            """.trimIndent(),
        )
        var aiErrors = 0
        var enhanceErrors = 0
        var firstFrames = 0

        val emptyChain = buildVideoEffectChain(
            plan = VideoEffectPlan(),
            aiModel = spec,
            parsedAiShader = parsed,
            aiStrengthProvider = { 0.8f },
            sharpnessProvider = { 0f },
            vividProvider = { 0f },
            remasterProvider = { 0f },
            onAiRuntimeError = { aiErrors++ },
            onEnhanceRuntimeError = { enhanceErrors++ },
            onFinalEffectFirstFrameDrawn = { firstFrames++ },
        )
        assertTrue(emptyChain.isEmpty())

        val aiOnlyChain = buildVideoEffectChain(
            plan = VideoEffectPlan(aiModelId = spec.id),
            aiModel = spec,
            parsedAiShader = parsed,
            aiStrengthProvider = { 0.8f },
            sharpnessProvider = { 0f },
            vividProvider = { 0f },
            remasterProvider = { 0f },
            onAiRuntimeError = { aiErrors++ },
            onEnhanceRuntimeError = { enhanceErrors++ },
            onFinalEffectFirstFrameDrawn = { firstFrames++ },
        )
        assertEquals(1, aiOnlyChain.size)
        val aiOnly = aiOnlyChain.single() as MpvMultiPassGlEffect
        assertNotNull(aiOnly.onFirstFrameDrawn)
        aiOnly.onFirstFrameDrawn?.invoke()
        assertEquals(1, firstFrames)

        val enhanceOnlyChain = buildVideoEffectChain(
            plan = VideoEffectPlan(attachEnhance = true, remaster = true),
            aiModel = null,
            parsedAiShader = null,
            aiStrengthProvider = { 0.8f },
            sharpnessProvider = { 0f },
            vividProvider = { 0f },
            remasterProvider = { 0.75f },
            onAiRuntimeError = { aiErrors++ },
            onEnhanceRuntimeError = { enhanceErrors++ },
            onFinalEffectFirstFrameDrawn = { firstFrames++ },
        )
        assertEquals(1, enhanceOnlyChain.size)
        val enhanceOnly = enhanceOnlyChain.single() as EnhanceEffect
        assertNotNull(enhanceOnly.onFirstFrameDrawn)
        enhanceOnly.onFirstFrameDrawn?.invoke()
        assertEquals(2, firstFrames)

        val combinedChain = buildVideoEffectChain(
            plan = VideoEffectPlan(aiModelId = spec.id, attachEnhance = true, remaster = true),
            aiModel = spec,
            parsedAiShader = parsed,
            aiStrengthProvider = { 0.8f },
            sharpnessProvider = { 0f },
            vividProvider = { 0f },
            remasterProvider = { 0.75f },
            onAiRuntimeError = { aiErrors++ },
            onEnhanceRuntimeError = { enhanceErrors++ },
            onFinalEffectFirstFrameDrawn = { firstFrames++ },
        )
        assertEquals(2, combinedChain.size)
        val combinedAi = combinedChain[0] as MpvMultiPassGlEffect
        val combinedEnhance = combinedChain[1] as EnhanceEffect
        assertNull(combinedAi.onFirstFrameDrawn)
        assertNotNull(combinedEnhance.onFirstFrameDrawn)
        combinedEnhance.onFirstFrameDrawn?.invoke()
        assertEquals(3, firstFrames)

        val nativeSpec = AiModelCatalog.models.single { it.id == "realesr_animevideov3_ncnn_x2" }
        val nativeCombined = buildVideoEffectChain(
            plan = VideoEffectPlan(aiModelId = nativeSpec.id, attachEnhance = true, remaster = true),
            aiModel = nativeSpec,
            parsedAiShader = null,
            aiStrengthProvider = { 0.8f },
            sharpnessProvider = { 0f },
            vividProvider = { 0f },
            remasterProvider = { 0.75f },
            onAiRuntimeError = { aiErrors++ },
            onEnhanceRuntimeError = { enhanceErrors++ },
            onFinalEffectFirstFrameDrawn = { firstFrames++ },
            nativeModelFiles = listOf("model.param", "model.bin"),
        )
        assertEquals(2, nativeCombined.size)
        assertNull((nativeCombined[1] as EnhanceEffect).onFirstFrameDrawn)

        val context = ContextWrapper(null)
        val aiProgram = combinedAi.toGlShaderProgram(context, useHdr = false) as BaseGlShaderProgram
        val enhanceProgram = combinedEnhance.toGlShaderProgram(context, useHdr = false) as BaseGlShaderProgram
        try {
            aiProgram.configure(640, 360)
        } catch (_: VideoFrameProcessingException) {
            // Expected in JVM unit tests without an OpenGL ES context.
        }
        try {
            enhanceProgram.configure(640, 360)
        } catch (_: VideoFrameProcessingException) {
            // Expected in JVM unit tests without an OpenGL ES context.
        }
        assertEquals(1, aiErrors)
        assertEquals(1, enhanceErrors)
        assertEquals(3, firstFrames)
    }

    @androidx.annotation.OptIn(UnstableApi::class)
    @Test fun shaderErrorRecoveryReloadsEvenAfterPlayerEnteredIdleState() {
        assertFalse(
            shouldReloadPlaybackForVideoEffects(
                hasQueue = true,
                playbackState = Player.STATE_IDLE,
                forceRecover = false,
            ),
        )
        assertTrue(
            shouldReloadPlaybackForVideoEffects(
                hasQueue = true,
                playbackState = Player.STATE_IDLE,
                forceRecover = true,
            ),
        )
        assertFalse(
            shouldReloadPlaybackForVideoEffects(
                hasQueue = false,
                playbackState = Player.STATE_IDLE,
                forceRecover = true,
            ),
        )
        assertTrue(
            shouldReloadPlaybackForVideoEffects(
                hasQueue = true,
                playbackState = Player.STATE_READY,
                forceRecover = false,
            ),
        )

        val processingError = PlaybackException(
            "shader failed",
            VideoFrameProcessingException("compile failed"),
            PlaybackException.ERROR_CODE_VIDEO_FRAME_PROCESSING_FAILED,
        )
        val wrappedCauseError = PlaybackException(
            "unspecified wrapper",
            RuntimeException(VideoFrameProcessingException("draw failed")),
            PlaybackException.ERROR_CODE_UNSPECIFIED,
        )
        val networkError = PlaybackException(
            "offline",
            null,
            PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED,
        )
        assertTrue(isVideoEffectPlaybackError(processingError))
        assertTrue(isVideoEffectPlaybackError(wrappedCauseError))
        assertFalse(isVideoEffectPlaybackError(networkError))
        assertFalse(isVideoEffectPlaybackError(null))
    }

    @Test fun decodedHdrOutputSurvivesAudioAndSubtitleTrackSwitchesButResetsWhenVideoTrackChanges() {
        val h264_1080p = Format.Builder()
            .setId("v1")
            .setSampleMimeType(MimeTypes.VIDEO_H264)
            .setWidth(1920)
            .setHeight(1080)
            .build()
        val h264_720p = Format.Builder()
            .setId("v2")
            .setSampleMimeType(MimeTypes.VIDEO_H264)
            .setWidth(1280)
            .setHeight(720)
            .build()

        val initial = ActiveVideoTrackIdentity(
            mediaItemIndex = 0,
            mediaId = "movie-1",
            groupIndex = 0,
            trackIndex = 0,
            format = h264_1080p,
        )
        // Switching audio/subtitle tracks keeps the exact same active video track identity.
        assertFalse(
            shouldResetDecodedHdrOutput(
                previousVideoTrack = initial,
                currentVideoTrack = initial.copy(),
                previousVideoFormat = HdrFormat.SDR,
                currentVideoFormat = HdrFormat.SDR,
            ),
        )
        // Switching video rendition, media item, or dropping video resets decoded output.
        assertTrue(
            shouldResetDecodedHdrOutput(
                previousVideoTrack = initial,
                currentVideoTrack = initial.copy(trackIndex = 1, format = h264_720p),
            ),
        )
        assertTrue(
            shouldResetDecodedHdrOutput(
                previousVideoTrack = initial,
                currentVideoTrack = initial.copy(mediaItemIndex = 1, mediaId = "movie-2"),
            ),
        )
        assertTrue(
            shouldResetDecodedHdrOutput(
                previousVideoTrack = initial,
                currentVideoTrack = null,
            ),
        )
        // First onTracksChanged for same SDR format preserves early decoder confirmation.
        assertFalse(
            shouldResetDecodedHdrOutput(
                previousVideoTrack = null,
                currentVideoTrack = initial,
                previousVideoFormat = HdrFormat.SDR,
                currentVideoFormat = HdrFormat.SDR,
            ),
        )
        assertTrue(
            shouldResetDecodedHdrOutput(
                previousVideoTrack = null,
                currentVideoTrack = initial,
                previousVideoFormat = HdrFormat.SDR,
                currentVideoFormat = HdrFormat.HDR10,
            ),
        )
    }

    @Test fun accumulatedSeekStacksRapidTapsAndClampsToDuration() {
        assertEquals(25_000L, computeAccumulatedSeekTarget(15_000L, null, 10_000L, 120_000L))
        assertEquals(35_000L, computeAccumulatedSeekTarget(15_000L, 25_000L, 10_000L, 120_000L))
        assertEquals(120_000L, computeAccumulatedSeekTarget(115_000L, 118_000L, 10_000L, 120_000L))
        assertEquals(0L, computeAccumulatedSeekTarget(4_000L, 3_000L, -10_000L, 120_000L))
    }

    @Test fun mediaMetadataCarriesVideoTitleAndSourceSubtitleForNotifications() {
        val item = com.rcplayer.app.core.model.VideoItem(
            id = "v-1",
            title = "Blade Runner 2049",
            uri = "content://media/external/video/1",
            sourceType = com.rcplayer.app.core.model.MediaSourceType.LOCAL,
            resolutionLabel = "4K",
        )
        val metadata = buildMediaMetadata(item)
        assertEquals("Blade Runner 2049", metadata.title?.toString())
        assertEquals("Blade Runner 2049", metadata.displayTitle?.toString())
        assertEquals("4K · LOCAL", metadata.artist?.toString())
        assertEquals("LOCAL", metadata.subtitle?.toString())
    }

    @Test fun perItemPlaybackStateResetsOnItemChangeOrSeekButSurvivesSameItemReload() {
        assertFalse(
            shouldResetPerItemPlaybackState("v-1", "v-1", Player.MEDIA_ITEM_TRANSITION_REASON_PLAYLIST_CHANGED),
        )
        assertFalse(
            shouldResetPerItemPlaybackState("v-1", "v-1", Player.MEDIA_ITEM_TRANSITION_REASON_REPEAT),
        )
        assertTrue(
            shouldResetPerItemPlaybackState("v-1", "v-2", Player.MEDIA_ITEM_TRANSITION_REASON_PLAYLIST_CHANGED),
        )
        assertTrue(
            shouldResetPerItemPlaybackState("v-1", "v-1", Player.MEDIA_ITEM_TRANSITION_REASON_AUTO),
        )
        assertTrue(
            shouldResetPerItemPlaybackState("v-1", "v-1", Player.MEDIA_ITEM_TRANSITION_REASON_SEEK),
        )
    }

    @Test fun backgroundSubtitleResetClearsOverridesWhileKeepingTextDisabled() {
        val group = androidx.media3.common.TrackGroup(
            "text",
            Format.Builder().setId("s1").setSampleMimeType(MimeTypes.APPLICATION_SUBRIP).build(),
        )
        val withOverride = TrackSelectionParameters.DEFAULT.buildUpon()
            .setOverrideForType(androidx.media3.common.TrackSelectionOverride(group, 0))
            .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false)
            .build()

        val reset = resetSubtitleSelectionWhileBackgrounded(withOverride)

        assertTrue(C.TRACK_TYPE_TEXT in reset.disabledTrackTypes)
        assertTrue(reset.overrides.isEmpty())
    }

    @Test fun subtitleDelayRestartsForExternalOrMediaItemSidecars() {
        assertTrue(shouldRestartPlaybackForSubtitleDelay("content://sub.srt", hasMediaItemSubtitles = false))
        assertTrue(shouldRestartPlaybackForSubtitleDelay(null, hasMediaItemSubtitles = true))
        assertFalse(shouldRestartPlaybackForSubtitleDelay(null, hasMediaItemSubtitles = false))
    }

    @Test fun clampSeekPositionDoesNotClampToZeroWhenDurationIsZeroOrUnset() {
        assertEquals(42_000L, clampSeekPosition(42_000L, 0L))
        assertEquals(42_000L, clampSeekPosition(42_000L, C.TIME_UNSET))
        assertEquals(60_000L, clampSeekPosition(90_000L, 60_000L))
        assertEquals(0L, clampSeekPosition(-5_000L, 60_000L))
    }

    @Test fun exactSeekSettlementHandlesLongGopDriftAndPlaybackAdvance() {
        assertFalse(shouldSettleExactSeek(null, 0L))
        // Snapped back to 0:00 keyframe on a +10s seek -> must settle exact.
        assertTrue(shouldSettleExactSeek(10_000L, 0L, thresholdMs = 1_000L))
        // Landed cleanly near 10s -> no redundant seek.
        assertFalse(shouldSettleExactSeek(10_000L, 10_400L, thresholdMs = 1_000L))
        // Playing at 2x speed for 700ms after landing cleanly at 10s -> expected ~11.4s, no backward jump.
        assertFalse(shouldSettleExactSeek(10_000L, 11_400L, thresholdMs = 1_000L, expectedAdvanceMs = 1_400L))
        // Playing at 2x speed, snapped back to 0s and advanced to 1.4s -> still far from expected 11.4s.
        assertTrue(shouldSettleExactSeek(10_000L, 1_400L, thresholdMs = 1_000L, expectedAdvanceMs = 1_400L))
    }
}
