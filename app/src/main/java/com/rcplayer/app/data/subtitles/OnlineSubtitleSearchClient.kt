package com.rcplayer.app.data.subtitles

import android.content.Context
import com.rcplayer.app.core.contracts.OnlineSubtitleSearchService
import com.rcplayer.app.core.model.OnlineSubtitleCandidate
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.SocketTimeoutException
import java.net.URL
import java.net.URLEncoder
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.nio.file.StandardCopyOption.REPLACE_EXISTING
import java.util.Locale
import java.util.UUID
import java.util.zip.GZIPInputStream
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class OnlineSubtitleSearchClient(
    private val cacheDir: File,
    private val baseUrl: String = "https://rest.opensubtitles.org",
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) : OnlineSubtitleSearchService {
    constructor(context: Context) : this(File(context.cacheDir, "subtitles"))

    override suspend fun search(query: String, language: String): Result<List<OnlineSubtitleCandidate>> =
        withContext(ioDispatcher) {
            try {
                val cleaned = cleanSubtitleQuery(query)
                if (cleaned.isBlank()) throw IllegalArgumentException("Enter a video title to search for subtitles.")
                val encoded = URLEncoder.encode(cleaned, Charsets.UTF_8.name()).replace("+", "%20")
                val url = URL("${baseUrl.trimEnd('/')}/search/query-$encoded/sublanguageid-${language3(language)}")
                val json = readUrl(url, MAX_SEARCH_BYTES).toString(Charsets.UTF_8)
                val rows = (JsonReader(json).value() as? List<*>)
                    ?: throw IOException("OpenSubtitles returned an invalid search response.")
                Result.success(rows.asSequence().mapNotNull { row ->
                    val item = row as? Map<*, *> ?: return@mapNotNull null
                    val id = item["IDSubtitleFile"]?.toString()?.takeIf(String::isNotBlank) ?: return@mapNotNull null
                    val downloadUrl = item["SubDownloadLink"]?.toString()?.takeIf(String::isNotBlank)
                        ?: return@mapNotNull null
                    val title = item["SubFileName"]?.toString()?.takeIf(String::isNotBlank) ?: "Subtitle $id"
                    OnlineSubtitleCandidate(
                        id = id,
                        title = title,
                        language = item["LanguageName"]?.toString().orEmpty(),
                        format = item["SubFormat"]?.toString()?.takeIf(String::isNotBlank) ?: "srt",
                        downloadUrl = downloadUrl,
                        sourceName = "OpenSubtitles",
                    )
                }.take(MAX_RESULTS).toList())
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                Result.failure(error.toSubtitleError())
            }
        }

    override suspend fun downloadToCache(candidate: OnlineSubtitleCandidate): Result<File> = withContext(ioDispatcher) {
        var temporary: File? = null
        try {
            val downloaded = readUrl(preferHttps(URL(candidate.downloadUrl)), MAX_DOWNLOAD_BYTES)
            val content = if (candidate.downloadUrl.substringBefore('?').endsWith(".gz", ignoreCase = true) ||
                downloaded.startsWithGzipMagic()
            ) {
                GZIPInputStream(ByteArrayInputStream(downloaded)).use { it.readBounded(MAX_DOWNLOAD_BYTES) }
            } else downloaded

            if (!cacheDir.isDirectory && !cacheDir.mkdirs()) throw IOException("Could not create the subtitle cache folder.")
            val safeId = candidate.id.replace(Regex("[^A-Za-z0-9_-]"), "_").take(80).ifBlank { "subtitle" }
            val format = candidate.format.replace(Regex("[^A-Za-z0-9]"), "").lowercase(Locale.ROOT)
                .take(10).ifBlank { "srt" }
            val destination = File(cacheDir, "$safeId.$format")
            temporary = File(cacheDir, ".$safeId.$format.${UUID.randomUUID()}.tmp")
            temporary.writeBytes(content)
            try {
                Files.move(temporary.toPath(), destination.toPath(), ATOMIC_MOVE, REPLACE_EXISTING)
            } catch (_: AtomicMoveNotSupportedException) {
                Files.move(temporary.toPath(), destination.toPath(), REPLACE_EXISTING)
            }
            Result.success(destination)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            Result.failure(error.toSubtitleError())
        } finally {
            temporary?.delete()
        }
    }

    private fun readUrl(initialUrl: URL, maxBytes: Int): ByteArray {
        var url = initialUrl
        repeat(MAX_REDIRECTS + 1) {
            requireSecureUrl(url)
            val connection = url.openConnection() as? HttpURLConnection
                ?: throw IOException("Subtitle links must use HTTP or HTTPS.")
            try {
                connection.instanceFollowRedirects = false
                connection.connectTimeout = CONNECT_TIMEOUT_MS
                connection.readTimeout = READ_TIMEOUT_MS
                connection.setRequestProperty("User-Agent", USER_AGENT)
                when (val status = connection.responseCode) {
                    301, 302, 303, 307, 308 -> {
                        val location = connection.getHeaderField("Location")
                            ?: throw IOException("OpenSubtitles returned a redirect without a destination.")
                        url = URL(url, location)
                    }
                    in 200..299 -> return connection.inputStream.use { it.readBounded(maxBytes) }
                    429 -> throw IOException("OpenSubtitles rate limit reached. Wait a moment before searching again.")
                    503 -> throw IOException("OpenSubtitles is temporarily unavailable. Try again later.")
                    else -> throw IOException("OpenSubtitles returned HTTP $status. Try again later.")
                }
            } finally {
                connection.disconnect()
            }
        }
        throw IOException("OpenSubtitles redirected too many times.")
    }

    private fun requireSecureUrl(url: URL) {
        val host = url.host.removeSurrounding("[", "]").lowercase(Locale.ROOT)
        val loopback = host == "localhost" || host == "::1" || host.startsWith("127.")
        if (url.userInfo != null || (url.protocol != "https" && !(url.protocol == "http" && loopback))) {
            throw IOException("Subtitle URLs must use HTTPS (HTTP is allowed for loopback tests).")
        }
    }

    // The search API still hands out some plain-HTTP links to files it also serves over HTTPS.
    private fun preferHttps(url: URL): URL {
        val host = url.host.lowercase(Locale.ROOT)
        val opensubtitles = host == "opensubtitles.org" || host.endsWith(".opensubtitles.org")
        return if (url.protocol == "http" && opensubtitles) URL("https", url.host, url.file) else url
    }

    private fun language3(language: String): String {
        val code = language.trim().substringBefore('-').lowercase(Locale.ROOT)
        if (code.length == 3 && code.all(Char::isLetter)) return code
        val iso3 = try {
            Locale.forLanguageTag(code).isO3Language.lowercase(Locale.ROOT)
        } catch (_: Exception) {
            ""
        }
        // An unknown tag gives an empty code rather than an exception.
        require(iso3.isNotEmpty()) { "Use a valid two or three letter subtitle language code." }
        return iso3
    }

    private fun Exception.toSubtitleError(): Exception = when (this) {
        is SocketTimeoutException -> IOException("OpenSubtitles did not respond in time. Check your connection and try again.", this)
        is java.net.UnknownHostException, is java.net.ConnectException ->
            IOException("Could not reach OpenSubtitles. Check your internet connection and try again.", this)
        else -> this
    }

    private companion object {
        const val USER_AGENT = "RCPlayer v0.5"
        const val CONNECT_TIMEOUT_MS = 8_000
        const val READ_TIMEOUT_MS = 10_000
        const val MAX_SEARCH_BYTES = 2 * 1024 * 1024
        const val MAX_DOWNLOAD_BYTES = 4 * 1024 * 1024
        const val MAX_RESULTS = 20
        const val MAX_REDIRECTS = 5
    }
}

fun cleanSubtitleQuery(rawTitle: String): String {
    val fileName = rawTitle.trim().substringAfterLast('/').substringAfterLast('\\')
    val withoutExtension = fileName.replace(Regex("(?i)\\.(mp4|mkv|webm|mov|avi|ts|m2ts|m4v|3gp|flv|wmv)$"), "")
    val normalized = withoutExtension.replace('.', ' ').replace('_', ' ').replace(Regex("\\s+"), " ").trim()
    val releaseTags = Regex(
        "(?i)(?:^|\\s)(?:2160p|1080p|720p|480p|4k|8k|x265|x264|h\\.?265|h\\.?264|hevc|av1|hdr10(?:\\+)?|hdr|web[- ]?dl|web[- ]?rip|bluray|blu[- ]?ray|brrip|webrip|remux)\\b.*$",
    )
    return normalized.replace(releaseTags, "").trim().trimEnd('-', '.', '_')
}

private fun InputStream.readBounded(maxBytes: Int): ByteArray {
    val output = ByteArrayOutputStream()
    val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
    var total = 0
    while (true) {
        val read = read(buffer)
        if (read < 0) break
        total += read
        if (total > maxBytes) throw IOException("Subtitle data exceeded the ${maxBytes / (1024 * 1024)} MB limit.")
        output.write(buffer, 0, read)
    }
    return output.toByteArray()
}

private fun ByteArray.startsWithGzipMagic() = size >= 2 && this[0] == 0x1f.toByte() && this[1] == 0x8b.toByte()

private class JsonReader(private val text: String) {
    private var index = 0

    private fun peek(): Char {
        while (text.getOrNull(index)?.isWhitespace() == true) index++
        return requireNotNull(text.getOrNull(index))
    }

    private fun consume(char: Char): Boolean {
        if (peek() != char) return false
        index++
        return true
    }

    fun value(depth: Int = 0): Any? {
        require(depth < 32) { "JSON nesting is too deep" }
        return when {
            consume('{') -> buildMap<String, Any?> {
                if (!consume('}')) {
                    do {
                        val key = string()
                        require(consume(':'))
                        put(key, value(depth + 1))
                    } while (consume(','))
                    require(consume('}'))
                }
            }
            consume('[') -> buildList {
                if (!consume(']')) {
                    do add(value(depth + 1)) while (consume(','))
                    require(consume(']'))
                }
            }
            peek() == '"' -> string()
            else -> {
                val start = index
                while (index < text.length && text[index] !in ",]} \r\n\t") index++
                val token = text.substring(start, index)
                require(token in listOf("true", "false", "null") || token.toDoubleOrNull() != null)
                token.takeUnless { it == "null" }
            }
        }
    }

    private fun string(): String = buildString {
        require(consume('"'))
        while (true) {
            val char = requireNotNull(text.getOrNull(index++))
            if (char == '"') break
            append(if (char != '\\') char else when (val escaped = requireNotNull(text.getOrNull(index++))) {
                'u' -> text.substring(index, index + 4).toInt(16).toChar().also { index += 4 }
                'n' -> '\n'
                'r' -> '\r'
                't' -> '\t'
                'b' -> '\b'
                'f' -> '\u000c'
                '"', '/', '\\' -> escaped
                else -> throw IllegalArgumentException("Invalid JSON escape")
            })
        }
    }
}
