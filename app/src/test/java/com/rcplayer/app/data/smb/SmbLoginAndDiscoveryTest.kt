package com.rcplayer.app.data.smb

import com.rcplayer.app.core.model.SmbError
import com.rcplayer.app.core.model.DiscoveredHost
import com.rcplayer.app.core.model.NetworkProtocol
import com.rcplayer.app.data.network.discovery.computeSubnetProbeIps
import com.rcplayer.app.data.network.discovery.boundedWsdAddresses
import com.rcplayer.app.data.network.discovery.isValidWsdMetadataUrl
import com.rcplayer.app.data.network.discovery.parseWsdComputerName
import com.rcplayer.app.data.network.discovery.parseWsdProbeMatch
import com.rcplayer.app.data.network.discovery.probeSmbServer
import com.rcplayer.app.data.network.discovery.visibleHosts
import com.rcplayer.app.data.network.discovery.wsdRemainingTimeoutMs
import com.rcplayer.app.data.network.discovery.WSD_MAX_XADDRS
import com.rcplayer.app.data.network.discovery.WSD_METADATA_TOTAL_TIMEOUT_MS
import java.net.URL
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
            "<soap:Envelope xmlns:soap=\"urn:soap\" xmlns:wsd=\"urn:wsd\" xmlns:wsa=\"urn:wsa\">" +
                "<wsd:ProbeMatches><wsd:ProbeMatch><wsa:EndpointReference>" +
                "<wsa:Address>urn:uuid:abc</wsa:Address></wsa:EndpointReference>" +
                "<wsd:XAddrs>http://192.168.1.4:5357/abc/</wsd:XAddrs></wsd:ProbeMatch></wsd:ProbeMatches></soap:Envelope>",
        )!!
        assertEquals("urn:uuid:abc", match.endpoint)
        assertEquals(listOf("http://192.168.1.4:5357/abc/"), match.addresses)
        assertEquals("DESKTOP-1", parseWsdComputerName(
            "<pub:Computer xmlns:pub=\"urn:pub\">DESKTOP-1/Workgroup:WORKGROUP</pub:Computer>",
        ))
        assertNull(parseWsdProbeMatch("<soap:Envelope/>"))
    }

    @Test fun parsesOnlyMatchingWsDiscoveryFieldsAndSplitsAllWhitespace() {
        val match = parseWsdProbeMatch(
            "<s:Envelope xmlns:s=\"urn:soap\" xmlns:d=\"urn:discovery\" xmlns:a=\"urn:addressing\">" +
                "<s:Body><d:ProbeMatches><d:ProbeMatch><a:EndpointReference>" +
                "<a:Address>urn:uuid:right</a:Address></a:EndpointReference><d:XAddrs>" +
                "http://192.168.1.4/a\t http://192.168.1.4/b\nhttps://192.168.1.4/c" +
                "</d:XAddrs></d:ProbeMatch></d:ProbeMatches></s:Body></s:Envelope>",
        )!!
        assertEquals("urn:uuid:right", match.endpoint)
        assertEquals(listOf("http://192.168.1.4/a", "http://192.168.1.4/b"), match.addresses)
        assertNull(parseWsdComputerName("<!DOCTYPE x [<!ENTITY name SYSTEM 'file:///etc/passwd'>]>" +
            "<Computer>&name;</Computer>"))
    }

    @Test fun boundsMetadataAddressesAndRejectsUnsafeUrls() {
        assertEquals(WSD_MAX_XADDRS, boundedWsdAddresses((1..(WSD_MAX_XADDRS + 3)).map { "http://192.168.1.4/$it" }).size)
        assertTrue(isValidWsdMetadataUrl(URL("http://192.168.1.4:5357/metadata"), "192.168.1.4"))
        assertFalse(isValidWsdMetadataUrl(URL("http://user@192.168.1.4:5357/metadata"), "192.168.1.4"))
        assertFalse(isValidWsdMetadataUrl(URL("http://192.168.1.5:5357/metadata"), "192.168.1.4"))
        assertFalse(isValidWsdMetadataUrl(URL("https://192.168.1.4:5357/metadata"), "192.168.1.4"))
        assertEquals(WSD_METADATA_TOTAL_TIMEOUT_MS, wsdRemainingTimeoutMs(100, 100, WSD_METADATA_TOTAL_TIMEOUT_MS))
        assertEquals(1_000L, wsdRemainingTimeoutMs(100, 2_100, WSD_METADATA_TOTAL_TIMEOUT_MS))
        assertEquals(0L, wsdRemainingTimeoutMs(100, 3_100, WSD_METADATA_TOTAL_TIMEOUT_MS))
    }

    @Test fun smbSessionPolicySeparatesAuthenticationAndConnectionFailures() {
        assertTrue(isSmbAuthenticationRefusal(SmbError.AuthFailed))
        assertTrue(isSmbAuthenticationRefusal(SmbError.AccessDenied("Movies")))
        assertFalse(shouldRetireSmbSession(SmbError.AccessDenied("Movies")))
        assertTrue(shouldRetireSmbSession(SmbError.Disconnected("lost")))
        assertTrue(smbSessionExpired(1_000L, 3_000L, 2_000L))
        assertFalse(smbSessionExpired(1_000L, 2_999L, 2_000L))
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
