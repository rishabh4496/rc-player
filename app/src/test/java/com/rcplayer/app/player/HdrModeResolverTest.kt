package com.rcplayer.app.player

import android.media.MediaCodecInfo.CodecProfileLevel
import android.media.MediaFormat
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.exoplayer.mediacodec.MediaCodecAdapter
import androidx.media3.exoplayer.mediacodec.MediaCodecInfo
import com.rcplayer.app.core.model.DeviceHdrCapabilities
import com.rcplayer.app.core.model.HdrFormat
import com.rcplayer.app.core.model.HdrFormat.*
import com.rcplayer.app.core.model.HdrModePreference.*
import java.lang.reflect.Proxy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class HdrModeResolverTest {
    private val resolver = HdrModeResolver()
    private val device = DeviceHdrCapabilities(setOf(HDR10, DOLBY_VISION), setOf(HDR10))

    @Test fun legacyPreferencesLoadAsCurrentModes() {
        val passthrough = resolver.resolve(device, HDR10, HDR_PASSTHROUGH)
        assertEquals(AUTO, passthrough.selectedPreference)
        assertEquals(listOf(AUTO, HDR_REMASTER), passthrough.availablePreferences)
        assertEquals(SDR, passthrough.activeFormat)
        assertEquals("HDR10 · OUTPUT UNCONFIRMED", passthrough.statusBadge)
        assertFalse(passthrough.remasterActive)

        val legacyToneMap = resolver.resolve(device, SDR, SDR_TONE_MAP)
        assertEquals(HDR_REMASTER, legacyToneMap.selectedPreference)
        assertTrue(legacyToneMap.remasterActive)
    }

    @Test fun autoPassesThroughOnlyWhenDecoderAndDisplayBothSupportFormat() {
        assertEquals("HDR10 · OUTPUT UNCONFIRMED", resolver.resolve(device, HDR10, AUTO).statusBadge)
        assertTrue(resolver.shouldRequestSdrOutput(device, DOLBY_VISION, 35))
        assertFalse(resolver.shouldRequestSdrOutput(device, HDR10, 35))
    }

    @Test fun autoRequestsSdrConversionForUnsupportedHdrOnAndroid12Plus() {
        assertTrue(resolver.shouldRequestSdrOutput(device, DOLBY_VISION, 31))
        assertFalse(resolver.shouldRequestSdrOutput(device, DOLBY_VISION, 30))
        assertEquals("SDR CONVERSION · WAITING", resolver.resolve(device, DOLBY_VISION, AUTO, 35).statusBadge)
        assertEquals(SDR, resolver.resolve(device, DOLBY_VISION, AUTO, 35, SDR).activeFormat)
        assertEquals("SDR OUTPUT", resolver.resolve(device, DOLBY_VISION, AUTO, 35, SDR).statusBadge)
    }

    @Test fun hdrRemasterNeverRewritesRealHdrTracks() {
        val fullHdrDevice = DeviceHdrCapabilities(
            displaySupportedFormats = setOf(HDR10, DOLBY_VISION),
            decoderSupportedFormats = setOf(HDR10, DOLBY_VISION),
        )
        assertFalse(resolver.shouldRequestSdrOutput(fullHdrDevice, HDR10, 35))
        assertFalse(resolver.shouldRequestSdrOutput(fullHdrDevice, DOLBY_VISION, 35))
        assertFalse(resolver.shouldRequestSdrOutput(device, SDR, 35))
        // Dolby Vision on a display that cannot show it still falls back to SDR regardless of mode.
        assertTrue(resolver.shouldRequestSdrOutput(device, DOLBY_VISION, 35))
        val state = resolver.resolve(fullHdrDevice, HDR10, HDR_REMASTER, 35, HDR10)
        assertEquals(HDR10, state.activeFormat)
        assertEquals("HDR10 · DECODER OUTPUT", state.statusBadge)
        assertFalse(state.remasterActive)
    }

    @Test fun hdrRemasterActivatesOnSdrTracksAtAnyApiLevel() {
        val state = resolver.resolve(device, SDR, HDR_REMASTER, 26)
        assertEquals(SDR, state.activeFormat)
        assertEquals("SDR · HDR REMASTER", state.statusBadge)
        assertTrue(state.remasterActive)
        assertEquals(HDR_REMASTER, state.selectedPreference)
    }

    @Test fun sdrToHlgRequestRequiresRemasterApiAndBothOutputCapabilities() {
        val hlgDevice = DeviceHdrCapabilities(
            displaySupportedFormats = setOf(HLG),
            decoderSupportedFormats = setOf(HLG),
        )
        assertTrue(resolver.shouldRequestSdrToHlg(hlgDevice, SDR, HDR_REMASTER, 31))
        assertFalse(resolver.shouldRequestSdrToHlg(hlgDevice, SDR, HDR_REMASTER, 30))
        assertFalse(resolver.shouldRequestSdrToHlg(hlgDevice, SDR, AUTO, 35))
        assertFalse(
            resolver.shouldRequestSdrToHlg(
                hlgDevice.copy(decoderSupportedFormats = emptySet()), SDR, HDR_REMASTER, 35,
            ),
        )
        assertEquals(
            "SDR · HDR REMASTER",
            resolver.resolve(
                hlgDevice.copy(decoderSupportedFormats = emptySet()), SDR, HDR_REMASTER, 35,
            ).statusBadge,
        )
        assertFalse(resolver.shouldRequestSdrToHlg(hlgDevice, HDR10, HDR_REMASTER, 35))
    }

    @Test fun ncnnKeepsSdrRemasterAndSuppressesDecoderHlgRequest() {
        val hlgDevice = DeviceHdrCapabilities(
            displaySupportedFormats = setOf(HLG),
            decoderSupportedFormats = setOf(HLG),
        )
        val ncnnPreference = resolver.preferenceForDecoder(HDR_REMASTER, ncnnModelSelected = true)
        assertEquals(AUTO, ncnnPreference)
        assertFalse(resolver.shouldRequestSdrToHlg(hlgDevice, SDR, ncnnPreference, 35))
        assertEquals(HDR_REMASTER, resolver.preferenceForDecoder(HDR_REMASTER, ncnnModelSelected = false))
    }

    @Test fun sdrToHlgIsReportedOnlyAfterDecoderConfirmsHlgAndDeclinesToSdrOtherwise() {
        val hlgDevice = DeviceHdrCapabilities(
            displaySupportedFormats = setOf(HLG),
            decoderSupportedFormats = setOf(HLG),
        )
        val confirmed = resolver.resolve(hlgDevice, SDR, HDR_REMASTER, 35, HLG)
        assertEquals(HLG, confirmed.activeFormat)
        assertTrue(confirmed.deviceSupportsHdr)
        assertTrue(confirmed.remasterActive)
        assertTrue(confirmed.statusBadge.contains("SDR TO HLG OUTPUT"))

        val declined = resolver.resolve(hlgDevice, SDR, HDR_REMASTER, 35, SDR)
        assertEquals(SDR, declined.activeFormat)
        assertEquals("SDR · HDR REMASTER", declined.statusBadge)
        assertTrue(declined.remasterActive)
    }

    @Test fun hdrDecoderOutputOnAnSdrDisplayIsNotReportedAsConfirmedHdr() {
        val sdrDisplay = DeviceHdrCapabilities(displaySupportedFormats = emptySet(), decoderSupportedFormats = setOf(HDR10))
        val state = resolver.resolve(sdrDisplay, HDR10, AUTO, 35, HDR10)
        assertEquals(SDR, state.activeFormat)
        assertEquals("HDR10 DECODED · SDR OUTPUT UNCONFIRMED", state.statusBadge)
        assertFalse(state.deviceSupportsHdr)
    }

    @Test fun missingOrUnknownDecoderTransferDoesNotGuessTheOutput() {
        assertNull(decoderOutputFormat(null, HDR10, requestSdr = true))
        assertNull(decoderOutputFormat(-999, HDR10, requestSdr = false))
        assertEquals(SDR, decoderOutputFormat(MediaFormat.COLOR_TRANSFER_SDR_VIDEO, HDR10, requestSdr = true))
        assertEquals(HDR10, decoderOutputFormat(MediaFormat.COLOR_TRANSFER_ST2084, HDR10, requestSdr = false))
        assertEquals(SDR, decoderOutputFormat(null, SDR, requestSdr = false, requestHlg = true))
        assertEquals(SDR, decoderOutputFormat(MediaFormat.COLOR_TRANSFER_SDR_VIDEO, SDR, false, requestHlg = true))
        assertEquals(HLG, decoderOutputFormat(MediaFormat.COLOR_TRANSFER_HLG, SDR, false, requestHlg = true))
    }

    @Test fun sdrVideoStaysSdrWithoutRemaster() {
        val state = resolver.resolve(device, SDR, AUTO)
        assertEquals(SDR, state.activeFormat)
        assertEquals("SDR VIDEO", state.statusBadge)
        assertFalse(state.remasterActive)
    }

    @Test fun tenBitAloneDoesNotAdvertiseHdrMetadataSupport() {
        assertEquals(setOf(HLG), decoderFormats(MimeTypes.VIDEO_H265, CodecProfileLevel.HEVCProfileMain10))
        assertEquals(setOf(HLG, HDR10, HDR10_PLUS),
            decoderFormats(MimeTypes.VIDEO_H265, CodecProfileLevel.HEVCProfileMain10HDR10Plus))
        assertEquals(emptySet<Any>(), decoderFormats(MimeTypes.VIDEO_VP9, CodecProfileLevel.VP9Profile0))
    }

    @androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
    @Test fun nonVideoConfigurationsPassThroughUntouchedAndNeverReportVideoOutput() {
        val hlgDevice = DeviceHdrCapabilities(
            displaySupportedFormats = setOf(HLG),
            decoderSupportedFormats = setOf(HLG),
        )
        val outputFormat = MediaFormat()
        val fakeAdapter = Proxy.newProxyInstance(
            MediaCodecAdapter::class.java.classLoader,
            arrayOf(MediaCodecAdapter::class.java),
        ) { _, method, _ ->
            when (method.name) {
                "getOutputFormat" -> outputFormat
                "needsReconfiguration" -> false
                else -> null
            }
        } as MediaCodecAdapter

        val transferRequests = mutableListOf<Int>()
        val videoOutputCallbacks = mutableListOf<Triple<HdrFormat, HdrFormat?, Boolean>>()
        val factory = HdrMediaCodecAdapterFactory(
            delegate = MediaCodecAdapter.Factory { fakeAdapter },
            device = hlgDevice,
            apiLevel = 35,
            preferenceProvider = { HDR_REMASTER },
            setColorTransferRequest = { _, transfer -> transferRequests += transfer },
        ) { source, actual, requestHlg ->
            videoOutputCallbacks += Triple(source, actual, requestHlg)
        }

        val audioFormat = Format.Builder()
            .setSampleMimeType(MimeTypes.AUDIO_AAC)
            .build()
        val audioCodecInfo = MediaCodecInfo.newInstance(
            "c2.android.aac.decoder",
            MimeTypes.AUDIO_AAC,
            MimeTypes.AUDIO_AAC,
            null,
            false,
            false,
            false,
            false,
            false,
        )
        val audioConfig = MediaCodecAdapter.Configuration.createForAudioDecoding(
            audioCodecInfo,
            MediaFormat(),
            audioFormat,
            null,
            null,
        )

        val returnedAudioAdapter = factory.createAdapter(audioConfig)
        assertSame(fakeAdapter, returnedAudioAdapter)
        returnedAudioAdapter.outputFormat
        assertTrue(transferRequests.isEmpty())
        assertTrue(videoOutputCallbacks.isEmpty())

        // Video SDR under HDR_REMASTER still injects HLG transfer request and reports output.
        val videoFormat = Format.Builder()
            .setSampleMimeType(MimeTypes.VIDEO_H264)
            .build()
        val videoCodecInfo = MediaCodecInfo.newInstance(
            "c2.android.avc.decoder",
            MimeTypes.VIDEO_H264,
            MimeTypes.VIDEO_H264,
            null,
            false,
            false,
            false,
            false,
            false,
        )
        val videoConfig = MediaCodecAdapter.Configuration.createForVideoDecoding(
            videoCodecInfo,
            MediaFormat(),
            videoFormat,
            null,
            null,
        )
        val returnedVideoAdapter = factory.createAdapter(videoConfig)
        assertNotSame(fakeAdapter, returnedVideoAdapter)
        assertEquals(listOf(MediaFormat.COLOR_TRANSFER_HLG), transferRequests)
        returnedVideoAdapter.outputFormat
        assertEquals(1, videoOutputCallbacks.size)
        assertEquals(SDR, videoOutputCallbacks.single().first)
        assertTrue(videoOutputCallbacks.single().third)
    }
}
