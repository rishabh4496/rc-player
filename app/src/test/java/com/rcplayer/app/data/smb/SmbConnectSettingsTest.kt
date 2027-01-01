package com.rcplayer.app.data.smb

import com.rcplayer.app.core.model.SmbError
import com.rcplayer.app.core.model.SmbOperationException
import com.rcplayer.app.core.model.SmbShareConfig
import java.net.ServerSocket
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test

class SmbConnectSettingsTest {
    /**
     * The connection settings must be valid: with an invalid combination the SMB library throws
     * before it ever opens a socket, and every server looks broken. A closed port proves it got
     * as far as connecting.
     */
    @Test
    fun connectingReachesTheNetwork(): Unit = runBlocking {
        val closedPort = ServerSocket(0).use { it.localPort }
        val config = SmbShareConfig("t", "Test", "127.0.0.1", "", "user", "secret", port = closedPort)

        val failure = SmbjClientAdapter().listDirectory(config, "").exceptionOrNull()

        assertEquals(SmbError.HostUnreachable, (failure as SmbOperationException).error)
    }
}
