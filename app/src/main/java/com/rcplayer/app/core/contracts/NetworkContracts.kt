package com.rcplayer.app.core.contracts

import com.rcplayer.app.core.model.CachedDirectoryListing
import com.rcplayer.app.core.model.DiscoveredHost
import com.rcplayer.app.core.model.FavoriteFolderBookmark
import com.rcplayer.app.core.model.LocalShareServerState
import com.rcplayer.app.core.model.NetworkEntry
import com.rcplayer.app.core.model.NetworkHostProfile
import com.rcplayer.app.core.model.VideoItem
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.emptyFlow

interface NetworkProfileStore {
    val profilesFlow: Flow<List<NetworkHostProfile>>
    val favoriteFoldersFlow: Flow<List<FavoriteFolderBookmark>>
        get() = emptyFlow()

    suspend fun saveProfile(profile: NetworkHostProfile)
    suspend fun deleteProfile(profileId: String)
    suspend fun toggleFavoriteHost(profileId: String) {}
    suspend fun saveFavoriteFolder(bookmark: FavoriteFolderBookmark) {}
    suspend fun deleteFavoriteFolder(bookmarkId: String) {}
}

interface NetworkDirectoryCache {
    suspend fun get(hostId: String, path: String): CachedDirectoryListing?
    suspend fun put(hostId: String, path: String, entries: List<NetworkEntry>)
    suspend fun invalidateHost(hostId: String)
    suspend fun clear()
}

interface NetworkBrowserRepository {
    suspend fun testConnection(profile: NetworkHostProfile): Result<Unit>
    suspend fun listDirectory(profile: NetworkHostProfile, path: String = ""): Result<List<NetworkEntry>>
    fun toVideoItem(profile: NetworkHostProfile, entry: NetworkEntry): VideoItem
    suspend fun prepareProfile(profile: NetworkHostProfile): Result<NetworkHostProfile> = Result.success(profile)
}

interface NetworkDiscoveryService {
    val discoveredHostsFlow: StateFlow<List<DiscoveredHost>>
    val isScanningFlow: StateFlow<Boolean>

    fun startScan()
    fun stopScan()
}

interface LocalShareServer {
    val stateFlow: StateFlow<LocalShareServerState>

    fun start(videosProvider: () -> List<VideoItem>)
    fun stop()
}

interface HostEndpointResolver {
    suspend fun resolveActiveEndpoint(profile: NetworkHostProfile, timeoutMs: Int = 450): String?
    fun findMatchingProfile(
        discovered: DiscoveredHost,
        savedProfiles: List<NetworkHostProfile>,
    ): NetworkHostProfile?
}
