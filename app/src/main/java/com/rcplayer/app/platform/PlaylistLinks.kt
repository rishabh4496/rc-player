package com.rcplayer.app.platform

import com.rcplayer.app.core.model.MediaSourceType
import com.rcplayer.app.core.model.VideoItem
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URI

/** Playlist files larger than this are refused rather than read into memory. */
internal const val MAX_PLAYLIST_BYTES = 1024 * 1024

/** Entries past this count are skipped so one playlist cannot flood the queue. */
internal const val MAX_PLAYLIST_ENTRIES = 500

private const val MAX_PLAYLIST_REDIRECTS = 3
private const val SAFE_REFERENCE_PUNCTUATION = "-._~!\$&'()*+,;=:@/?#"
private const val HEX_DIGITS = "0123456789ABCDEF"
private val webSchemes = setOf("http", "https")

/** Extensions a playlist may queue: the app's video formats plus HLS streams. */
private val playlistEntryExtensions =
    setOf("mp4", "mkv", "webm", "mov", "avi", "ts", "m2ts", "m4v", "3gp", "flv", "wmv", "m3u8")

/** True when the link's path ends in `.m3u8`, an HLS stream. A query string does not hide it. */
fun isHlsLink(link: String): Boolean = linkPath(link)?.endsWith(".m3u8", ignoreCase = true) == true

/** True when the link's path ends in `.m3u`, a playlist of video links. */
fun isM3uPlaylistLink(link: String): Boolean = linkPath(link)?.endsWith(".m3u", ignoreCase = true) == true

private fun linkPath(link: String): String? =
    runCatching { URI(encodeLink(link)!!).path }.getOrNull()

/** Scheme and authority, which keep their own brackets (IPv6 addresses). */
private val authorityPrefix = Regex("""^(?:[a-zA-Z][a-zA-Z0-9+.-]*:)?//[^/?#\\]*""")

/** [raw] with everything after the host made safe for a URI, or null when it is not a link at all. */
internal fun encodeLink(raw: String): String? {
    val text = raw.trim()
    val authority = authorityPrefix.find(text)?.value.orEmpty()
    val rest = text.substring(authority.length)
    val encodedRest = if (rest.isEmpty()) "" else encodeReference(rest) ?: return null
    return (authority.replace(" ", "%20") + encodedRest).ifEmpty { null }
}

/** One playlist entry that passed every check and may be queued. */
internal data class M3uEntry(val uri: URI, val title: String)

/** Accepted entries in file order, plus how many lines were refused or over the cap. */
internal data class M3uPlaylist(val entries: List<M3uEntry>, val skipped: Int)

sealed interface M3uLoadResult {
    data class Loaded(val items: List<VideoItem>, val skipped: Int) : M3uLoadResult
    data class Failed(val message: String) : M3uLoadResult
}

/**
 * Downloads an http or https `.m3u` playlist and returns its supported entries as queue items in
 * file order. Blocking: call it off the main thread.
 *
 * No credentials are sent. A redirect or entry that leaves the playlist's own origin (scheme, host
 * and port) is refused, and so is any link carrying a username or password.
 */
fun loadM3uPlaylist(link: String): M3uLoadResult {
    val playlistUri = parseWebLink(link)
        ?: return M3uLoadResult.Failed("Playlist links must be http or https, without a username or password.")
    return try {
        val (finalUri, text) = fetchPlaylistText(playlistUri)
        val playlist = parseM3u(text, finalUri)
        if (playlist.entries.isEmpty()) {
            M3uLoadResult.Failed("This playlist has no videos RC Player can open.")
        } else {
            M3uLoadResult.Loaded(
                items = playlist.entries.map { entry ->
                    VideoItem(
                        id = entry.uri.toString(),
                        title = entry.title,
                        uri = entry.uri.toString(),
                        sourceType = MediaSourceType.NETWORK,
                    )
                },
                skipped = playlist.skipped,
            )
        }
    } catch (error: PlaylistFetchException) {
        M3uLoadResult.Failed(error.message)
    } catch (error: IOException) {
        M3uLoadResult.Failed("RC Player can't reach this playlist.")
    }
}

/** Parses M3U text. Comments, the header and blank lines are ignored; `#EXTINF` names the next entry. */
internal fun parseM3u(text: String, playlist: URI): M3uPlaylist {
    val entries = LinkedHashMap<String, M3uEntry>()
    var skipped = 0
    var pendingTitle: String? = null
    text.removePrefix("\uFEFF").lineSequence().forEach { raw ->
        val line = raw.trim()
        when {
            line.isEmpty() -> Unit
            line.startsWith("#EXTINF") -> pendingTitle = line.substringAfter(',', "").trim().ifEmpty { null }
            line.startsWith("#") -> Unit
            else -> {
                val entry = resolveEntry(playlist, line, pendingTitle)
                pendingTitle = null
                when {
                    entry == null -> skipped++
                    entries.containsKey(entry.uri.toString()) -> Unit
                    entries.size >= MAX_PLAYLIST_ENTRIES -> skipped++
                    else -> entries[entry.uri.toString()] = entry
                }
            }
        }
    }
    return M3uPlaylist(entries.values.toList(), skipped)
}

private fun resolveEntry(playlist: URI, line: String, title: String?): M3uEntry? {
    val target = resolveReference(playlist, line)
        ?.takeIf { isWebUri(it) && it.userInfo == null && sameOrigin(playlist, it) }
        ?: return null
    val fileName = target.path.orEmpty().substringAfterLast('/')
    if (fileName.substringAfterLast('.', "").lowercase() !in playlistEntryExtensions) return null
    return M3uEntry(target, title ?: fileName.substringBeforeLast('.'))
}

/** Same scheme, host and effective port. Schemes and hosts compare without case. */
internal fun sameOrigin(a: URI, b: URI): Boolean =
    a.scheme.equals(b.scheme, ignoreCase = true) &&
        a.host != null && a.host.equals(b.host, ignoreCase = true) &&
        effectivePort(a) == effectivePort(b)

private fun effectivePort(uri: URI): Int = when {
    uri.port != -1 -> uri.port
    uri.scheme.equals("https", ignoreCase = true) -> 443
    else -> 80
}

private fun isWebUri(uri: URI): Boolean =
    uri.scheme?.lowercase() in webSchemes && !uri.host.isNullOrBlank()

private fun parseWebLink(link: String): URI? {
    val uri = runCatching { URI(encodeLink(link)!!) }.getOrNull() ?: return null
    return uri.takeIf { isWebUri(it) && it.userInfo == null }
}

/**
 * Resolves a playlist reference against its base. Backslashes become slashes, and characters that
 * URIs do not allow are percent-encoded. Control characters make the reference invalid.
 */
private fun resolveReference(base: URI, reference: String): URI? {
    val encoded = encodeReference(reference) ?: return null
    return runCatching { rootedBase(base).resolve(encoded) }.getOrNull()
}

/** A base with an empty path would resolve `x.mp4` to a wrong host, so give it `/`. */
private fun rootedBase(base: URI): URI =
    if (base.rawPath.isNullOrEmpty()) URI("${base.scheme}://${base.rawAuthority}/") else base

private fun encodeReference(raw: String): String? {
    val text = raw.trim().replace('\\', '/')
    if (text.isEmpty()) return null
    val out = StringBuilder(text.length)
    var i = 0
    while (i < text.length) {
        val codePoint = text.codePointAt(i)
        val char = text[i]
        when {
            codePoint < 0x20 || codePoint == 0x7f -> return null
            char == '%' && i + 2 < text.length && isHex(text[i + 1]) && isHex(text[i + 2]) -> out.append('%')
            char == '%' -> out.append("%25")
            char in 'a'..'z' || char in 'A'..'Z' || char in '0'..'9' || char in SAFE_REFERENCE_PUNCTUATION ->
                out.append(char)
            else -> String(Character.toChars(codePoint)).toByteArray(Charsets.UTF_8).forEach { byte ->
                val value = byte.toInt() and 0xff
                out.append('%').append(HEX_DIGITS[value shr 4]).append(HEX_DIGITS[value and 0xf])
            }
        }
        i += Character.charCount(codePoint)
    }
    return out.toString()
}

private fun isHex(char: Char): Boolean = char in '0'..'9' || char in 'a'..'f' || char in 'A'..'F'

/** The only redirect target the playlist fetch follows: a same-origin web URI without credentials. */
private fun resolveSameOriginRedirect(origin: URI, current: URI, location: String): URI? =
    resolveReference(current, location)?.takeIf { isWebUri(it) && it.userInfo == null && sameOrigin(origin, it) }

private class PlaylistFetchException(override val message: String) : IOException(message)

/** Returns the final URL after same-origin redirects, and its body. No headers carry credentials. */
private fun fetchPlaylistText(playlist: URI): Pair<URI, String> {
    var current = playlist
    for (hop in 0..MAX_PLAYLIST_REDIRECTS) {
        val connection = current.toURL().openConnection() as HttpURLConnection
        try {
            connection.instanceFollowRedirects = false
            connection.connectTimeout = 8_000
            connection.readTimeout = 10_000
            connection.setRequestProperty("Accept", "*/*")
            when (val code = connection.responseCode) {
                HttpURLConnection.HTTP_OK -> return current to connection.inputStream.use(::readPlaylistText)
                in 300..399 -> {
                    current = connection.getHeaderField("Location")
                        ?.let { resolveSameOriginRedirect(playlist, current, it) }
                        ?: throw PlaylistFetchException(
                            "The playlist redirects to another server, which RC Player doesn't follow.",
                        )
                }
                else -> throw PlaylistFetchException("The playlist server returned HTTP $code.")
            }
        } finally {
            connection.disconnect()
        }
    }
    throw PlaylistFetchException("The playlist redirected too many times.")
}

private fun readPlaylistText(input: InputStream): String {
    val buffer = ByteArrayOutputStream()
    val chunk = ByteArray(8 * 1024)
    while (true) {
        val count = input.read(chunk)
        if (count < 0) break
        if (buffer.size() + count > MAX_PLAYLIST_BYTES) {
            throw PlaylistFetchException("This playlist is too large for RC Player to open.")
        }
        buffer.write(chunk, 0, count)
    }
    return String(buffer.toByteArray(), Charsets.UTF_8)
}
