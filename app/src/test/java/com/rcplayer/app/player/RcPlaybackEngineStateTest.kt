package com.rcplayer.app.player

import androidx.media3.common.PlaybackException
import androidx.media3.datasource.DataSource
import java.net.URI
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
}
