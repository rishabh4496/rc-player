package com.rcplayer.app.data.network.discovery

import com.rcplayer.app.core.model.NetworkProtocol
import org.junit.Assert.assertEquals
import org.junit.Test

class LanRouteTest {
    private var udpBound = 0
    private val unused = LanRoute(
        socket = { error("the machine was asked again") },
        bind = { udpBound++ },
        open = { error("the machine was asked again") },
    )

    @Test fun identityReusesTheAnswerThatProvedTheMachineIsThere() {
        val smb = probeHostIdentity("127.0.0.1", 445, NetworkProtocol.SMB, null, unused, SmbProbe("guid-1"))
        assertEquals("guid-1", smb.smbServerGuid)
        // The name lookup goes out through the route too.
        assertEquals(1, udpBound)

        val share = probeHostIdentity(
            "127.0.0.1", 8090, NetworkProtocol.RC_SHARE, null, unused,
            knownShare = RcShareInfo("id-1", "Living room", "Pad", 8090),
        )
        assertEquals("Living room", share.friendlyName)
        assertEquals("id-1", share.rcDeviceId)
    }
}
