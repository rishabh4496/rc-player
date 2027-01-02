package com.rcplayer.app.data.network.discovery

import com.rcplayer.app.core.model.NetworkProtocol
import com.rcplayer.app.core.model.DiscoveredHost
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
              <friendlyName>Den &amp; TV</friendlyName><manufacturer>Acme Media</manufacturer>
              <modelName>Living Room</modelName><UDN>uuid:media-room-42</UDN><serviceList>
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
        assertEquals("udn:uuid:media-room-42", host.deviceFingerprint)
        assertEquals("Acme Media Living Room", host.deviceTypeHint)
        assertEquals("Acme Media Living Room", host.detail)
        assertEquals("Den & TV", host.hostname)
        assertNull(parseUpnpDeviceDescription(location, xml.replace("ContentDirectory", "RenderingControl")))
    }

    @Test fun rejectsUpnpDescriptionWithCrossHostControlOrUrlBase() {
        val crossControl = """
            <root xmlns="urn:schemas-upnp-org:device-1-0"><device>
              <friendlyName>Evil</friendlyName><serviceList>
              <service><serviceType>urn:schemas-upnp-org:service:ContentDirectory:1</serviceType>
              <controlURL>http://192.168.1.1:80/admin</controlURL></service></serviceList></device></root>
        """.trimIndent()
        assertNull(parseUpnpDeviceDescription(location, crossControl))

        val crossBase = """
            <root xmlns="urn:schemas-upnp-org:device-1-0">
              <URLBase>http://192.168.1.1:80/</URLBase>
              <device><friendlyName>Evil</friendlyName><serviceList>
              <service><serviceType>urn:schemas-upnp-org:service:ContentDirectory:1</serviceType>
              <controlURL>/control</controlURL></service></serviceList></device></root>
        """.trimIndent()
        val parsed = requireNotNull(parseUpnpDeviceDescription(location, crossBase))
        assertEquals("192.168.1.3", parsed.host)
        assertEquals("http://192.168.1.3:8200/control", parsed.controlUrl)
    }

    @Test fun limitsCandidatesToOtherUsableAddressesInSubnet() {
        val ips = computeSubnetProbeIps("10.0.2.15")
        assertEquals(253, ips.size)
        assertEquals((1..254).filter { it != 15 }.map { "10.0.2.$it" }.toSet(), ips.toSet())
        assertTrue(computeSubnetProbeIps("192.168.300.1").isEmpty())
    }

    @Test fun buildsAndParsesNbnsNodeStatusWithNamesAndHardwareAddress() {
        val request = buildNbnsNodeStatusRequest(0x1234)
        assertEquals(50, request.size)
        assertEquals(0x12, request[0].toInt() and 0xff)
        assertEquals(0x34, request[1].toInt() and 0xff)
        assertEquals(1, request[5].toInt() and 0xff)
        assertEquals(0x21, request[request.size - 3].toInt() and 0xff)
        assertEquals(1, request[request.size - 1].toInt() and 0xff)
        assertEquals("CKAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA", String(request, 13, 32, Charsets.US_ASCII))

        val response = nbnsNodeStatusResponse()
        val identity = requireNotNull(parseNbnsNodeStatusResponse(response))
        assertEquals("RISHABH-LAPTOP", identity.hostname)
        assertEquals("WORKGROUP", identity.workgroup)
        assertEquals("AA:BB:CC:DD:EE:FF", identity.macAddress)
    }

    @Test fun extractsServerGuidFromSmb2NegotiateResponse() {
        val response = ByteArray(4 + 64 + 65)
        response[0] = 0
        response[1] = 0
        response[2] = 0
        response[3] = 129.toByte()
        val header = 4
        response[header] = 0xFE.toByte()
        response[header + 1] = 'S'.code.toByte()
        response[header + 2] = 'M'.code.toByte()
        response[header + 3] = 'B'.code.toByte()
        response[header + 4] = 64
        response[header + 12] = 0
        response[header + 13] = 0
        response[header + 16] = 1
        response[header + 64] = 65
        byteArrayOf(0x00, 0x11, 0x22, 0x33, 0x44, 0x55, 0x66, 0x77,
            0x88.toByte(), 0x99.toByte(), 0xaa.toByte(), 0xbb.toByte(),
            0xcc.toByte(), 0xdd.toByte(), 0xee.toByte(), 0xff.toByte())
            .copyInto(response, header + 72)

        assertEquals("00112233-4455-6677-8899-aabbccddeeff", parseSmb2NegotiateServerGuid(response))
        val request = buildSmb2NegotiateRequest()
        assertEquals(112, request.size)
        assertEquals(0xFE, request[4].toInt() and 0xff)
        assertArrayEquals(byteArrayOf(0x02, 0x02, 0x10, 0x02, 0x00, 0x03, 0x02, 0x03),
            request.copyOfRange(104, 112))
    }

    @Test fun parsesRcShareInfoIdentityFields() {
        val info = requireNotNull(parseRcShareInfo(
            """{"deviceId":"rc-123","deviceName":"RC Player Den","model":"Pixel","port":8090}""",
        ))
        assertEquals("rc-123", info.deviceId)
        assertEquals("RC Player Den", info.deviceName)
        assertEquals("Pixel", info.model)
        assertEquals(8090, info.port)
    }

    @Test fun keepsRichDiscoveryFieldsAndPrefersHardwareFingerprintWhenMerging() {
        val ssdp = DiscoveredHost(
            id = "SMB:192.168.1.8:445", displayName = "Media Room", host = "192.168.1.8", port = 445,
            protocol = NetworkProtocol.SMB, controlUrl = "http://192.168.1.8/device.xml",
            hostname = "MediaRoom", deviceTypeHint = "Acme Server", deviceFingerprint = "udn:uuid:room",
        )
        val probe = DiscoveredHost(
            id = "SMB:192.168.1.8:445", displayName = "RISHABH-LAPTOP", host = "192.168.1.8", port = 445,
            protocol = NetworkProtocol.SMB, detail = "Windows / Samba PC · MAC AA:BB:CC:DD:EE:FF",
            hostname = "RISHABH-LAPTOP", deviceTypeHint = "Windows / Samba PC",
            macAddress = "AA:BB:CC:DD:EE:FF", deviceFingerprint = "mac:AA:BB:CC:DD:EE:FF",
        )

        val merged = mergeDiscoveredHosts(ssdp, probe)
        assertNotEquals(merged.host, merged.displayName)
        assertEquals("http://192.168.1.8/device.xml", merged.controlUrl)
        assertEquals("AA:BB:CC:DD:EE:FF", merged.macAddress)
        assertEquals("mac:AA:BB:CC:DD:EE:FF", merged.deviceFingerprint)
        assertEquals("RISHABH-LAPTOP", merged.hostname)
    }

    @Test fun identityFingerprintUsesTheStrongestAvailableHardwareIdentifier() {
        val identity = DeviceIdentity(
            friendlyName = "RISHABH-LAPTOP", hostname = "RISHABH-LAPTOP", workgroup = "WORKGROUP",
            macAddress = "AA:BB:CC:DD:EE:FF", smbServerGuid = "00112233-4455-6677-8899-aabbccddeeff",
            rcDeviceId = "rc-123", deviceTypeHint = "Windows / Samba PC", netbiosHostname = "RISHABH-LAPTOP",
        )
        assertEquals("mac:AA:BB:CC:DD:EE:FF", identity.deviceFingerprint)
        assertEquals("nbns:RISHABH-LAPTOP", identity.copy(macAddress = null, smbServerGuid = null,
            rcDeviceId = null).deviceFingerprint)
        assertEquals("host:media-box", identity.copy(friendlyName = "media-box", hostname = "media-box",
            workgroup = null, macAddress = null, smbServerGuid = null, rcDeviceId = null,
            netbiosHostname = null).deviceFingerprint)
    }

    private fun nbnsNodeStatusResponse(): ByteArray {
        val questionName = byteArrayOf(32) + "CKAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA".encodeToByteArray() + byteArrayOf(0)
        val names = listOf("RISHABH-LAPTOP" to 0x0000, "WORKGROUP" to 0x8000)
        val rdata = buildList<Byte> {
            add(2)
            names.forEachIndexed { index, (name, flags) ->
                val padded = name.padEnd(15, ' ').encodeToByteArray()
                addAll(padded.toList())
                add(if (index == 0) 0 else 0)
                add((flags shr 8).toByte())
                add(flags.toByte())
            }
            addAll(byteArrayOf(0xaa.toByte(), 0xbb.toByte(), 0xcc.toByte(), 0xdd.toByte(), 0xee.toByte(), 0xff.toByte()).toList())
            repeat(46) { add(0) }
        }
        val answer = byteArrayOf(0xc0.toByte(), 0x0c, 0, 0x21, 0, 1, 0, 0, 0, 0,
            (rdata.size shr 8).toByte(), rdata.size.toByte()) + rdata
        return byteArrayOf(0x12, 0x34, 0x85.toByte(), 0x80.toByte(), 0, 1, 0, 1, 0, 0, 0, 0) +
            questionName + byteArrayOf(0, 0x21, 0, 1) + answer
    }
}
