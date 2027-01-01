package com.rcplayer.app.data.library

import com.rcplayer.app.core.model.MediaSourceType
import com.rcplayer.app.core.model.VideoItem
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.security.MessageDigest
import java.time.Year
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

enum class TmdbMediaType { MOVIE, TV }

data class TmdbSearchTitle(
    val title: String,
    val year: Int?,
    val mediaType: TmdbMediaType,
    val season: Int? = null,
    val episode: Int? = null,
)

data class TmdbMetadata(
    val id: Int,
    val mediaType: TmdbMediaType,
    val title: String,
    val year: Int?,
    val overview: String,
    val genres: List<String>,
    val rating: Double,
    val posterPath: String?,
)

object TmdbTitleParser {
    private val extension = Regex("""\.[a-zA-Z0-9]{2,5}$""")
    private val yearPattern = Regex("""\b(?:19|20)\d{2}\b""")
    private val qualityStart = Regex(
        """(?i)(?:[ ._\-(\[]+)(?:2160p|1080p|720p|480p|4k|8k|bluray|blu-ray|web[- .]?dl|webrip|hdtv|dvdrip|x264|x265|h\.?264|h\.?265|hevc|av1|proper|repack)(?:\b|[ ._\-\])].*)$""",
    )

    fun parse(fileName: String): TmdbSearchTitle? {
        if (fileName.contains("://")) return null
        val baseName = fileName.substringAfterLast('/').substringAfterLast('\\').replace(extension, "")
        if (baseName.isBlank()) return null

        val episode = EpisodeOrdering.parseEpisodeKey(baseName)
        // The release year is the last plausible one after the title starts, so that "1917 (2019)"
        // and "Blade Runner 2049 (2017)" keep their numbers.
        val latestRelease = Year.now().value + 1
        val release = yearPattern.findAll(baseName)
            .lastOrNull { it.range.first > 0 && it.value.toInt() <= latestRelease }
        val year = release?.value?.toInt()
        val uncleanTitle = when {
            episode != null -> episode.showKey.replace(yearPattern, " ")
            release != null -> baseName.substring(0, release.range.first)
            else -> baseName
        }
        val cleanTitle = uncleanTitle
            .replace(qualityStart, " ")
            .replace(Regex("""\[[^]]*]"""), " ")
            .replace(Regex("""[._-]+"""), " ")
            .replace(Regex("""\s+"""), " ")
            .trim()
            .trimEnd('(', '[', '{', ' ')
        if (cleanTitle.isBlank() || cleanTitle.contains("://")) return null

        return TmdbSearchTitle(
            title = cleanTitle,
            year = year,
            mediaType = if (episode == null) TmdbMediaType.MOVIE else TmdbMediaType.TV,
            season = episode?.season,
            episode = episode?.episode,
        )
    }
}

object TmdbResponseParser {
    private val movieGenres = mapOf(
        28 to "Action", 12 to "Adventure", 16 to "Animation", 35 to "Comedy", 80 to "Crime",
        99 to "Documentary", 18 to "Drama", 10751 to "Family", 14 to "Fantasy", 36 to "History",
        27 to "Horror", 10402 to "Music", 9648 to "Mystery", 10749 to "Romance",
        878 to "Science Fiction", 10770 to "TV Movie", 53 to "Thriller", 10752 to "War", 37 to "Western",
    )
    private val tvGenres = mapOf(
        10759 to "Action & Adventure", 16 to "Animation", 35 to "Comedy", 80 to "Crime",
        99 to "Documentary", 18 to "Drama", 10751 to "Family", 10762 to "Kids", 9648 to "Mystery",
        10763 to "News", 10764 to "Reality", 10765 to "Sci-Fi & Fantasy", 10766 to "Soap",
        10767 to "Talk", 10768 to "War & Politics", 37 to "Western",
    )

    fun parseSearchResponse(body: String, mediaType: TmdbMediaType, requestedYear: Int? = null): TmdbMetadata? =
        runCatching {
            val results = JSONObject(body).optJSONArray("results") ?: return null
            val fields = if (mediaType == TmdbMediaType.MOVIE) {
                Triple("title", "release_date", movieGenres)
            } else {
                Triple("name", "first_air_date", tvGenres)
            }
            val candidates = (0 until results.length()).mapNotNull { index -> results.optJSONObject(index) }
            val chosen = candidates.firstOrNull { candidate ->
                val candidateYear = candidate.optString(fields.second).take(4).toIntOrNull()
                candidate.optInt("id") > 0 && candidate.optString(fields.first).isNotBlank() &&
                    (requestedYear == null || candidateYear == requestedYear)
            } ?: return null
            val genres = chosen.optJSONArray("genre_ids") ?: JSONArray()
            TmdbMetadata(
                id = chosen.getInt("id"),
                mediaType = mediaType,
                title = chosen.getString(fields.first),
                year = chosen.optString(fields.second).take(4).toIntOrNull(),
                overview = chosen.optString("overview").orEmpty(),
                genres = (0 until genres.length()).mapNotNull { genres.optInt(it).takeIf { id -> id != 0 }?.let(fields.third::get) },
                rating = chosen.optDouble("vote_average", 0.0),
                posterPath = chosen.optString("poster_path").takeIf { it.isNotBlank() && it != "null" },
            )
        }.getOrNull()
}

/** Stores both successful matches and misses. Cache filenames contain only a digest of title/year. */
class TmdbDiskCache(private val directory: File) {
    internal data class CacheEntry(val metadata: TmdbMetadata?)

    @Synchronized
    internal fun read(title: TmdbSearchTitle): CacheEntry? {
        val file = cacheFile(title)
        if (!file.isFile) return null
        return runCatching {
            val json = JSONObject(file.readText())
            if (json.optBoolean("miss")) CacheEntry(null) else CacheEntry(json.toMetadata())
        }.getOrNull()
    }

    @Synchronized
    fun clearMatch(title: TmdbSearchTitle) = write(title, null)

    @Synchronized
    internal fun write(title: TmdbSearchTitle, metadata: TmdbMetadata?) {
        directory.mkdirs()
        val json = metadata?.toJson() ?: JSONObject().put("miss", true)
        val target = cacheFile(title)
        val temporary = File(directory, "${target.name}.tmp")
        temporary.writeText(json.toString())
        if (!temporary.renameTo(target)) {
            target.writeText(json.toString())
            temporary.delete()
        }
    }

    private fun cacheFile(title: TmdbSearchTitle): File {
        val key = "${title.mediaType.name}|${title.title.lowercase()}|${title.year ?: ""}"
        val digest = MessageDigest.getInstance("SHA-256")
            .digest(key.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
        return File(directory, "$digest.json")
    }

    private fun TmdbMetadata.toJson() = JSONObject()
        .put("id", id)
        .put("media_type", mediaType.name)
        .put("title", title)
        .put("year", year ?: JSONObject.NULL)
        .put("overview", overview)
        .put("genres", JSONArray(genres))
        .put("rating", rating)
        .put("poster_path", posterPath ?: JSONObject.NULL)

    private fun JSONObject.toMetadata() = TmdbMetadata(
        id = getInt("id"),
        mediaType = TmdbMediaType.valueOf(getString("media_type")),
        title = getString("title"),
        year = if (isNull("year")) null else getInt("year"),
        overview = optString("overview").orEmpty(),
        genres = optJSONArray("genres")?.let { genres ->
            (0 until genres.length()).mapNotNull(genres::optString)
        }.orEmpty(),
        rating = optDouble("rating", 0.0),
        posterPath = optString("poster_path").takeIf { it.isNotBlank() && it != "null" },
    )
}

class TmdbApiClient(
    private val apiKeyProvider: () -> String?,
    private val cache: TmdbDiskCache,
    private val baseUrl: String = "https://api.themoviedb.org/3",
    private val minimumRequestIntervalMillis: Long = 500L,
) {
    private data class NetworkLookup(val metadata: TmdbMetadata?)

    private val requestMutex = Mutex()
    private var lastRequestAtMs = 0L

    suspend fun lookup(title: TmdbSearchTitle): TmdbMetadata? = withContext(Dispatchers.IO) {
        val apiKey = runCatching { apiKeyProvider()?.trim()?.takeIf(String::isNotEmpty) }.getOrNull()
            ?: return@withContext null
        cache.read(title)?.let { return@withContext it.metadata }

        requestMutex.withLock {
            cache.read(title)?.let { return@withLock it.metadata }
            val waitFor = minimumRequestIntervalMillis - (System.currentTimeMillis() - lastRequestAtMs)
            if (lastRequestAtMs > 0L && waitFor > 0L) delay(waitFor)
            lastRequestAtMs = System.currentTimeMillis()
            val response = request(title, apiKey) ?: return@withLock null
            cache.write(title, response.metadata)
            response.metadata
        }
    }

    fun clearMatch(title: TmdbSearchTitle) = cache.clearMatch(title)

    private fun request(title: TmdbSearchTitle, apiKey: String): NetworkLookup? = runCatching {
        val endpoint = if (title.mediaType == TmdbMediaType.MOVIE) "movie" else "tv"
        val query = "api_key=${encode(apiKey)}&query=${encode(title.title)}" + title.year?.let { year ->
            if (title.mediaType == TmdbMediaType.MOVIE) "&year=$year" else "&first_air_date_year=$year"
        }.orEmpty()
        val connection = (URL("${baseUrl.trimEnd('/')}/search/$endpoint?$query").openConnection() as HttpURLConnection)
        connection.connectTimeout = 10_000
        connection.readTimeout = 10_000
        connection.requestMethod = "GET"
        connection.setRequestProperty("Accept", "application/json")
        try {
            if (connection.responseCode !in 200..299) return null
            val response = connection.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
            NetworkLookup(TmdbResponseParser.parseSearchResponse(response, title.mediaType, title.year))
        } finally {
            connection.disconnect()
        }
    }.getOrNull()

    private fun encode(value: String): String = URLEncoder.encode(value, "UTF-8")
}

class TmdbLibraryService(private val client: TmdbApiClient) {
    suspend fun lookup(video: VideoItem): TmdbMetadata? {
        if (video.sourceType != MediaSourceType.LOCAL) return null
        val title = TmdbTitleParser.parse(video.title) ?: return null
        return client.lookup(title)
    }

    fun clearMatch(video: VideoItem) {
        if (video.sourceType != MediaSourceType.LOCAL) return
        TmdbTitleParser.parse(video.title)?.let(client::clearMatch)
    }
}
