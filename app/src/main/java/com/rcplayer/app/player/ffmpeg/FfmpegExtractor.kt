package com.rcplayer.app.player.ffmpeg

import android.net.Uri
import androidx.annotation.Keep
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.ColorInfo
import androidx.media3.common.DataReader
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.common.ParserException
import androidx.media3.common.util.CodecSpecificDataUtil
import androidx.media3.common.util.ParsableByteArray
import androidx.media3.common.util.UnstableApi
import androidx.media3.container.OpusUtil
import androidx.media3.exoplayer.source.ProgressiveMediaExtractor
import androidx.media3.extractor.AvcConfig
import androidx.media3.extractor.Extractor
import androidx.media3.extractor.ExtractorOutput
import androidx.media3.extractor.HevcConfig
import androidx.media3.extractor.PositionHolder
import androidx.media3.extractor.SeekMap
import androidx.media3.extractor.SeekPoint
import androidx.media3.extractor.TrackOutput
import androidx.media3.extractor.text.SubtitleParser
import androidx.media3.extractor.text.SubtitleTranscodingExtractorOutput
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InterruptedIOException
import java.util.Locale

/**
 * Reads a container with FFmpeg and feeds Media3's renderers, for files Media3's own readers cannot
 * open (ASF/WMV, RealMedia) or cannot see the codec of. Adapted from NextLib (GPL-3.0).
 */
@Keep
@OptIn(UnstableApi::class)
internal class FfmpegExtractor(
    private val source: ReopeningDataSource,
    private val subtitleParsers: SubtitleParser.Factory,
) : ProgressiveMediaExtractor {
    private lateinit var reader: DataReader
    private lateinit var output: ExtractorOutput
    private val tracks = mutableMapOf<Int, TrackOutput>()
    private val formats = mutableMapOf<Int, Format>()
    private val nalLengths = mutableMapOf<Int, Int>()
    private var handle = 0L
    private var readStarted = false
    private var pendingSeekUs: Long? = null

    /** Where FFmpeg believes the input stands; a reopened source has to be moved back there. */
    private var position = 0L

    override fun init(
        dataReader: DataReader,
        uri: Uri,
        responseHeaders: Map<String, List<String>>,
        position: Long,
        length: Long,
        output: ExtractorOutput,
    ) {
        reader = dataReader
        this.output = SubtitleTranscodingExtractorOutput(output, subtitleParsers)
        if (handle != 0L) {
            source.seek(this.position)
            return
        }
        if (!FfmpegLibrary.isAvailable()) throw IOException("FFmpeg is not available")
        handle = try {
            nativeOpen()
        } catch (error: IOException) {
            throw ParserException.createForMalformedContainer("FFmpeg could not read this file", error)
        }
        if (handle == 0L) throw ParserException.createForMalformedContainer("FFmpeg could not open this file", null)
        this.position = source.position
    }

    override fun read(positionHolder: PositionHolder): Int {
        readStarted = true
        // A failed native read leaves the parser half way through, so a retry must not continue it.
        return try {
            pendingSeekUs?.let { nativeSeek(handle, it) }
            pendingSeekUs = null
            val more = nativeRead(handle)
            position = source.position
            if (more) Extractor.RESULT_CONTINUE else Extractor.RESULT_END_OF_INPUT
        } catch (error: IOException) {
            throw ParserException.createForMalformedContainer("FFmpeg could not read this file", error)
        }
    }

    override fun seek(position: Long, seekTimeUs: Long) {
        pendingSeekUs = if (readStarted || seekTimeUs != 0L) seekTimeUs else null
    }

    override fun getCurrentInputPosition(): Long = source.position
    override fun getUnderlyingImplementationName(): String = "FFmpeg"
    override fun disableSeekingOnMp3Streams() = Unit

    override fun release() {
        if (handle != 0L) nativeRelease(handle)
        handle = 0L
        tracks.clear()
        formats.clear()
        nalLengths.clear()
        readStarted = false
        pendingSeekUs = null
    }

    private fun readInput(bytes: ByteArray, size: Int): Int {
        if (Thread.currentThread().isInterrupted) throw InterruptedIOException()
        return reader.read(bytes, 0, size)
    }

    private fun seekInput(position: Long): Long {
        if (Thread.currentThread().isInterrupted) throw InterruptedIOException()
        return if (position == -1L) source.length else source.seek(position)
    }

    private fun onTrack(
        index: Int,
        type: Int,
        codec: String,
        decoder: String?,
        params: IntArray,
        extra: ByteArray,
        language: String?,
        selectionFlags: Int,
    ) {
        val values = CodecParams.of(params)
        val known = FfmpegCodecs.mimeType(codec, extra.isNotEmpty())
        val mimeType = known ?: if (type == TYPE_VIDEO) VIDEO_FFMPEG else AUDIO_FFMPEG
        val format = Format.Builder()
            .setId(index.toString())
            .setSampleMimeType(mimeType)
            .setLanguage(language)
            .setSelectionFlags(selectionFlags)
        var data = if (extra.isEmpty()) emptyList() else listOf(extra)
        if (known == null) {
            format.setCodecs(decoder)
            data = listOf(extra, values.toBytes())
        } else {
            when (mimeType) {
                MimeTypes.VIDEO_H264 -> if (extra.firstOrNull() == 1.toByte()) {
                    val config = AvcConfig.parse(ParsableByteArray(extra))
                    data = config.initializationData
                    nalLengths[index] = config.nalUnitLengthFieldLength
                    format.setCodecs(config.codecs).setPixelWidthHeightRatio(config.pixelWidthHeightRatio)
                } else if (extra.isNotEmpty()) {
                    data = CodecSpecificDataUtil.splitNalUnits(extra)?.toList() ?: listOf(extra)
                }
                MimeTypes.VIDEO_H265 -> if (extra.firstOrNull() == 1.toByte()) {
                    val config = HevcConfig.parse(ParsableByteArray(extra))
                    data = config.initializationData
                    nalLengths[index] = config.nalUnitLengthFieldLength
                    format.setCodecs(config.codecs)
                }
                MimeTypes.AUDIO_OPUS -> if (extra.size >= 19) data = OpusUtil.buildInitializationData(extra)
                MimeTypes.AUDIO_VORBIS -> data = vorbisInitialization(extra)
                MimeTypes.AUDIO_FLAC -> if (extra.size == 34) {
                    data = listOf(byteArrayOf(102, 76, 97, 67, -128, 0, 0, 34) + extra)
                }
                MimeTypes.AUDIO_ALAC -> if (extra.size >= 36) data = listOf(extra.copyOfRange(extra.size - 24, extra.size))
                MimeTypes.TEXT_SSA -> data = listOf(byteArrayOf(), extra)
                MimeTypes.AUDIO_RAW -> {
                    data = emptyList()
                    format.setPcmEncoding(FfmpegCodecs.pcmEncoding(codec))
                }
                // These carry their setup in the stream. A container's header bytes handed to
                // Android's decoder as codec setup make it fail (MP3 in AVI).
                MimeTypes.AUDIO_MPEG, MimeTypes.AUDIO_MPEG_L1, MimeTypes.AUDIO_MPEG_L2, MimeTypes.AUDIO_AC3,
                MimeTypes.AUDIO_E_AC3, MimeTypes.AUDIO_DTS, MimeTypes.AUDIO_TRUEHD, MimeTypes.AUDIO_ALAW,
                MimeTypes.AUDIO_MLAW, MimeTypes.AUDIO_AMR_NB, MimeTypes.AUDIO_AMR_WB,
                -> data = emptyList()
            }
        }
        when (type) {
            TYPE_VIDEO -> format.setWidth(values.width).setHeight(values.height)
            TYPE_AUDIO -> format.setChannelCount(values.channels).setSampleRate(values.sampleRate)
        }
        val built = format.setInitializationData(data).build()
        formats[index] = built
        val trackType = when (type) {
            TYPE_VIDEO -> C.TRACK_TYPE_VIDEO
            TYPE_AUDIO -> C.TRACK_TYPE_AUDIO
            else -> C.TRACK_TYPE_TEXT
        }
        tracks[index] = output.track(index, trackType).also { it.format(built) }
    }

    private fun onVideoInfo(
        index: Int,
        rotation: Int,
        pixelRatio: Float,
        frameRate: Float,
        primaries: Int,
        range: Int,
        transfer: Int,
    ) {
        val format = checkNotNull(formats[index]).buildUpon().setRotationDegrees(rotation)
        if (pixelRatio > 0) format.setPixelWidthHeightRatio(pixelRatio)
        if (frameRate > 0) format.setFrameRate(frameRate)
        format.setColorInfo(
            ColorInfo.Builder()
                .setColorSpace(ColorInfo.isoColorPrimariesToColorSpace(primaries))
                .setColorRange(
                    when (range) {
                        1 -> C.COLOR_RANGE_LIMITED
                        2 -> C.COLOR_RANGE_FULL
                        else -> Format.NO_VALUE
                    },
                )
                .setColorTransfer(ColorInfo.isoTransferCharacteristicsToColorTransfer(transfer))
                .build(),
        )
        val built = format.build()
        formats[index] = built
        tracks[index]?.format(built)
    }

    private fun onTracksEnded(durationUs: Long, seekable: Boolean) {
        if (tracks.isEmpty()) throw ParserException.createForUnsupportedContainerFeature("No track can be played")
        output.endTracks()
        output.seekMap(object : SeekMap {
            override fun isSeekable() = seekable && durationUs != C.TIME_UNSET
            override fun getDurationUs() = durationUs

            // FFmpeg seeks by time, so the byte position only has to be a valid place to reopen.
            override fun getSeekPoints(timeUs: Long) = SeekMap.SeekPoints(SeekPoint(timeUs, 0))
        })
    }

    private fun onSample(index: Int, timeUs: Long, durationUs: Long, flags: Int, bytes: ByteArray) {
        val track = tracks[index] ?: return
        val data = when (formats[index]?.sampleMimeType) {
            MimeTypes.TEXT_SSA ->
                "Dialogue: 0:00:00.00,${subtitleTime(durationUs, ass = true)},".toByteArray() + bytes
            MimeTypes.APPLICATION_SUBRIP ->
                "1\n00:00:00,000 --> ${subtitleTime(durationUs, ass = false)}\n${bytes.toString(Charsets.UTF_8)}\n"
                    .toByteArray()
            else -> nalLengths[index]?.let { annexB(bytes, it) } ?: bytes
        }
        track.sampleData(ParsableByteArray(data), data.size)
        track.sampleMetadata(timeUs, flags, data.size, 0, null)
    }

    private fun subtitleTime(timeUs: Long, ass: Boolean): String {
        val ms = timeUs.coerceAtLeast(0) / 1_000
        return if (ass) {
            String.format(Locale.ROOT, "%d:%02d:%02d.%02d", ms / 3_600_000, ms / 60_000 % 60, ms / 1_000 % 60, ms % 1_000 / 10)
        } else {
            String.format(Locale.ROOT, "%02d:%02d:%02d,%03d", ms / 3_600_000, ms / 60_000 % 60, ms / 1_000 % 60, ms % 1_000)
        }
    }

    private external fun nativeOpen(): Long
    private external fun nativeRead(handle: Long): Boolean
    private external fun nativeSeek(handle: Long, timeUs: Long)
    private external fun nativeRelease(handle: Long)

    private companion object {
        const val TYPE_VIDEO = 0
        const val TYPE_AUDIO = 1
    }
}

private val ANNEX_B_START_CODE = byteArrayOf(0, 0, 0, 1)
private const val MAX_ANNEX_B_NAL_UNITS = 16_384
private const val MAX_ANNEX_B_OUTPUT_BYTES = 36L * 1024 * 1024

/** Converts length-prefixed NAL units to the start-code form both video decoders take. */
internal fun annexB(bytes: ByteArray, lengthSize: Int): ByteArray {
    if (lengthSize !in 1..4) throw IOException("Invalid NAL length size")
    val output = ByteArrayOutputStream(bytes.size + 16)
    var offset = 0
    var nalCount = 0
    var outputBytes = 0L
    while (offset < bytes.size) {
        if (bytes.size - offset < lengthSize) throw IOException("Truncated NAL length")
        var size = 0L
        repeat(lengthSize) { size = (size shl 8) or (bytes[offset++].toLong() and 255) }
        if (size <= 0L) throw IOException("Invalid empty NAL unit")
        if (size > bytes.size - offset) throw IOException("Truncated NAL unit")
        if (++nalCount > MAX_ANNEX_B_NAL_UNITS) throw IOException("Too many NAL units in packet")
        outputBytes += ANNEX_B_START_CODE.size + size
        if (outputBytes > MAX_ANNEX_B_OUTPUT_BYTES) throw IOException("Expanded Annex-B packet too large")
        output.write(ANNEX_B_START_CODE)
        output.write(bytes, offset, size.toInt())
        offset += size.toInt()
    }
    return output.toByteArray()
}

/** The two Vorbis decoder headers inside FFmpeg's three-header Xiph private data. */
internal fun vorbisInitialization(extra: ByteArray): List<ByteArray> {
    if (extra.firstOrNull() != 2.toByte()) throw IOException("Invalid Vorbis private data")
    var offset = 1
    fun length(): Int {
        var length = 0
        var part: Int
        do {
            if (offset >= extra.size) throw IOException("Truncated Vorbis header lengths")
            part = extra[offset++].toInt() and 255
            length += part
        } while (part == 255)
        return length
    }
    val first = length()
    val second = length()
    if (first <= 0 || second <= 0 || first.toLong() + second >= extra.size - offset) {
        throw IOException("Invalid Vorbis headers")
    }
    return listOf(
        extra.copyOfRange(offset, offset + first),
        extra.copyOfRange(offset + first + second, extra.size),
    )
}
