package com.rcplayer.app.platform

import com.rcplayer.app.core.model.MediaSourceType
import java.io.IOException
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.atomic.AtomicInteger
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

private data class Reply(val code: Int, val body: String = "", val location: String? = null)

/** A tiny loopback HTTP/1.1 server: one reply per path, unknown paths get 404, and it counts requests. */
private class FakeServer(private val routes: Map<String, Reply>) : AutoCloseable {
    val hits = AtomicInteger()
    private val socket = ServerSocket(0, 50, InetAddress.getByName("127.0.0.1"))
    val port: Int = socket.localPort

    init {
        Thread {
            while (!socket.isClosed) {
                val client = try {
                    socket.accept()
                } catch (error: IOException) {
                    break
                }
                client.use(::handle)
            }
        }.apply { isDaemon = true }.start()
    }

    private fun handle(client: Socket) {
        val reader = client.getInputStream().bufferedReader(Charsets.ISO_8859_1)
        val requestLine = reader.readLine() ?: return
        while (true) {
            val header = reader.readLine()
            if (header.isNullOrEmpty()) break
        }
        hits.incrementAndGet()
        val path = requestLine.split(' ').getOrElse(1) { "/" }
        val reply = routes[path] ?: Reply(404, "not found")
        val body = reply.body.toByteArray(Charsets.UTF_8)
        val head = buildString {
            append("HTTP/1.1 ${reply.code} Test\r\n")
            reply.location?.let { append("Location: $it\r\n") }
            append("Content-Length: ${body.size}\r\n")
            append("Connection: close\r\n\r\n")
        }
        client.getOutputStream().apply {
            write(head.toByteArray(Charsets.ISO_8859_1))
            write(body)
            flush()
        }
    }

    override fun close() {
        socket.close()
    }
}

/** Drives [loadM3uPlaylist] against loopback servers. The second server is a different origin. */
class PlaylistFetchTest {
    private lateinit var elsewhere: FakeServer
    private lateinit var server: FakeServer
    private lateinit var root: String
    private lateinit var elsewhereRoot: String

    @Before
    fun startServers() {
        elsewhere = FakeServer(mapOf("/list.m3u" to Reply(200, "#EXTM3U\nx.mp4\n")))
        elsewhereRoot = "http://127.0.0.1:${elsewhere.port}"
        server = FakeServer(
            mapOf(
                "/list.m3u" to Reply(200, "#EXTM3U\n#EXTINF:-1,First\nzeta.mp4\nalpha.mp4\n\nmid.mkv\nnotes.txt\n"),
                "/same-origin.m3u" to Reply(302, location = "/list.m3u"),
                "/redirect/start.m3u" to Reply(302, location = "/nested/next.m3u"),
                "/nested/next.m3u" to Reply(302, location = "final/list.m3u"),
                "/nested/final/list.m3u" to Reply(200, "#EXTM3U\nmovie.mp4\n"),
                "/elsewhere.m3u" to Reply(302, location = "$elsewhereRoot/list.m3u"),
                "/cross-entries.m3u" to Reply(200, "$elsewhereRoot/list.m3u\n"),
                "/missing.m3u" to Reply(404, "gone"),
                "/empty.m3u" to Reply(200, "#EXTM3U\n"),
            ),
        )
        root = "http://127.0.0.1:${server.port}"
    }

    @After
    fun stopServers() {
        server.close()
        elsewhere.close()
    }

    @Test
    fun queuesEntriesInFileOrderAsNetworkItems() {
        val result = loadM3uPlaylist("$root/list.m3u") as M3uLoadResult.Loaded
        assertEquals(listOf("$root/zeta.mp4", "$root/alpha.mp4", "$root/mid.mkv"), result.items.map { it.uri })
        assertEquals(listOf("First", "alpha", "mid"), result.items.map { it.title })
        assertTrue(result.items.all { it.sourceType == MediaSourceType.NETWORK })
        assertEquals(1, result.skipped)
    }

    @Test
    fun followsRedirectsThatStayOnTheSameOrigin() {
        val result = loadM3uPlaylist("$root/same-origin.m3u") as M3uLoadResult.Loaded
        assertEquals(3, result.items.size)
    }

    @Test
    fun resolvesChainedRelativeRedirectsFromTheCurrentPlaylistUrl() {
        val result = loadM3uPlaylist("$root/redirect/start.m3u") as M3uLoadResult.Loaded
        assertEquals(listOf("$root/nested/final/movie.mp4"), result.items.map { it.uri })
    }

    @Test
    fun refusesRedirectsToAnotherOriginWithoutContactingIt() {
        val result = loadM3uPlaylist("$root/elsewhere.m3u")
        assertTrue(result is M3uLoadResult.Failed)
        assertEquals(0, elsewhere.hits.get())
    }

    @Test
    fun refusesEntriesOnAnotherOriginWithoutContactingIt() {
        val result = loadM3uPlaylist("$root/cross-entries.m3u")
        assertTrue(result is M3uLoadResult.Failed)
        assertEquals(0, elsewhere.hits.get())
    }

    @Test
    fun reportsHttpErrorsAndPlaylistsWithNothingToPlay() {
        assertEquals(
            "The playlist server returned HTTP 404.",
            (loadM3uPlaylist("$root/missing.m3u") as M3uLoadResult.Failed).message,
        )
        assertEquals(
            "This playlist has no videos RC Player can open.",
            (loadM3uPlaylist("$root/empty.m3u") as M3uLoadResult.Failed).message,
        )
    }

    @Test
    fun refusesLinksThatCarryCredentialsWithoutSendingThem() {
        val result = loadM3uPlaylist("http://user:secret@127.0.0.1:${server.port}/list.m3u")
        assertTrue(result is M3uLoadResult.Failed)
        assertFalse((result as M3uLoadResult.Failed).message.contains("secret"))
        assertEquals(0, server.hits.get())
    }
}
