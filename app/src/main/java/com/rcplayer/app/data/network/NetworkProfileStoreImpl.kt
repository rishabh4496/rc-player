package com.rcplayer.app.data.network

import android.content.Context
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import com.rcplayer.app.core.contracts.NetworkProfileStore
import com.rcplayer.app.core.model.FavoriteFolderBookmark
import com.rcplayer.app.core.model.NetworkAuthMode
import com.rcplayer.app.core.model.NetworkHostProfile
import com.rcplayer.app.core.model.NetworkProtocol
import com.rcplayer.app.core.model.SmbShareConfig
import com.rcplayer.app.data.settings.DataStoreSettingsPersistence
import com.rcplayer.app.data.settings.InMemorySettingsPersistence
import com.rcplayer.app.data.settings.SettingsPersistence
import com.rcplayer.app.data.settings.SmbCredentials
import java.util.UUID
import com.rcplayer.app.data.settings.ignoringPlaybackPositions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEmpty
import kotlinx.coroutines.withContext

interface NetworkProfilePersistence : SettingsPersistence

interface NetworkProfileCredentialRecovery {
    val credentialReentryProfileIds: StateFlow<Set<String>>
}

class InMemoryNetworkProfilePersistence :
    NetworkProfilePersistence, SettingsPersistence by InMemorySettingsPersistence()

// Share the existing DataStore and Keystore fallback/migration logic with SettingsStore.
class DataStoreNetworkProfilePersistence(context: Context) :
    NetworkProfilePersistence, SettingsPersistence by DataStoreSettingsPersistence(context)

private const val ORDER = "network:order:"
private const val FAVORITE = "network:favorite:"
private const val FAVORITE_FOLDER_ORDER = "favfolder:order:"
private const val FAVORITE_FOLDER_HOST_ID = "favfolder:hostId:"
private const val FAVORITE_FOLDER_HOST_NAME = "favfolder:hostName:"
private const val FAVORITE_FOLDER_NAME = "favfolder:name:"
private const val FAVORITE_FOLDER_PATH = "favfolder:path:"

private class Keys(id: String) {
    val order = longPreferencesKey(ORDER + id)
    val favorite = booleanPreferencesKey(FAVORITE + id)
    val authMode = stringPreferencesKey("network:authMode:$id")
    val token = stringPreferencesKey("network:token:$id")
    val display = stringPreferencesKey("network:display:$id")
    val protocol = stringPreferencesKey("network:protocol:$id")
    val host = stringPreferencesKey("network:host:$id")
    val port = intPreferencesKey("network:port:$id")
    val share = stringPreferencesKey("network:share:$id")
    val path = stringPreferencesKey("network:path:$id")
    val https = booleanPreferencesKey("network:https:$id")
    val control = stringPreferencesKey("network:control:$id")
    val knownHosts = stringPreferencesKey("network:knownHosts:$id")
    val fingerprint = stringPreferencesKey("network:fingerprint:$id")
    val hostname = stringPreferencesKey("network:hostname:$id")
    val mac = stringPreferencesKey("network:mac:$id")
    val lastActive = stringPreferencesKey("network:lastActive:$id")
    val allowInsecureTransport = booleanPreferencesKey("network:allowInsecureTransport:$id")
    val trustedSshHostKeyFingerprint = stringPreferencesKey("network:sshHostKeyFingerprint:$id")
}

private class FavoriteFolderKeys(id: String) {
    val order = longPreferencesKey(FAVORITE_FOLDER_ORDER + id)
    val hostId = stringPreferencesKey(FAVORITE_FOLDER_HOST_ID + id)
    val hostName = stringPreferencesKey(FAVORITE_FOLDER_HOST_NAME + id)
    val name = stringPreferencesKey(FAVORITE_FOLDER_NAME + id)
    val path = stringPreferencesKey(FAVORITE_FOLDER_PATH + id)

    fun removeFrom(prefs: androidx.datastore.preferences.core.MutablePreferences) {
        prefs.remove(order)
        prefs.remove(hostId)
        prefs.remove(hostName)
        prefs.remove(name)
        prefs.remove(path)
    }
}

private fun normalizedHosts(hosts: Iterable<String>, host: String): List<String> =
    (hosts + host).map(String::trim).filter(String::isNotEmpty).distinct()

private fun Preferences.orders() = asMap().entries
    .filter { it.key.name.startsWith(ORDER) }
    .associate { it.key.name.removePrefix(ORDER) to it.value as Long }

private fun Preferences.favoriteFolderOrders() = asMap().entries
    .filter { it.key.name.startsWith(FAVORITE_FOLDER_ORDER) }
    .associate { it.key.name.removePrefix(FAVORITE_FOLDER_ORDER) to it.value as Long }

class NetworkProfileStoreImpl(
    private val persistence: NetworkProfilePersistence,
    legacySmbSharesFlow: Flow<List<SmbShareConfig>> = emptyFlow(),
    private val onDeleteLegacyShare: (suspend (String) -> Unit)? = null,
    legacyCredentialReentryIdsFlow: Flow<Set<String>> = emptyFlow(),
) : NetworkProfileStore, NetworkProfileCredentialRecovery {
    constructor(
        context: Context,
        legacySmbSharesFlow: Flow<List<SmbShareConfig>> = emptyFlow(),
        onDeleteLegacyShare: (suspend (String) -> Unit)? = null,
        legacyCredentialReentryIdsFlow: Flow<Set<String>> = emptyFlow(),
    ) : this(
        DataStoreNetworkProfilePersistence(context),
        legacySmbSharesFlow,
        onDeleteLegacyShare,
        legacyCredentialReentryIdsFlow,
    )

    private val recoveryIds = MutableStateFlow<Set<String>>(emptySet())
    override val credentialReentryProfileIds: StateFlow<Set<String>> = recoveryIds
    @Volatile
    private var latestLegacyUnavailable: Set<String> = emptySet()

    private data class SavedProfilesSnapshot(
        val profiles: List<NetworkHostProfile>,
        val unavailableIds: Set<String>,
    )

    private val saved = persistence.data.ignoringPlaybackPositions().map { prefs ->
        val unavailable = linkedSetOf<String>()
        val profiles = prefs.orders().entries.sortedBy { it.value }.mapNotNull { (id, _) ->
            val keys = Keys(id)
            val protocol = NetworkProtocol.entries.find { it.name == prefs[keys.protocol] }
                ?: return@mapNotNull null
            val token = prefs[keys.token]
            val credentials = token?.let { stored ->
                runCatching { persistence.credentials(stored) }.getOrNull()
            }
            if (protocol.supportsCredentials && (token == null || credentials == null)) unavailable += id
            NetworkHostProfile(
                id = id,
                displayName = prefs[keys.display].orEmpty(),
                protocol = protocol,
                host = prefs[keys.host].orEmpty(),
                port = prefs[keys.port] ?: protocol.defaultPort,
                shareName = prefs[keys.share].orEmpty(),
                basePath = prefs[keys.path].orEmpty(),
                username = credentials?.username.orEmpty(),
                password = credentials?.password.orEmpty(),
                domain = credentials?.domain.orEmpty(),
                useHttps = prefs[keys.https] ?: false,
                controlUrl = prefs[keys.control],
                knownHosts = prefs[keys.knownHosts]?.let { stored ->
                    normalizedHosts(stored.split('\n'), prefs[keys.host].orEmpty())
                } ?: listOf(prefs[keys.host].orEmpty()),
                deviceFingerprint = prefs[keys.fingerprint],
                hostname = prefs[keys.hostname],
                macAddress = prefs[keys.mac],
                lastActiveHost = prefs[keys.lastActive],
                isFavorite = prefs[keys.favorite] ?: false,
                authMode = prefs[keys.authMode]?.let { stored ->
                    NetworkAuthMode.entries.find { it.name == stored }
                } ?: NetworkAuthMode.USER_PASSWORD,
                allowInsecureTransport = prefs[keys.allowInsecureTransport] ?: false,
                trustedSshHostKeyFingerprint = prefs[keys.trustedSshHostKeyFingerprint],
            )
        }
        SavedProfilesSnapshot(profiles, unavailable)
    }

    override val favoriteFoldersFlow = persistence.data.ignoringPlaybackPositions().map { prefs ->
        prefs.favoriteFolderOrders().entries.sortedBy { it.value }.mapNotNull { (id, _) ->
            val keys = FavoriteFolderKeys(id)
            FavoriteFolderBookmark(
                id = id,
                hostId = prefs[keys.hostId] ?: return@mapNotNull null,
                hostDisplayName = prefs[keys.hostName] ?: return@mapNotNull null,
                folderName = prefs[keys.name] ?: return@mapNotNull null,
                fullPath = prefs[keys.path] ?: return@mapNotNull null,
            )
        }
    }.distinctUntilChanged().flowOn(Dispatchers.IO)

    override val profilesFlow = combine(
        saved,
        legacySmbSharesFlow.onEmpty { emit(emptyList()) },
        legacyCredentialReentryIdsFlow.onEmpty { emit(emptySet()) },
        persistence.data.ignoringPlaybackPositions(),
    ) { snapshot, shares, legacyUnavailable, prefs ->
        latestLegacyUnavailable = legacyUnavailable
        val savedIds = snapshot.profiles.mapTo(mutableSetOf()) { it.id }
        recoveryIds.value = snapshot.unavailableIds + (legacyUnavailable - savedIds)
        val legacy = shares.map { share ->
            NetworkHostProfile.fromSmbShareConfig(share).copy(
                isFavorite = prefs[booleanPreferencesKey(FAVORITE + share.id)] ?: false,
            )
        }
        (snapshot.profiles + legacy).distinctBy { it.id }
    }.distinctUntilChanged().flowOn(Dispatchers.IO)

    override suspend fun saveProfile(profile: NetworkHostProfile) = withContext(Dispatchers.IO) {
        val keys = Keys(profile.id)
        val token = "network:${UUID.randomUUID()}"
        val blankCredentials = profile.username.isBlank() && profile.password.isBlank() && profile.domain.isBlank()
        var previous: String? = null
        var retired: String? = null
        persistence.edit { prefs ->
            previous = prefs[keys.token]
            val preserveUnreadable = profile.protocol.supportsCredentials && blankCredentials && (
                (previous != null && runCatching { persistence.credentials(previous!!) }.getOrNull() == null) ||
                    (previous == null && profile.id in latestLegacyUnavailable)
                )
            if (!preserveUnreadable) {
                persistence.putCredentials(token, SmbCredentials(profile.username, profile.password, profile.domain))
                prefs[keys.token] = token
                retired = previous
            }
            if (prefs[keys.order] == null) {
                prefs[keys.order] = (prefs.orders().values.maxOrNull() ?: 0L) + 1
            }
            // Pinned folders show the host's name, so a rename has to reach them.
            prefs.asMap().entries
                .filter { it.key.name.startsWith(FAVORITE_FOLDER_HOST_ID) && it.value == profile.id }
                .map { it.key.name.removePrefix(FAVORITE_FOLDER_HOST_ID) }
                .forEach { prefs[FavoriteFolderKeys(it).hostName] = profile.displayName }
            prefs[keys.favorite] = profile.isFavorite
            prefs[keys.authMode] = profile.authMode.name
            prefs[keys.allowInsecureTransport] = profile.allowInsecureTransport
            prefs[keys.display] = profile.displayName
            prefs[keys.protocol] = profile.protocol.name
            prefs[keys.host] = profile.host
            prefs[keys.port] = profile.port
            prefs[keys.share] = profile.shareName
            prefs[keys.path] = profile.basePath
            prefs[keys.https] = profile.useHttps
            if (profile.controlUrl == null) prefs.remove(keys.control) else prefs[keys.control] = profile.controlUrl
            prefs[keys.knownHosts] = normalizedHosts(profile.knownHosts, profile.host).joinToString("\n")
            if (profile.deviceFingerprint.isNullOrBlank()) prefs.remove(keys.fingerprint)
            else prefs[keys.fingerprint] = profile.deviceFingerprint
            if (profile.hostname.isNullOrBlank()) prefs.remove(keys.hostname)
            else prefs[keys.hostname] = profile.hostname
            if (profile.macAddress.isNullOrBlank()) prefs.remove(keys.mac)
            else prefs[keys.mac] = profile.macAddress
            if (profile.lastActiveHost.isNullOrBlank()) prefs.remove(keys.lastActive)
            else prefs[keys.lastActive] = profile.lastActiveHost
            if (profile.trustedSshHostKeyFingerprint.isNullOrBlank()) prefs.remove(keys.trustedSshHostKeyFingerprint)
            else prefs[keys.trustedSshHostKeyFingerprint] = profile.trustedSshHostKeyFingerprint.trim()
        }
        // Only retire the old secret after committing its replacement.
        retired?.let { persistence.putCredentials(it, null) }
        Unit
    }

    override suspend fun deleteProfile(profileId: String) = withContext(Dispatchers.IO) {
        val keys = Keys(profileId)
        var previous: String? = null
        persistence.edit { prefs ->
            previous = prefs.remove(keys.token)
            prefs.remove(keys.order)
            prefs.remove(keys.display)
            prefs.remove(keys.protocol)
            prefs.remove(keys.host)
            prefs.remove(keys.port)
            prefs.remove(keys.share)
            prefs.remove(keys.path)
            prefs.remove(keys.https)
            prefs.remove(keys.control)
            prefs.remove(keys.knownHosts)
            prefs.remove(keys.fingerprint)
            prefs.remove(keys.hostname)
            prefs.remove(keys.mac)
            prefs.remove(keys.lastActive)
            prefs.remove(keys.favorite)
            prefs.remove(keys.authMode)
            prefs.remove(keys.allowInsecureTransport)
            prefs.remove(keys.trustedSshHostKeyFingerprint)
            val folderIds = prefs.asMap().entries
                .filter { it.key.name.startsWith(FAVORITE_FOLDER_HOST_ID) && it.value == profileId }
                .map { it.key.name.removePrefix(FAVORITE_FOLDER_HOST_ID) }
            folderIds.forEach { FavoriteFolderKeys(it).removeFrom(prefs) }
        }
        previous?.let { persistence.putCredentials(it, null) }
        onDeleteLegacyShare?.invoke(profileId)
        Unit
    }

    override suspend fun toggleFavoriteHost(profileId: String) = withContext(Dispatchers.IO) {
        val key = booleanPreferencesKey(FAVORITE + profileId)
        persistence.edit { prefs -> prefs[key] = !(prefs[key] ?: false) }
        Unit
    }

    override suspend fun saveFavoriteFolder(bookmark: FavoriteFolderBookmark) = withContext(Dispatchers.IO) {
        val keys = FavoriteFolderKeys(bookmark.id)
        persistence.edit { prefs ->
            if (prefs[keys.order] == null) {
                prefs[keys.order] = (prefs.favoriteFolderOrders().values.maxOrNull() ?: 0L) + 1
            }
            prefs[keys.hostId] = bookmark.hostId
            prefs[keys.hostName] = bookmark.hostDisplayName
            prefs[keys.name] = bookmark.folderName
            prefs[keys.path] = bookmark.fullPath
        }
        Unit
    }

    override suspend fun deleteFavoriteFolder(bookmarkId: String) = withContext(Dispatchers.IO) {
        FavoriteFolderKeys(bookmarkId).let { keys -> persistence.edit(keys::removeFrom) }
        Unit
    }
}
