package com.rcplayer.app.player

import android.media.MediaCodecInfo.CodecProfileLevel
import androidx.media3.common.MimeTypes
import com.rcplayer.app.core.model.DeviceHdrCapabilities
import com.rcplayer.app.core.model.HdrFormat.*
import com.rcplayer.app.core.model.HdrModePreference.*
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HdrModeResolverTest {
    private val resolver = HdrModeResolver()
    private val device = DeviceHdrCapabilities(setOf(HDR10, DOLBY_VISION), setOf(HDR10))

    @Test fun passthroughSettingsLoadAsAuto() {
        val state = resolver.resolve(device, HDR10, HDR_PASSTHROUGH)
        assertEquals(AUTO, state.selectedPreference)
        assertEquals(listOf(AUTO, SDR_TONE_MAP), state.availablePreferences)
        assertEquals(HDR10, state.activeFormat)
    }

    @Test fun autoPassesThroughOnlyWhenDecoderAndDisplayBothSupportFormat() {
        assertEquals("HDR10 · ACTIVE", resolver.resolve(device, HDR10, AUTO).statusBadge)
        assertTrue(resolver.shouldRequestSdrOutput(device, DOLBY_VISION, AUTO, 35))
        assertFalse(resolver.shouldRequestSdrOutput(device, HDR10, AUTO, 35))
    }

    @Test fun autoRequestsSdrConversionForUnsupportedHdrOnAndroid12Plus() {
        assertTrue(resolver.shouldRequestSdrOutput(device, DOLBY_VISION, AUTO, 31))
        assertFalse(resolver.shouldRequestSdrOutput(device, DOLBY_VISION, AUTO, 30))
        assertEquals("SDR CONVERSION · WAITING", resolver.resolve(device, DOLBY_VISION, AUTO, 35).statusBadge)
        assertEquals(SDR, resolver.resolve(device, DOLBY_VISION, AUTO, 35, SDR).activeFormat)
        assertEquals("SDR OUTPUT", resolver.resolve(device, DOLBY_VISION, AUTO, 35, SDR).statusBadge)
    }

    @Test fun toneMapRequiresApi31AndReportsDecoderOutput() {
        assertTrue(resolver.shouldRequestSdrOutput(device, HDR10, SDR_TONE_MAP, 31))
        assertFalse(resolver.shouldRequestSdrOutput(device, HDR10, SDR_TONE_MAP, 30))
        assertEquals("SDR TONE-MAPPED", resolver.resolve(device, HDR10, SDR_TONE_MAP, 35, SDR).statusBadge)
        assertEquals("HDR10 · TONE-MAP UNAVAILABLE", resolver.resolve(device, HDR10, SDR_TONE_MAP, 30).statusBadge)
        assertEquals("HDR10 · TONE-MAP UNSUPPORTED", resolver.resolve(device, HDR10, SDR_TONE_MAP, 35, HDR10).statusBadge)
    }

    @Test fun hdrDecoderOutputOnAnSdrDisplayIsNotReportedAsConfirmedHdr() {
        val sdrDisplay = DeviceHdrCapabilities(displaySupportedFormats = emptySet(), decoderSupportedFormats = setOf(HDR10))
        val state = resolver.resolve(sdrDisplay, HDR10, AUTO, 35, HDR10)
        assertEquals(SDR, state.activeFormat)
        assertEquals("HDR10 DECODED · SDR OUTPUT UNCONFIRMED", state.statusBadge)
        assertFalse(state.deviceSupportsHdr)
    }

    @Test fun sdrVideoAlwaysReportsSdr() {
        val state = resolver.resolve(device, SDR, SDR_TONE_MAP)
        assertEquals(SDR, state.activeFormat)
        assertEquals("SDR VIDEO", state.statusBadge)
    }

    @Test fun tenBitAloneDoesNotAdvertiseHdrMetadataSupport() {
        assertEquals(setOf(HLG), decoderFormats(MimeTypes.VIDEO_H265, CodecProfileLevel.HEVCProfileMain10))
        assertEquals(setOf(HLG, HDR10, HDR10_PLUS),
            decoderFormats(MimeTypes.VIDEO_H265, CodecProfileLevel.HEVCProfileMain10HDR10Plus))
        assertEquals(emptySet<Any>(), decoderFormats(MimeTypes.VIDEO_VP9, CodecProfileLevel.VP9Profile0))
    }
}
