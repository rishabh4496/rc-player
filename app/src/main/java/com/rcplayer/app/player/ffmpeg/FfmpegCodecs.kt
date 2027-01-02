package com.rcplayer.app.player.ffmpeg

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi
import java.nio.ByteBuffer

/** A video codec Android has no media type for; [Format.codecs] then names the FFmpeg decoder. */
const val VIDEO_FFMPEG = "video/x-ffmpeg"
const val AUDIO_FFMPEG = "audio/x-ffmpeg"

/** Codec setup a container carries beside the extradata. Several older codecs cannot open without it. */
data class CodecParams(
    val width: Int = 0,
    val height: Int = 0,
    val sampleRate: Int = 0,
    val channels: Int = 0,
    val blockAlign: Int = 0,
    val bitRate: Int = 0,
    val codecTag: Int = 0,
    val bitsPerSample: Int = 0,
) {
    /** The order native code reads them in (enum CodecParam in ffcommon.h). */
    fun toIntArray() =
        intArrayOf(width, height, sampleRate, channels, blockAlign, bitRate, codecTag, bitsPerSample)

    fun toBytes(): ByteArray = ByteBuffer.allocate(SIZE * Int.SIZE_BYTES)
        .also { buffer -> toIntArray().forEach(buffer::putInt) }
        .array()

    companion object {
        private const val SIZE = 8

        fun of(values: IntArray) = CodecParams(
            values[0], values[1], values[2], values[3], values[4], values[5], values[6], values[7],
        )

        fun fromBytes(bytes: ByteArray): CodecParams? {
            if (bytes.size != SIZE * Int.SIZE_BYTES) return null
            val buffer = ByteBuffer.wrap(bytes)
            return of(IntArray(SIZE) { buffer.getInt() })
        }
    }
}

/** What the player needs to know about one codec, for files read by Media3 and by FFmpeg alike. */
@OptIn(UnstableApi::class)
object FfmpegCodecs {
    /** FFmpeg's codec name to the media type Android and Media3 know it by. */
    private val mimeTypes = mapOf(
        "h264" to MimeTypes.VIDEO_H264,
        "hevc" to MimeTypes.VIDEO_H265,
        "av1" to MimeTypes.VIDEO_AV1,
        "vp8" to MimeTypes.VIDEO_VP8,
        "vp9" to MimeTypes.VIDEO_VP9,
        "mpeg1video" to MimeTypes.VIDEO_MPEG,
        "mpeg2video" to MimeTypes.VIDEO_MPEG2,
        "mpeg4" to MimeTypes.VIDEO_MP4V,
        "h263" to MimeTypes.VIDEO_H263,
        "mjpeg" to MimeTypes.VIDEO_MJPEG,
        "aac" to MimeTypes.AUDIO_AAC,
        "mp1" to MimeTypes.AUDIO_MPEG_L1,
        "mp2" to MimeTypes.AUDIO_MPEG_L2,
        "mp3" to MimeTypes.AUDIO_MPEG,
        "ac3" to MimeTypes.AUDIO_AC3,
        "eac3" to MimeTypes.AUDIO_E_AC3,
        "dts" to MimeTypes.AUDIO_DTS,
        "truehd" to MimeTypes.AUDIO_TRUEHD,
        "flac" to MimeTypes.AUDIO_FLAC,
        "alac" to MimeTypes.AUDIO_ALAC,
        "opus" to MimeTypes.AUDIO_OPUS,
        "vorbis" to MimeTypes.AUDIO_VORBIS,
        "amr_nb" to MimeTypes.AUDIO_AMR_NB,
        "amr_wb" to MimeTypes.AUDIO_AMR_WB,
        "pcm_alaw" to MimeTypes.AUDIO_ALAW,
        "pcm_mulaw" to MimeTypes.AUDIO_MLAW,
        "pcm_u8" to MimeTypes.AUDIO_RAW,
        "pcm_s16le" to MimeTypes.AUDIO_RAW,
        "pcm_s24le" to MimeTypes.AUDIO_RAW,
        "pcm_s32le" to MimeTypes.AUDIO_RAW,
        "pcm_f32le" to MimeTypes.AUDIO_RAW,
        "ass" to MimeTypes.TEXT_SSA,
        "ssa" to MimeTypes.TEXT_SSA,
        "subrip" to MimeTypes.APPLICATION_SUBRIP,
        "hdmv_pgs_subtitle" to MimeTypes.APPLICATION_PGS,
        "dvd_subtitle" to MimeTypes.APPLICATION_VOBSUB,
        "dvb_subtitle" to MimeTypes.APPLICATION_DVBSUBS,
    )

    private val pcmEncodings = mapOf(
        "pcm_u8" to C.ENCODING_PCM_8BIT,
        "pcm_s16le" to C.ENCODING_PCM_16BIT,
        "pcm_s24le" to C.ENCODING_PCM_24BIT,
        "pcm_s32le" to C.ENCODING_PCM_32BIT,
        "pcm_f32le" to C.ENCODING_PCM_FLOAT,
    )

    /** Media types FFmpeg can decode, including those Media3's AVI and Matroska readers report. */
    private val decoders = mapOf(
        MimeTypes.VIDEO_H264 to "h264",
        MimeTypes.VIDEO_H265 to "hevc",
        MimeTypes.VIDEO_VP8 to "vp8",
        MimeTypes.VIDEO_VP9 to "vp9",
        MimeTypes.VIDEO_MPEG to "mpeg1video",
        MimeTypes.VIDEO_MPEG2 to "mpeg2video",
        MimeTypes.VIDEO_MP4V to "mpeg4",
        MimeTypes.VIDEO_H263 to "h263",
        MimeTypes.VIDEO_MJPEG to "mjpeg",
        MimeTypes.VIDEO_VC1 to "vc1",
        "video/mp42" to "msmpeg4v2",
        "video/mp43" to "msmpeg4v3",
        MimeTypes.AUDIO_AAC to "aac",
        MimeTypes.AUDIO_MPEG to "mp3",
        MimeTypes.AUDIO_MPEG_L1 to "mp1",
        MimeTypes.AUDIO_MPEG_L2 to "mp2",
        MimeTypes.AUDIO_AC3 to "ac3",
        MimeTypes.AUDIO_E_AC3 to "eac3",
        MimeTypes.AUDIO_E_AC3_JOC to "eac3",
        MimeTypes.AUDIO_TRUEHD to "truehd",
        MimeTypes.AUDIO_DTS to "dca",
        MimeTypes.AUDIO_DTS_HD to "dca",
        MimeTypes.AUDIO_VORBIS to "vorbis",
        MimeTypes.AUDIO_OPUS to "opus",
        MimeTypes.AUDIO_AMR_NB to "amrnb",
        MimeTypes.AUDIO_AMR_WB to "amrwb",
        MimeTypes.AUDIO_FLAC to "flac",
        MimeTypes.AUDIO_ALAC to "alac",
        MimeTypes.AUDIO_MLAW to "pcm_mulaw",
        MimeTypes.AUDIO_ALAW to "pcm_alaw",
    )

    /**
     * The media type for a stream FFmpeg read. Codecs Android knows keep their own type, so the
     * hardware decodes them; the rest are named for the FFmpeg [decoder].
     */
    fun mimeType(codec: String, hasExtraData: Boolean): String? = when {
        // Without its configuration (AAC straight from a broadcast) Android cannot open AAC.
        codec == "aac" && !hasExtraData -> null
        else -> mimeTypes[codec]
    }

    fun pcmEncoding(codec: String): Int = pcmEncodings[codec] ?: Format.NO_VALUE

    /** The decoder for a media type Android knows, before any file has named one. */
    fun decoderFor(mimeType: String): String? = decoders[mimeType]

    fun decoderName(format: Format): String? {
        val mimeType = format.sampleMimeType ?: return null
        return if (mimeType == VIDEO_FFMPEG || mimeType == AUDIO_FFMPEG) format.codecs else decoders[mimeType]
    }

    fun params(format: Format): CodecParams {
        if (format.sampleMimeType == VIDEO_FFMPEG || format.sampleMimeType == AUDIO_FFMPEG) {
            format.initializationData.getOrNull(1)?.let(CodecParams::fromBytes)?.let { return it }
        }
        return CodecParams(
            width = format.width.coerceAtLeast(0),
            height = format.height.coerceAtLeast(0),
            sampleRate = format.sampleRate.coerceAtLeast(0),
            channels = format.channelCount.coerceAtLeast(0),
            bitRate = format.bitrate.coerceAtLeast(0),
        )
    }

    /** The extradata in the layout FFmpeg expects, or null when the codec needs none. */
    fun extraData(format: Format): ByteArray? {
        val data = format.initializationData
        if (data.isEmpty()) return null
        return when (format.sampleMimeType) {
            // Media3 splits H.264 setup into its two parameter sets; FFmpeg wants them back to back.
            MimeTypes.VIDEO_H264 -> data.fold(ByteArray(0)) { joined, part -> joined + part }
            MimeTypes.AUDIO_ALAC -> alacAtom(data[0])
            MimeTypes.AUDIO_VORBIS -> data.getOrNull(1)?.let { vorbisHeaders(data[0], it) }
            else -> data[0].takeIf { it.isNotEmpty() }
        }
    }

    /** FFmpeg's ALAC decoder wants the whole atom around the "magic cookie". */
    private fun alacAtom(cookie: ByteArray): ByteArray {
        val length = 12 + cookie.size
        return ByteBuffer.allocate(length).putInt(length).putInt(0x616c6163).putInt(0).put(cookie).array()
    }

    /** Both Vorbis setup headers, each after its 16-bit length, with an empty comment header between. */
    private fun vorbisHeaders(identification: ByteArray, setup: ByteArray): ByteArray =
        ByteBuffer.allocate(identification.size + setup.size + 6)
            .putShort(identification.size.toShort()).put(identification)
            .putShort(0)
            .putShort(setup.size.toShort()).put(setup)
            .array()
}
