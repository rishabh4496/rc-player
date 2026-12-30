@file:OptIn(androidx.media3.common.util.UnstableApi::class)

package com.rcplayer.app.player

import androidx.annotation.OptIn
import android.media.MediaFormat
import android.os.Build
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.exoplayer.mediacodec.MediaCodecAdapter
import com.rcplayer.app.core.model.DeviceHdrCapabilities
import com.rcplayer.app.core.model.HdrFormat
import com.rcplayer.app.core.model.HdrModePreference

/** Adds Android's decoder-side HDR-to-SDR request and reports the decoder's actual output transfer. */
internal class HdrMediaCodecAdapterFactory(
    private val delegate: MediaCodecAdapter.Factory,
    private val device: DeviceHdrCapabilities,
    private val preferenceProvider: () -> HdrModePreference,
    private val apiLevel: Int = Build.VERSION.SDK_INT,
    private val onVideoOutputFormat: (HdrFormat, HdrFormat) -> Unit,
) : MediaCodecAdapter.Factory {
    private val resolver = HdrModeResolver()

    override fun createAdapter(configuration: MediaCodecAdapter.Configuration): MediaCodecAdapter {
        val sourceFormat = configuration.format.hdrFormat()
        val isHdrVideo = sourceFormat != HdrFormat.SDR
        val requestSdr = isHdrVideo && resolver.shouldRequestSdrOutput(
            device = device,
            trackFormat = sourceFormat,
            requested = preferenceProvider(),
            apiLevel = apiLevel,
        )
        if (requestSdr) {
            configuration.mediaFormat.setInteger(
                MediaFormat.KEY_COLOR_TRANSFER_REQUEST,
                MediaFormat.COLOR_TRANSFER_SDR_VIDEO,
            )
        }

        val adapter = delegate.createAdapter(configuration)
        if (!isHdrVideo) return adapter
        return object : MediaCodecAdapter by adapter {
            override fun getOutputFormat(): MediaFormat {
                val outputFormat = adapter.outputFormat
                val outputTransfer = outputFormat.integerOrNull(MediaFormat.KEY_COLOR_TRANSFER)
                    ?: sourceFormat.toPlatformTransfer()
                val actualOutput = outputTransfer.toHdrFormat(sourceFormat, requestSdr)
                onVideoOutputFormat(sourceFormat, actualOutput)
                return outputFormat
            }
        }
    }

    private fun Format.hdrFormat(): HdrFormat = when {
        sampleMimeType == MimeTypes.VIDEO_DOLBY_VISION -> HdrFormat.DOLBY_VISION
        colorInfo?.colorTransfer == C.COLOR_TRANSFER_ST2084 -> HdrFormat.HDR10
        colorInfo?.colorTransfer == C.COLOR_TRANSFER_HLG -> HdrFormat.HLG
        else -> HdrFormat.SDR
    }

    private fun MediaFormat.integerOrNull(key: String): Int? =
        runCatching { getInteger(key) }.getOrNull()

    private fun HdrFormat.toPlatformTransfer(): Int = when (this) {
        HdrFormat.HDR10, HdrFormat.HDR10_PLUS, HdrFormat.DOLBY_VISION -> MediaFormat.COLOR_TRANSFER_ST2084
        HdrFormat.HLG -> MediaFormat.COLOR_TRANSFER_HLG
        HdrFormat.SDR -> MediaFormat.COLOR_TRANSFER_SDR_VIDEO
    }

    private fun Int.toHdrFormat(source: HdrFormat, requestSdr: Boolean): HdrFormat = when (this) {
        MediaFormat.COLOR_TRANSFER_ST2084 -> source.takeIf {
            !requestSdr && (it == HdrFormat.HDR10_PLUS || it == HdrFormat.DOLBY_VISION)
        } ?: HdrFormat.HDR10
        MediaFormat.COLOR_TRANSFER_HLG -> HdrFormat.HLG
        MediaFormat.COLOR_TRANSFER_SDR_VIDEO -> HdrFormat.SDR
        else -> source
    }
}
