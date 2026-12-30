package com.rcplayer.app.data.network

import com.rcplayer.app.core.contracts.HostEndpointResolver
import com.rcplayer.app.core.model.DiscoveredHost
import com.rcplayer.app.core.model.NetworkHostProfile
import java.io.IOException
import java.net.InetSocketAddress
import java.net.Socket
import java.util.Locale
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.runInterruptible

class HostEndpointResolverImpl(
    private val probeReachable: suspend (host: String, port: Int, timeoutMs: Int) -> Boolean = ::tcpConnectProbe,
) : HostEndpointResolver {
    override suspend fun resolveActiveEndpoint(profile: NetworkHostProfile, timeoutMs: Int): String? {
        val candidates = profile.allCandidateHosts()
        if (candidates.isEmpty()) return null
        if (candidates.size == 1) return candidates.single().takeIf { probe(it, profile.port, timeoutMs) }

        return coroutineScope {
            val results = Channel<Pair<String, Boolean>>(candidates.size)
            val probes = candidates.map { host ->
                async {
                    results.send(host to probe(host, profile.port, timeoutMs))
                }
            }
            try {
                repeat(candidates.size) {
                    val (host, reachable) = results.receive()
                    if (reachable) return@coroutineScope host
                }
                null
            } finally {
                probes.forEach { it.cancel() }
                results.close()
            }
        }
    }

    override fun findMatchingProfile(
        discovered: DiscoveredHost,
        savedProfiles: List<NetworkHostProfile>,
    ): NetworkHostProfile? {
        val compatible = savedProfiles.filter { it.protocol == discovered.protocol }
        val fingerprint = discovered.deviceFingerprint.cleanOrNull()
        if (fingerprint != null) {
            compatible.firstOrNull { profile ->
                profile.deviceFingerprint.cleanOrNull()?.equals(fingerprint, ignoreCase = true) == true &&
                    (profile.shareName.isBlank() || profile.shareName.equals(discovered.detail, ignoreCase = true))
            }?.let { return it }
        }

        val mac = discovered.macAddress.normalizedMac()
        if (mac != null) {
            compatible.firstOrNull { it.macAddress.normalizedMac() == mac }?.let { return it }
        }

        val hostname = discovered.hostname.normalizedHostname()
        if (hostname != null) {
            compatible.firstOrNull { it.hostname.normalizedHostname() == hostname }?.let { return it }
        }

        val host = discovered.host.trim()
        return compatible.firstOrNull { profile ->
            profile.port == discovered.port &&
                (profile.host.trim().equals(host, ignoreCase = true) ||
                    profile.knownHosts.any { it.trim().equals(host, ignoreCase = true) })
        }
    }

    private suspend fun probe(host: String, port: Int, timeoutMs: Int): Boolean = try {
        probeReachable(host, port, timeoutMs)
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (_: Exception) {
        false
    }

    companion object {
        fun mergeProfiles(primary: NetworkHostProfile, secondary: NetworkHostProfile): NetworkHostProfile {
            val hosts = (listOf(primary.host) + primary.knownHosts + secondary.host + secondary.knownHosts)
                .map(String::trim)
                .filter(String::isNotEmpty)
                .distinct()
            return primary.copy(
                knownHosts = hosts,
                username = primary.username.ifBlank { secondary.username },
                password = primary.password.ifBlank { secondary.password },
                domain = primary.domain.ifBlank { secondary.domain },
                shareName = primary.shareName.ifBlank { secondary.shareName },
                deviceFingerprint = primary.deviceFingerprint.cleanOrNull() ?: secondary.deviceFingerprint.cleanOrNull(),
                hostname = primary.hostname.cleanOrNull() ?: secondary.hostname.cleanOrNull(),
                macAddress = primary.macAddress.cleanOrNull() ?: secondary.macAddress.cleanOrNull(),
                lastActiveHost = primary.lastActiveHost.cleanOrNull() ?: secondary.lastActiveHost.cleanOrNull(),
                controlUrl = primary.controlUrl.cleanOrNull() ?: secondary.controlUrl.cleanOrNull(),
            )
        }
    }
}

private fun String?.cleanOrNull() = this?.trim()?.takeIf(String::isNotEmpty)

private fun String?.normalizedMac() = cleanOrNull()?.uppercase(Locale.ROOT)

private fun String?.normalizedHostname() = cleanOrNull()?.lowercase(Locale.ROOT)
    ?.removeSuffix(".local")
    ?.takeIf(String::isNotEmpty)

private suspend fun tcpConnectProbe(host: String, port: Int, timeoutMs: Int): Boolean = runInterruptible(Dispatchers.IO) {
    try {
        Socket().use { socket ->
            socket.connect(InetSocketAddress(host, port), timeoutMs)
            true
        }
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (_: IOException) {
        false
    } catch (_: IllegalArgumentException) {
        false
    }
}
