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
    RC_SHARE("RC Share", 8090, supportsCredentials = false),
}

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
) {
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
) {
    fun toHostProfile(
        idOverride: String = id,
        shareName: String = "",
        username: String = "",
        password: String = "",
        domain: String = "",
    ): NetworkHostProfile = NetworkHostProfile(
        id = idOverride,
        displayName = displayName,
        protocol = protocol,
        host = host,
        port = port,
        shareName = shareName,
        basePath = basePath,
        username = username,
        password = password,
        domain = domain,
        controlUrl = controlUrl,
    )
}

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
)

data class CachedDirectoryListing(
    val hostId: String,
    val path: String,
    val entries: List<NetworkEntry>,
    val updatedAtEpochMs: Long,
)

data class LocalShareServerState(
    val isRunning: Boolean = false,
    val shareUrl: String? = null,
    val deviceName: String = "RC Player",
    val port: Int = 8090,
    val sharedVideoCount: Int = 0,
    val errorMessage: String? = null,
)
