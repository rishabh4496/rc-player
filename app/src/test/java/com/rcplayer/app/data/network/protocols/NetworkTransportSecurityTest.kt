package com.rcplayer.app.data.network.protocols

import com.jcraft.jsch.HostKeyRepository
import com.rcplayer.app.core.model.NetworkHostProfile
import com.rcplayer.app.core.model.NetworkProtocol
import java.io.IOException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class NetworkTransportSecurityTest {
    @Test fun unknownAndChangedSshKeysAreRejectedByThePinRepository() {
        val knownKey = byteArrayOf(1, 2, 3, 4)
        val changedKey = byteArrayOf(4, 3, 2, 1)
        val fingerprint = sshHostKeyFingerprint(knownKey)

        val firstConnection = SshHostKeyPinRepository(null)
        assertEquals(HostKeyRepository.NOT_INCLUDED, firstConnection.check("server", knownKey))
        assertEquals(fingerprint, firstConnection.observedFingerprint)
        assertTrue(SftpHostKeyTrustException("server", 22, fingerprint).message!!.contains(fingerprint))

        val pinned = SshHostKeyPinRepository(fingerprint)
        assertEquals(HostKeyRepository.OK, pinned.check("server", knownKey))
        assertEquals(HostKeyRepository.CHANGED, pinned.check("server", changedKey))
        val received = requireNotNull(pinned.observedFingerprint)
        val mismatch = SftpHostKeyMismatchException("server", 22, fingerprint, received)
        assertTrue(mismatch.message!!.contains("Connection rejected"))
        assertTrue(mismatch.message!!.contains(received))
        assertFalse(fingerprint == received)
    }

    @Test fun plainFtpIsStoppedBeforeAnySocketOrCredentialUseWithoutOptIn() {
        val profile = NetworkHostProfile("id", "Test", NetworkProtocol.FTP, "127.0.0.1", 1)

        val error = assertThrows(IOException::class.java) { FtpConnection().connect(profile) }

        assertTrue(error.message.orEmpty().contains("username, password, and media without encryption"))
        assertTrue(error.message.orEmpty().contains("FTPS"))
    }

    @Test fun httpProfileRequiresOptInOnlyWhenHttpsIsNotEnabled() {
        val profile = NetworkHostProfile("id", "Test", NetworkProtocol.WEBDAV, "server")

        val error = assertThrows(IOException::class.java) { profile.requireSecureOrOptedIn() }
        assertTrue(error.message.orEmpty().contains("Unencrypted HTTP is disabled"))
        profile.copy(allowInsecureTransport = true).requireSecureOrOptedIn()
        profile.copy(useHttps = true).requireSecureOrOptedIn()
    }
}
