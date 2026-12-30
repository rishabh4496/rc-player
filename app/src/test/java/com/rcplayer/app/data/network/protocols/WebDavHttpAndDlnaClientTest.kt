package com.rcplayer.app.data.network.protocols

import com.rcplayer.app.core.model.*
import java.lang.reflect.Proxy
import java.io.InputStream
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.*
import org.junit.Test
import java.net.InetSocketAddress

class WebDavHttpAndDlnaClientTest {
    private val server = TestHttpServer()
    private val root = "http://127.0.0.1:${server.port}"
    private val client = WebDavHttpProtocolClient()

    private fun profile(protocol: NetworkProtocol) =
        NetworkHostProfile("id", "Test", protocol, "127.0.0.1", server.port)

    @After fun stop() = server.stop()

    private fun HttpExchange.reply(body: String, status: Int = 200) {
        send(status, body.toByteArray())
    }

    @Test fun davRequiresDepthAndBasicAuthAndSkipsSelf() = runBlocking {
        server.createContext("/dav/") {
            when {
                it.requestMethod != "PROPFIND" || it.header("Depth") != "1" -> it.reply("", 405)
                it.header("Authorization") != "Basic dTpw" -> it.reply("", 401)
                else -> it.reply("""<d:multistatus xmlns:d="DAV:">
                    <d:response><d:href>/dav/</d:href><d:collection/></d:response>
                    <d:response><d:href>/dav/TV/</d:href><d:collection /></d:response>
                    <d:response><d:href>$root/dav/A%20B.MKV</d:href><d:getcontentlength>42</d:getcontentlength></d:response>
                    <d:response><d:href>/dav/art.png</d:href></d:response></d:multistatus>""", 207)
            }
        }
        val dav = profile(NetworkProtocol.WEBDAV).copy(basePath = "/dav")
        val error = client.listDirectory(dav).exceptionOrNull()
        assertTrue(error?.message.orEmpty().contains("auth", true))
        val entries = client.listDirectory(dav.copy(username = "u", password = "p")).getOrThrow()
        assertEquals(listOf("TV", "A B.MKV"), entries.map { it.name })
        assertTrue(entries.first().isDirectory)
        assertEquals(42L, entries.last().sizeBytes)
        assertEquals("A B.MKV", entries.last().fullPath)
    }

    @Test fun htmlAndShareFallbackResolveEncodedLinks() = runBlocking {
        server.createContext("/api/videos") { it.reply("", 404) }
        server.createContext("/films/") {
            it.reply("""<a href="../">up</a><a href='TV shows/'>TV</a><a href="a+b%20c.mp4">play</a>
                <a href="notes.txt">notes</a><a href="?sort=date">sort</a>""")
        }
        for (type in listOf(NetworkProtocol.HTTP, NetworkProtocol.RC_SHARE)) {
            val entries = client.listDirectory(profile(type).copy(basePath = "films")).getOrThrow()
            assertEquals(listOf("TV shows", "a+b c.mp4"), entries.map { it.name })
            assertEquals("$root/films/a+b%20c.mp4", entries.last().streamUri)
        }
    }

    @Test fun shareResolvesRelativeStreamsAndJsonEscapes() = runBlocking {
        server.createContext("/api/videos") {
            it.reply("""{"videos":[{"id":"1","title":"A \"Film\"","streamUrl":"/stream/1","sizeBytes":99,"durationMs":500}]}""")
        }
        val entry = client.listDirectory(profile(NetworkProtocol.RC_SHARE)).getOrThrow().single()
        assertEquals("A \"Film\"", entry.name)
        assertEquals("$root/stream/1", entry.streamUri)
        assertEquals(99L, entry.sizeBytes)
        assertEquals(500L, entry.durationMs)
    }

    @Test fun dlnaDiscoversServiceAndBrowsesEscapedObjects() = runBlocking {
        server.createContext("/device.xml") {
            it.reply("""<root><service><serviceType>urn:schemas-upnp-org:service:ContentDirectory:1</serviceType>
                <controlURL>/browse</controlURL></service></root>""")
        }
        server.createContext("/browse") {
            val body = it.requestBody.bufferedReader().readText()
            if (it.requestMethod != "POST" || it.header("SOAPAction")?.contains("ContentDirectory:1#Browse") != true ||
                "<BrowseFlag>BrowseDirectChildren</BrowseFlag>" !in body ||
                ("<ObjectID>0</ObjectID>" !in body && "<ObjectID>a&amp;b</ObjectID>" !in body)
            ) return@createContext it.reply("", 400)
            val didl = """<DIDL-Lite><container id="a&amp;b"><dc:title>TV</dc:title></container>
                <item id="x"><dc:title>A &amp; B</dc:title><res protocolInfo="http-get:*:audio/mp3:*">http://audio</res>
                <res size="88" protocolInfo="http-get:*:video/mp4:*">$root/play?x=1&amp;y=2</res></item>
                <item id="y"><res protocolInfo="http-get:*:image/jpeg:*">$root/image</res></item></DIDL-Lite>"""
            val escaped = didl.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
            it.reply("<s:Envelope><s:Body><u:BrowseResponse><Result>$escaped</Result></u:BrowseResponse></s:Body></s:Envelope>")
        }
        val dlna = DlnaProtocolClient()
        val host = profile(NetworkProtocol.DLNA).copy(basePath = "/device.xml")
        val entries = dlna.listDirectory(host).getOrThrow()
        assertEquals(listOf("TV", "A & B"), entries.map { it.name })
        assertEquals("a&b", entries.first().fullPath)
        assertTrue(entries.first().isDirectory)
        assertEquals(88L, entries.last().sizeBytes)
        assertEquals("$root/play?x=1&y=2", entries.last().streamUri)
        assertEquals(entries, dlna.listDirectory(host.copy(controlUrl = "$root/browse"), "a&b").getOrThrow())
    }
}

// Android's unit-test compile classpath hides jdk.httpserver. The test JVM supplies the real server.
private class TestHttpServer {
    private val type = Class.forName("com.sun.net.httpserver.HttpServer")
    private val handler = Class.forName("com.sun.net.httpserver.HttpHandler")
    private val server = type.getMethod("create", InetSocketAddress::class.java, Integer.TYPE)
        .invoke(null, InetSocketAddress("127.0.0.1", 0), 0)
    val port = (type.getMethod("getAddress").invoke(server) as InetSocketAddress).port

    init { type.getMethod("start").invoke(server) }

    fun createContext(path: String, block: (HttpExchange) -> Unit) {
        val proxy = Proxy.newProxyInstance(handler.classLoader, arrayOf(handler)) { _, method, args ->
            if (method.name == "handle") block(HttpExchange(args[0]))
            null
        }
        type.getMethod("createContext", String::class.java, handler).invoke(server, path, proxy)
    }

    fun stop() { type.getMethod("stop", Integer.TYPE).invoke(server, 0) }
}

private class HttpExchange(private val exchange: Any) {
    private val type = Class.forName("com.sun.net.httpserver.HttpExchange")
    val requestMethod = type.getMethod("getRequestMethod").invoke(exchange) as String
    val requestBody = type.getMethod("getRequestBody").invoke(exchange) as InputStream
    fun header(name: String): String? {
        val headers = type.getMethod("getRequestHeaders").invoke(exchange)
        return Class.forName("com.sun.net.httpserver.Headers").getMethod("getFirst", String::class.java).invoke(headers, name) as String?
    }

    fun send(status: Int, bytes: ByteArray) {
        type.getMethod("sendResponseHeaders", Integer.TYPE, java.lang.Long.TYPE).invoke(exchange, status, 0L)
        (type.getMethod("getResponseBody").invoke(exchange) as java.io.OutputStream).use { it.write(bytes) }
    }
}
