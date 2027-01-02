package com.rcplayer.app.data.update

import com.rcplayer.app.core.model.AppRelease
import com.rcplayer.app.core.model.AppVersion
import com.rcplayer.app.core.model.ReleaseNotes
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray

fun interface ReleaseFeed {
    suspend fun releases(): List<AppRelease>
}

/** The project's public releases. No account and nothing about the device is sent. */
class GitHubReleaseFeed(
    private val url: String = "https://api.github.com/repos/rishabh4496/rc-player/releases?per_page=100",
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) : ReleaseFeed {
    override suspend fun releases(): List<AppRelease> = withContext(ioDispatcher) {
        var target = URL(url)
        repeat(MAX_REDIRECTS + 1) {
            currentCoroutineContext().ensureActive()
            val connection = target.openConnection() as HttpURLConnection
            val cancelHook = currentCoroutineContext().job.invokeOnCompletion { cause ->
                if (cause != null) {
                    CoroutineScope(ioDispatcher).launch { runCatching { connection.disconnect() } }
                }
            }
            try {
                connection.instanceFollowRedirects = false
                connection.connectTimeout = 10_000
                connection.readTimeout = 15_000
                connection.setRequestProperty("Accept", "application/vnd.github+json")
                connection.setRequestProperty("User-Agent", "RCPlayer-Android")
                when (val code = connection.responseCode) {
                    301, 302, 303, 307, 308 -> {
                        val location = connection.getHeaderField("Location")
                            ?: throw IOException("Release list redirect had no address")
                        val next = URL(target, location)
                        if (target.protocol.equals("https", ignoreCase = true) &&
                            !next.protocol.equals("https", ignoreCase = true)
                        ) {
                            throw IOException("Refusing non-HTTPS release list redirect")
                        }
                        target = next
                    }
                    200 -> return@withContext parseReleases(connection.inputStream.use { input ->
                        val out = ByteArrayOutputStream()
                        val buffer = ByteArray(16 * 1024)
                        while (true) {
                            currentCoroutineContext().ensureActive()
                            val count = input.read(buffer)
                            if (count < 0) break
                            if (out.size() + count > MAX_BYTES) throw IOException("The release list is too large")
                            out.write(buffer, 0, count)
                        }
                        out.toString("UTF-8")
                    })
                    403, 429 -> throw IOException("GitHub is limiting requests right now. Try again in a while.")
                    else -> throw IOException("Could not read the release list (HTTP $code)")
                }
            } finally {
                cancelHook.dispose()
                connection.disconnect()
            }
        }
        throw IOException("The release list redirected too many times")
    }

    private companion object {
        const val MAX_BYTES = 4 * 1024 * 1024
        const val MAX_REDIRECTS = 3
    }
}

internal fun parseReleases(json: String): List<AppRelease> {
    val array = JSONArray(json)
    return (0 until array.length()).mapNotNull { index ->
        val release = array.optJSONObject(index) ?: return@mapNotNull null
        if (release.optBoolean("draft")) return@mapNotNull null
        val version = AppVersion.parse(release.optString("tag_name")) ?: return@mapNotNull null
        val assets = release.optJSONArray("assets")
        val apk = (0 until (assets?.length() ?: 0))
            .mapNotNull { assets?.optJSONObject(it) }
            .firstOrNull {
                it.optString("name").endsWith(".apk", ignoreCase = true) &&
                    it.optString("browser_download_url").startsWith("https://")
            }
        AppRelease(
            notes = ReleaseNotes(
                version = version,
                date = release.optString("published_at").take(10),
                // A release with no notes has a JSON null body, which optString would print as "null".
                sections = parseNoteSections(if (release.isNull("body")) "" else release.optString("body")),
            ),
            prerelease = release.optBoolean("prerelease"),
            apkUrl = apk?.optString("browser_download_url"),
            sizeBytes = apk?.optLong("size") ?: 0L,
            sha256 = apk?.optString("digest")?.takeIf { it.startsWith("sha256:") }?.removePrefix("sha256:"),
        )
    }
}

/** The newest stable release with an APK that is newer than what is installed. */
fun newestUpdate(releases: List<AppRelease>, installed: AppVersion): AppRelease? =
    releases.filter { !it.prerelease && it.apkUrl != null && it.version > installed }
        .maxByOrNull { it.version }

/** Every version, newest first. The bundled notes win, being written for reading. */
fun mergeHistory(bundled: List<ReleaseNotes>, releases: List<AppRelease>): List<ReleaseNotes> {
    val byVersion = releases.associate { it.version to it.notes } + bundled.associateBy { it.version }
    return byVersion.values.sortedByDescending { it.version }
}
