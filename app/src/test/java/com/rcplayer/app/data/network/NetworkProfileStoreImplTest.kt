package com.rcplayer.app.data.network

import com.rcplayer.app.core.model.NetworkHostProfile
import com.rcplayer.app.core.model.NetworkAuthMode
import com.rcplayer.app.core.model.NetworkProtocol
import com.rcplayer.app.core.model.FavoriteFolderBookmark
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey

class NetworkProfileStoreImplTest {
    private val persistence = InMemoryNetworkProfilePersistence()
    private val store = NetworkProfileStoreImpl(persistence)
    private val profiles = NetworkProtocol.entries.map {
        NetworkHostProfile(it.name, "Media", it, "server", 1234, "share", "/folder",
            "private-user", "private-password", "private-domain", true, "https://server/control")
    }

    @Test fun protocolsRetainOrderAndFieldsAcrossUpdatesAndReopening() = runBlocking {
        profiles.forEach { store.saveProfile(it) }
        assertEquals(profiles, NetworkProfileStoreImpl(persistence).profilesFlow.first())
        val updated = profiles.map { it.copy(port = 42, controlUrl = null, password = "new") }
        updated.reversed().forEach { store.saveProfile(it) }
        assertEquals(updated, NetworkProfileStoreImpl(persistence).profilesFlow.first())
        profiles.forEach { store.deleteProfile(it.id) }
        assertTrue(NetworkProfileStoreImpl(persistence).profilesFlow.first().isEmpty())
    }

    @Test fun credentialsStayOutsideMetadataAndRetiredTokensAreDeleted() = runBlocking {
        val profile = profiles.first()
        store.saveProfile(profile)
        fun token(values: Collection<Any>) = values.filterIsInstance<String>().single {
            persistence.credentials(it) != null
        }
        val metadata = persistence.data.first().asMap()
        assertFalse(metadata.toString().contains("private-"))
        val original = token(metadata.values)
        store.saveProfile(profile.copy(password = "changed"))
        assertNull(persistence.credentials(original))
        val current = token(persistence.data.first().asMap().values)
        assertEquals("changed", persistence.credentials(current)?.password)
        store.deleteProfile(profile.id)
        assertNull(persistence.credentials(current))
    }

    @Test fun savedProfilesOverrideDuplicateLegacyShares() = runBlocking {
        val smb = profiles.first().copy(basePath = "", useHttps = false, controlUrl = null)
        val other = smb.copy(id = "other")
        val merged = NetworkProfileStoreImpl(persistence, flowOf(
            listOf(smb, other, smb).map { it.toSmbShareConfig() }
        ))
        assertEquals(listOf(smb, other), merged.profilesFlow.first())
        merged.saveProfile(profiles.first())
        assertEquals(listOf(profiles.first(), other), merged.profilesFlow.first())
    }

    @Test fun multiIpAndIdentityFieldsSurviveReopeningAndAreRemovedOnDelete() = runBlocking {
        val profile = profiles.first().copy(
            host = "192.168.1.10",
            knownHosts = listOf(" 192.168.1.10 ", "192.168.1.11", "192.168.1.11", " "),
            deviceFingerprint = "fingerprint-1",
            hostname = "media.local",
            macAddress = "aa:bb:cc:dd:ee:ff",
            lastActiveHost = "192.168.1.11",
        )
        store.saveProfile(profile)

        val reopened = NetworkProfileStoreImpl(persistence).profilesFlow.first().single()
        assertEquals(listOf("192.168.1.10", "192.168.1.11"), reopened.knownHosts)
        assertEquals("fingerprint-1", reopened.deviceFingerprint)
        assertEquals("media.local", reopened.hostname)
        assertEquals("aa:bb:cc:dd:ee:ff", reopened.macAddress)
        assertEquals("192.168.1.11", reopened.lastActiveHost)

        store.deleteProfile(profile.id)
        val keys = persistence.data.first().asMap().keys.map { it.name }
        assertFalse(keys.any { it in setOf(
            "network:knownHosts:${profile.id}",
            "network:fingerprint:${profile.id}",
            "network:hostname:${profile.id}",
            "network:mac:${profile.id}",
            "network:lastActive:${profile.id}",
        ) })
    }

    @Test fun profilesWithoutV030KnownHostsLoadWithTheirHost() = runBlocking {
        val legacy = profiles.first()
        val token = "legacy-token"
        persistence.putCredentials(token, com.rcplayer.app.data.settings.SmbCredentials(
            legacy.username, legacy.password, legacy.domain,
        ))
        persistence.edit { prefs ->
            prefs[androidx.datastore.preferences.core.longPreferencesKey("network:order:${legacy.id}")] = 1
            prefs[stringPreferencesKey("network:token:${legacy.id}")] = token
            prefs[stringPreferencesKey("network:display:${legacy.id}")] = legacy.displayName
            prefs[stringPreferencesKey("network:protocol:${legacy.id}")] = legacy.protocol.name
            prefs[stringPreferencesKey("network:host:${legacy.id}")] = legacy.host
            prefs[androidx.datastore.preferences.core.intPreferencesKey("network:port:${legacy.id}")] = legacy.port
            prefs[stringPreferencesKey("network:share:${legacy.id}")] = legacy.shareName
            prefs[stringPreferencesKey("network:path:${legacy.id}")] = legacy.basePath
        }

        assertEquals(listOf(legacy.host), NetworkProfileStoreImpl(persistence).profilesFlow.first().single().knownHosts)
    }

    @Test fun profileStaysVisibleWhenItsCredentialBundleCannotBeRead() = runBlocking {
        val profile = profiles.first()
        store.saveProfile(profile)
        val tokenKey = stringPreferencesKey("network:token:${profile.id}")
        val token = persistence.data.first()[tokenKey]!!
        persistence.putCredentials(token, null)

        val reopened = NetworkProfileStoreImpl(persistence)
        val restored = reopened.profilesFlow.first().single()

        assertEquals(profile.id, restored.id)
        assertEquals(profile.displayName, restored.displayName)
        assertEquals("", restored.username)
        assertEquals("", restored.password)
        assertEquals(setOf(profile.id), reopened.credentialReentryProfileIds.value)
    }

    @Test fun favoriteHostIsPersistedAndCanBeToggledAfterReopening() = runBlocking {
        val profile = profiles.first().copy(isFavorite = true)
        store.saveProfile(profile)

        val reopened = NetworkProfileStoreImpl(persistence)
        assertTrue(reopened.profilesFlow.first().single().isFavorite)

        reopened.toggleFavoriteHost(profile.id)
        assertFalse(NetworkProfileStoreImpl(persistence).profilesFlow.first().single().isFavorite)

        NetworkProfileStoreImpl(persistence).toggleFavoriteHost(profile.id)
        assertTrue(NetworkProfileStoreImpl(persistence).profilesFlow.first().single().isFavorite)
    }

    @Test fun mediaServerAuthModePersistsWithEncryptedCredentialBundle() = runBlocking {
        val profile = NetworkHostProfile(
            id = "plex", displayName = "Plex", protocol = NetworkProtocol.PLEX,
            host = "media", password = "plex-access-token", authMode = NetworkAuthMode.TOKEN,
        )
        store.saveProfile(profile)

        val metadata = persistence.data.first().asMap().toString()
        assertFalse(metadata.contains("plex-access-token"))
        assertEquals(profile, NetworkProfileStoreImpl(persistence).profilesFlow.first().single())
    }

    @Test fun transportConsentAndSshHostKeyPinPersistAndAreRemovedOnDelete() = runBlocking {
        val profile = profiles.first().copy(
            allowInsecureTransport = true,
            trustedSshHostKeyFingerprint = "SHA256:trusted-key",
        )
        store.saveProfile(profile)

        assertEquals(profile, NetworkProfileStoreImpl(persistence).profilesFlow.first().single())
        store.deleteProfile(profile.id)
        val keys = persistence.data.first().asMap().keys.map { it.name }
        assertFalse("network:allowInsecureTransport:${profile.id}" in keys)
        assertFalse("network:sshHostKeyFingerprint:${profile.id}" in keys)
    }

    @Test fun legacySmbFavoriteToggleSurvivesReopening() = runBlocking {
        val legacy = profiles.first().copy(isFavorite = false)
        val legacyStore = NetworkProfileStoreImpl(persistence, flowOf(listOf(legacy.toSmbShareConfig())))
        legacyStore.toggleFavoriteHost(legacy.id)

        val reopened = NetworkProfileStoreImpl(persistence, flowOf(listOf(legacy.toSmbShareConfig())))
        assertTrue(reopened.profilesFlow.first().single().isFavorite)
        assertEquals(true, persistence.data.first()[booleanPreferencesKey("network:favorite:${legacy.id}")])
    }

    @Test fun favoriteFoldersPersistInOrderAndCanBeDeletedAfterReopening() = runBlocking {
        val first = FavoriteFolderBookmark("one", "host", "Media Server", "Movies", "/Movies")
        val second = FavoriteFolderBookmark("two", "host", "Media Server", "Shows", "/Shows")
        store.saveFavoriteFolder(second)
        store.saveFavoriteFolder(first)

        val reopened = NetworkProfileStoreImpl(persistence)
        assertEquals(listOf(second, first), reopened.favoriteFoldersFlow.first())
        reopened.deleteFavoriteFolder(first.id)
        assertEquals(listOf(second), NetworkProfileStoreImpl(persistence).favoriteFoldersFlow.first())
    }

    @Test fun deletingProfileAlsoDeletesItsFavoriteFolderBookmarks() = runBlocking {
        val profile = profiles.first()
        store.saveProfile(profile)
        val associated = FavoriteFolderBookmark("associated", profile.id, profile.displayName, "Movies", "/Movies")
        val unrelated = FavoriteFolderBookmark("unrelated", "other", "Other", "Music", "/Music")
        store.saveFavoriteFolder(associated)
        store.saveFavoriteFolder(unrelated)

        store.deleteProfile(profile.id)

        assertEquals(listOf(unrelated), NetworkProfileStoreImpl(persistence).favoriteFoldersFlow.first())
    }

    @Test fun blankSavePreservesUnreadableProfileTokenAndLegacyReentryIds() = runBlocking {
        val profile = profiles.first()
        store.saveProfile(profile)
        val tokenKey = stringPreferencesKey("network:token:${profile.id}")
        val originalToken = persistence.data.first()[tokenKey]!!
        val unreadable = object : NetworkProfilePersistence by persistence {
            override fun credentials(key: String) =
                if (key == originalToken) null else persistence.credentials(key)
        }
        val legacy = profile.copy(id = "legacy-smb", username = "", password = "", domain = "").toSmbShareConfig()
        val reopened = NetworkProfileStoreImpl(
            persistence = unreadable,
            legacySmbSharesFlow = flowOf(listOf(legacy)),
            legacyCredentialReentryIdsFlow = flowOf(setOf("legacy-smb")),
        )

        val listed = reopened.profilesFlow.first()
        assertEquals(setOf(profile.id, "legacy-smb"), reopened.credentialReentryProfileIds.value)

        // Metadata/failover save with blank creds must preserve originalToken for the saved profile.
        val savedRestored = listed.first { it.id == profile.id }
        reopened.saveProfile(savedRestored.copy(host = "192.168.1.99", lastActiveHost = "192.168.1.99"))
        assertEquals(originalToken, persistence.data.first()[tokenKey])
        assertEquals(profile.password, persistence.credentials(originalToken)?.password)

        // Metadata save for unreadable legacy SMB share must not write a blank network token.
        val legacyRestored = listed.first { it.id == "legacy-smb" }
        reopened.saveProfile(legacyRestored.copy(displayName = "Renamed Legacy"))
        assertNull(persistence.data.first()[stringPreferencesKey("network:token:legacy-smb")])
        assertTrue("legacy-smb" in reopened.profilesFlow.first().map { it.id })
        assertTrue("legacy-smb" in reopened.credentialReentryProfileIds.value)

        // Entering new credentials for the legacy share replaces recovery state.
        reopened.saveProfile(legacyRestored.copy(username = "bob", password = "new-password"))
        assertNotNull(persistence.data.first()[stringPreferencesKey("network:token:legacy-smb")])
        // The list of profiles to sign in again is worked out as profiles are read.
        reopened.profilesFlow.first()
        assertFalse("legacy-smb" in reopened.credentialReentryProfileIds.value)
    }
}
