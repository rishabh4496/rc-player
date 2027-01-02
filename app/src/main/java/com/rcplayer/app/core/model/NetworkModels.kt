package com.rcplayer.app.core.model

enum class NetworkProtocol(
    val label: String,
    val defaultPort: Int,
    val supportsCredentials: Boolean,
    val requiresShareName: Boolean = false,
) {
    SMB("SMB", 445, supportsCredentials = true, requiresShareName = true),
    DLNA("DLNA / UPnP", 1900, supportsCredentials = false),
    WEBDAV("WebDAV", 8080, supportsCredentials = true),
    FTP("FTP", 21, supportsCredentials = true),
    SFTP("SFTP", 22, supportsCredentials = true),
    HTTP("HTTP Share", 8080, supportsCredentials = true),
    JELLYFIN("Jellyfin", 8096, supportsCredentials = true),
    PLEX("Plex", 32400, supportsCredentials = true),
    RC_SHARE("RC Share", 8090, supportsCredentials = false),
}

enum class NetworkAuthMode { USER_PASSWORD, TOKEN }

data class NetworkHostProfile(
    val id: String,
    val displayName: String,
    val protocol: NetworkProtocol,
    val host: String,
    val port: Int = protocol.defaultPort,
    val shareName: String = "",
    val basePath: String = "",
    val username: String = "",
    val password: String = "",
    val domain: String = "",
    val useHttps: Boolean = false,
    val controlUrl: String? = null,
    val knownHosts: List<String> = listOf(host),
    val deviceFingerprint: String? = null,
    val hostname: String? = null,
    val macAddress: String? = null,
    val lastActiveHost: String? = null,
    val isFavorite: Boolean = false,
    val authMode: NetworkAuthMode = NetworkAuthMode.USER_PASSWORD,
    val allowInsecureTransport: Boolean = false,
    val trustedSshHostKeyFingerprint: String? = null,
) {
    fun allCandidateHosts(): List<String> = buildList {
        lastActiveHost?.trim()?.takeIf { it.isNotEmpty() }?.let(::add)
        host.trim().takeIf { it.isNotEmpty() }?.let(::add)
        knownHosts.map { it.trim() }.filter { it.isNotEmpty() }.forEach(::add)
        hostname?.trim()?.takeIf { it.isNotEmpty() }?.let(::add)
    }.distinct()

    fun hasConflictingIdentity(otherFingerprint: String?, otherMac: String?): Boolean {
        val myMac = macAddress?.trim()?.uppercase()?.takeIf { it.isNotEmpty() }
        val candidateMac = otherMac?.trim()?.uppercase()?.takeIf { it.isNotEmpty() }
        if (myMac != null && candidateMac != null && myMac != candidateMac) return true
        val myFp = deviceFingerprint?.trim()?.takeIf { it.isNotEmpty() }
        val candidateFp = otherFingerprint?.trim()?.takeIf { it.isNotEmpty() }
        if (myFp != null && candidateFp != null && !myFp.equals(candidateFp, ignoreCase = true)) return true
        return false
    }

    /**
     * Whether [other] reads the same files from the same place, so bytes already fetched through
     * this profile are still good. Names, favourites and discovery details do not matter.
     */
    fun servesSameFilesAs(other: NetworkHostProfile): Boolean =
        protocol == other.protocol &&
            host == other.host && lastActiveHost == other.lastActiveHost && port == other.port &&
            shareName == other.shareName && basePath == other.basePath &&
            username == other.username && password == other.password && domain == other.domain &&
            authMode == other.authMode && useHttps == other.useHttps && controlUrl == other.controlUrl

    fun withActiveHost(activeIp: String): NetworkHostProfile {
        val clean = activeIp.trim().ifEmpty { host }
        val mergedHosts = (listOf(clean, host) + knownHosts)
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .distinct()
            .take(12)
        return copy(
            host = clean,
            knownHosts = mergedHosts,
            lastActiveHost = clean,
        )
    }

    fun withMergedEndpoint(
        newHost: String,
        newFingerprint: String? = null,
        newHostname: String? = null,
        newMac: String? = null,
        newDisplayName: String? = null,
        newControlUrl: String? = null,
    ): NetworkHostProfile {
        if (hasConflictingIdentity(newFingerprint, newMac)) return this
        val clean = newHost.trim().ifEmpty { host }
        val mergedHosts = (listOf(clean, host) + knownHosts)
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .distinct()
            .take(12)
        val resolvedName = when {
            displayName.isBlank() || displayName == host || displayName in knownHosts ->
                newDisplayName?.trim()?.takeIf { it.isNotEmpty() } ?: displayName.ifBlank { clean }
            else -> displayName
        }
        return copy(
            displayName = resolvedName,
            host = clean,
            knownHosts = mergedHosts,
            deviceFingerprint = deviceFingerprint?.takeIf { it.isNotBlank() }
                ?: newFingerprint?.takeIf { it.isNotBlank() },
            hostname = newHostname?.trim()?.takeIf { it.isNotEmpty() } ?: hostname,
            macAddress = macAddress?.trim()?.uppercase()?.takeIf { it.isNotEmpty() }
                ?: newMac?.trim()?.uppercase()?.takeIf { it.isNotEmpty() },
            lastActiveHost = clean,
            controlUrl = newControlUrl?.takeIf { it.isNotBlank() } ?: controlUrl,
        )
    }

    fun toSmbShareConfig(): SmbShareConfig = SmbShareConfig(
        id = id,
        displayName = displayName,
        host = host,
        shareName = shareName,
        username = username,
        password = password,
        domain = domain,
        port = port,
    )

    companion object {
        fun fromSmbShareConfig(config: SmbShareConfig): NetworkHostProfile = NetworkHostProfile(
            id = config.id,
            displayName = config.displayName,
            protocol = NetworkProtocol.SMB,
            host = config.host,
            port = config.port,
            shareName = config.shareName,
            username = config.username,
            password = config.password,
            domain = config.domain,
            knownHosts = listOf(config.host),
        )
    }
}

data class DiscoveredHost(
    val id: String,
    val displayName: String,
    val host: String,
    val port: Int,
    val protocol: NetworkProtocol,
    val controlUrl: String? = null,
    val basePath: String = "",
    val detail: String = "",
    val hostname: String? = null,
    val deviceTypeHint: String = "",
    val macAddress: String? = null,
    val deviceFingerprint: String? = null,
) {
    fun toHostProfile(
        idOverride: String = id,
        shareName: String = "",
        username: String = "",
        password: String = "",
        domain: String = "",
    ): NetworkHostProfile = NetworkHostProfile(
        id = idOverride,
        displayName = displayName.ifBlank { hostname ?: host },
        protocol = protocol,
        host = host,
        port = port,
        shareName = shareName,
        basePath = basePath,
        username = username,
        password = password,
        domain = domain,
        controlUrl = controlUrl,
        knownHosts = listOfNotNull(host.takeIf { it.isNotBlank() }).distinct(),
        deviceFingerprint = deviceFingerprint,
        hostname = hostname,
        macAddress = macAddress,
        lastActiveHost = host,
    )
}

data class NetworkTabState(
    val tabId: String,
    val profile: NetworkHostProfile,
    val currentPath: String = "",
    val breadcrumbs: List<String> = listOf(profile.displayName),
    val entries: List<NetworkEntry> = emptyList(),
    val isFromCache: Boolean = false,
    val lastUpdatedEpochMs: Long? = null,
    val searchQuery: String = "",
    val isLoading: Boolean = false,
    val isConnected: Boolean = false,
    val activeEndpointHost: String = profile.host,
    val statusNotice: String? = null,
    val errorMessage: String? = null,
    val presentation: BrowserPresentation = BrowserPresentation(),
)

data class NetworkEntry(
    val id: String,
    val name: String,
    val fullPath: String,
    val isDirectory: Boolean,
    val sizeBytes: Long = 0L,
    val streamUri: String? = null,
    val durationMs: Long = 0L,
    val mimeType: String? = null,
    val itemCountHint: Int? = null,
    val sidecarPath: String? = null,
    val dateModifiedEpochMs: Long = 0L,
)

data class CachedDirectoryListing(
    val hostId: String,
    val path: String,
    val entries: List<NetworkEntry>,
    val updatedAtEpochMs: Long,
)

data class FavoriteFolderBookmark(
    val id: String,
    val hostId: String,
    val hostDisplayName: String,
    val folderName: String,
    val fullPath: String,
)

data class LocalShareServerState(
    val isRunning: Boolean = false,
    val shareUrl: String? = null,
    val deviceName: String = "RC Player",
    val port: Int = 8090,
    val sharedVideoCount: Int = 0,
    val errorMessage: String? = null,
)
