package com.rcplayer.app.data.network

import com.rcplayer.app.core.model.DiscoveredHost
import com.rcplayer.app.core.model.NetworkHostProfile
import com.rcplayer.app.core.model.NetworkProtocol
import com.rcplayer.app.data.network.protocols.UnifiedNetworkRepository
import com.rcplayer.app.data.smb.SmbRepositoryImpl
import com.rcplayer.app.data.smb.SmbjClientAdapter
import java.net.InetAddress
import java.net.ServerSocket
import java.net.URI
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HostEndpointResolverTest {
    @Test fun resolvesReachableSecondaryIpWhenFirstCandidateIsClosed() = runBlocking {
        ServerSocket(0, 8, InetAddress.getByName("127.0.0.1")).use { server ->
            val profile = profile(
                host = "127.0.0.2",
                port = server.localPort,
                knownHosts = listOf("127.0.0.2", "127.0.0.1"),
            )

            assertEquals("127.0.0.1", HostEndpointResolverImpl().resolveActiveEndpoint(profile, 350))
        }
    }

    @Test fun matchesSavedDeviceByFingerprint() {
        val saved = profile(deviceFingerprint = "FingerPrint-A")
        val discovered = discovered(deviceFingerprint = "fingerprint-a", host = "10.0.0.90")

        assertEquals(saved, HostEndpointResolverImpl().findMatchingProfile(discovered, listOf(saved)))
    }

    @Test fun fingerprintMatchWorksForSmbSharesWithDescriptiveDiscoveryDetail() {
        val saved = profile(
            protocol = NetworkProtocol.SMB,
            port = 445,
            deviceFingerprint = "mac:AA:BB:CC:DD:EE:FF",
            shareName = "Movies",
        )
        val resolver = HostEndpointResolverImpl()

        assertEquals(
            saved,
            resolver.findMatchingProfile(
                discovered(
                    protocol = NetworkProtocol.SMB,
                    port = 445,
                    deviceFingerprint = "mac:AA:BB:CC:DD:EE:FF",
                    host = "10.0.0.90",
                    detail = "Windows / Samba PC · MAC AA:BB:CC:DD:EE:FF",
                ),
                listOf(saved),
            ),
        )
    }

    @Test fun conflictingMacOrFingerprintNeverMatchesOnSharedHostname() {
        val saved = profile(
            host = "10.0.0.10",
            hostname = "raspberrypi",
            macAddress = "AA:BB:CC:DD:EE:01",
            deviceFingerprint = "mac:AA:BB:CC:DD:EE:01",
        )
        val otherDevice = discovered(
            host = "10.0.0.11",
            hostname = "raspberrypi",
            macAddress = "AA:BB:CC:DD:EE:02",
            deviceFingerprint = "mac:AA:BB:CC:DD:EE:02",
        )

        assertNull(HostEndpointResolverImpl().findMatchingProfile(otherDevice, listOf(saved)))
        // withMergedEndpoint also refuses to overwrite conflicting hardware identity
        assertEquals(
            saved,
            saved.withMergedEndpoint(
                newHost = otherDevice.host,
                newFingerprint = otherDevice.deviceFingerprint,
                newHostname = otherDevice.hostname,
                newMac = otherDevice.macAddress,
            ),
        )
    }

    @Test fun matchesSavedDeviceByNormalizedMacAddress() {
        val saved = profile(macAddress = "aa:bb:cc:dd:ee:ff")
        val discovered = discovered(macAddress = "AA:BB:CC:DD:EE:FF", host = "10.0.0.90")

        assertEquals(saved, HostEndpointResolverImpl().findMatchingProfile(discovered, listOf(saved)))
    }

    @Test fun matchesSavedDeviceByHostnameWithoutLocalSuffix() {
        val saved = profile(hostname = "Living-Room.local")
        val discovered = discovered(hostname = "living-room", host = "10.0.0.90")

        assertEquals(saved, HostEndpointResolverImpl().findMatchingProfile(discovered, listOf(saved)))
    }

    @Test fun matchesSavedDeviceByKnownHostOnlyWhenProtocolAndPortMatch() {
        val saved = profile(host = "10.0.0.2", port = 8090, knownHosts = listOf("10.0.0.2", "10.0.0.3"))

        assertEquals(saved, HostEndpointResolverImpl().findMatchingProfile(
            discovered(host = "10.0.0.3", port = 8090), listOf(saved),
        ))
        assertNull(HostEndpointResolverImpl().findMatchingProfile(
            discovered(host = "10.0.0.3", port = 8091), listOf(saved),
        ))
        assertNull(HostEndpointResolverImpl().findMatchingProfile(
            discovered(host = "10.0.0.3", port = 8090, protocol = NetworkProtocol.HTTP), listOf(saved),
        ))
    }

    @Test fun unrelatedDevicesWithOnlyProtocolOrBlankIdentityDoNotMatch() {
        val saved = profile(host = "10.0.0.2", knownHosts = emptyList())
        val discovered = discovered(host = "10.0.0.3")

        assertNull(HostEndpointResolverImpl().findMatchingProfile(discovered, listOf(saved)))
    }

    @Test fun mergesIpAddressesAndFillsMissingMetadataWithoutReplacingPrimaryCredentials() {
        val primary = profile(
            id = "primary",
            displayName = "Primary name",
            host = "10.0.0.1",
            knownHosts = listOf("10.0.0.1", "10.0.0.2"),
            username = "primary-user",
            password = "primary-pass",
            domain = "primary-domain",
        )
        val secondary = profile(
            id = "secondary",
            displayName = "Secondary name",
            host = "10.0.0.3",
            knownHosts = listOf("10.0.0.3", "10.0.0.2"),
            username = "secondary-user",
            password = "secondary-pass",
            domain = "secondary-domain",
            deviceFingerprint = "device-id",
            hostname = "nas.local",
            macAddress = "aa:bb:cc:dd:ee:ff",
        )

        val merged = HostEndpointResolverImpl.mergeProfiles(primary, secondary)

        assertEquals("primary", merged.id)
        assertEquals("Primary name", merged.displayName)
        assertEquals("10.0.0.1", merged.host)
        assertEquals(listOf("10.0.0.1", "10.0.0.2", "10.0.0.3"), merged.knownHosts)
        assertEquals("primary-user", merged.username)
        assertEquals("primary-pass", merged.password)
        assertEquals("primary-domain", merged.domain)
        assertEquals("device-id", merged.deviceFingerprint)
        assertEquals("nas.local", merged.hostname)
        assertEquals("aa:bb:cc:dd:ee:ff", merged.macAddress)
    }

    @Test fun unifiedRepositoryRetriesAClosedPrimaryWithAReachableSavedAddress() = runBlocking {
        ServerSocket(0, 8, InetAddress.getByName("127.0.0.1")).use { server ->
            val serving = Thread({ serveRcShare(server) }, "rc-share-test-server").apply {
                isDaemon = true
                start()
            }
            val updates = mutableListOf<NetworkHostProfile>()
            val repository = UnifiedNetworkRepository(
                SmbRepositoryImpl(SmbjClientAdapter()),
                endpointResolver = HostEndpointResolverImpl(),
                onProfileEndpointUpdated = { updates.add(it) },
            )
            val profile = profile(
                host = "127.0.0.2",
                port = server.localPort,
                protocol = NetworkProtocol.RC_SHARE,
                knownHosts = listOf("127.0.0.2", "127.0.0.1"),
            ).copy(allowInsecureTransport = true)

            try {
                val listing = repository.listDirectory(profile)
                assertTrue(listing.isSuccess)
                assertEquals("sample.mp4", listing.getOrThrow().single().name)
                assertEquals("127.0.0.1", updates.single().host)
                assertEquals("127.0.0.1", updates.single().lastActiveHost)

                assertTrue(repository.testConnection(profile).isSuccess)
                assertEquals(2, updates.size)
            } finally {
                server.close()
                serving.join(1000)
            }
        }
    }

    @Test fun dlnaFailoverRewritesTheControlUrlHost() = runBlocking {
        ServerSocket(0, 8, InetAddress.getByName("127.0.0.1")).use { server ->
            val requestLine = AtomicReference<String>()
            val serving = Thread({ serveDlna(server, requestLine) }, "dlna-test-server").apply {
                isDaemon = true
                start()
            }
            val updates = mutableListOf<NetworkHostProfile>()
            val repository = UnifiedNetworkRepository(
                SmbRepositoryImpl(SmbjClientAdapter()),
                endpointResolver = HostEndpointResolverImpl(),
                onProfileEndpointUpdated = { updates.add(it) },
            )
            val profile = profile(
                host = "127.0.0.2",
                port = server.localPort,
                protocol = NetworkProtocol.DLNA,
                knownHosts = listOf("127.0.0.2", "127.0.0.1"),
            ).copy(controlUrl = "http://127.0.0.2:${server.localPort}/control?source=1")

            try {
                assertTrue(repository.listDirectory(profile).isSuccess)
                assertEquals("POST /control?source=1 HTTP/1.1", requestLine.get())
                assertEquals("127.0.0.1", URI(updates.single().controlUrl).host)
            } finally {
                server.close()
                serving.join(1000)
            }
        }
    }

    private fun profile(
        id: String = "saved",
        displayName: String = "Saved",
        host: String = "10.0.0.2",
        port: Int = 8090,
        protocol: NetworkProtocol = NetworkProtocol.RC_SHARE,
        knownHosts: List<String> = listOf(host),
        deviceFingerprint: String? = null,
        hostname: String? = null,
        macAddress: String? = null,
        username: String = "",
        password: String = "",
        domain: String = "",
        shareName: String = "",
    ) = NetworkHostProfile(
        id = id,
        displayName = displayName,
        protocol = protocol,
        host = host,
        port = port,
        shareName = shareName,
        knownHosts = knownHosts,
        deviceFingerprint = deviceFingerprint,
        hostname = hostname,
        macAddress = macAddress,
        username = username,
        password = password,
        domain = domain,
    )

    private fun discovered(
        host: String = "10.0.0.2",
        port: Int = 8090,
        protocol: NetworkProtocol = NetworkProtocol.RC_SHARE,
        deviceFingerprint: String? = null,
        hostname: String? = null,
        macAddress: String? = null,
        detail: String = "",
    ) = DiscoveredHost(
        id = "discovered",
        displayName = "Discovered",
        host = host,
        port = port,
        protocol = protocol,
        detail = detail,
        deviceFingerprint = deviceFingerprint,
        hostname = hostname,
        macAddress = macAddress,
    )

    private fun serveRcShare(server: ServerSocket) {
        while (!server.isClosed) {
            val socket = try {
                server.accept()
            } catch (_: Exception) {
                return
            }
            socket.use { client ->
                client.soTimeout = 2000
                val input = client.getInputStream().bufferedReader()
                val requestLine = runCatching { input.readLine() }.getOrNull()
                while (requestLine != null && runCatching { input.readLine() }.getOrNull()?.isNotEmpty() == true) Unit
                if (requestLine != null) {
                    val body = """{"videos":[{"id":"v1","title":"sample.mp4","streamUrl":"/stream/v1"}]}"""
                    val response = "HTTP/1.1 200 OK\r\nContent-Type: application/json\r\nContent-Length: ${body.toByteArray().size}\r\nConnection: close\r\n\r\n$body"
                    client.getOutputStream().write(response.toByteArray())
                    client.getOutputStream().flush()
                }
            }
        }
    }

    private fun serveDlna(server: ServerSocket, requestLine: AtomicReference<String>) {
        while (!server.isClosed) {
            val socket = try {
                server.accept()
            } catch (_: Exception) {
                return
            }
            socket.use { client ->
                client.soTimeout = 2000
                val input = client.getInputStream().bufferedReader()
                val line = runCatching { input.readLine() }.getOrNull()
                while (line != null && runCatching { input.readLine() }.getOrNull()?.isNotEmpty() == true) Unit
                if (line != null) {
                    requestLine.set(line)
                    val body = "<s:Envelope><s:Body><u:BrowseResponse><Result><![CDATA[<DIDL-Lite/>]]></Result></u:BrowseResponse></s:Body></s:Envelope>"
                    val response = "HTTP/1.1 200 OK\r\nContent-Type: text/xml\r\nContent-Length: ${body.toByteArray().size}\r\nConnection: close\r\n\r\n$body"
                    client.getOutputStream().write(response.toByteArray())
                    client.getOutputStream().flush()
                }
            }
        }
    }
}
