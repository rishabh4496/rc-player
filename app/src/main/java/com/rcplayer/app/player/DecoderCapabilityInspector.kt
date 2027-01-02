package com.rcplayer.app.player

import android.media.MediaCodecList
import android.os.Build
import com.rcplayer.app.core.model.DecoderEngineSnapshot
import com.rcplayer.app.core.model.DecoderFamilyInfo
import com.rcplayer.app.core.model.HardwareCodecInfo
import com.rcplayer.app.player.ffmpeg.FfmpegLibrary

interface DecoderCapabilityInspector {
    fun inspect(): DecoderEngineSnapshot
}

/** Inspects built-in FFmpeg decoders and Android hardware MediaCodec decoders on the device. */
class AndroidDecoderCapabilityInspector : DecoderCapabilityInspector {
    override fun inspect(): DecoderEngineSnapshot {
        val available = runCatching { FfmpegLibrary.isAvailable() }.getOrDefault(false)
        val version = if (available) runCatching { FfmpegLibrary.version }.getOrNull() else null
        fun countAvailable(names: List<String>): Int =
            if (!available) 0 else names.count { runCatching { FfmpegLibrary.hasDecoder(it) }.getOrDefault(false) }

        val videoFamilies = VIDEO_FAMILIES.map { (id, title, label, codecs) ->
            DecoderFamilyInfo(
                id = id,
                title = title,
                codecsLabel = label,
                availableCount = countAvailable(codecs),
                totalCount = codecs.size,
            )
        }
        val audioFamilies = AUDIO_FAMILIES.map { (id, title, label, codecs) ->
            DecoderFamilyInfo(
                id = id,
                title = title,
                codecsLabel = label,
                availableCount = countAvailable(codecs),
                totalCount = codecs.size,
            )
        }
        val hwByMime = inspectHardwareDecoders()
        val hardwareCodecs = HARDWARE_PROBES.map { (label, mime, ffmpegCodec) ->
            HardwareCodecInfo(
                label = label,
                mimeType = mime,
                hardwareDecoderName = hwByMime[mime],
                ffmpegAvailable = available && ffmpegCodec != null &&
                    runCatching { FfmpegLibrary.hasDecoder(ffmpegCodec) }.getOrDefault(false),
            )
        }
        return DecoderEngineSnapshot(
            ffmpegAvailable = available,
            ffmpegVersion = version,
            videoFamilies = videoFamilies,
            audioFamilies = audioFamilies,
            supportedContainers = DecoderEngineSnapshot.DEFAULT_CONTAINERS,
            hardwareCodecs = hardwareCodecs,
        )
    }

    private fun inspectHardwareDecoders(): Map<String, String> = runCatching {
        val result = linkedMapOf<String, String>()
        val infos = MediaCodecList(MediaCodecList.REGULAR_CODECS).codecInfos
        for (info in infos) {
            if (info.isEncoder) continue
            val isHardware = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                info.isHardwareAccelerated
            } else {
                !info.name.startsWith("OMX.google.", ignoreCase = true) &&
                    !info.name.startsWith("c2.android.", ignoreCase = true)
            }
            if (!isHardware) continue
            for (type in info.supportedTypes) {
                result.putIfAbsent(type.lowercase(), info.name)
            }
        }
        result
    }.getOrDefault(emptyMap())

    private data class FamilySpec(
        val id: String,
        val title: String,
        val label: String,
        val codecs: List<String>,
    )

    private data class HardwareProbe(
        val label: String,
        val mimeType: String,
        val ffmpegCodec: String?,
    )

    private companion object {
        val VIDEO_FAMILIES = listOf(
            FamilySpec(
                id = "video_broadcast",
                title = "Broadcast & TS / DVD",
                label = "MPEG-2, MPEG-1, H.264, HEVC, DV",
                codecs = listOf("mpeg2video", "mpeg1video", "h264", "hevc", "dvvideo"),
            ),
            FamilySpec(
                id = "video_legacy",
                title = "Legacy MP4 / AVI / 3GP",
                label = "MPEG-4 ASP, DivX / MSMPEG4, H.263, FLV1, MJPEG",
                codecs = listOf("mpeg4", "msmpeg4v1", "msmpeg4v2", "msmpeg4v3", "h263", "flv", "mjpeg"),
            ),
            FamilySpec(
                id = "video_wmv_real",
                title = "Windows Media & RealVideo",
                label = "WMV1/2/3, VC-1, RV10/20/30/40",
                codecs = listOf("wmv1", "wmv2", "wmv3", "vc1", "rv10", "rv20", "rv30", "rv40"),
            ),
            FamilySpec(
                id = "video_web_pro",
                title = "Web, Open & Pro Codecs",
                label = "VP8, VP9, VP6, Theora, ProRes, DNxHD",
                codecs = listOf("vp8", "vp9", "vp6", "theora", "prores", "dnxhd"),
            ),
        )

        val AUDIO_FAMILIES = listOf(
            FamilySpec(
                id = "audio_cinema",
                title = "Cinema Surround",
                label = "AC3, E-AC3, DTS (DCA), TrueHD, MLP",
                codecs = listOf("ac3", "eac3", "dca", "truehd", "mlp"),
            ),
            FamilySpec(
                id = "audio_common",
                title = "Broadcast & Standard",
                label = "AAC, AAC-LATM, MP1/2/3, Opus, Vorbis",
                codecs = listOf("aac", "aac_latm", "mp1", "mp2", "mp3", "opus", "vorbis"),
            ),
            FamilySpec(
                id = "audio_lossless_legacy",
                title = "Lossless, WMA & RealAudio",
                label = "FLAC, ALAC, WMA/Pro, Cook, AMR, PCM",
                codecs = listOf("flac", "alac", "wmav1", "wmav2", "wmapro", "cook", "amrnb", "pcm_s16le"),
            ),
        )

        val HARDWARE_PROBES = listOf(
            HardwareProbe("H.264 (AVC)", "video/avc", "h264"),
            HardwareProbe("H.265 (HEVC)", "video/hevc", "hevc"),
            HardwareProbe("AV1", "video/av01", null),
            HardwareProbe("VP9", "video/x-vnd.on2.vp9", "vp9"),
            HardwareProbe("MPEG-2", "video/mpeg2", "mpeg2video"),
            HardwareProbe("MPEG-4", "video/mp4v-es", "mpeg4"),
        )
    }
}
