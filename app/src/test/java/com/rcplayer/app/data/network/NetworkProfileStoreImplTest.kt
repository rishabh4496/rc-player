package com.rcplayer.app.data.network

import com.rcplayer.app.core.model.NetworkHostProfile
import com.rcplayer.app.core.model.NetworkProtocol
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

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
}
