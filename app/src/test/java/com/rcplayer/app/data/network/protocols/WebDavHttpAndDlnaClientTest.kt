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
        NetworkHostProfile("id", "Test", protocol, "127.0.0.1", server.port, allowInsecureTransport = true)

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
                    <d:response><d:href>$root/dav/A%20B.MKV</d:href><d:getcontentlength>42</d:getcontentlength>
                        <d:getlastmodified>Tue, 02 Jan 2024 03:04:05 GMT</d:getlastmodified></d:response>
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
        assertEquals(java.time.Instant.parse("2024-01-02T03:04:05Z").toEpochMilli(), entries.last().dateModifiedEpochMs)
        assertEquals("A B.MKV", entries.last().fullPath)
    }

    @Test fun htmlAndShareFallbackResolveEncodedLinks() = runBlocking {
        server.createContext("/api/videos") { it.reply("", 404) }
        server.createContext("/films/") {
            it.reply("""<a href="../">up</a><a href='TV shows/'>TV</a><a href="a+b%20c.mp4">play</a>
                <a href="stream.mp4?token=1">one</a><a href="stream.mp4?token=2">two</a>
                <a href="notes.txt">notes</a><a href="?sort=date">sort</a>""")
        }
        for (type in listOf(NetworkProtocol.HTTP, NetworkProtocol.RC_SHARE)) {
            val entries = client.listDirectory(profile(type).copy(basePath = "films")).getOrThrow()
            assertEquals(listOf("TV shows", "a+b c.mp4", "stream.mp4", "stream.mp4"), entries.map { it.name })
            assertEquals("$root/films/a+b%20c.mp4", entries[1].streamUri)
            assertEquals("$root/films/stream.mp4?token=1", entries[2].streamUri)
            assertEquals("$root/films/stream.mp4?token=2", entries[3].streamUri)
        }
    }

    @Test fun plainHttpProfileIsRejectedBeforeListingWithoutExplicitOptIn() = runBlocking {
        val profile = profile(NetworkProtocol.HTTP).copy(allowInsecureTransport = false)

        val error = client.listDirectory(profile).exceptionOrNull()

        assertTrue(error?.message.orEmpty().contains("Unencrypted HTTP is disabled"))
    }

    @Test fun shareResolvesRelativeStreamsAndJsonEscapes() = runBlocking {
        server.createContext("/api/videos") {
            it.reply("""{"videos":[{"id":"1","title":"A \"Film\"","streamUrl":"/stream/1","sizeBytes":99,"durationMs":500,"dateModifiedEpochMs":1700000000000}]}""")
        }
        val entry = client.listDirectory(profile(NetworkProtocol.RC_SHARE)).getOrThrow().single()
        assertEquals("A \"Film\"", entry.name)
        assertEquals("$root/stream/1", entry.streamUri)
        assertEquals(99L, entry.sizeBytes)
        assertEquals(500L, entry.durationMs)
        assertEquals(1_700_000_000_000L, entry.dateModifiedEpochMs)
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
                <item id="y"><res protocolInfo="http-get:*:image/jpeg:*">$root/image</res></item>
                <container id="a&amp;b"><dc:title>TV again</dc:title></container>
                <item id="z"><dc:title>Same video</dc:title>
                <res protocolInfo="http-get:*:video/mp4:*">$root/play?x=1&amp;y=2</res></item></DIDL-Lite>"""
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

    @Test fun dlnaPaginatesResultsAndDecodesNumericXmlEntities() = runBlocking {
        server.createContext("/paged") {
            val body = it.requestBody.bufferedReader().readText()
            val start = Regex("""<StartingIndex>(\d+)</StartingIndex>""").find(body)?.groupValues?.get(1)?.toInt() ?: 0
            val didl = if (start == 0) {
                """<DIDL-Lite><item id="1"><dc:title>Bob&#x27;s Film &#8212; Pt 1</dc:title>
                    <res size="10" protocolInfo="http-get:*:video/mp4:*">$root/v1.mp4</res></item></DIDL-Lite>"""
            } else {
                """<DIDL-Lite><item id="2"><dc:title>Pt 2 &amp;#39;Literal</dc:title>
                    <res size="20" protocolInfo="http-get:*:video/mp4:*">$root/v2.mp4</res></item></DIDL-Lite>"""
            }
            val escaped = didl.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
            it.reply(
                "<s:Envelope><s:Body><u:BrowseResponse><Result>$escaped</Result>" +
                    "<NumberReturned>1</NumberReturned><TotalMatches>2</TotalMatches>" +
                    "</u:BrowseResponse></s:Body></s:Envelope>",
            )
        }
        val entries = DlnaProtocolClient().listDirectory(
            profile(NetworkProtocol.DLNA).copy(controlUrl = "$root/paged"),
        ).getOrThrow()
        assertEquals(listOf("Bob's Film — Pt 1", "Pt 2 &#39;Literal"), entries.map { it.name })
    }
}

class JellyfinPlexProtocolClientTest {
    private val server = TestHttpServer()
    private val root = "http://127.0.0.1:${server.port}"

    @After fun stop() = server.stop()

    private fun HttpExchange.reply(body: String, status: Int = 200) {
        send(status, body.toByteArray())
    }

    // Jellyfin 12 reads the token only from the Authorization header.
    private fun HttpExchange.signedInWith(token: String): Boolean {
        val value = header("Authorization").orEmpty()
        return value.startsWith("MediaBrowser ") && "Token=\"$token\"" in value
    }

    private fun serveLibraries(token: String, userId: String) {
        server.createContext("/UserViews") {
            if (!it.signedInWith(token)) return@createContext it.reply("", 401)
            if (it.requestURI.rawQuery != "userId=$userId") return@createContext it.reply("", 400)
            it.reply("""{"Items":[{"Id":"library-1","Name":"Films","Type":"CollectionFolder"}]}""")
        }
        server.createContext("/Items") {
            if (!it.signedInWith(token)) return@createContext it.reply("", 401)
            val query = it.requestURI.rawQuery.orEmpty()
            when {
                "userId=$userId" !in query -> it.reply("", 400)
                "ParentId=library-1" in query -> it.reply("""{"Items":[
                    {"Id":"series-1","Name":"North Show","Type":"Series"},
                    {"Id":"movie-1","Name":"Film One","Type":"Movie","RunTimeTicks":9876543210,"Container":"mov,mp4,m4a"}
                ]}""")
                "ParentId=series-1" in query -> it.reply("""{"Items":[
                    {"Id":"season-1","Name":"Season 1","Type":"Season"}
                ]}""")
                else -> it.reply("", 404)
            }
        }
    }

    @Test fun jellyfinExchangesPasswordForTokenAndBrowsesLibrariesAndVideos() = runBlocking {
        var signInHeader = ""
        server.createContext("/Users/AuthenticateByName") {
            signInHeader = it.header("Authorization").orEmpty()
            val body = it.requestBody.bufferedReader().readText()
            if (it.requestMethod != "POST" || !body.contains("\"Username\":\"alice\"") ||
                !body.contains("\"Pw\":\"password\"")
            ) return@createContext it.reply("", 401)
            it.reply("""{"AccessToken":"jellyfin-secret","User":{"Id":"user-1"}}""")
        }
        val userLookups = java.util.concurrent.atomic.AtomicInteger()
        server.createContext("/Users/Me") {
            userLookups.incrementAndGet()
            if (!it.signedInWith("jellyfin-secret")) return@createContext it.reply("", 401)
            it.reply("""{"Id":"user-1"}""")
        }
        serveLibraries("jellyfin-secret", "user-1")

        val client = JellyfinProtocolClient()
        val initial = NetworkHostProfile("jf", "Jellyfin", NetworkProtocol.JELLYFIN,
            "127.0.0.1", server.port, username = "alice", password = "password",
            authMode = NetworkAuthMode.USER_PASSWORD, allowInsecureTransport = true)
        val signedIn = client.prepareProfile(initial).getOrThrow()
        // One device id per saved server, or signing in on a second phone signs the first one out.
        assertTrue("DeviceId=\"rc-player-jf\"" in signInHeader)
        assertEquals("jellyfin-secret", signedIn.password)
        assertEquals(NetworkAuthMode.TOKEN, signedIn.authMode)
        assertTrue("Token=\"jellyfin-secret\"" in providerHeaders(signedIn).getValue("Authorization"))
        assertEquals("${root}/Videos/movie-id/stream?static=true",
            mediaServerStreamUri(signedIn, "movie-id").toASCIIString())
        assertEquals("${root}/Videos/movie%20id/stream?static=true",
            mediaServerStreamUri(signedIn, "movie id").toASCIIString())
        val library = client.listDirectory(signedIn).getOrThrow().single()
        assertTrue(library.isDirectory)
        assertEquals("library-1", library.fullPath)
        val items = client.listDirectory(signedIn, library.fullPath).getOrThrow()
        assertEquals(listOf("series-1", "movie-1"), items.map { it.fullPath })
        assertTrue(items.first().isDirectory)
        assertFalse(items.last().isDirectory)
        assertEquals(987654L, items.last().durationMs)
        assertEquals("video/mp4", items.last().mimeType)
        assertTrue(client.listDirectory(signedIn, items.first().fullPath).getOrThrow().single().isDirectory)
        // Who is signed in is asked once, not before every folder.
        assertEquals(1, userLookups.get())
    }

    @Test fun jellyfinApiKeyBrowsesAsAnAdministrator() = runBlocking {
        // An API key belongs to no user, so the server cannot answer "who am I".
        server.createContext("/Users/Me") { it.reply("", 400) }
        server.createContext("/Users") {
            if (!it.signedInWith("api-key")) return@createContext it.reply("", 401)
            it.reply("""[{"Id":"child","Policy":{"IsAdministrator":false}},
                {"Id":"owner","Policy":{"IsAdministrator":true}}]""")
        }
        serveLibraries("api-key", "owner")

        val profile = NetworkHostProfile("jf", "Jellyfin", NetworkProtocol.JELLYFIN,
            "127.0.0.1", server.port, password = "api-key", authMode = NetworkAuthMode.TOKEN,
            allowInsecureTransport = true)

        val libraries = JellyfinProtocolClient().listDirectory(profile).getOrThrow()
        assertEquals(listOf("library-1"), libraries.map { it.fullPath })
    }

    @Test fun plexUsesTokenHeaderAndReturnsDirectPartPathsForMoviesAndEpisodes() = runBlocking {
        val seenUris = mutableListOf<String>()
        server.createContext("/library/sections") {
            seenUris += it.requestURI.toString()
            if (it.header("X-Plex-Token") != "plex-secret") return@createContext it.reply("", 401)
            it.reply("""{"MediaContainer":{"Directory":[
                {"key":"1","title":"Movies","type":"movie"},
                {"key":"2","title":"Series","type":"show"}
            ]}}""")
        }
        server.createContext("/library/sections/1/all") {
            seenUris += it.requestURI.toString()
            if (it.header("X-Plex-Token") != "plex-secret") return@createContext it.reply("", 401)
            it.reply("""{"MediaContainer":{"Metadata":[{"ratingKey":"movie-1","type":"movie",
                "title":"Film One","duration":120000,"Media":[{"Part":[
                    {"id":"part-1","key":"/library/parts/part-1/file","size":2048}
                ]}]}]}}""")
        }
        server.createContext("/library/metadata/show-1/children") {
            seenUris += it.requestURI.toString()
            if (it.header("X-Plex-Token") != "plex-secret") return@createContext it.reply("", 401)
            it.reply("""{"MediaContainer":{"Metadata":[{"ratingKey":"season-1","type":"season","title":"Season 1","updatedAt":1700000000}]}}""")
        }
        server.createContext("/library/metadata/season-1/children") {
            seenUris += it.requestURI.toString()
            if (it.header("X-Plex-Token") != "plex-secret") return@createContext it.reply("", 401)
            it.reply("""{"MediaContainer":{"Metadata":[{"ratingKey":"episode-1","type":"episode",
                "title":"Episode One","duration":42000,"Media":[{"Part":[
                    {"id":"part-2","key":"/library/parts/part-2/file","size":512}
                ]}]}]}}""")
        }

        val client = PlexProtocolClient()
        val profile = NetworkHostProfile("plex", "Plex", NetworkProtocol.PLEX,
            "127.0.0.1", server.port, password = "plex-secret", authMode = NetworkAuthMode.TOKEN,
            allowInsecureTransport = true)
        val roots = client.listDirectory(profile).getOrThrow()
        assertEquals("plex-secret", providerHeaders(profile)["X-Plex-Token"])
        assertEquals(listOf("Movies", "Series"), roots.map { it.name })
        assertTrue(roots.all { it.isDirectory })
        val movie = client.listDirectory(profile, roots.first().fullPath).getOrThrow().single()
        assertFalse(movie.isDirectory)
        assertEquals("/library/parts/part-1/file", movie.fullPath)
        assertEquals(120000L, movie.durationMs)
        val season = client.listDirectory(profile, "/library/metadata/show-1/children").getOrThrow().single()
        assertTrue(season.isDirectory)
        assertEquals(1_700_000_000_000L, season.dateModifiedEpochMs)
        val episode = client.listDirectory(profile, season.fullPath).getOrThrow().single()
        assertFalse(episode.isDirectory)
        assertEquals("/library/parts/part-2/file", episode.fullPath)
        assertTrue(seenUris.none { "plex-secret" in it })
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
    val requestURI = type.getMethod("getRequestURI").invoke(exchange) as java.net.URI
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
