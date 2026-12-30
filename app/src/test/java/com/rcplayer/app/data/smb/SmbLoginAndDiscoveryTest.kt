package com.rcplayer.app.data.smb

import com.rcplayer.app.core.model.DiscoveredHost
import com.rcplayer.app.core.model.NetworkProtocol
import com.rcplayer.app.data.network.discovery.computeSubnetProbeIps
import com.rcplayer.app.data.network.discovery.parseWsdComputerName
import com.rcplayer.app.data.network.discovery.parseWsdProbeMatch
import com.rcplayer.app.data.network.discovery.probeSmbServer
import com.rcplayer.app.data.network.discovery.visibleHosts
import java.net.ServerSocket
import kotlin.concurrent.thread
import org.junit.Assert.*
import org.junit.Test

class SmbLoginAndDiscoveryTest {
    @Test fun acceptsDomainTypedIntoUsername() {
        assertEquals("sam" to "WORK", smbLogin("WORK\\sam", ""))
        assertEquals("sam" to "", smbLogin(".\\sam", ""))
        assertEquals("sam" to "HOME", smbLogin("WORK\\sam", "HOME"))
        assertEquals("a@b.com" to "", smbLogin(" a@b.com ", ""))
    }

    @Test fun blankShareTakesTheShareFromThePath() {
        assertEquals("Movies" to "a/b.mkv", splitSharePath("", "Movies/a/b.mkv"))
        assertEquals("Movies" to "", splitSharePath("", "Movies"))
        assertEquals("Media" to "Movies/a.mkv", splitSharePath("Media", "Movies/a.mkv"))
    }

    /** A port that accepts connections but does not speak SMB must not become a device. */
    @Test fun openPortWithoutSmbIsNotADevice() {
        ServerSocket(0).use { server ->
            val answer = thread {
                server.accept().use { it.getOutputStream().write("HTTP/1.1 400 Bad Request\r\n\r\n".toByteArray()) }
            }
            assertNull(probeSmbServer("127.0.0.1", server.localPort, 500, 500))
            answer.join()
        }
    }

    @Test fun silentOpenPortIsNotADevice() {
        ServerSocket(0).use { assertNull(probeSmbServer("127.0.0.1", it.localPort, 500, 300)) }
    }

    @Test fun scansTheWholeSubnetUpToSlash22() {
        assertEquals(253, computeSubnetProbeIps("192.168.1.10").size)
        val wide = computeSubnetProbeIps("192.168.1.10", 23)
        assertEquals(509, wide.size)
        assertTrue("192.168.0.5" in wide)
        assertEquals(1021, computeSubnetProbeIps("10.1.2.3", 8).size)
        assertEquals(listOf("192.168.1.9"), computeSubnetProbeIps("192.168.1.10", 30))
    }

    @Test fun readsWindowsDiscoveryReplies() {
        val match = parseWsdProbeMatch(
            "<soap:Envelope><wsd:ProbeMatches><wsd:ProbeMatch><wsa:EndpointReference>" +
                "<wsa:Address>urn:uuid:abc</wsa:Address></wsa:EndpointReference>" +
                "<wsd:XAddrs>http://192.168.1.4:5357/abc/</wsd:XAddrs></wsd:ProbeMatch></wsd:ProbeMatches></soap:Envelope>",
        )!!
        assertEquals("urn:uuid:abc", match.endpoint)
        assertEquals(listOf("http://192.168.1.4:5357/abc/"), match.addresses)
        assertEquals("DESKTOP-1", parseWsdComputerName("<pub:Computer>DESKTOP-1/Workgroup:WORKGROUP</pub:Computer>"))
        assertNull(parseWsdProbeMatch("<soap:Envelope/>"))
    }

    @Test fun smbComputerHidesItsOtherServices() {
        fun host(ip: String, protocol: NetworkProtocol) =
            DiscoveredHost("$protocol:$ip", ip, ip, protocol.defaultPort, protocol)
        val shown = visibleHosts(
            listOf(
                host("1", NetworkProtocol.SFTP), host("1", NetworkProtocol.SMB),
                host("1", NetworkProtocol.RC_SHARE), host("2", NetworkProtocol.DLNA),
            ),
        )
        assertEquals(
            listOf("SMB:1", "RC_SHARE:1", "DLNA:2"), shown.map { it.id },
        )
    }
}
