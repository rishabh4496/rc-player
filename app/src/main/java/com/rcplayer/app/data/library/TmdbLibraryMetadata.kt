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
    private val extension = Regex(
        """\.(?:mkv|mp4|avi|mov|wmv|flv|webm|m4v|mpg|mpeg|ts|m2ts|mts|3gp|ogv|divx|vob|iso)$""",
        RegexOption.IGNORE_CASE,
    )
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
        // and "Blade Runner 2049 (2017)" keep their numbers. For TV episodes, ignore years that
        // appear after the episode marker in the episode title.
        val latestRelease = Year.now().value + 1
        val yearSource = episode?.showKey ?: baseName
        val release = yearPattern.findAll(yearSource)
            .lastOrNull { it.range.first > 0 && it.value.toInt() <= latestRelease }
        val year = release?.value?.toInt()
        val uncleanTitle = when {
            episode != null -> if (release != null) episode.showKey.removeRange(release.range) else episode.showKey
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

    private companion object {
        const val HIDDEN_KEY = "hidden"
    }

    @Synchronized
    internal fun read(title: TmdbSearchTitle): CacheEntry? {
        val file = cacheFile(title)
        if (!file.isFile) return null
        return runCatching {
            val json = JSONObject(file.readText())
            if (json.optBoolean("miss") || json.optBoolean(HIDDEN_KEY)) CacheEntry(null) else CacheEntry(json.toMetadata())
        }.getOrNull()
    }

    /** Hides the artwork for [title] until [restoreHiddenMatches] removes the hide. */
    @Synchronized
    fun clearMatch(title: TmdbSearchTitle) = writeJson(title, JSONObject().put(HIDDEN_KEY, true))

    @Synchronized
    internal fun write(title: TmdbSearchTitle, metadata: TmdbMetadata?) =
        writeJson(title, metadata?.toJson() ?: JSONObject().put("miss", true))

    /** Writes [metadata] unless the user hid artwork for [title] while a lookup was in flight. */
    @Synchronized
    internal fun writeIfNotHidden(title: TmdbSearchTitle, metadata: TmdbMetadata?): Boolean {
        val file = cacheFile(title)
        if (file.isFile && runCatching { JSONObject(file.readText()).optBoolean(HIDDEN_KEY) }.getOrDefault(false)) {
            return false
        }
        writeJson(title, metadata?.toJson() ?: JSONObject().put("miss", true))
        return true
    }

    /** Number of titles whose artwork the user hid. */
    @Synchronized
    fun hiddenMatchCount(): Int = hiddenEntries().size

    /** Removes the user's hides so those titles are looked up again. Plain no-match results stay cached. */
    @Synchronized
    fun restoreHiddenMatches(): Int {
        val hidden = hiddenEntries()
        hidden.forEach(File::delete)
        return hidden.size
    }

    private fun hiddenEntries(): List<File> = directory.listFiles { file -> file.isFile && file.name.endsWith(".json") }
        .orEmpty()
        .filter { file -> runCatching { JSONObject(file.readText()).optBoolean(HIDDEN_KEY) }.getOrDefault(false) }

    private fun writeJson(title: TmdbSearchTitle, json: JSONObject) {
        directory.mkdirs()
        val target = cacheFile(title)
        val temporary = File.createTempFile("tmdb-", ".tmp", directory)
        try {
            temporary.writeText(json.toString())
            try {
                java.nio.file.Files.move(
                    temporary.toPath(),
                    target.toPath(),
                    java.nio.file.StandardCopyOption.REPLACE_EXISTING,
                )
            } catch (_: Exception) {
                target.writeText(json.toString())
            }
        } finally {
            if (temporary.exists()) temporary.delete()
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
    @Volatile private var rejectedApiKey: String? = null
    @Volatile private var backoffUntilMs = 0L

    suspend fun lookup(title: TmdbSearchTitle): TmdbMetadata? = withContext(Dispatchers.IO) {
        val apiKey = runCatching { apiKeyProvider()?.trim()?.takeIf(String::isNotEmpty) }.getOrNull()
            ?: return@withContext null
        cache.read(title)?.let { return@withContext it.metadata }
        if (apiKey == rejectedApiKey || System.currentTimeMillis() < backoffUntilMs) return@withContext null

        requestMutex.withLock {
            cache.read(title)?.let { return@withContext it.metadata }
            if (apiKey == rejectedApiKey || System.currentTimeMillis() < backoffUntilMs) return@withContext null
            val waitFor = minimumRequestIntervalMillis - (System.currentTimeMillis() - lastRequestAtMs)
            if (lastRequestAtMs > 0L && waitFor > 0L) delay(waitFor)
            lastRequestAtMs = System.currentTimeMillis()
            // The request stays inside the lock, so every episode card of one show waits for the
            // same answer and reads it from the cache instead of asking again.
            val response = request(title, apiKey) ?: return@withContext null
            if (!cache.writeIfNotHidden(title, response.metadata)) null else response.metadata
        }
    }

    fun clearMatch(title: TmdbSearchTitle) = cache.clearMatch(title)

    fun hiddenMatchCount(): Int = cache.hiddenMatchCount()

    fun restoreHiddenMatches(): Int = cache.restoreHiddenMatches()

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
            val code = connection.responseCode
            if (code == 401 || code == 403) {
                rejectedApiKey = apiKey
                return null
            }
            if (code == 429) {
                val retryAfterSec = connection.getHeaderField("Retry-After")?.trim()?.toLongOrNull()
                    ?.coerceIn(1L, 120L) ?: 10L
                backoffUntilMs = System.currentTimeMillis() + retryAfterSec * 1_000L
                return null
            }
            if (code !in 200..299) return null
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

    /** Reads the cache directory, so call it off the main thread. Counts the whole cache, not one library. */
    fun hiddenArtworkCount(): Int = client.hiddenMatchCount()

    /** Undoes every "Hide artwork". Returns how many titles were restored. */
    fun restoreHiddenArtwork(): Int = client.restoreHiddenMatches()
}
