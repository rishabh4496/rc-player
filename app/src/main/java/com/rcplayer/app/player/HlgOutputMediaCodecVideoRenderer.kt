@file:OptIn(androidx.media3.common.util.UnstableApi::class)

package com.rcplayer.app.player

import android.annotation.SuppressLint
import android.content.Context
import android.media.MediaFormat
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.ColorInfo
import androidx.media3.common.Format
import androidx.media3.common.util.ExperimentalApi
import androidx.media3.effect.SingleInputVideoGraph
import androidx.media3.exoplayer.DecoderReuseEvaluation
import androidx.media3.exoplayer.FormatHolder
import androidx.media3.exoplayer.Renderer
import androidx.media3.exoplayer.video.MediaCodecVideoRenderer
import androidx.media3.exoplayer.video.PlaybackVideoGraphWrapper
import androidx.media3.exoplayer.video.VideoFrameReleaseControl

/** MediaCodec renderer that forwards confirmed decoder-side SDR-to-HLG metadata into Media3. */
internal class HlgOutputMediaCodecVideoRenderer(
    builder: MediaCodecVideoRenderer.Builder,
) : MediaCodecVideoRenderer(builder) {
    override fun onInputFormatChanged(formatHolder: FormatHolder): DecoderReuseEvaluation? {
        formatHolder.format = formatHolder.format?.withMedia3CompatibleSdrColorInfo()
        return super.onInputFormatChanged(formatHolder)
    }

    /** The effect pipeline draws to the screen itself and stays connected to it once it has. */
    private var usesEffects = false
    private var videoOutput: Any? = null
    private var videoOutputResolution: Any? = null

    /** True while this renderer is off and has let go of the screen for the software decoder. */
    private var outputReleased = false

    override fun handleMessage(messageType: Int, message: Any?) {
        when (messageType) {
            MESSAGE_RECONFIGURE_COLOR_TRANSFER -> {
                // The output transfer request is only read when MediaCodec is configured.
                releaseCodec()
                return
            }
            Renderer.MSG_SET_VIDEO_EFFECTS -> usesEffects = true
            Renderer.MSG_SET_VIDEO_OUTPUT -> {
                videoOutput = message
                if (outputReleased) return
            }
            Renderer.MSG_SET_VIDEO_OUTPUT_RESOLUTION -> {
                videoOutputResolution = message
                if (outputReleased) return
            }
        }
        super.handleMessage(messageType, message)
    }

    /**
     * A Surface takes one producer at a time. The effect pipeline keeps its EGL surface after the
     * renderer is disabled, so the software decoder could not draw on the same screen. Clearing the
     * output is what makes Media3 destroy it, and it does so before returning.
     */
    override fun onDisabled() {
        super.onDisabled()
        if (usesEffects && videoOutput != null) {
            super.handleMessage(Renderer.MSG_SET_VIDEO_OUTPUT, null)
            outputReleased = true
        }
    }

    override fun onEnabled(joining: Boolean, mayRenderStartOfStream: Boolean) {
        super.onEnabled(joining, mayRenderStartOfStream)
        if (!outputReleased) return
        outputReleased = false
        val output = videoOutput ?: return
        super.handleMessage(Renderer.MSG_SET_VIDEO_OUTPUT, output)
        videoOutputResolution?.let { super.handleMessage(Renderer.MSG_SET_VIDEO_OUTPUT_RESOLUTION, it) }
    }

    /**
     * Media3's setup, with the effect pipeline built on [FlushSafeVideoFrameProcessor]. This is the
     * only place that processor can be supplied, and Media3 marks the builder as its own, so check
     * this against Media3's version of the method when upgrading.
     */
    @SuppressLint("RestrictedApi")
    @OptIn(ExperimentalApi::class)
    override fun createPlaybackVideoGraphWrapper(
        context: Context,
        videoFrameReleaseControl: VideoFrameReleaseControl,
    ): PlaybackVideoGraphWrapper = PlaybackVideoGraphWrapper.Builder(context, videoFrameReleaseControl)
        .setVideoGraphFactory(SingleInputVideoGraph.Factory(FlushSafeVideoFrameProcessorFactory()))
        .setEnablePlaylistMode(true)
        .experimentalSetLateThresholdToDropInputUs(DEFAULT_LATE_THRESHOLD_TO_DROP_DECODER_INPUT_US)
        .setClock(clock)
        .build()

    override fun onOutputFormatChanged(format: Format, mediaFormat: MediaFormat?) {
        val outputFormat = mediaFormat?.let(format::withConfirmedHlgOutput) ?: format
        super.onOutputFormatChanged(outputFormat.withMedia3CompatibleSdrColorInfo(), mediaFormat)
    }

    companion object {
        const val MESSAGE_RECONFIGURE_COLOR_TRANSFER = 10_401
    }
}

/**
 * Media3 otherwise keeps the extractor's SDR color info after MediaCodec reports an HLG output.
 * Re-label only when the decoder confirms HLG and the input is an SDR track. Unknown output stays
 * unchanged so unsupported or misbehaving codecs keep the safe SDR fallback.
 */
internal fun Format.withConfirmedHlgOutput(output: MediaFormat): Format {
    return withConfirmedHlgTransfer(
        outputTransfer = output.integerOrNull(MediaFormat.KEY_COLOR_TRANSFER),
        outputRange = output.integerOrNull(MediaFormat.KEY_COLOR_RANGE),
    )
}

internal fun Format.withConfirmedHlgTransfer(outputTransfer: Int?, outputRange: Int?): Format {
    val inputTransfer = colorInfo?.colorTransfer
    val sourceIsSdr = sampleMimeType != androidx.media3.common.MimeTypes.VIDEO_DOLBY_VISION &&
        inputTransfer != C.COLOR_TRANSFER_ST2084 &&
        inputTransfer != C.COLOR_TRANSFER_HLG
    if (!sourceIsSdr || outputTransfer != MediaFormat.COLOR_TRANSFER_HLG) {
        return this
    }

    val range = when (outputRange) {
        MediaFormat.COLOR_RANGE_FULL -> C.COLOR_RANGE_FULL
        MediaFormat.COLOR_RANGE_LIMITED -> C.COLOR_RANGE_LIMITED
        else -> colorInfo?.colorRange
            ?.takeIf { it == C.COLOR_RANGE_FULL || it == C.COLOR_RANGE_LIMITED }
            ?: C.COLOR_RANGE_LIMITED
    }
    val hlgColorInfo = ColorInfo.Builder()
        .setColorSpace(C.COLOR_SPACE_BT2020)
        .setColorRange(range)
        .setColorTransfer(C.COLOR_TRANSFER_HLG)
        .build()
    return buildUpon().setColorInfo(hlgColorInfo).build()
}

/** Media3's external effect sampler accepts SDR and linear output transfers, but not sRGB. */
internal fun Format.withMedia3CompatibleSdrColorInfo(): Format {
    val info = colorInfo ?: return this
    if (ColorInfo.isTransferHdr(info) || info.colorTransfer != C.COLOR_TRANSFER_SRGB) return this
    return buildUpon()
        .setColorInfo(info.buildUpon().setColorTransfer(C.COLOR_TRANSFER_SDR).build())
        .build()
}

private fun MediaFormat.integerOrNull(key: String): Int? = runCatching { getInteger(key) }.getOrNull()
