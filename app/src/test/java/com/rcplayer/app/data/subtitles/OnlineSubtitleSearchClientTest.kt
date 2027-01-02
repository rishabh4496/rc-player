package com.rcplayer.app.data.subtitles

import com.rcplayer.app.core.model.OnlineSubtitleCandidate
import java.io.ByteArrayOutputStream
import java.io.File
import java.net.InetAddress
import java.net.ServerSocket
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.zip.GZIPOutputStream
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class OnlineSubtitleSearchClientTest {
    @Test
    fun cleanSubtitleQueryRemovesReleaseTagsAndKeepsEpisodeNumber() {
        assertEquals(
            "Dune Part Two 2024",
            cleanSubtitleQuery("Dune.Part.Two.2024.2160p.WEB-DL.mkv"),
        )
        assertEquals(
            "Anime Show S01E02",
            cleanSubtitleQuery("Anime_Show_S01E02_2160p.HDR10.x265.mkv"),
        )
        assertEquals("My Movie 2020", cleanSubtitleQuery("My_Movie_2020.1080p.BluRay.avi"))
        assertEquals("My Movie 2020", cleanSubtitleQuery(" My_Movie_2020.avi  "))
    }

    @Test
    fun cleanSubtitleQueryDropsEveryVideoExtensionTheAppPlays() {
        assertEquals("Dune Part Two 2024", cleanSubtitleQuery("Dune.Part.Two.2024.webm"))
        assertEquals("Dune Part Two 2024", cleanSubtitleQuery("Dune.Part.Two.2024.MOV"))
        assertEquals("Dune Part Two 2024", cleanSubtitleQuery("Dune.Part.Two.2024.m2ts"))
    }

    @Test
    fun searchAndDownloadAcceptPlainAndGzippedSubtitlesFromLoopback() = runBlocking {
        val plain = "1\n00:00:01,000 --> 00:00:02,000\nHello\n".toByteArray()
        val gzipped = gzip("1\n00:00:03,000 --> 00:00:04,000\nBonjour\n".toByteArray())
        val server = LoopbackServer(
            mapOf(
                "/search/query-Dune%20Part%20Two%202024/sublanguageid-eng" to Response(
                    body = """[
                        {"IDSubtitleFile":"12345","SubFileName":"Dune.Part.Two.2024.en.srt","LanguageName":"English","SubFormat":"srt","SubDownloadLink":"${'$'}BASE/plain.srt"},
                        {"IDSubtitleFile":"67890","SubFileName":"Dune.Part.Two.2024.fr.srt.gz","LanguageName":"French","SubFormat":"srt","SubDownloadLink":"${'$'}BASE/packed.srt.gz"}
                    ]""",
                ),
                "/plain.srt" to Response(body = plain),
                "/packed.srt.gz" to Response(body = gzipped),
            ),
        )
        val cacheDir = tempCacheDir()
        try {
            val results = OnlineSubtitleSearchClient(cacheDir, server.baseUrl).search(
                "Dune.Part.Two.2024.2160p.WEB-DL.mkv",
            ).getOrThrow()

            assertEquals(2, results.size)
            assertEquals("12345", results[0].id)
            assertEquals("Dune.Part.Two.2024.en.srt", results[0].title)
            assertEquals("English", results[0].language)
            assertEquals("OpenSubtitles", results[0].sourceName)
            assertTrue(server.requests.first().startsWith("GET /search/query-Dune%20Part%20Two%202024/sublanguageid-eng "))
            assertTrue(server.requests.first().contains("User-Agent: RCPlayer v0.5", ignoreCase = true))

            val plainFile = OnlineSubtitleSearchClient(cacheDir, server.baseUrl).downloadToCache(results[0]).getOrThrow()
            val gzippedFile = OnlineSubtitleSearchClient(cacheDir, server.baseUrl).downloadToCache(results[1]).getOrThrow()
            assertEquals("12345.srt", plainFile.name)
            assertEquals(plain.toList(), plainFile.readBytes().toList())
            assertEquals("67890.srt", gzippedFile.name)
            assertEquals("1\n00:00:03,000 --> 00:00:04,000\nBonjour\n", gzippedFile.readText())
        } finally {
            cacheDir.deleteRecursively()
            server.close()
        }
    }

    @Test
    fun rejectsBlankSearchQueriesWithoutMakingARequest() = runBlocking {
        val server = LoopbackServer(emptyMap())
        val cacheDir = tempCacheDir()
        try {
            val result = OnlineSubtitleSearchClient(cacheDir, server.baseUrl).search(" 2160p.mkv ")
            assertTrue(result.isFailure)
            assertTrue(result.exceptionOrNull()?.message.orEmpty().contains("title", ignoreCase = true))
            assertTrue(server.requests.isEmpty())
        } finally {
            cacheDir.deleteRecursively()
            server.close()
        }
    }

    @Test
    fun rejectsOversizedSearchResponses() = runBlocking {
        val server = LoopbackServer(
            mapOf("/search/query-Title/sublanguageid-eng" to Response(body = "[" + " ".repeat(2 * 1024 * 1024) + "]")),
        )
        val cacheDir = tempCacheDir()
        try {
            val result = OnlineSubtitleSearchClient(cacheDir, server.baseUrl).search("Title")
            assertTrue(result.isFailure)
            assertTrue(result.exceptionOrNull()?.message.orEmpty().contains("2 MB", ignoreCase = true))
        } finally {
            cacheDir.deleteRecursively()
            server.close()
        }
    }

    @Test
    fun reportsRateLimitAndUnavailableResponsesClearly() = runBlocking {
        listOf(
            429 to "rate limit",
            503 to "unavailable",
        ).forEach { (status, expectedMessage) ->
            val server = LoopbackServer(
                mapOf("/search/query-Title/sublanguageid-eng" to Response(status = status, body = "service response")),
            )
            val cacheDir = tempCacheDir()
            try {
                val result = OnlineSubtitleSearchClient(cacheDir, server.baseUrl).search("Title")
                assertTrue("status $status should fail", result.isFailure)
                assertTrue(
                    "status $status should explain the failure",
                    result.exceptionOrNull()?.message.orEmpty().contains(expectedMessage, ignoreCase = true),
                )
            } finally {
                cacheDir.deleteRecursively()
                server.close()
            }
        }
    }

    @Test
    fun capsSearchResultsAtTwenty() = runBlocking {
        val json = (1..25).joinToString(prefix = "[", postfix = "]") { id ->
            """{"IDSubtitleFile":"$id","SubFileName":"subtitle$id.srt","LanguageName":"English","SubFormat":"srt","SubDownloadLink":"${'$'}BASE/$id.srt"}"""
        }
        val server = LoopbackServer(mapOf("/search/query-Title/sublanguageid-eng" to Response(body = json)))
        val cacheDir = tempCacheDir()
        try {
            val results = OnlineSubtitleSearchClient(cacheDir, server.baseUrl).search("Title").getOrThrow()
            assertEquals(20, results.size)
        } finally {
            cacheDir.deleteRecursively()
            server.close()
        }
    }

    @Test
    fun downloadRejectsRemoteHttpAndSanitizesCacheFilenames() = runBlocking {
        val cacheDir = tempCacheDir()
        val server = LoopbackServer(mapOf("/subtitle.srt" to Response(body = "subtitle")))
        try {
            val client = OnlineSubtitleSearchClient(cacheDir, server.baseUrl)
            val insecure = client.downloadToCache(
                OnlineSubtitleCandidate("../../escape", "x", "English", "srt", "http://example.com/a.srt", "test"),
            )
            assertTrue(insecure.isFailure)
            assertFalse(File(cacheDir.parentFile, "escape.srt").exists())

            val cached = client.downloadToCache(
                OnlineSubtitleCandidate("../../escape", "x", "English", "srt", "${server.baseUrl}/subtitle.srt", "test"),
            ).getOrThrow()
            assertEquals("______escape.srt", cached.name)
            assertEquals(cacheDir.canonicalFile, requireNotNull(cached.canonicalFile.parentFile))
            assertEquals("subtitle", cached.readText())
        } finally {
            cacheDir.deleteRecursively()
            server.close()
        }
    }

    private data class Response(val status: Int = 200, val body: String) {
        constructor(status: Int = 200, body: ByteArray) : this(status, body.toString(StandardCharsets.ISO_8859_1))
    }

    private class LoopbackServer(private val responses: Map<String, Response>) : AutoCloseable {
        private val server = ServerSocket(0, 8, InetAddress.getByName("127.0.0.1"))
        private val finished = CountDownLatch(responses.size)
        val requests = java.util.Collections.synchronizedList(mutableListOf<String>())
        val baseUrl = "http://127.0.0.1:${server.localPort}"
        private val thread = Thread {
            repeat(responses.size) {
                server.accept().use { socket ->
                    socket.soTimeout = 2_000
                    val input = socket.getInputStream().bufferedReader(StandardCharsets.ISO_8859_1)
                    val request = buildString {
                        appendLine(input.readLine())
                        while (true) {
                            val line = input.readLine() ?: break
                            if (line.isEmpty()) break
                            appendLine(line)
                        }
                    }
                    requests += request
                    val path = request.lineSequence().first().split(' ').getOrElse(1) { "/" }
                    val response = responses[path] ?: Response(status = 404, body = "not found")
                    val reason = when (response.status) {
                        200 -> "OK"
                        429 -> "Too Many Requests"
                        503 -> "Service Unavailable"
                        else -> "Error"
                    }
                    val bodyBytes = response.body.replace("\$BASE", baseUrl).toByteArray(StandardCharsets.ISO_8859_1)
                    val headers = "HTTP/1.1 ${response.status} $reason\r\nContent-Length: ${bodyBytes.size}\r\nConnection: close\r\n\r\n"
                    socket.getOutputStream().apply {
                        write(headers.toByteArray(StandardCharsets.ISO_8859_1))
                        write(bodyBytes)
                        flush()
                    }
                    finished.countDown()
                }
            }
        }.apply { isDaemon = true; start() }

        override fun close() {
            if (responses.isNotEmpty()) finished.await(2, TimeUnit.SECONDS)
            server.close()
            thread.join(2_000)
        }
    }

    private companion object {
        fun tempCacheDir() = Files.createTempDirectory("subtitle-cache-").toFile()

        fun gzip(bytes: ByteArray): ByteArray = ByteArrayOutputStream().use { output ->
            GZIPOutputStream(output).use { it.write(bytes) }
            output.toByteArray()
        }
    }
}
