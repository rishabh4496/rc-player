package com.rcplayer.app.player

import android.content.Context
import android.hardware.display.DisplayManager
import android.media.MediaCodecInfo.CodecProfileLevel.*
import android.media.MediaCodecList
import android.os.Build
import android.view.Display
import android.view.Display.HdrCapabilities
import androidx.annotation.OptIn
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi
import com.rcplayer.app.core.contracts.HdrCapabilityChecker
import com.rcplayer.app.core.model.DeviceHdrCapabilities
import com.rcplayer.app.core.model.HdrFormat
import com.rcplayer.app.core.model.HdrFormat.*

@OptIn(UnstableApi::class)
class AndroidHdrCapabilityChecker(private val context: Context) : HdrCapabilityChecker {
    @Suppress("DEPRECATION")
    override fun inspectDeviceCapabilities(): DeviceHdrCapabilities {
        val associated = if (Build.VERSION.SDK_INT >= 30) safely { context.display } else null
        val display = safely {
            context.getSystemService(DisplayManager::class.java)
                ?.getDisplay(associated?.displayId ?: Display.DEFAULT_DISPLAY)
        } ?: associated
        val caps = safely { display?.hdrCapabilities }
        // From API 34, HDR support can vary with the current display mode.
        val modeTypes = if (Build.VERSION.SDK_INT >= 34) safely { display?.mode?.supportedHdrTypes } else null
        val types = modeTypes ?: safely { caps?.supportedHdrTypes } ?: intArrayOf()
        val formats = types.asSequence().mapNotNullTo(mutableSetOf()) {
            when (it) {
                HdrCapabilities.HDR_TYPE_HDR10 -> HDR10
                HdrCapabilities.HDR_TYPE_HDR10_PLUS -> HDR10_PLUS
                HdrCapabilities.HDR_TYPE_HLG -> HLG
                HdrCapabilities.HDR_TYPE_DOLBY_VISION -> DOLBY_VISION
                else -> null
            }
        }
        return DeviceHdrCapabilities(
            displaySupportedFormats = formats,
            decoderSupportedFormats = inspectDecoders(),
            maxLuminanceNits = caps?.desiredMaxLuminance?.takeIf { it.isFinite() && it > 0f },
        )
    }

    private fun inspectDecoders(): Set<HdrFormat> = buildSet {
        val codecs = safely { MediaCodecList(MediaCodecList.REGULAR_CODECS).codecInfos }.orEmpty()
        for (codec in codecs) {
            if (safely { codec.isEncoder } != false) continue
            for (type in safely { codec.supportedTypes }.orEmpty()) {
                val mime = type.lowercase()
                if (mime == MimeTypes.VIDEO_DOLBY_VISION) {
                    add(DOLBY_VISION)
                } else if (mime in listOf(MimeTypes.VIDEO_H265, MimeTypes.VIDEO_AV1, MimeTypes.VIDEO_VP9)) {
                    val profiles = safely { codec.getCapabilitiesForType(type).profileLevels }.orEmpty()
                    for (level in profiles) addAll(decoderFormats(mime, level.profile))
                }
            }
        }
    }

    // A missing display or a broken vendor codec must not prevent playback.
    private inline fun <T> safely(read: () -> T): T? = try {
        read()
    } catch (_: RuntimeException) {
        null
    }
}

// Profile numbers overlap across codecs. Plain 10-bit profiles carry HLG without HDR metadata.
@OptIn(UnstableApi::class)
internal fun decoderFormats(mime: String, profile: Int): Set<HdrFormat> {
    val tenBit = setOf(HLG)
    val staticHdr = setOf(HLG, HDR10)
    val dynamicHdr = setOf(HLG, HDR10, HDR10_PLUS)
    return when (mime) {
        MimeTypes.VIDEO_H265 -> when (profile) {
            HEVCProfileMain10 -> tenBit
            HEVCProfileMain10HDR10 -> staticHdr
            HEVCProfileMain10HDR10Plus -> dynamicHdr
            else -> emptySet()
        }
        MimeTypes.VIDEO_AV1 -> when (profile) {
            AV1ProfileMain10 -> tenBit
            AV1ProfileMain10HDR10 -> staticHdr
            AV1ProfileMain10HDR10Plus -> dynamicHdr
            else -> emptySet()
        }
        MimeTypes.VIDEO_VP9 -> when (profile) {
            VP9Profile2, VP9Profile3 -> tenBit
            VP9Profile2HDR, VP9Profile3HDR -> staticHdr
            VP9Profile2HDR10Plus, VP9Profile3HDR10Plus -> dynamicHdr
            else -> emptySet()
        }
        else -> emptySet()
    }
}
