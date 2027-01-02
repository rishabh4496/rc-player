@file:OptIn(androidx.media3.common.util.UnstableApi::class)

package com.rcplayer.app.player

import android.content.Context
import android.os.Handler
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.Consumer
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.Renderer
import androidx.media3.exoplayer.mediacodec.MediaCodecAdapter
import androidx.media3.exoplayer.mediacodec.MediaCodecSelector
import androidx.media3.exoplayer.audio.AudioRendererEventListener
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink
import androidx.media3.exoplayer.audio.ForwardingAudioSink
import androidx.media3.exoplayer.video.MediaCodecVideoRenderer
import androidx.media3.exoplayer.video.VideoRendererEventListener
import androidx.media3.extractor.text.CuesWithTiming
import androidx.media3.extractor.text.DefaultSubtitleParserFactory
import androidx.media3.extractor.text.SubtitleParser
import com.rcplayer.app.player.ffmpeg.FfmpegAudioRenderer
import com.rcplayer.app.player.ffmpeg.FfmpegVideoRenderer
import java.nio.ByteBuffer
import java.nio.charset.Charset
import java.nio.charset.CodingErrorAction
import java.nio.charset.StandardCharsets
import kotlin.math.abs
import org.mozilla.universalchardet.UniversalDetector

/** Shifts a media timestamp while leaving Media3's unset/end sentinels intact. */
internal fun shiftMediaTimeUs(timeUs: Long, offsetMs: Int): Long {
    if (timeUs == C.TIME_UNSET || timeUs == C.TIME_END_OF_SOURCE || timeUs == Long.MIN_VALUE) return timeUs
    val offsetUs = offsetMs.toLong() * 1_000L
    return when {
        offsetUs > 0L && timeUs > Long.MAX_VALUE - offsetUs -> Long.MAX_VALUE
        offsetUs < 0L && timeUs < Long.MIN_VALUE - offsetUs -> Long.MIN_VALUE
        else -> timeUs + offsetUs
    }
}

internal fun shiftAudioClockPositionUs(positionUs: Long, delayMs: Int): Long {
    if (positionUs == AudioSink.CURRENT_POSITION_NOT_SET || positionUs == C.TIME_UNSET) return positionUs
    return shiftMediaTimeUs(positionUs, delayMs).coerceAtLeast(0L)
}

internal fun shiftSubtitleParserOptions(
    options: SubtitleParser.OutputOptions,
    delayMs: Int,
): SubtitleParser.OutputOptions {
    if (options.startTimeUs == C.TIME_UNSET && !options.outputAllCues) {
        return SubtitleParser.OutputOptions.allCues()
    }

    // A cue's shifted start is after the playback position iff its original start is
    // after (playback position - delay). Ask the parser for that wider/narrower window.
    val sourceThresholdUs = shiftMediaTimeUs(options.startTimeUs, -delayMs)
    return if (options.outputAllCues) {
        SubtitleParser.OutputOptions.cuesAfterThenRemainingCuesBefore(sourceThresholdUs)
    } else {
        SubtitleParser.OutputOptions.onlyCuesAfter(sourceThresholdUs)
    }
}

internal fun shiftSubtitleCueTiming(cues: CuesWithTiming, delayMs: Int): CuesWithTiming =
    CuesWithTiming(cues.cues, shiftMediaTimeUs(cues.startTimeUs, delayMs), cues.durationUs)

@OptIn(UnstableApi::class)
internal open class AudioDelayRenderersFactory(
    context: Context,
    private val delayMsProvider: () -> Int,
    private val softwareVideoAllowed: () -> Boolean = { true },
    private val softwareAudioAllowed: () -> Boolean = { true },
) : DefaultRenderersFactory(context) {
    @Volatile
    internal var hlgOutputRenderer: HlgOutputMediaCodecVideoRenderer? = null
        private set

    override fun buildVideoRenderers(
        context: Context,
        extensionRendererMode: Int,
        mediaCodecSelector: MediaCodecSelector,
        enableDecoderFallback: Boolean,
        eventHandler: Handler,
        eventListener: VideoRendererEventListener,
        allowedVideoJoiningTimeMs: Long,
        out: ArrayList<Renderer>,
    ) {
        val firstRendererIndex = out.size
        super.buildVideoRenderers(
            context,
            extensionRendererMode,
            mediaCodecSelector,
            enableDecoderFallback,
            eventHandler,
            eventListener,
            allowedVideoJoiningTimeMs,
            out,
        )

        // Last, so it only gets what the hardware decoders cannot play.
        out.add(
            FfmpegVideoRenderer(
                allowedVideoJoiningTimeMs,
                eventHandler,
                eventListener,
                MAX_DROPPED_VIDEO_FRAME_COUNT_TO_NOTIFY,
                softwareVideoAllowed,
            ),
        )

        // Preserve Media3's extension-renderer order and replace only its core MediaCodec renderer.
        val coreRendererIndex = (firstRendererIndex until out.size)
            .firstOrNull { out[it].javaClass == MediaCodecVideoRenderer::class.java }
            ?: return
        val builder = MediaCodecVideoRenderer.Builder(context)
            .setCodecAdapterFactory(getCodecAdapterFactory())
            .setMediaCodecSelector(mediaCodecSelector)
            .setAllowedJoiningTimeMs(allowedVideoJoiningTimeMs)
            .setEnableDecoderFallback(enableDecoderFallback)
            .setEventHandler(eventHandler)
            .setEventListener(eventListener)
            .setMaxDroppedFramesToNotify(MAX_DROPPED_VIDEO_FRAME_COUNT_TO_NOTIFY)
        HlgOutputMediaCodecVideoRenderer(builder).also { renderer ->
            hlgOutputRenderer = renderer
            out[coreRendererIndex] = renderer
        }
    }

    override fun buildAudioRenderers(
        context: Context,
        extensionRendererMode: Int,
        mediaCodecSelector: MediaCodecSelector,
        enableDecoderFallback: Boolean,
        audioSink: AudioSink,
        eventHandler: Handler,
        eventListener: AudioRendererEventListener,
        out: ArrayList<Renderer>,
    ) {
        super.buildAudioRenderers(
            context,
            extensionRendererMode,
            mediaCodecSelector,
            enableDecoderFallback,
            audioSink,
            eventHandler,
            eventListener,
            out,
        )
        out.add(FfmpegAudioRenderer(eventHandler, eventListener, audioSink, softwareAudioAllowed))
    }

    override fun buildAudioSink(
        context: Context,
        enableFloatOutput: Boolean,
        enableAudioTrackPlaybackParams: Boolean,
    ): AudioSink {
        val delay = AudioDelayProcessor(delayMsProvider)
        val sink = DefaultAudioSink.Builder(context)
            .setEnableFloatOutput(enableFloatOutput)
            .setEnableAudioOutputPlaybackParameters(enableAudioTrackPlaybackParams)
            .setAudioProcessors(arrayOf(delay))
            .build()
        return AudioDelaySink(sink, delay, delayMsProvider)
    }
}

/**
 * Delays the sound itself: after each seek it puts silence in front (positive delay) or drops the
 * first samples (negative delay). The player's clock stays the media time, so the timeline, relative
 * seeks and saved positions are not moved by the delay.
 */
@OptIn(UnstableApi::class)
internal class AudioDelayProcessor(private val delayMsProvider: () -> Int) : BaseAudioProcessor() {
    private var restartPending = true
    private var appliedFormat = AudioProcessor.AudioFormat.NOT_SET
    private var silenceBytes = 0
    private var skipBytes = 0

    /** The next samples start a new stretch of playback, so the delay has to be put in again. */
    fun restart() {
        restartPending = true
    }

    override fun onConfigure(inputAudioFormat: AudioProcessor.AudioFormat): AudioProcessor.AudioFormat =
        if (inputAudioFormat.encoding == C.ENCODING_PCM_16BIT || inputAudioFormat.encoding == C.ENCODING_PCM_FLOAT) {
            inputAudioFormat
        } else {
            AudioProcessor.AudioFormat.NOT_SET
        }

    override fun queueInput(inputBuffer: ByteBuffer) {
        if (!inputBuffer.hasRemaining()) return
        // A new format means a new audio output, which starts counting from the next samples.
        if (restartPending || appliedFormat != inputAudioFormat) {
            restartPending = false
            appliedFormat = inputAudioFormat
            val delayMs = delayMsProvider()
            val bytes = (abs(delayMs.toLong()) * inputAudioFormat.sampleRate / 1_000L * inputAudioFormat.bytesPerFrame)
                .toInt()
            silenceBytes = if (delayMs > 0) bytes else 0
            skipBytes = if (delayMs < 0) bytes else 0
        }
        val skipped = minOf(skipBytes, inputBuffer.remaining())
        skipBytes -= skipped
        inputBuffer.position(inputBuffer.position() + skipped)
        val size = silenceBytes + inputBuffer.remaining()
        if (size == 0) return
        val output = replaceOutputBuffer(size)
        if (silenceBytes > 0) {
            // The buffer is reused, so the silence has to be written, not assumed.
            output.put(ByteArray(silenceBytes))
            silenceBytes = 0
        }
        output.put(inputBuffer)
        output.flip()
    }
}

@OptIn(UnstableApi::class)
internal class AudioDelaySink(
    sink: AudioSink,
    private val delayProcessor: AudioDelayProcessor,
    private val delayMsProvider: () -> Int,
) : ForwardingAudioSink(sink) {
    // Compressed audio sent straight to the output never passes the processors.
    private var passthrough = false

    override fun configure(audioSinkConfig: AudioSink.AudioSinkConfig) {
        super.configure(audioSinkConfig)
        passthrough = audioSinkConfig.format.sampleMimeType != MimeTypes.AUDIO_RAW
    }

    override fun flush() {
        delayProcessor.restart()
        super.flush()
    }

    override fun reset() {
        delayProcessor.restart()
        super.reset()
    }

    override fun getCurrentPositionUs(sourceEnded: Boolean): Long {
        val positionUs = super.getCurrentPositionUs(sourceEnded)
        // Without samples to move, shifting the clock is the only way to apply the delay.
        return if (passthrough) shiftAudioClockPositionUs(positionUs, delayMsProvider()) else positionUs
    }
}

@OptIn(UnstableApi::class)
internal class DelayAwareSubtitleParserFactory(
    private val delayMsProvider: () -> Int,
) : SubtitleParser.Factory {
    private val delegateFactory = DefaultSubtitleParserFactory()

    override fun supportsFormat(format: Format): Boolean = delegateFactory.supportsFormat(format)

    override fun getCueReplacementBehavior(format: Format): Int =
        delegateFactory.getCueReplacementBehavior(format)

    override fun create(format: Format): SubtitleParser {
        val delegate = delegateFactory.create(format)
        val textFormat = format.sampleMimeType in setOf(
            MimeTypes.APPLICATION_SUBRIP,
            MimeTypes.TEXT_VTT,
            MimeTypes.TEXT_SSA,
        )
        return object : SubtitleParser {
            override fun parse(
                data: ByteArray,
                offset: Int,
                length: Int,
                outputOptions: SubtitleParser.OutputOptions,
                output: Consumer<CuesWithTiming>,
            ) {
                val delayMs = delayMsProvider().coerceIn(-5_000, 5_000)
                val sample = if (textFormat) {
                    normalizeSubtitleTextSample(data, offset, length, ::detectSubtitleCharset)
                } else {
                    data.copyOfRange(offset, offset + length)
                }
                delegate.parse(sample, 0, sample.size, shiftSubtitleParserOptions(outputOptions, delayMs)) { cues ->
                    output.accept(shiftSubtitleCueTiming(cues, delayMs))
                }
            }

            override fun reset() = delegate.reset()

            override fun getCueReplacementBehavior(): Int = delegate.getCueReplacementBehavior()
        }
    }
}

/** Converts legacy-encoded text samples to UTF-8 before Media3's UTF-8/UTF-16 parsers see them. */
internal fun normalizeSubtitleTextSample(
    data: ByteArray,
    offset: Int,
    length: Int,
    detectCharset: (ByteArray) -> String?,
): ByteArray {
    val sample = data.copyOfRange(offset, offset + length)
    if (hasUnicodeBom(sample) || sample.isValidUtf8()) return sample
    val charset = detectCharset(sample)?.let { name -> runCatching { Charset.forName(name) }.getOrNull() }
        ?: return sample
    if (charset == StandardCharsets.UTF_8) return sample
    return runCatching { String(sample, charset).toByteArray(StandardCharsets.UTF_8) }.getOrDefault(sample)
}

private fun hasUnicodeBom(bytes: ByteArray): Boolean =
    (bytes.size >= 3 && bytes[0] == 0xEF.toByte() && bytes[1] == 0xBB.toByte() && bytes[2] == 0xBF.toByte()) ||
        (bytes.size >= 2 && bytes[0] == 0xFE.toByte() && bytes[1] == 0xFF.toByte()) ||
        (bytes.size >= 2 && bytes[0] == 0xFF.toByte() && bytes[1] == 0xFE.toByte())

private fun ByteArray.isValidUtf8(): Boolean = runCatching {
    StandardCharsets.UTF_8.newDecoder()
        .onMalformedInput(CodingErrorAction.REPORT)
        .onUnmappableCharacter(CodingErrorAction.REPORT)
        .decode(ByteBuffer.wrap(this))
}.isSuccess

internal fun detectSubtitleCharset(data: ByteArray): String? = runCatching {
    UniversalDetector().apply {
        handleData(data, 0, data.size)
        dataEnd()
    }.detectedCharset
}.getOrNull()
