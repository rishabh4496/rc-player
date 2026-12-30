package com.rcplayer.app.data.network.discovery

import com.rcplayer.app.core.model.NetworkProtocol
import org.junit.Assert.*
import org.junit.Test

class LanDiscoveryParserTest {
    private val location = "http://192.168.1.3:8200/upnp/device.xml"

    @Test fun findsLocationIgnoringHeaderCase() {
        assertEquals(location, parseSsdpResponse("HTTP/1.1 200 OK\r\nLoCaTiOn: $location \r\n\r\n"))
        assertNull(parseSsdpResponse("X-Location: $location"))
        assertNull(parseSsdpResponse("LOCATION: file:///etc/passwd"))
    }

    @Test fun resolvesContentDirectoryAgainstDescription() {
        val xml = """
            <root xmlns="urn:schemas-upnp-org:device-1-0"><device>
              <friendlyName>Den &amp; TV</friendlyName><serviceList>
              <service><serviceType>ConnectionManager</serviceType><controlURL>/wrong</controlURL></service>
              <service><serviceType>urn:schemas-upnp-org:service:ContentDirectory:1</serviceType>
              <controlURL>control</controlURL></service></serviceList></device></root>
        """.trimIndent()
        val host = requireNotNull(parseUpnpDeviceDescription(location, xml))
        assertEquals("Den & TV", host.displayName)
        assertEquals("192.168.1.3", host.host)
        assertEquals(8200, host.port)
        assertEquals(NetworkProtocol.DLNA, host.protocol)
        assertEquals("http://192.168.1.3:8200/upnp/control", host.controlUrl)
        assertNull(parseUpnpDeviceDescription(location, xml.replace("ContentDirectory", "RenderingControl")))
    }

    @Test fun limitsCandidatesToOtherUsableAddressesInSubnet() {
        val ips = computeSubnetProbeIps("10.0.2.15")
        assertEquals(253, ips.size)
        assertEquals((1..254).filter { it != 15 }.map { "10.0.2.$it" }.toSet(), ips.toSet())
        assertTrue(computeSubnetProbeIps("192.168.300.1").isEmpty())
    }
}
