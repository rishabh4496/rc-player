package com.rcplayer.app.data.library

import com.rcplayer.app.core.model.MediaSourceType
import com.rcplayer.app.core.model.VideoItem
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.ServerSocket
import java.net.SocketException
import java.nio.file.Files
import java.util.concurrent.CopyOnWriteArrayList
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TmdbLibraryMetadataTest {
    @Test fun theReleaseYearIsTheLastOneAndNumbersInTitlesSurvive() {
        fun parsed(name: String) = TmdbTitleParser.parse(name)?.let { it.title to it.year }
        assertEquals("Harbor Film" to 2020, parsed("Harbor Film (2020).mkv"))
        assertEquals("Blade Runner 2049" to 2017, parsed("Blade Runner 2049 (2017).mkv"))
        assertEquals("1917" to 2019, parsed("1917.2019.1080p.mkv"))
        assertEquals("2012" to null, parsed("2012.mkv"))
        assertEquals("Blade Runner 2049" to null, parsed("Blade Runner 2049.mkv"))
    }

    @Test
    fun parsesMovieTitleAndYearWithoutReleaseNoise() {
        assertEquals(
            TmdbSearchTitle("Inception", 2010, TmdbMediaType.MOVIE),
            TmdbTitleParser.parse("Inception.2010.1080p.BluRay.x264.mkv"),
        )
    }

    @Test
    fun parsesSeriesUsingEpisodeOrderingAndKeepsEpisodeCoordinates() {
        assertEquals(
            TmdbSearchTitle("the expanse", 2015, TmdbMediaType.TV, season = 2, episode = 3),
            TmdbTitleParser.parse("The.Expanse.2015.S02E03.1080p.mkv"),
        )
        assertEquals(
            TmdbSearchTitle("show name", null, TmdbMediaType.TV, season = 1, episode = 5),
            TmdbTitleParser.parse("Show.Name.S01E05.Back.to.1999.720p.mkv"),
        )
        assertEquals(
            TmdbSearchTitle("Mr Robot", null, TmdbMediaType.MOVIE),
            TmdbTitleParser.parse("Mr.Robot"),
        )
        assertEquals(
            TmdbSearchTitle("2020", null, TmdbMediaType.TV, season = 1, episode = 1),
            TmdbTitleParser.parse("2020.S01E01.1080p.mkv"),
        )
        assertEquals(
            TmdbSearchTitle("space 2099", null, TmdbMediaType.TV, season = 1, episode = 2),
            TmdbTitleParser.parse("Space.2099.S01E02.mkv"),
        )
    }

    @Test
    fun refusesNamesThatCannotProduceASafeSearchTitle() {
        assertNull(TmdbTitleParser.parse("https://private.example/video.mp4"))
        assertNull(TmdbTitleParser.parse("   .mkv"))
    }

    @Test
    fun parsesMovieSearchResponseForDetailsAndPoster() {
        val response = """{"results":[{"id":27205,"title":"Inception","release_date":"2010-07-15","overview":"A thief enters dreams.","poster_path":"/poster.jpg","vote_average":8.4,"genre_ids":[878,28]}]}"""

        assertEquals(
            TmdbMetadata(
                id = 27205,
                mediaType = TmdbMediaType.MOVIE,
                title = "Inception",
                year = 2010,
                overview = "A thief enters dreams.",
                genres = listOf("Science Fiction", "Action"),
                rating = 8.4,
                posterPath = "/poster.jpg",
            ),
            TmdbResponseParser.parseSearchResponse(response, TmdbMediaType.MOVIE),
        )
    }

    @Test
    fun cachesMatchesAndMissesOnDiskAcrossRepositoryInstances() = runTest {
        val cacheDir = Files.createTempDirectory("tmdb-cache-").toFile()
        FakeTmdbServer("""{"results":[{"id":10,"name":"The Expanse","first_air_date":"2015-11-23","overview":"A mystery in space.","poster_path":"/expanse.jpg","vote_average":8.1,"genre_ids":[10765]}]}""").use { server ->
            val title = TmdbSearchTitle("the expanse", 2015, TmdbMediaType.TV, 2, 3)
            val first = TmdbApiClient({ "test-key" }, TmdbDiskCache(cacheDir), server.baseUrl, 0).lookup(title)
            val second = TmdbApiClient({ "test-key" }, TmdbDiskCache(cacheDir), server.baseUrl, 0).lookup(title)

            assertEquals("The Expanse", first?.title)
            assertEquals(first, second)
            assertEquals(1, server.requests.size)
        }
        cacheDir.deleteRecursively()

        val missDir = Files.createTempDirectory("tmdb-miss-").toFile()
        FakeTmdbServer("""{"results":[]}""").use { server ->
            val title = TmdbSearchTitle("unknown title", null, TmdbMediaType.MOVIE)
            assertNull(TmdbApiClient({ "test-key" }, TmdbDiskCache(missDir), server.baseUrl, 0).lookup(title))
            assertNull(TmdbApiClient({ "test-key" }, TmdbDiskCache(missDir), server.baseUrl, 0).lookup(title))
            assertEquals(1, server.requests.size)
        }
        missDir.deleteRecursively()
    }

    @Test
    fun doesNotContactTmdbWithoutAnApiKey() = runTest {
        val cacheDir = Files.createTempDirectory("tmdb-no-key-").toFile()
        FakeTmdbServer("""{"results":[]}""").use { server ->
            val title = TmdbSearchTitle("Inception", 2010, TmdbMediaType.MOVIE)
            val result = TmdbApiClient({ null }, TmdbDiskCache(cacheDir), server.baseUrl, 0).lookup(title)

            assertNull(result)
            assertTrue(server.requests.isEmpty())
        }
        cacheDir.deleteRecursively()
    }

    @Test
    fun ignoresNonLocalLibraryItemsEvenWhenAKeyIsConfigured() = runTest {
        val cacheDir = Files.createTempDirectory("tmdb-non-local-").toFile()
        FakeTmdbServer("""{"results":[]}""").use { server ->
            val service = TmdbLibraryService(
                TmdbApiClient({ "test-key" }, TmdbDiskCache(cacheDir), server.baseUrl, 0),
            )
            val networkVideo = VideoItem(
                id = "network",
                title = "Inception.2010.mkv",
                uri = "https://media.example/video",
                sourceType = MediaSourceType.NETWORK,
            )

            assertNull(service.lookup(networkVideo))
            assertTrue(server.requests.isEmpty())
        }
        cacheDir.deleteRecursively()
    }

    @Test
    fun clearingAWrongMatchPersistsAMissUntilTheSearchTitleChanges() = runTest {
        val cacheDir = Files.createTempDirectory("tmdb-clear-").toFile()
        FakeTmdbServer("""{"results":[{"id":27205,"title":"Inception","release_date":"2010-07-15","overview":"A thief enters dreams.","poster_path":"/poster.jpg","vote_average":8.4,"genre_ids":[878,28]}]}""").use { server ->
            val title = TmdbSearchTitle("Inception", 2010, TmdbMediaType.MOVIE)
            val client = TmdbApiClient({ "test-key" }, TmdbDiskCache(cacheDir), server.baseUrl, 0)

            assertEquals("Inception", client.lookup(title)?.title)
            client.clearMatch(title)
            assertNull(client.lookup(title))
            assertEquals(1, server.requests.size)
        }
        cacheDir.deleteRecursively()
    }

    @Test
    fun restoringHiddenArtworkLooksTheTitleUpAgain() = runTest {
        val cacheDir = Files.createTempDirectory("tmdb-restore-").toFile()
        FakeTmdbServer("""{"results":[{"id":27205,"title":"Inception","release_date":"2010-07-15","overview":"A thief enters dreams.","poster_path":"/poster.jpg","vote_average":8.4,"genre_ids":[878,28]}]}""").use { server ->
            val title = TmdbSearchTitle("Inception", 2010, TmdbMediaType.MOVIE)
            val client = TmdbApiClient({ "test-key" }, TmdbDiskCache(cacheDir), server.baseUrl, 0)

            assertEquals("Inception", client.lookup(title)?.title)
            client.clearMatch(title)
            assertEquals(1, client.hiddenMatchCount())
            assertNull(client.lookup(title))
            assertEquals(1, client.restoreHiddenMatches())
            assertEquals(0, client.hiddenMatchCount())
            assertEquals("Inception", client.lookup(title)?.title)
            assertEquals(2, server.requests.size)
        }
        cacheDir.deleteRecursively()
    }

    @Test
    fun restoringHiddenArtworkKeepsPlainNoMatchResultsCached() = runTest {
        val cacheDir = Files.createTempDirectory("tmdb-restore-miss-").toFile()
        FakeTmdbServer("""{"results":[]}""").use { server ->
            val title = TmdbSearchTitle("unknown title", null, TmdbMediaType.MOVIE)
            val client = TmdbApiClient({ "test-key" }, TmdbDiskCache(cacheDir), server.baseUrl, 0)

            assertNull(client.lookup(title))
            assertEquals(0, client.hiddenMatchCount())
            assertEquals(0, client.restoreHiddenMatches())
            assertNull(client.lookup(title))
            assertEquals(1, server.requests.size)
        }
        cacheDir.deleteRecursively()
    }

    @Test
    fun sendsOnlyTheCleanedTitleAndYearAsSearchFields() = runTest {
        val cacheDir = Files.createTempDirectory("tmdb-query-").toFile()
        FakeTmdbServer("""{"results":[]}""").use { server ->
            val title = TmdbTitleParser.parse("D:\\Private\\Inception.2010.1080p.mkv")!!
            TmdbApiClient({ "test-key" }, TmdbDiskCache(cacheDir), server.baseUrl, 0).lookup(title)

            val request = server.requests.single()
            assertTrue(request.contains("query=Inception"))
            assertTrue(request.contains("year=2010"))
            assertFalse(request.contains("Private"))
            assertFalse(request.contains("1080p"))
            assertFalse(request.contains("D%3A"))
        }
        cacheDir.deleteRecursively()
    }

    @Test
    fun writeIfNotHiddenPreservesHiddenEntry() {
        val cacheDir = Files.createTempDirectory("tmdb-hidden-race-").toFile()
        try {
            val cache = TmdbDiskCache(cacheDir)
            val title = TmdbSearchTitle("Inception", 2010, TmdbMediaType.MOVIE)
            val metadata = TmdbMetadata(27205, TmdbMediaType.MOVIE, "Inception", 2010, "", emptyList(), 8.4, "/p.jpg")

            cache.clearMatch(title)
            assertFalse(cache.writeIfNotHidden(title, metadata))
            assertEquals(1, cache.hiddenMatchCount())
            assertNull(cache.read(title)?.metadata)
        } finally {
            cacheDir.deleteRecursively()
        }
    }

    @Test
    fun stopsCallingTmdbAfterAuthRejectionForSameKey() = runTest {
        val cacheDir = Files.createTempDirectory("tmdb-auth-").toFile()
        try {
            FakeTmdbServer("""{"status_message":"Invalid API key"}""", statusLine = "401 Unauthorized").use { server ->
                val client = TmdbApiClient({ "bad-key" }, TmdbDiskCache(cacheDir), server.baseUrl, 0)
                assertNull(client.lookup(TmdbSearchTitle("Alpha", null, TmdbMediaType.MOVIE)))
                assertNull(client.lookup(TmdbSearchTitle("Beta", null, TmdbMediaType.MOVIE)))
                assertEquals(1, server.requests.size)
            }
        } finally {
            cacheDir.deleteRecursively()
        }
    }

    @Test
    fun backsOffAfterRateLimitResponse() = runTest {
        val cacheDir = Files.createTempDirectory("tmdb-429-").toFile()
        try {
            FakeTmdbServer(
                """{"status_message":"Rate limit"}""",
                statusLine = "429 Too Many Requests",
                extraHeaders = "Retry-After: 60\r\n",
            ).use { server ->
                val client = TmdbApiClient({ "rate-key" }, TmdbDiskCache(cacheDir), server.baseUrl, 0)
                assertNull(client.lookup(TmdbSearchTitle("Alpha", null, TmdbMediaType.MOVIE)))
                assertNull(client.lookup(TmdbSearchTitle("Beta", null, TmdbMediaType.MOVIE)))
                assertEquals(1, server.requests.size)
            }
        } finally {
            cacheDir.deleteRecursively()
        }
    }
}

private class FakeTmdbServer(
    private val body: String,
    private val statusLine: String = "200 OK",
    private val extraHeaders: String = "",
) : AutoCloseable {
    private val server = ServerSocket(0)
    val requests = CopyOnWriteArrayList<String>()
    val baseUrl = "http://127.0.0.1:${server.localPort}/3"
    private val worker = Thread {
        while (!server.isClosed) {
            try {
                server.accept().use(::respond)
            } catch (_: SocketException) {
                return@Thread
            }
        }
    }.apply { isDaemon = true; start() }

    private fun respond(socket: java.net.Socket) {
        val reader = BufferedReader(InputStreamReader(socket.getInputStream()))
        requests += reader.readLine().orEmpty()
        while (reader.readLine()?.isNotEmpty() == true) Unit
        val bytes = body.toByteArray(Charsets.UTF_8)
        socket.getOutputStream().apply {
            write("HTTP/1.1 $statusLine\r\nContent-Type: application/json\r\nContent-Length: ${bytes.size}\r\n${extraHeaders}Connection: close\r\n\r\n".toByteArray())
            write(bytes)
            flush()
        }
    }

    override fun close() {
        server.close()
        worker.join(1_000)
    }
}
