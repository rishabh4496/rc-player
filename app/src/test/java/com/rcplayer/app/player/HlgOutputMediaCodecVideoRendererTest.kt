package com.rcplayer.app.player

import android.media.MediaFormat
import androidx.media3.common.C
import androidx.media3.common.ColorInfo
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Test

class HlgOutputMediaCodecVideoRendererTest {
    @Test
    fun onlyConfirmedSdrToHlgOutputReplacesSdrColorInfo() {
        val sdr = Format.Builder()
            .setSampleMimeType(MimeTypes.VIDEO_H264)
            .setColorInfo(ColorInfo.SDR_BT709_LIMITED)
            .build()

        val output = sdr.withConfirmedHlgTransfer(
            outputTransfer = MediaFormat.COLOR_TRANSFER_HLG,
            outputRange = MediaFormat.COLOR_RANGE_FULL,
        )

        assertEquals(C.COLOR_SPACE_BT2020, output.colorInfo?.colorSpace)
        assertEquals(C.COLOR_RANGE_FULL, output.colorInfo?.colorRange)
        assertEquals(C.COLOR_TRANSFER_HLG, output.colorInfo?.colorTransfer)
    }

    @Test
    fun missingOrSdrOutputTransferLeavesSdrMetadataUntouched() {
        val sdr = Format.Builder()
            .setSampleMimeType(MimeTypes.VIDEO_H264)
            .setColorInfo(ColorInfo.SDR_BT709_LIMITED)
            .build()

        assertSame(sdr, sdr.withConfirmedHlgTransfer(null, null))
        assertSame(
            sdr,
            sdr.withConfirmedHlgTransfer(MediaFormat.COLOR_TRANSFER_SDR_VIDEO, MediaFormat.COLOR_RANGE_LIMITED),
        )
    }

    @Test
    fun existingHdrSourceMetadataIsNeverRewrittenAsGeneratedHlg() {
        val hdr = Format.Builder()
            .setSampleMimeType(MimeTypes.VIDEO_H265)
            .setColorInfo(
                ColorInfo.Builder()
                    .setColorSpace(C.COLOR_SPACE_BT2020)
                    .setColorRange(C.COLOR_RANGE_LIMITED)
                    .setColorTransfer(C.COLOR_TRANSFER_ST2084)
                    .build(),
            )
            .build()

        assertSame(hdr, hdr.withConfirmedHlgTransfer(MediaFormat.COLOR_TRANSFER_HLG, MediaFormat.COLOR_RANGE_LIMITED))
    }

    @Test
    fun sdrSrgbOutputIsNormalizedForMedia3EffectGraph() {
        val srgb = Format.Builder()
            .setSampleMimeType(MimeTypes.VIDEO_H264)
            .setColorInfo(
                ColorInfo.Builder()
                    .setColorSpace(C.COLOR_SPACE_BT709)
                    .setColorRange(C.COLOR_RANGE_LIMITED)
                    .setColorTransfer(C.COLOR_TRANSFER_SRGB)
                    .build(),
            )
            .build()

        val normalized = srgb.withMedia3CompatibleSdrColorInfo()

        assertEquals(C.COLOR_TRANSFER_SDR, normalized.colorInfo?.colorTransfer)
        assertEquals(C.COLOR_SPACE_BT709, normalized.colorInfo?.colorSpace)
        assertEquals(C.COLOR_RANGE_LIMITED, normalized.colorInfo?.colorRange)
    }
}
