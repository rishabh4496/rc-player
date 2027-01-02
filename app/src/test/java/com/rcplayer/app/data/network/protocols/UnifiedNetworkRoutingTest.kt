package com.rcplayer.app.data.network.protocols

import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import com.rcplayer.app.core.model.*
import com.rcplayer.app.data.smb.SmbRepositoryImpl
import com.rcplayer.app.data.smb.SmbjClientAdapter
import org.junit.Assert.*
import org.junit.Test
import java.net.InetAddress
import java.net.ServerSocket
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit

@androidx.annotation.OptIn(UnstableApi::class)
class UnifiedNetworkRoutingTest {
    private val repository = UnifiedNetworkRepository(SmbRepositoryImpl(SmbjClientAdapter()))
    private val entry = NetworkEntry("1", "a.mp4", "TV shows/a+#%?.mp4", false, 98, "http://host/live")

    @Test fun profileUrisRoundTripAndPreserveMetadata() {
        for ((protocol, scheme) in mapOf(
            NetworkProtocol.SMB to "smb", NetworkProtocol.HTTP to "rchttp", NetworkProtocol.WEBDAV to "rchttp",
            NetworkProtocol.FTP to "rcftp", NetworkProtocol.SFTP to "rcsftp",
        )) {
            val host = NetworkHostProfile("my id", "Test", protocol, "host", username = "me", password = "secret")
            val item = repository.toVideoItem(host, entry)
            assertEquals("$scheme://my%20id/TV%20shows/a%2B%23%25%3F.mp4", item.uri)
            assertEquals(Triple(scheme, host.id, entry.fullPath), parseProfileUri(item.uri))
            assertEquals(host.id, item.smbShareId)
            assertEquals(98L, item.sizeBytes)
            assertEquals(if (protocol == NetworkProtocol.SMB) MediaSourceType.SMB else MediaSourceType.NETWORK, item.sourceType)
        }
        assertNull(parseProfileUri("rcftp:///missing"))
        assertNull(parseProfileUri("rchttp://id/%zz"))
    }

    @Test fun publicStreamsStayDirect() {
        val dlna = repository.toVideoItem(NetworkHostProfile("id", "Test", NetworkProtocol.DLNA, "host"), entry)
        assertEquals(entry.streamUri, dlna.uri)
        assertNull(parseProfileUri(dlna.uri))

        for (protocol in listOf(NetworkProtocol.HTTP, NetworkProtocol.RC_SHARE)) {
            val host = NetworkHostProfile("id", "Test", protocol, "host")
            val item = repository.toVideoItem(host, entry)
            assertEquals("rchttp://id/TV%20shows/a%2B%23%25%3F.mp4", item.uri)
            assertEquals(MediaSourceType.NETWORK, item.sourceType)
            assertEquals("id", item.smbShareId)
            assertEquals(Triple("rchttp", "id", "TV shows/a+#%?.mp4"), parseProfileUri(item.uri))
        }
    }

    @Test fun sidecarSubtitleUsesTheSameRouteAsTheVideo() {
        val withSidecar = entry.copy(sidecarPath = "TV shows/a+#%?.srt")
        for ((protocol, prefix) in mapOf(
            NetworkProtocol.SMB to "smb://id/", NetworkProtocol.SFTP to "rcsftp://id/",
            NetworkProtocol.HTTP to "rchttp://id/",
        )) {
            val host = NetworkHostProfile("id", "Test", protocol, "host", port = 80)
            assertEquals(prefix + "TV%20shows/a%2B%23%25%3F.srt", repository.toVideoItem(host, withSidecar).subtitleUri)
            assertNull(repository.toVideoItem(host, entry).subtitleUri)
        }
    }

    @Test fun jellyfinAndPlexPlaybackUrisKeepTokensOutOfRecents() {
        val jellyfin = NetworkHostProfile("jf", "Jellyfin", NetworkProtocol.JELLYFIN, "media",
            password = "jellyfin-secret", authMode = NetworkAuthMode.TOKEN)
        val plex = NetworkHostProfile("plex", "Plex", NetworkProtocol.PLEX, "media",
            password = "plex-secret", authMode = NetworkAuthMode.TOKEN)
        val jellyfinItem = repository.toVideoItem(jellyfin,
            NetworkEntry("movie", "Film", "movie-id", false, durationMs = 10))
        val plexItem = repository.toVideoItem(plex,
            NetworkEntry("movie", "Film", "/library/parts/part-id/file", false, durationMs = 10))

        assertEquals("rchttp://jf/movie-id", jellyfinItem.uri)
        assertEquals("rchttp://plex/library/parts/part-id/file", plexItem.uri)
        assertFalse(jellyfinItem.uri.contains("jellyfin-secret"))
        assertFalse(plexItem.uri.contains("plex-secret"))
        assertEquals(Triple("rchttp", "plex", "library/parts/part-id/file"), parseProfileUri(plexItem.uri))
    }

    @Test fun anonymousFtpSeeksBeforeRetrievingAndClosesControlConnection() {
        val loopback = InetAddress.getByName("127.0.0.1")
        ServerSocket(0, 1, loopback).use { control ->
            ServerSocket(0, 1, loopback).use { data ->
                control.soTimeout = 5000
                data.soTimeout = 5000
                val commands = CompletableFuture.supplyAsync {
                    control.accept().use { socket ->
                        socket.soTimeout = 5000
                        val input = socket.getInputStream().bufferedReader()
                        val output = socket.getOutputStream().bufferedWriter()
                        fun reply(line: String) {
                            output.write(line + "\r\n")
                            output.flush()
                        }
                        reply("220 Ready")
                        val seen = mutableListOf<String>()
                        while (true) {
                            val command = input.readLine() ?: break
                            seen.add(command)
                            when (command) {
                                "USER anonymous" -> reply("230 Welcome")
                                "TYPE I" -> reply("200 Binary")
                                "PASV" -> reply("227 Passive (127,0,0,1,${data.localPort / 256},${data.localPort % 256})")
                                "REST 3" -> reply("350 Restart accepted")
                                "RETR /films/a.mp4" -> {
                                    reply("150 Opening stream")
                                    data.accept().use { it.getOutputStream().write("def".toByteArray()) }
                                    reply("226 Complete")
                                }
                                else -> reply("500 Unexpected command")
                            }
                        }
                        seen
                    }
                }
                val profile = NetworkHostProfile("id", "Test", NetworkProtocol.FTP, "127.0.0.1", control.localPort,
                    allowInsecureTransport = true)
                FtpConnection().use { ftp ->
                    ftp.connect(profile)
                    ftp.retrieve("/films/a.mp4", 3).use { assertEquals("def", it.reader().readText()) }
                }
                assertEquals(listOf("USER anonymous", "TYPE I", "PASV", "REST 3", "RETR /films/a.mp4"),
                    commands.get(6, TimeUnit.SECONDS))
            }
        }
    }

    @Test fun selectsActualDataSourcesByScheme() {
        val smb = FtpDataSource { null }
        val default = SftpDataSource { null }
        val factory = UnifiedNetworkDataSourceFactory({ null }, DataSource.Factory { smb }, DataSource.Factory { default })
        assertSame(smb, factory.sourceFor("smb"))
        assertTrue(factory.sourceFor("rcftp") is FtpDataSource)
        assertTrue(factory.sourceFor("rcsftp") is SftpDataSource)
        assertTrue(factory.sourceFor("rchttp") is AuthHttpDataSource)
        for (scheme in listOf("http", "https", "content", "file")) assertSame(default, factory.sourceFor(scheme))
    }

    @Test fun httpProfilePreservesQueryParametersEndToEndAndOtherSchemesRejectThem() {
        val host = NetworkHostProfile(
            "http-host", "HTTP", NetworkProtocol.HTTP, "media.local", 8080,
            basePath = "/films", allowInsecureTransport = true,
        )
        val queryEntry = NetworkEntry(
            "q1", "movie.mp4", "movie.mp4", false, 42L,
            streamUri = "http://media.local:8080/films/movie.mp4?token=abc%201&v=2",
        )
        val item = repository.toVideoItem(host, queryEntry)
        assertEquals("rchttp://http-host/movie.mp4?token=abc%201&v=2", item.uri)

        val parts = requireNotNull(parseProfileUriWithQuery(item.uri))
        assertEquals(ProfileUriParts("rchttp", "http-host", "movie.mp4", "token=abc%201&v=2"), parts)
        assertEquals(
            "http://media.local:8080/films/movie.mp4?token=abc%201&v=2",
            mediaServerStreamUri(host, parts.path, parts.rawQuery).toASCIIString(),
        )

        assertNull(parseProfileUriWithQuery("smb://id/movie.mp4?token=abc"))
        assertNull(parseProfileUriWithQuery("rcftp://id/movie.mp4?token=abc"))
        assertNull(parseProfileUriWithQuery("rcsftp://id/movie.mp4?token=abc"))
    }

    @Test fun safeRedirectHttpDataSourceStripsCredentialsAcrossOriginRedirects() {
        val loopback = InetAddress.getByName("127.0.0.1")
        ServerSocket(0, 2, loopback).use { originServer ->
            ServerSocket(0, 2, loopback).use { targetServer ->
                originServer.soTimeout = 5000
                targetServer.soTimeout = 5000
                val originHeaders = CompletableFuture.supplyAsync {
                    originServer.accept().use { socket ->
                        val reader = socket.getInputStream().bufferedReader()
                        val lines = generateSequence { reader.readLine() }.takeWhile { it.isNotEmpty() }.toList()
                        socket.getOutputStream().write(
                            ("HTTP/1.1 302 Found\r\nLocation: http://127.0.0.1:${targetServer.localPort}/video.mp4\r\n" +
                                "Content-Length: 0\r\nConnection: close\r\n\r\n").toByteArray(),
                        )
                        lines
                    }
                }
                val targetHeaders = CompletableFuture.supplyAsync {
                    targetServer.accept().use { socket ->
                        val reader = socket.getInputStream().bufferedReader()
                        val lines = generateSequence { reader.readLine() }.takeWhile { it.isNotEmpty() }.toList()
                        socket.getOutputStream().write(
                            ("HTTP/1.1 200 OK\r\nContent-Length: 4\r\nConnection: close\r\n\r\nabcd").toByteArray(),
                        )
                        lines
                    }
                }
                val ds = SafeRedirectHttpDataSource()
                try {
                    assertEquals(
                        4L,
                        ds.openUrl(
                            startUrl = java.net.URL("http://127.0.0.1:${originServer.localPort}/start.mp4"),
                            headers = mapOf(
                                "Authorization" to "Basic secret",
                                "X-Plex-Token" to "plex-secret",
                                "X-Custom" to "keep-me",
                            ),
                        ),
                    )
                    val buf = ByteArray(4)
                    assertEquals(4, ds.read(buf, 0, 4))
                    assertEquals("abcd", String(buf))
                } finally {
                    ds.close()
                }
                val first = originHeaders.get(5, TimeUnit.SECONDS)
                val second = targetHeaders.get(5, TimeUnit.SECONDS)
                assertTrue(first.any { it.equals("Authorization: Basic secret", ignoreCase = true) })
                assertTrue(first.any { it.equals("X-Plex-Token: plex-secret", ignoreCase = true) })
                assertFalse(second.any { it.startsWith("Authorization:", ignoreCase = true) })
                assertFalse(second.any { it.startsWith("X-Plex-Token:", ignoreCase = true) })
                assertTrue(second.any { it.equals("X-Custom: keep-me", ignoreCase = true) })
            }
        }
    }
}
