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

/** Adds Android's decoder-side HDR-to-SDR fallback and reports the decoder's actual output transfer. */
internal class HdrMediaCodecAdapterFactory(
    private val delegate: MediaCodecAdapter.Factory,
    private val device: DeviceHdrCapabilities,
    private val apiLevel: Int = Build.VERSION.SDK_INT,
    private val preferenceProvider: () -> HdrModePreference = { HdrModePreference.AUTO },
    private val setColorTransferRequest: (MediaFormat, Int) -> Unit = { format, transfer ->
        format.setInteger(MediaFormat.KEY_COLOR_TRANSFER_REQUEST, transfer)
    },
    private val onVideoOutputFormat: (HdrFormat, HdrFormat?, Boolean) -> Unit,
) : MediaCodecAdapter.Factory {
    private val resolver = HdrModeResolver()

    override fun createAdapter(configuration: MediaCodecAdapter.Configuration): MediaCodecAdapter {
        if (!MimeTypes.isVideo(configuration.format.sampleMimeType)) {
            return delegate.createAdapter(configuration)
        }
        val sourceFormat = configuration.format.hdrFormat()
        val isHdrVideo = sourceFormat != HdrFormat.SDR
        val requestSdr = isHdrVideo && resolver.shouldRequestSdrOutput(
            device = device,
            trackFormat = sourceFormat,
            apiLevel = apiLevel,
        )
        val requestHlg = resolver.shouldRequestSdrToHlg(
            device = device,
            trackFormat = sourceFormat,
            requested = preferenceProvider(),
            apiLevel = apiLevel,
        )
        if (requestSdr) {
            setColorTransferRequest(
                configuration.mediaFormat,
                MediaFormat.COLOR_TRANSFER_SDR_VIDEO,
            )
        } else if (requestHlg) {
            setColorTransferRequest(
                configuration.mediaFormat,
                MediaFormat.COLOR_TRANSFER_HLG,
            )
        }

        val adapter = delegate.createAdapter(configuration)
        if (!isHdrVideo && !requestHlg) return adapter
        return object : MediaCodecAdapter by adapter {
            override fun getOutputFormat(): MediaFormat {
                val outputFormat = adapter.outputFormat
                val outputTransfer = outputFormat.integerOrNull(MediaFormat.KEY_COLOR_TRANSFER)
                val actualOutput = decoderOutputFormat(
                    transfer = outputTransfer,
                    source = sourceFormat,
                    requestSdr = requestSdr,
                    requestHlg = requestHlg,
                )
                onVideoOutputFormat(sourceFormat, actualOutput, requestHlg)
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

}

internal fun decoderOutputFormat(
    transfer: Int?,
    source: HdrFormat,
    requestSdr: Boolean,
    requestHlg: Boolean = false,
): HdrFormat? = when {
    requestHlg && source == HdrFormat.SDR ->
        if (transfer == MediaFormat.COLOR_TRANSFER_HLG) HdrFormat.HLG else HdrFormat.SDR
    else -> when (transfer) {
        MediaFormat.COLOR_TRANSFER_ST2084 -> source.takeIf {
            !requestSdr && (it == HdrFormat.HDR10_PLUS || it == HdrFormat.DOLBY_VISION)
        } ?: HdrFormat.HDR10
        MediaFormat.COLOR_TRANSFER_HLG -> HdrFormat.HLG
        MediaFormat.COLOR_TRANSFER_SDR_VIDEO -> HdrFormat.SDR
        else -> null
    }
}
