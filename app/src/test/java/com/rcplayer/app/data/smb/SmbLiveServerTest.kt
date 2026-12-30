package com.rcplayer.app.data.smb

import com.rcplayer.app.core.model.SmbError
import com.rcplayer.app.core.model.SmbOperationException
import com.rcplayer.app.core.model.SmbShareConfig
import com.rcplayer.app.data.network.discovery.probeSmbServer
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test

/**
 * Runs against a real SMB server when RC_SMB_TEST_HOST is set. With RC_SMB_TEST_USER and
 * RC_SMB_TEST_PASS it also signs in, lists the shares and browses the first one.
 */
class SmbLiveServerTest {
    private val host = System.getenv("RC_SMB_TEST_HOST")
    private val user = System.getenv("RC_SMB_TEST_USER")
    private val adapter = SmbjClientAdapter()
    private fun config(username: String, password: String) =
        SmbShareConfig("t", "Test", host!!, "", username, password)

    @Test fun answersTheDiscoveryProbe() {
        assumeTrue(host != null)
        assertNotNull(probeSmbServer(host!!))
    }

    @Test fun unknownAccountIsReportedAsAuthFailure(): Unit = runBlocking {
        assumeTrue(host != null)
        // A name that matches no account, so no real account can be locked out.
        val failure = adapter.listDirectory(config("rcplayer-no-such-user", "wrong"), "").exceptionOrNull()
        println("server said: ${failure?.message}")
        assertEquals(SmbError.AuthFailed, (failure as SmbOperationException).error)
    }

    @Test fun signsInListsSharesAndBrowses(): Unit = runBlocking {
        assumeTrue(host != null && user != null)
        val login = config(user!!, System.getenv("RC_SMB_TEST_PASS").orEmpty())
        val shares = adapter.listDirectory(login, "").getOrThrow()
        assertTrue(shares.isNotEmpty())
        adapter.listDirectory(login, shares.first().name).getOrThrow()
    }
}
