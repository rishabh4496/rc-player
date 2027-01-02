package com.rcplayer.app.data.network.protocols

import com.rcplayer.app.core.contracts.NetworkBrowserRepository
import com.rcplayer.app.core.contracts.HostEndpointResolver
import com.rcplayer.app.core.contracts.SmbRepository
import com.rcplayer.app.core.model.*
import com.rcplayer.app.core.model.NetworkProtocol.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.IOException
import java.net.URI
import java.net.URLEncoder

class UnifiedNetworkRepository(
    private val smbRepository: SmbRepository,
    private val http: WebDavHttpProtocolClient = WebDavHttpProtocolClient(),
    private val dlna: DlnaProtocolClient = DlnaProtocolClient(),
    private val ftp: FtpProtocolClient = FtpProtocolClient(),
    private val sftp: SftpProtocolClient = SftpProtocolClient(),
    private val jellyfin: JellyfinProtocolClient = JellyfinProtocolClient(),
    private val plex: PlexProtocolClient = PlexProtocolClient(),
    private val endpointResolver: HostEndpointResolver? = null,
    private val onProfileEndpointUpdated: (suspend (NetworkHostProfile) -> Unit)? = null,
) : NetworkBrowserRepository {
    override suspend fun testConnection(profile: NetworkHostProfile): Result<Unit> = withEndpointFailover(profile) { candidate ->
        if (candidate.protocol == SMB) smbRepository.testConnection(candidate.toSmbShareConfig())
        else listDirectoryOnce(candidate).map { Unit }
    }

    override suspend fun listDirectory(profile: NetworkHostProfile, path: String) =
        withEndpointFailover(profile) { candidate -> listDirectoryOnce(candidate, path) }

    private suspend fun listDirectoryOnce(profile: NetworkHostProfile, path: String = "") = when (profile.protocol) {
        SMB -> smbRepository.listDirectory(profile.toSmbShareConfig(), path).map { entries ->
            entries.map {
                NetworkEntry(smbRepository.buildSmbUri(profile.id, it.fullPath), it.name, it.fullPath,
                    it.isDirectory, it.sizeBytes, itemCountHint = it.itemCountHint, sidecarPath = it.sidecarPath,
                    dateModifiedEpochMs = it.dateModifiedEpochMs)
            }
        }
        DLNA -> dlna.listDirectory(profile, path)
        WEBDAV, HTTP, RC_SHARE -> http.listDirectory(profile, path)
        JELLYFIN -> jellyfin.listDirectory(profile, path)
        PLEX -> plex.listDirectory(profile, path)
        FTP -> ftp.listDirectory(profile, path)
        SFTP -> sftp.listDirectory(profile, path)
    }

    override suspend fun prepareProfile(profile: NetworkHostProfile): Result<NetworkHostProfile> =
        withEndpointFailover(profile) { candidate ->
            if (candidate.protocol == JELLYFIN) jellyfin.prepareProfile(candidate) else Result.success(candidate)
        }

    private suspend fun <T> withEndpointFailover(
        profile: NetworkHostProfile,
        operation: suspend (NetworkHostProfile) -> Result<T>,
    ): Result<T> {
        val original = operation(profile)
        val resolver = endpointResolver ?: return original
        if (original.isSuccess || profile.allCandidateHosts().size <= 1) return original
        val activeHost = try {
            resolver.resolveActiveEndpoint(profile)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            null
        }
        if (activeHost.isNullOrBlank() || activeHost == profile.host) return original

        val updated = profile.withActiveHost(activeHost).let { active ->
            if (active.protocol != DLNA || active.controlUrl.isNullOrBlank()) active
            else rewriteUrlHost(active.controlUrl, activeHost)?.let { active.copy(controlUrl = it) } ?: active
        }
        val retried = operation(updated)
        if (retried.isSuccess) onProfileEndpointUpdated?.invoke(updated)
        return retried
    }

    private fun rewriteUrlHost(value: String, host: String): String? = runCatching {
        val uri = URI(value)
        val rawAuthority = uri.rawAuthority ?: return null
        val userInfo = uri.rawUserInfo?.let { "$it@" }.orEmpty()
        val port = uri.port.takeIf { it >= 0 }?.let { ":$it" }.orEmpty()
        val replacementHost = host.trim().removePrefix("[").removeSuffix("]")
            .let { if (':' in it) "[$it]" else it }
        val newAuthority = userInfo + replacementHost + port
        val prefix = "${uri.scheme}://$rawAuthority"
        if (value.startsWith(prefix, ignoreCase = true)) {
            "${uri.scheme}://$newAuthority${value.substring(prefix.length)}"
        } else {
            URI(uri.scheme, newAuthority, uri.path, uri.query, uri.fragment).toASCIIString()
        }
    }.getOrNull()

    override fun toVideoItem(profile: NetworkHostProfile, entry: NetworkEntry): VideoItem {
        if (profile.protocol == SMB) {
            return smbRepository.toVideoItem(profile.toSmbShareConfig(),
                SmbEntry(entry.name, entry.fullPath, entry.isDirectory, entry.sizeBytes, entry.itemCountHint,
                    entry.sidecarPath, entry.dateModifiedEpochMs))
                .copy(durationMs = entry.durationMs)
        }
        val scheme = when (profile.protocol) {
            FTP -> "rcftp"
            SFTP -> "rcsftp"
            WEBDAV, HTTP, RC_SHARE, JELLYFIN, PLEX -> "rchttp"
            else -> null
        }
        fun uriFor(path: String, streamUri: String? = null): String = when {
            scheme != null -> {
                val cleanPath = if (profile.protocol == PLEX && '?' in path) path.substringBefore('?') else path
                val base = "$scheme://${encode(profile.id)}/${encodePath(cleanPath)}"
                val rawQuery = when {
                    scheme == "rchttp" && streamUri != null ->
                        runCatching { URI(streamUri).rawQuery }.getOrNull()?.takeIf { it.isNotEmpty() }
                    profile.protocol == PLEX && '?' in path ->
                        path.substringAfter('?').takeIf { it.isNotEmpty() }
                    else -> null
                }
                if (rawQuery != null) "$base?$rawQuery" else base
            }
            else -> streamUri?.let { raw -> rewriteUrlHost(raw, profile.host) ?: raw }
                ?: profile.httpUri(path).toASCIIString()
        }
        val uri = uriFor(entry.fullPath, entry.streamUri)
        return VideoItem(
            id = uri, title = entry.name, uri = uri, sourceType = MediaSourceType.NETWORK,
            smbShareId = profile.id, sizeBytes = entry.sizeBytes, durationMs = entry.durationMs,
            folderPath = entry.fullPath.substringBeforeLast('/', ""),
            subtitleUri = entry.sidecarPath?.let { uriFor(it) },
            dateModifiedEpochMs = entry.dateModifiedEpochMs,
        )
    }
}

internal data class ProfileUriParts(
    val scheme: String,
    val profileId: String,
    val path: String,
    val rawQuery: String? = null,
)

internal fun parseProfileUriWithQuery(uri: String): ProfileUriParts? {
    val parsed = runCatching { URI(uri) }.getOrNull() ?: return null
    val scheme = parsed.scheme?.lowercase() ?: return null
    if (scheme !in setOf("smb", "rcftp", "rcsftp", "rchttp") ||
        (parsed.rawQuery != null && scheme != "rchttp") ||
        parsed.fragment != null || parsed.authority.isNullOrBlank() || parsed.path.isNullOrEmpty()
    ) return null
    return ProfileUriParts(scheme, parsed.authority, parsed.path.removePrefix("/"), parsed.rawQuery?.takeIf { it.isNotEmpty() })
}

fun parseProfileUri(uri: String): Triple<String, String, String>? {
    val parsed = runCatching { URI(uri) }.getOrNull() ?: return null
    val scheme = parsed.scheme?.lowercase() ?: return null
    if (scheme !in setOf("smb", "rcftp", "rcsftp", "rchttp") || parsed.query != null ||
        parsed.fragment != null || parsed.authority.isNullOrBlank() || parsed.path.isNullOrEmpty()
    ) return null
    return Triple(scheme, parsed.authority, parsed.path.removePrefix("/"))
}

private fun encode(value: String) = URLEncoder.encode(value, "UTF-8").replace("+", "%20")
internal fun encodePath(path: String) = path.trimStart('/').split('/').joinToString("/") { encode(it) }
internal fun NetworkHostProfile.remotePath(path: String) =
    "/" + listOf(basePath.trim('/'), path.trimStart('/')).filter { it.isNotEmpty() }.joinToString("/")

internal fun String.isVideo() = fileExtension(this) in VIDEO_EXTENSIONS

internal suspend fun browse(block: () -> List<NetworkEntry>): Result<List<NetworkEntry>> =
    networkCall {
        attachSidecars(block(), { it.isDirectory }, { it.name }) { video, subtitle ->
            video.copy(sidecarPath = subtitle.fullPath)
        }.sortedWith(compareByDescending<NetworkEntry> { it.isDirectory }
            .thenBy(String.CASE_INSENSITIVE_ORDER) { it.name })
    }

internal suspend fun <T> networkCall(block: () -> T): Result<T> = withContext(Dispatchers.IO) {
    try {
        Result.success(block())
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        val message = when (e) {
            is java.net.SocketTimeoutException, is java.net.UnknownHostException, is java.net.ConnectException ->
                "Host unreachable. Check the address, port and Wi-Fi connection."
            else -> e.message ?: "Unable to list this folder. Check the network profile."
        }
        Result.failure(IOException(message, e))
    }
}
