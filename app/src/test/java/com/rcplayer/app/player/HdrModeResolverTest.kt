package com.rcplayer.app.player

import android.media.MediaCodecInfo.CodecProfileLevel
import androidx.media3.common.MimeTypes
import com.rcplayer.app.core.model.DeviceHdrCapabilities
import com.rcplayer.app.core.model.HdrFormat.*
import com.rcplayer.app.core.model.HdrModePreference.*
import com.rcplayer.app.core.model.HdrUiState
import org.junit.Assert.assertEquals
import org.junit.Test

class HdrModeResolverTest {
    private val resolver = HdrModeResolver()
    private val device = DeviceHdrCapabilities(setOf(HDR10, DOLBY_VISION), setOf(HDR10))

    @Test fun passthroughRequiresMatchingDisplayAndDecoder() {
        for (limited in listOf(
            device.copy(displaySupportedFormats = emptySet()),
            device.copy(decoderSupportedFormats = emptySet()),
            device.copy(decoderSupportedFormats = setOf(HLG)),
        )) {
            assertEquals(
                HdrUiState(SDR, SDR_TONE_MAP, listOf(SDR_TONE_MAP), "SDR ONLY", false),
                resolver.resolve(limited, HDR10, HDR_PASSTHROUGH),
            )
        }
    }

    @Test fun matchingHdr10IsActive() {
        assertEquals(
            HdrUiState(HDR10, AUTO, listOf(AUTO, HDR_PASSTHROUGH, SDR_TONE_MAP),
                "HDR10 · ACTIVE", true, setOf(HDR10)),
            resolver.resolve(device, HDR10, AUTO),
        )
    }

    @Test fun toneMapOverridesHdr() {
        val state = resolver.resolve(device, HDR10, SDR_TONE_MAP)
        assertEquals(SDR, state.activeFormat)
        assertEquals("SDR TONE-MAP", state.statusBadge)
    }

    @Test fun dolbyVisionRequiresDecoderEvenWithPassthroughRequested() {
        val state = resolver.resolve(device, DOLBY_VISION, HDR_PASSTHROUGH)
        assertEquals(SDR, state.activeFormat)
        assertEquals("SDR FALLBACK · Dolby Vision UNSUPPORTED", state.statusBadge)
    }

    @Test fun sdrVideoDoesNotActivateHdr() {
        assertEquals("HDR READY · SDR VIDEO", resolver.resolve(device, SDR, AUTO).statusBadge)
    }

    @Test fun tenBitAloneDoesNotAdvertiseHdrMetadataSupport() {
        assertEquals(setOf(HLG), decoderFormats(MimeTypes.VIDEO_H265, CodecProfileLevel.HEVCProfileMain10))
        assertEquals(setOf(HLG, HDR10, HDR10_PLUS),
            decoderFormats(MimeTypes.VIDEO_H265, CodecProfileLevel.HEVCProfileMain10HDR10Plus))
        assertEquals(emptySet<Any>(), decoderFormats(MimeTypes.VIDEO_VP9, CodecProfileLevel.VP9Profile0))
    }
}
