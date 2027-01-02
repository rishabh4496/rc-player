package com.rcplayer.app.data.smb

import com.rcplayer.app.core.contracts.SmbRepository
import com.rcplayer.app.core.model.*
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.URI
import java.net.URLEncoder

class SmbRepositoryImpl(
    private val adapter: SmbClientAdapter,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) : SmbRepository {
    override suspend fun testConnection(config: SmbShareConfig) = withContext(ioDispatcher) {
        smbResult { adapter.testConnection(config).getOrThrow() }
    }

    override suspend fun listDirectory(config: SmbShareConfig, relativePath: String) = withContext(ioDispatcher) {
        smbResult {
            val wanted = adapter.listDirectory(config, relativePath).getOrThrow()
                .filter { entry ->
                    if (entry.isDirectory) entry.name != "." && entry.name != ".."
                    else entry.name.substringAfterLast('.', missingDelimiterValue = "").lowercase() in extensions ||
                        isSubtitleFile(entry.name)
                }
            attachSidecars(wanted, { it.isDirectory }, { it.name }) { video, subtitle ->
                video.copy(sidecarPath = subtitle.fullPath)
            }
                .sortedWith(compareByDescending<SmbEntry> { it.isDirectory }.thenBy(String.CASE_INSENSITIVE_ORDER) { it.name })
        }
    }

    override fun buildSmbUri(shareId: String, relativePath: String): String {
        fun encode(value: String) = URLEncoder.encode(value, "UTF-8").replace("+", "%20")
        val path = relativePath.replace('\\', '/').trimStart('/').split('/').joinToString("/", transform = ::encode)
        return "smb://" + encode(shareId) + "/" + path
    }

    override fun toVideoItem(config: SmbShareConfig, entry: SmbEntry): VideoItem {
        val path = entry.fullPath.replace('\\', '/')
        val uri = buildSmbUri(config.id, path)
        val name = entry.name.lowercase()
        return VideoItem(
            id = uri,
            uri = uri,
            title = entry.name,
            sourceType = MediaSourceType.SMB,
            smbShareId = config.id,
            sizeBytes = entry.sizeBytes,
            dateModifiedEpochMs = entry.dateModifiedEpochMs,
            folderPath = path.substringBeforeLast('/', ""),
            subtitleUri = entry.sidecarPath?.let { buildSmbUri(config.id, it) },
            isHdrCandidate = hdr.containsMatchIn(name),
            resolutionLabel = when {
                "2160p" in name || "4k" in name -> "2160p"
                "1080p" in name -> "1080p"
                "720p" in name -> "720p"
                else -> null
            },
        )
    }

    companion object {
        private val extensions = setOf("mp4", "mkv", "webm", "mov", "avi", "ts", "m2ts", "m4v", "3gp", "flv", "wmv")
        private val hdr = Regex("hdr|dolby|hlg|10bit|(?:^|[^a-z])dv(?:$|[^a-z])")

        fun parseSmbUri(uri: String): Pair<String, String>? {
            val parsed = runCatching { URI(uri) }.getOrNull() ?: return null
            if (parsed.scheme != "smb" || parsed.authority.isNullOrBlank() ||
                parsed.query != null || parsed.fragment != null || parsed.path.isNullOrEmpty()
            ) return null
            return parsed.authority to parsed.path.removePrefix("/")
        }
    }
}
