package com.rcplayer.app.core.model

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NetworkHostSourceTest {
    private val nas = NetworkHostProfile(
        id = "nas", displayName = "NAS", protocol = NetworkProtocol.SMB, host = "192.168.1.5", shareName = "media",
    )

    @Test fun renamingOrStarringKeepsTheSameFiles() {
        assertTrue(nas.servesSameFilesAs(nas.copy(displayName = "Attic", isFavorite = true, macAddress = "AA")))
    }

    @Test fun anotherAddressShareOrAccountDoesNot() {
        assertFalse(nas.servesSameFilesAs(nas.copy(host = "192.168.1.9")))
        assertFalse(nas.servesSameFilesAs(nas.copy(lastActiveHost = "192.168.1.9")))
        assertFalse(nas.servesSameFilesAs(nas.copy(shareName = "backup")))
        assertFalse(nas.servesSameFilesAs(nas.copy(username = "guest")))
    }
}
