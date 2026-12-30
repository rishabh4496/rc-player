package com.rcplayer.app.player

import androidx.media3.common.PlaybackException
import androidx.media3.common.MimeTypes
import androidx.media3.common.Player
import com.rcplayer.app.core.model.RepeatMode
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
}
