package com.rcplayer.app.di

import com.rcplayer.app.core.model.SmbError
import com.rcplayer.app.core.model.SmbOperationException
import com.rcplayer.app.data.smb.asSmbFailure
import com.rcplayer.app.player.formatPlaybackError
import com.rcplayer.app.ui.navigation.RcRoute
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.util.concurrent.TimeoutException

class AppWiringTest {

    @Test
    fun allNavigationRoutesHaveUniqueKeys() {
        val keys = RcRoute.entries.map { it.key }
        assertEquals(keys.size, keys.toSet().size)
        assertTrue(RcRoute.entries.containsAll(listOf(
            RcRoute.HOME,
            RcRoute.LIBRARY_SMB,
            RcRoute.RECENT,
            RcRoute.SETTINGS,
            RcRoute.PLAYER,
        )))
    }

    @Test
    fun playbackErrorFormatterUnwrapsNestedSmbOperationException() {
        val nested = IOException(
            "loader failure",
            SmbOperationException(SmbError.AuthFailed),
        )
        val message = formatPlaybackError(2000, nested.message, nested)
        assertEquals(SmbError.AuthFailed.toUserMessage(), message)
    }

    @Test
    fun timeoutExceptionMapsToHostUnreachableSmbError() {
        val mapped = RuntimeException("future timed out", TimeoutException("read timeout")).asSmbFailure()
        assertEquals(SmbError.HostUnreachable, mapped.error)
    }
}
