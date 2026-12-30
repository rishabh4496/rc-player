package com.rcplayer.app.data.network

import android.content.Context
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import com.rcplayer.app.core.contracts.NetworkProfileStore
import com.rcplayer.app.core.model.NetworkHostProfile
import com.rcplayer.app.core.model.NetworkProtocol
import com.rcplayer.app.core.model.SmbShareConfig
import com.rcplayer.app.data.settings.DataStoreSettingsPersistence
import com.rcplayer.app.data.settings.InMemorySettingsPersistence
import com.rcplayer.app.data.settings.SettingsPersistence
import com.rcplayer.app.data.settings.SmbCredentials
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEmpty
import kotlinx.coroutines.withContext

interface NetworkProfilePersistence : SettingsPersistence

class InMemoryNetworkProfilePersistence :
    NetworkProfilePersistence, SettingsPersistence by InMemorySettingsPersistence()

// Share the existing DataStore and Keystore fallback/migration logic with SettingsStore.
class DataStoreNetworkProfilePersistence(context: Context) :
    NetworkProfilePersistence, SettingsPersistence by DataStoreSettingsPersistence(context)

private const val ORDER = "network:order:"

private class Keys(id: String) {
    val order = longPreferencesKey(ORDER + id)
    val token = stringPreferencesKey("network:token:$id")
    val display = stringPreferencesKey("network:display:$id")
    val protocol = stringPreferencesKey("network:protocol:$id")
    val host = stringPreferencesKey("network:host:$id")
    val port = intPreferencesKey("network:port:$id")
    val share = stringPreferencesKey("network:share:$id")
    val path = stringPreferencesKey("network:path:$id")
    val https = booleanPreferencesKey("network:https:$id")
    val control = stringPreferencesKey("network:control:$id")
}

private fun Preferences.orders() = asMap().entries
    .filter { it.key.name.startsWith(ORDER) }
    .associate { it.key.name.removePrefix(ORDER) to it.value as Long }

class NetworkProfileStoreImpl(
    private val persistence: NetworkProfilePersistence,
    legacySmbSharesFlow: Flow<List<SmbShareConfig>> = emptyFlow(),
    private val onDeleteLegacyShare: (suspend (String) -> Unit)? = null,
) : NetworkProfileStore {
    constructor(
        context: Context,
        legacySmbSharesFlow: Flow<List<SmbShareConfig>> = emptyFlow(),
        onDeleteLegacyShare: (suspend (String) -> Unit)? = null,
    ) : this(DataStoreNetworkProfilePersistence(context), legacySmbSharesFlow, onDeleteLegacyShare)

    private val saved = persistence.data.map { prefs ->
        prefs.orders().entries.sortedBy { it.value }.mapNotNull { (id, _) ->
            val keys = Keys(id)
            val credentials = prefs[keys.token]?.let(persistence::credentials) ?: return@mapNotNull null
            val protocol = NetworkProtocol.entries.find { it.name == prefs[keys.protocol] }
                ?: return@mapNotNull null
            NetworkHostProfile(
                id = id,
                displayName = prefs[keys.display].orEmpty(),
                protocol = protocol,
                host = prefs[keys.host].orEmpty(),
                port = prefs[keys.port] ?: protocol.defaultPort,
                shareName = prefs[keys.share].orEmpty(),
                basePath = prefs[keys.path].orEmpty(),
                username = credentials.username,
                password = credentials.password,
                domain = credentials.domain,
                useHttps = prefs[keys.https] ?: false,
                controlUrl = prefs[keys.control],
            )
        }
    }

    override val profilesFlow = combine(saved, legacySmbSharesFlow.onEmpty { emit(emptyList()) }) { profiles, shares ->
        (profiles + shares.map { NetworkHostProfile.fromSmbShareConfig(it) }).distinctBy { it.id }
    }.distinctUntilChanged().flowOn(Dispatchers.IO)

    override suspend fun saveProfile(profile: NetworkHostProfile) = withContext(Dispatchers.IO) {
        val keys = Keys(profile.id)
        val token = "network:${UUID.randomUUID()}"
        var previous: String? = null
        persistence.edit { prefs ->
            previous = prefs[keys.token]
            persistence.putCredentials(token, SmbCredentials(profile.username, profile.password, profile.domain))
            if (prefs[keys.order] == null) {
                prefs[keys.order] = (prefs.orders().values.maxOrNull() ?: 0L) + 1
            }
            prefs[keys.token] = token
            prefs[keys.display] = profile.displayName
            prefs[keys.protocol] = profile.protocol.name
            prefs[keys.host] = profile.host
            prefs[keys.port] = profile.port
            prefs[keys.share] = profile.shareName
            prefs[keys.path] = profile.basePath
            prefs[keys.https] = profile.useHttps
            if (profile.controlUrl == null) prefs.remove(keys.control) else prefs[keys.control] = profile.controlUrl
        }
        // Only retire the old secret after committing its replacement.
        previous?.let { persistence.putCredentials(it, null) }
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
        }
        previous?.let { persistence.putCredentials(it, null) }
        onDeleteLegacyShare?.invoke(profileId)
        Unit
    }
}
