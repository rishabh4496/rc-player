package com.rcplayer.app.data.network

import com.rcplayer.app.core.contracts.HostEndpointResolver
import com.rcplayer.app.core.model.DiscoveredHost
import com.rcplayer.app.core.model.NetworkHostProfile
import java.io.IOException
import java.net.InetSocketAddress
import java.net.Socket
import java.util.Locale
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class HostEndpointResolverImpl(
    private val probeReachable: suspend (host: String, port: Int, timeoutMs: Int) -> Boolean = ::tcpConnectProbe,
) : HostEndpointResolver {
    override suspend fun resolveActiveEndpoint(profile: NetworkHostProfile, timeoutMs: Int): String? {
        val candidates = profile.allCandidateHosts()
        if (candidates.isEmpty()) return null
        if (candidates.size == 1) return candidates.single().takeIf { probe(it, profile.port, timeoutMs) }

        val (ipCandidates, hostCandidates) = candidates.partition { isIpLiteral(it) }
        val orderedBatches = listOfNotNull(
            ipCandidates.takeIf { it.isNotEmpty() },
            hostCandidates.takeIf { it.isNotEmpty() },
        )
        for (batch in orderedBatches) {
            probeBatchPriority(batch, profile.port, timeoutMs)?.let { return it }
        }
        return null
    }

    private suspend fun probeBatchPriority(candidates: List<String>, port: Int, timeoutMs: Int): String? {
        if (candidates.size == 1) return candidates.single().takeIf { probe(it, port, timeoutMs) }
        return coroutineScope {
            val deferreds = candidates.map { host ->
                host to async { probe(host, port, timeoutMs) }
            }
            // Prefer candidates in priority order (lastActiveHost -> host -> older knownHosts)
            for ((host, deferred) in deferreds) {
                if (deferred.await()) {
                    deferreds.forEach { it.second.cancel() }
                    return@coroutineScope host
                }
            }
            null
        }
    }

    override fun findMatchingProfile(
        discovered: DiscoveredHost,
        savedProfiles: List<NetworkHostProfile>,
    ): NetworkHostProfile? {
        val compatible = savedProfiles.filter {
            it.protocol == discovered.protocol &&
                !it.hasConflictingIdentity(discovered.deviceFingerprint, discovered.macAddress)
        }
        val fingerprint = discovered.deviceFingerprint.cleanOrNull()
        if (fingerprint != null) {
            compatible.firstOrNull { profile ->
                profile.deviceFingerprint.cleanOrNull()?.equals(fingerprint, ignoreCase = true) == true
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

private fun isIpLiteral(value: String): Boolean {
    val clean = value.trim().removePrefix("[").removeSuffix("]")
    if (clean.isEmpty()) return false
    val ipv4 = clean.split('.')
    if (ipv4.size == 4 && ipv4.all { part -> part.toIntOrNull()?.let { it in 0..255 } == true }) return true
    return ':' in clean && clean.all { it.isDigit() || it in 'a'..'f' || it in 'A'..'F' || it == ':' }
}

private suspend fun tcpConnectProbe(host: String, port: Int, timeoutMs: Int): Boolean = withContext(Dispatchers.IO) {
    val socket = Socket()
    val hook = currentCoroutineContext().job.invokeOnCompletion { cause ->
        if (cause != null) {
            CoroutineScope(Dispatchers.IO).launch { runCatching { socket.close() } }
        }
    }
    try {
        socket.connect(InetSocketAddress(host, port), timeoutMs)
        true
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (_: IOException) {
        false
    } catch (_: IllegalArgumentException) {
        false
    } finally {
        hook.dispose()
        runCatching { socket.close() }
    }
}
