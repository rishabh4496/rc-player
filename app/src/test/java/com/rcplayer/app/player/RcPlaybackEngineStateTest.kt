package com.rcplayer.app.player

import androidx.media3.common.PlaybackException
import androidx.media3.common.MimeTypes
import androidx.media3.common.Player
import com.rcplayer.app.core.model.DecoderMode
import com.rcplayer.app.core.model.RepeatMode
import com.rcplayer.app.player.AudioEffectsController.Companion.clampDelayMs
import com.rcplayer.app.player.AudioEffectsController.Companion.mapFiveBandsToDevice
import androidx.media3.datasource.DataSource
import java.net.URI
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class RcPlaybackEngineStateTest {
    @Test fun onlySmbUsesShareFactory() {
        val smb = DataSource.Factory { error("Unexpected open") }
        val default = DataSource.Factory { error("Unexpected open") }
        val router = RoutingDataSourceFactory(smb, default)
        assertSame(smb, router.factoryForScheme(URI("smb://server/share/movie").scheme))
        assertSame(smb, router.factoryForScheme("SMB"))
        for (uri in listOf("content://media/1", "file:///movie", "https://host/movie", "/movie")) {
            assertSame(default, router.factoryForScheme(URI(uri).scheme))
        }
    }

    @Test fun networkFailureSuggestsReconnecting() {
        val message = formatPlaybackError(PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED, null)
        assertTrue(message.contains("network", true))
        assertTrue(message.contains("retry", true))
    }

    @Test fun missingSourceSuggestsCheckingFile() {
        val message = formatPlaybackError(PlaybackException.ERROR_CODE_IO_FILE_NOT_FOUND, null)
        assertTrue(message.contains("file", true))
        assertTrue(message.contains("check", true))
    }

    @Test fun decoderFailureSuggestsSkipping() {
        val message = formatPlaybackError(PlaybackException.ERROR_CODE_DECODING_FAILED, null)
        assertTrue(message.contains("decode", true))
        assertTrue(message.contains("skip", true))
    }

    @Test fun audioBoostIsClampedToSupportedRange() {
        assertEquals(0, clampAudioBoostDb(-5))
        assertEquals(8, clampAudioBoostDb(8))
        assertEquals(15, clampAudioBoostDb(20))
    }

    @Test fun abLoopOnlySeeksBackWhenPositionReachesValidEnd() {
        assertEquals(null, computeAbLoopSeekTarget(1_500L, 1_000L, 2_000L))
        assertEquals(1_000L, computeAbLoopSeekTarget(2_000L, 1_000L, 2_000L))
        assertEquals(null, computeAbLoopSeekTarget(2_000L, null, 2_000L))
        assertEquals(null, computeAbLoopSeekTarget(2_000L, 2_000L, 2_000L))
    }

    @Test fun externalSubtitleMimeTypeIsInferredFromUriExtension() {
        assertEquals(MimeTypes.APPLICATION_SUBRIP, inferSubtitleMimeType("content://subtitles/movie.srt"))
        assertEquals(MimeTypes.TEXT_VTT, inferSubtitleMimeType("https://host/movie.VTT?download=1"))
        assertEquals(MimeTypes.TEXT_SSA, inferSubtitleMimeType("file:///movie.ass"))
        assertEquals(MimeTypes.TEXT_SSA, inferSubtitleMimeType("file:///movie.ssa"))
        assertEquals(MimeTypes.APPLICATION_SUBRIP, inferSubtitleMimeType("file:///movie.txt"))
    }

    @Test fun repeatModeMapsToMedia3PlayerModes() {
        assertEquals(Player.REPEAT_MODE_OFF, repeatModeToPlayerMode(RepeatMode.OFF))
        assertEquals(Player.REPEAT_MODE_ONE, repeatModeToPlayerMode(RepeatMode.ONE))
        assertEquals(Player.REPEAT_MODE_ALL, repeatModeToPlayerMode(RepeatMode.ALL))
    }

    @Test fun fiveBandEqualizerLevelsInterpolateAcrossDeviceBandsAndClamp() {
        assertEquals(
            listOf<Short>(0, 400, 800),
            mapFiveBandsToDevice(listOf(0, 200, 400, 600, 800), 3, -1_000, 1_000),
        )
        assertEquals(
            listOf<Short>(1_000, -1_000, 0, 750, -500),
            mapFiveBandsToDevice(listOf(3_000, -1_200, 0, 750, -500), 5, -1_000, 1_000),
        )
        assertEquals(emptyList<Short>(), mapFiveBandsToDevice(listOf(0, 0, 0, 0, 0), 0, -1_000, 1_000))
    }

    @Test fun delaySyncIsClampedToFiveSecondsInEitherDirection() {
        assertEquals(-5_000, clampDelayMs(-8_000))
        assertEquals(0, clampDelayMs(0))
        assertEquals(5_000, clampDelayMs(8_000))
    }

    @Test fun decoderModeFiltersCodecChoicesAndLeavesAutoOrderAlone() {
        data class Codec(val name: String, val hardware: Boolean, val software: Boolean)
        val codecs = listOf(
            Codec("vendor.hw", hardware = true, software = false),
            Codec("c2.android.aac.decoder", hardware = false, software = true),
            Codec("vendor.unknown", hardware = false, software = false),
        )
        val hardwareOnly = listOf(codecs[0])
        val softwareOnly = listOf(codecs[1])

        assertEquals(
            codecs,
            filterDecoderCandidates(DecoderMode.AUTO, false, "video/avc", codecs, { it.hardware }, { it.software }),
        )
        assertEquals(
            hardwareOnly,
            filterDecoderCandidates(DecoderMode.HARDWARE, false, "video/avc", codecs, { it.hardware }, { it.software }),
        )
        assertEquals(
            softwareOnly,
            filterDecoderCandidates(
                DecoderMode.SOFTWARE_FFMPEG,
                false,
                "video/avc",
                codecs,
                { it.hardware },
                { it.software },
            ),
        )
        assertEquals(
            emptyList<Codec>(),
            filterDecoderCandidates(
                DecoderMode.SOFTWARE_FFMPEG,
                true,
                "audio/eac3",
                codecs,
                { it.hardware },
                { it.software },
            ),
        )
    }
}
