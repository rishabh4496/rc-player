package com.rcplayer.app.data.update

import com.rcplayer.app.core.model.AppRelease
import com.rcplayer.app.core.model.AppVersion
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.util.Locale
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

interface UpdatePackageStore {
    /** The complete, checked APK for [release] if it is already here. */
    suspend fun downloaded(release: AppRelease): File?

    /** Fetches the APK, continuing a partial download. [onBytes] gets the total so far. */
    suspend fun download(release: AppRelease, onBytes: (Long) -> Unit): File

    /** Removes any downloaded or partial package for [release]. */
    suspend fun delete(release: AppRelease) = Unit

    /** Removes packages that are no newer than what is installed. */
    suspend fun prune(installed: AppVersion)
}

class HttpUpdatePackageStore(
    private val directory: File,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) : UpdatePackageStore {
    private fun target(release: AppRelease) = File(directory, "rc-player-${release.version}.apk")

    override suspend fun downloaded(release: AppRelease): File? = withContext(ioDispatcher) {
        target(release).takeIf { it.isFile && matches(it, release) }
    }

    override suspend fun download(release: AppRelease, onBytes: (Long) -> Unit): File = withContext(ioDispatcher) {
        val apk = target(release)
        if (apk.isFile && matches(apk, release)) return@withContext apk
        val url = release.apkUrl ?: throw IOException("This release has no APK to download")
        directory.mkdirs()
        val partial = File(directory, apk.name + ".part")
        if (release.sizeBytes > 0 && partial.length() >= release.sizeBytes) partial.delete()
        fetch(URL(url), partial, release.sizeBytes, onBytes)
        if (!matches(partial, release)) {
            partial.delete()
            throw IOException("The download did not match the published file. Try again.")
        }
        apk.delete()
        if (!partial.renameTo(apk)) throw IOException("Could not save the downloaded update")
        apk
    }

    override suspend fun delete(release: AppRelease) = withContext(ioDispatcher) {
        val apk = target(release)
        apk.delete()
        File(directory, apk.name + ".part").delete()
        Unit
    }

    override suspend fun prune(installed: AppVersion) = withContext(ioDispatcher) {
        directory.listFiles()?.forEach { file ->
            val version = AppVersion.parse(file.name.removePrefix("rc-player-").removeSuffix(".part").removeSuffix(".apk"))
            if (version == null || version <= installed) file.delete()
        }
        Unit
    }

    private suspend fun fetch(start: URL, partial: File, expected: Long, onBytes: (Long) -> Unit) {
        var url = start
        var redirects = 0
        var resetPartialOnce = false
        while (redirects < MAX_REDIRECTS) {
            requireSecure(url)
            val have = partial.length()
            val connection = url.openConnection() as HttpURLConnection
            // Cancelling must not wait for a stalled read to time out or block the cancelling UI thread.
            val hook = currentCoroutineContext().job.invokeOnCompletion { cause ->
                if (cause != null) {
                    CoroutineScope(ioDispatcher).launch { runCatching { connection.disconnect() } }
                }
            }
            try {
                connection.instanceFollowRedirects = false
                connection.connectTimeout = 12_000
                connection.readTimeout = 30_000
                connection.setRequestProperty("User-Agent", "RCPlayer-Android")
                if (have > 0) connection.setRequestProperty("Range", "bytes=$have-")
                when (val code = connection.responseCode) {
                    301, 302, 303, 307, 308 -> {
                        redirects++
                        url = URL(
                            url,
                            connection.getHeaderField("Location") ?: throw IOException("Download redirect had no address"),
                        )
                    }
                    416 -> {
                        if (have > 0 && !resetPartialOnce) {
                            resetPartialOnce = true
                            partial.delete()
                            continue
                        }
                        throw IOException("Download failed (HTTP 416)")
                    }
                    200, 206 -> {
                        if (code == 206 && have > 0) {
                            val rangeStart = parseContentRangeStart(connection.getHeaderField("Content-Range"))
                            if (rangeStart != have) {
                                if (!resetPartialOnce) {
                                    resetPartialOnce = true
                                    partial.delete()
                                    continue
                                }
                                throw IOException("Server returned an unexpected byte range for the update download")
                            }
                        }
                        val resumed = code == 206 && have > 0
                        var written = if (resumed) have else 0L
                        connection.inputStream.use { input ->
                            FileOutputStream(partial, resumed).use { output ->
                                val buffer = ByteArray(64 * 1024)
                                while (true) {
                                    currentCoroutineContext().ensureActive()
                                    val count = input.read(buffer)
                                    if (count < 0) break
                                    written += count
                                    if (expected > 0 && written > expected) {
                                        throw IOException("The download is larger than the published file")
                                    }
                                    output.write(buffer, 0, count)
                                    onBytes(written)
                                }
                            }
                        }
                        if (expected > 0 && written < expected) {
                            throw IOException("The connection dropped. Tap download to continue.")
                        }
                        return
                    }
                    else -> throw IOException("Download failed (HTTP $code)")
                }
            } finally {
                hook.dispose()
                connection.disconnect()
            }
        }
        throw IOException("The download redirected too many times")
    }

    private fun requireSecure(url: URL) {
        val host = url.host.lowercase(Locale.ROOT)
        val loopback = host == "localhost" || host == "::1" || host == "[::1]" || isIpv4Loopback(host)
        if (!url.protocol.equals("https", ignoreCase = true) && !(url.protocol.equals("http", ignoreCase = true) && loopback)) {
            throw IOException("Updates must be downloaded over HTTPS")
        }
    }

    private fun isIpv4Loopback(host: String): Boolean {
        val parts = host.split('.')
        if (parts.size != 4 || parts[0] != "127") return false
        return parts.all { part ->
            part.isNotEmpty() && part.all(Char::isDigit) && (part.toIntOrNull() ?: -1) in 0..255
        }
    }

    private fun parseContentRangeStart(header: String?): Long? {
        val value = header?.trim() ?: return null
        if (!value.startsWith("bytes ", ignoreCase = true)) return null
        val range = value.substring(6).trim().substringBefore('/')
        val start = range.substringBefore('-', missingDelimiterValue = "").trim()
        return start.toLongOrNull()
    }

    private suspend fun matches(file: File, release: AppRelease): Boolean {
        if (release.sizeBytes > 0 && file.length() != release.sizeBytes) return false
        val expected = release.sha256 ?: return file.length() > 0
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buffer = ByteArray(64 * 1024)
            while (true) {
                currentCoroutineContext().ensureActive()
                val count = input.read(buffer)
                if (count < 0) break
                digest.update(buffer, 0, count)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }.equals(expected, ignoreCase = true)
    }

    private companion object {
        const val MAX_REDIRECTS = 6
    }
}
