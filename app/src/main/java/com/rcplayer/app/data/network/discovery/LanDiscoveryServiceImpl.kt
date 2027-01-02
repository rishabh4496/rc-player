package com.rcplayer.app.data.network.discovery

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.os.Build
import android.os.ext.SdkExtensions
import android.net.wifi.WifiManager
import androidx.annotation.RequiresApi
import androidx.annotation.RequiresExtension
import com.rcplayer.app.core.contracts.NetworkDiscoveryService
import com.rcplayer.app.core.model.DiscoveredHost
import com.rcplayer.app.core.model.NetworkProtocol
import java.io.StringReader
import java.net.*
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import javax.xml.parsers.DocumentBuilderFactory
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume
import org.w3c.dom.Element
import org.xml.sax.InputSource

private val lanInterface = Regex("^(wlan|swlan|softap|ap|eth)")

internal fun lanAddress(): Inet4Address? = runCatching {
    NetworkInterface.getNetworkInterfaces().toList()
        // Only local-link interfaces: mobile-data and tunnel interfaces also carry private addresses.
        .filter { it.isUp && !it.isLoopback && !it.isPointToPoint && lanInterface.containsMatchIn(it.name) }
        .sortedBy { if (it.name.startsWith("wlan")) 0 else 1 }
        .firstNotNullOfOrNull { network ->
            network.inetAddresses.toList().filterIsInstance<Inet4Address>()
                .firstOrNull { it.isSiteLocalAddress }
        }
}.getOrNull()

/** One card per device: a computer that serves SMB hides the other services found at its address. */
internal fun visibleHosts(hosts: Collection<DiscoveredHost>): List<DiscoveredHost> {
    val smb = hosts.filter { it.protocol == NetworkProtocol.SMB }.mapTo(mutableSetOf()) { it.host }
    return hosts.filter {
        it.protocol == NetworkProtocol.SMB || it.protocol == NetworkProtocol.RC_SHARE || it.host !in smb
    }
}

/** Every other host on the subnet. Networks larger than /22 are narrowed to the /22 around this device. */
fun computeSubnetProbeIps(localIp: String, prefixLength: Int = 24): List<String> {
    val parts = localIp.split('.').map { it.toIntOrNull() }
    if (parts.size != 4 || parts.any { it == null || it !in 0..255 }) return emptyList()
    val local = parts.fold(0L) { value, part -> (value shl 8) or part!!.toLong() }
    val hostBits = 32 - prefixLength.coerceIn(22, 30)
    val first = (local shr hostBits) shl hostBits
    return (first + 1 until first + (1L shl hostBits) - 1).filter { it != local }.map { address ->
        listOf(24, 16, 8, 0).joinToString(".") { shift -> ((address shr shift) and 255).toString() }
    }
}

private fun httpUrl(value: String) = runCatching {
    URL(value).takeIf { it.protocol in listOf("http", "https") && it.host.isNotBlank() && it.userInfo == null }
}.getOrNull()

fun parseSsdpResponse(raw: String): String? = raw.lineSequence()
    .takeWhile { it.isNotBlank() }
    .firstOrNull { it.substringBefore(':').trim().equals("location", true) }
    ?.substringAfter(':')?.trim()?.takeIf { httpUrl(it) != null }

private fun discovered(ip: String, port: Int, protocol: NetworkProtocol, name: String, control: String? = null) =
    DiscoveredHost("$protocol:$ip:$port", name.ifBlank { ip }, ip, port, protocol, control)

private fun Element.field(name: String) =
    getElementsByTagNameNS("*", name).item(0)?.textContent?.trim().orEmpty()

fun parseUpnpDeviceDescription(locationUrl: String, xml: String): DiscoveredHost? {
    val location = httpUrl(locationUrl) ?: return null
    if (xml.contains("<!DOCTYPE", ignoreCase = true)) return null
    return runCatching {
        val factory = DocumentBuilderFactory.newInstance().apply { isNamespaceAware = true }
        runCatching { factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true) }
        runCatching { factory.setFeature("http://xml.org/sax/features/external-general-entities", false) }
        runCatching { factory.setFeature("http://xml.org/sax/features/external-parameter-entities", false) }
        val builder = factory.newDocumentBuilder()
        builder.setEntityResolver { _, _ -> InputSource(StringReader("")) }
        val root = builder.parse(InputSource(StringReader(xml))).documentElement
        val services = root.getElementsByTagNameNS("*", "service")
        val service = (0 until services.length).asSequence().map { services.item(it) as Element }
            .first { it.field("serviceType").split(':').contains("ContentDirectory") }
        val path = service.field("controlURL").ifEmpty { return null }
        val base = httpUrl(root.field("URLBase"))
            ?.takeIf { it.host.equals(location.host, ignoreCase = true) }
            ?: location
        val control = httpUrl(URL(base, path).toString())
            ?.takeIf { it.host.equals(location.host, ignoreCase = true) }
            ?: return null
        val manufacturer = root.field("manufacturer")
        val modelName = root.field("modelName")
        val typeHint = listOf(manufacturer, modelName).filter { it.isNotBlank() }
            .joinToString(" ").ifBlank { "DLNA Media Server" }
        val udn = root.field("UDN").takeIf { it.isNotBlank() }
        discovered(control.host, control.port.takeIf { it > 0 } ?: control.defaultPort,
            NetworkProtocol.DLNA, root.field("friendlyName"), control.toString()).copy(
            hostname = root.field("friendlyName").takeIf { it.isNotBlank() },
            deviceTypeHint = typeHint,
            detail = typeHint,
            deviceFingerprint = udn?.let { "udn:$it" },
        )
    }.getOrNull()
}

class LanDiscoveryServiceImpl(context: Context) : NetworkDiscoveryService {
    private val app = context.applicationContext
    private val hosts = MutableStateFlow(emptyList<DiscoveredHost>())
    private val scanning = MutableStateFlow(false)
    override val discoveredHostsFlow = hosts.asStateFlow()
    override val isScanningFlow = scanning.asStateFlow()
    private val scanScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var scan: Job? = null

    private class Lan(val network: Network, val address: String, val prefixLength: Int)

    /** The Wi-Fi or Ethernet network, so probes are not routed through a VPN or mobile data. */
    @Suppress("DEPRECATION")
    private fun lanNetwork(): Lan? = runCatching {
        val manager = app.getSystemService(ConnectivityManager::class.java) ?: return null
        manager.allNetworks.firstNotNullOfOrNull { network ->
            val capabilities = manager.getNetworkCapabilities(network) ?: return@firstNotNullOfOrNull null
            val local = !capabilities.hasTransport(NetworkCapabilities.TRANSPORT_VPN) &&
                (capabilities.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ||
                    capabilities.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET))
            if (!local) return@firstNotNullOfOrNull null
            manager.getLinkProperties(network)?.linkAddresses?.firstNotNullOfOrNull { link ->
                (link.address as? Inet4Address)?.hostAddress?.let { Lan(network, it, link.prefixLength) }
            }
        }
    }.getOrNull()

    private fun socketOn(network: Network?): Socket = Socket().also { socket ->
        // Binding can be refused under an always-on VPN; the default route is then the only choice.
        runCatching { network?.bindSocket(socket) }
    }

    @Synchronized override fun startScan() {
        if (scan != null) return
        hosts.value = emptyList()
        val job = scanScope.launch(start = CoroutineStart.LAZY) {
            val owner = coroutineContext.job
            val lan = lanNetwork()
            // Without a Wi-Fi network (this phone is the hotspot) fall back to the interface list.
            val local = lan?.address ?: lanAddress()?.hostAddress
            val results = linkedMapOf<String, DiscoveredHost>()
            val sharedIdentityByIp = ConcurrentHashMap<String, DeviceIdentity>()
            fun publish(host: DiscoveredHost) = synchronized(this@LanDiscoveryServiceImpl) {
                if (scan === owner && host.host != local) {
                    val merged = results[host.id]?.let { mergeDiscoveredHosts(it, host) } ?: host
                    if (results[host.id] != merged) {
                        results[host.id] = merged
                        hosts.value = visibleHosts(results.values)
                    }
                }
            }
            if (local != null) launch { runCatching { probe(local, lan?.prefixLength ?: 24, lan?.network, sharedIdentityByIp, ::publish) } }
            val lock = runCatching {
                app.getSystemService(WifiManager::class.java)?.createMulticastLock("rcplayer-discovery")
                    ?.apply { acquire() }
            }.getOrNull()
            try {
                val search = launch { runCatching { ssdp(lan?.network) { publish(it) } } }
                val services = launch { runCatching { nsd(lan?.network, sharedIdentityByIp) { publish(it) } } }
                val windows = launch { runCatching { wsDiscovery(lan?.network, sharedIdentityByIp) { publish(it) } } }
                joinAll(search, services, windows)
            } finally {
                runCatching { lock?.release() }
            }
        }
        scan = job
        job.invokeOnCompletion {
            synchronized(this) {
                if (scan === job) {
                    scan = null
                    scanning.value = false
                }
            }
        }
        scanning.value = true
        job.start()
    }

    @Synchronized override fun stopScan() {
        scan?.cancel()
        scan = null
        scanning.value = false
    }

    private suspend fun probe(
        local: String,
        prefixLength: Int,
        network: Network?,
        identityByIp: ConcurrentHashMap<String, DeviceIdentity>,
        publish: (DiscoveredHost) -> Unit,
    ) = coroutineScope {
        val slots = Semaphore(64)
        for (ip in computeSubnetProbeIps(local, prefixLength)) launch {
            slots.withPermit {
                // FTP, SFTP and WebDAV are found by mDNS only; port-scanning them lists routers and
                // other machines that hold no media.
                for (protocol in listOf(NetworkProtocol.SMB, NetworkProtocol.RC_SHARE)) {
                    ensureActive()
                    val port = protocol.defaultPort
                    val route = lanRoute(network)
                    val smb = if (protocol == NetworkProtocol.SMB) {
                        probeSmbServer(ip, port, newSocket = route.socket)
                    } else {
                        null
                    }
                    val share = if (protocol == NetworkProtocol.RC_SHARE) {
                        queryRcShareInfo(ip, port, timeoutMs = 600, open = route.open)
                    } else {
                        null
                    }
                    if (smb == null && share == null) continue
                    runCatching {
                        val identity = probeHostIdentity(ip, port, protocol, identityByIp[ip], route, smb, share)
                        identityByIp.putIfAbsent(ip, identity)
                        val displayName = identity.friendlyName?.takeIf { it.isNotBlank() }
                            ?: identity.hostname?.takeIf { it.isNotBlank() } ?: ip
                        publish(DiscoveredHost(
                            id = "$protocol:$ip:$port",
                            displayName = displayName,
                            host = ip,
                            port = port,
                            protocol = protocol,
                            detail = identity.deviceTypeHint,
                            hostname = identity.hostname,
                            deviceTypeHint = identity.deviceTypeHint,
                            macAddress = identity.macAddress,
                            deviceFingerprint = identity.deviceFingerprint,
                        ))
                    }
                }
            }
        }
    }

    private fun lanRoute(network: Network?) = LanRoute(
        socket = { socketOn(network) },
        bind = { socket -> runCatching { network?.bindSocket(socket) } },
        open = { url -> network?.openConnection(url) ?: url.openConnection() },
    )

    private fun isOpen(network: Network?, ip: String, port: Int): Boolean =
        runCatching { socketOn(network).use { it.connect(InetSocketAddress(ip, port), 600) } }.isSuccess

    private suspend fun wsDiscovery(
        network: Network?,
        identityByIp: ConcurrentHashMap<String, DeviceIdentity>,
        publish: (DiscoveredHost) -> Unit,
    ) = coroutineScope {
        val seen = mutableSetOf<String>()
        DatagramSocket().use { socket ->
            runCatching { network?.bindSocket(socket) }
            socket.soTimeout = 150
            val probe = wsdProbe()
            val group = InetAddress.getByName(WSD_GROUP)
            repeat(2) { socket.send(DatagramPacket(probe, probe.size, group, WSD_PORT)) }
            val start = System.nanoTime()
            val buffer = ByteArray(16 * 1024)
            while (isActive && System.nanoTime() - start < 3_000_000_000L && seen.size < 64) {
                val packet = DatagramPacket(buffer, buffer.size)
                try {
                    socket.receive(packet)
                } catch (_: SocketTimeoutException) {
                    continue
                }
                val device = parseWsdProbeMatch(String(buffer, 0, packet.length)) ?: continue
                val ip = packet.address.hostAddress ?: continue
                if (!seen.add(ip)) continue
                launch {
                    // Printers answer WS-Discovery too, so only list machines that serve SMB.
                    val port = NetworkProtocol.SMB.defaultPort
                    val route = lanRoute(network)
                    val smb = probeSmbServer(ip, port, newSocket = route.socket) ?: return@launch
                    val name = queryWsdComputerName(device, ip, open = route.open)
                    val identity = probeHostIdentity(ip, port, NetworkProtocol.SMB, identityByIp[ip], route, smb)
                    val shown = name ?: identity.friendlyName ?: identity.hostname
                    publish(DiscoveredHost(
                        id = "${NetworkProtocol.SMB}:$ip:$port",
                        displayName = shown ?: ip,
                        host = ip,
                        port = port,
                        protocol = NetworkProtocol.SMB,
                        detail = identity.deviceTypeHint,
                        hostname = name ?: identity.hostname,
                        deviceTypeHint = identity.deviceTypeHint,
                        macAddress = identity.macAddress,
                        deviceFingerprint = identity.deviceFingerprint,
                    ))
                }
            }
        }
    }

    private suspend fun ssdp(network: Network?, publish: (DiscoveredHost) -> Unit) = coroutineScope {
        val seen = mutableSetOf<String>()
        val slots = Semaphore(4)
        DatagramSocket().use { socket ->
            runCatching { network?.bindSocket(socket) }
            socket.soTimeout = 150
            val group = InetAddress.getByName("239.255.255.250")
            for (target in listOf("urn:schemas-upnp-org:device:MediaServer:1", "ssdp:all")) {
                val request = ("M-SEARCH * HTTP/1.1\r\nHOST: 239.255.255.250:1900\r\n" +
                    "MAN: \"ssdp:discover\"\r\nMX: 2\r\nST: $target\r\n\r\n").toByteArray()
                socket.send(DatagramPacket(request, request.size, group, 1900))
            }
            val start = System.nanoTime()
            val buffer = ByteArray(8192)
            while (isActive && System.nanoTime() - start < 2_500_000_000L && seen.size < 128) {
                val packet = DatagramPacket(buffer, buffer.size)
                try {
                    socket.receive(packet)
                } catch (_: SocketTimeoutException) {
                    continue
                }
                val location = parseSsdpResponse(String(buffer, 0, packet.length)) ?: continue
                val sender = packet.address.hostAddress?.substringBefore('%')
                val locationHost = runCatching { URL(location).host.trim('[', ']') }.getOrNull()
                if (locationHost == null || sender == null || !locationHost.equals(sender, ignoreCase = true) ||
                    !seen.add(location)
                ) continue
                launch {
                    slots.withPermit {
                        runCatching { fetchDescription(location, network) }.getOrNull()?.let(publish)
                    }
                }
            }
        }
    }

    private fun fetchDescription(location: String, network: Network?): DiscoveredHost? {
        val url = URL(location)
        val connection = (network?.openConnection(url) ?: url.openConnection()) as HttpURLConnection
        try {
            connection.instanceFollowRedirects = false
            connection.connectTimeout = 1000
            connection.readTimeout = 1500
            if (connection.responseCode != 200) return null
            val xml = connection.inputStream.bufferedReader().use { reader ->
                val data = CharArray(512 * 1024)
                var size = 0
                while (size < data.size) {
                    val count = reader.read(data, size, data.size - size)
                    if (count < 0) break
                    size += count
                }
                String(data, 0, size)
            }
            return parseUpnpDeviceDescription(location, xml)
        } finally {
            connection.disconnect()
        }
    }

    private suspend fun nsd(
        network: Network?,
        identityByIp: ConcurrentHashMap<String, DeviceIdentity>,
        publish: (DiscoveredHost) -> Unit,
    ) = coroutineScope {
        val manager = app.getSystemService(NsdManager::class.java) ?: return@coroutineScope
        val types = mapOf("_smb" to NetworkProtocol.SMB, "_webdav" to NetworkProtocol.WEBDAV,
            "_ftp" to NetworkProtocol.FTP, "_sftp-ssh" to NetworkProtocol.SFTP, "_rcplayer" to NetworkProtocol.RC_SHARE)
        val listeners = mutableListOf<NsdManager.DiscoveryListener>()
        // Older NSD implementations allow only one resolution at a time.
        val queue = Channel<Pair<NsdServiceInfo, NetworkProtocol>>(128)
        val resolver = launch {
            for ((info, protocol) in queue) {
                val resolved = resolveService(manager, info) ?: continue
                val ip = resolved.address ?: continue
                val serviceInfo = resolved.info
                val serviceName = serviceInfo.serviceName.trim().trimEnd('.').ifBlank { ip }
                val port = serviceInfo.port
                // mDNS answers can be cached after a device has left, so check it before listing it.
                val route = lanRoute(network)
                val smb = if (protocol == NetworkProtocol.SMB) {
                    probeSmbServer(ip, port, newSocket = route.socket)
                } else {
                    null
                }
                val alive = if (protocol == NetworkProtocol.SMB) smb != null else isOpen(network, ip, port)
                if (!alive) continue
                val quickHint = when (protocol) {
                    NetworkProtocol.SMB -> "Windows / Samba PC"
                    NetworkProtocol.DLNA -> "DLNA Media Server"
                    NetworkProtocol.RC_SHARE -> "RC Player Device"
                    NetworkProtocol.SFTP -> "SSH / Linux Host"
                    NetworkProtocol.FTP -> "FTP Server"
                    NetworkProtocol.WEBDAV -> "WebDAV Server"
                    NetworkProtocol.HTTP -> "HTTP Media Server"
                    NetworkProtocol.JELLYFIN -> "Jellyfin Media Server"
                    NetworkProtocol.PLEX -> "Plex Media Server"
                }
                val quickFp = "mdns:${protocol.name.lowercase()}:" +
                    serviceName.lowercase().replace(Regex("\\s+"), "-")
                publish(DiscoveredHost(
                    id = "$protocol:$ip:$port",
                    displayName = serviceName,
                    host = ip,
                    port = port,
                    protocol = protocol,
                    detail = quickHint,
                    hostname = serviceName.takeUnless { it == ip },
                    deviceTypeHint = quickHint,
                    deviceFingerprint = quickFp,
                ))
                // Enrich asynchronously off the serial NSD resolver loop.
                launch(Dispatchers.IO) {
                    val identity = runCatching {
                        probeHostIdentity(ip, port, protocol, identityByIp[ip], route, smb)
                            .also { identityByIp.putIfAbsent(ip, it) }
                    }.getOrNull() ?: return@launch
                    val hostname = identity.hostname ?: serviceName.takeUnless { it == ip }
                    val fingerprint = identity.deviceFingerprint ?: quickFp
                    publish(DiscoveredHost(
                        id = "$protocol:$ip:$port",
                        displayName = serviceName,
                        host = ip,
                        port = port,
                        protocol = protocol,
                        detail = buildList {
                            add(identity.deviceTypeHint)
                            identity.macAddress?.let { add("MAC $it") }
                            identity.smbServerGuid?.let { add("SMB $it") }
                            identity.rcDeviceId?.let { add("RC device $it") }
                        }.joinToString(" · "),
                        hostname = hostname,
                        deviceTypeHint = identity.deviceTypeHint,
                        macAddress = identity.macAddress,
                        deviceFingerprint = fingerprint,
                    ))
                }
            }
        }
        try {
            for ((type, protocol) in types) {
                val listener = object : NsdManager.DiscoveryListener {
                    override fun onServiceFound(info: NsdServiceInfo) { queue.trySend(info to protocol) }
                    override fun onDiscoveryStarted(type: String) {}
                    override fun onDiscoveryStopped(type: String) {}
                    override fun onServiceLost(info: NsdServiceInfo) {}
                    override fun onStartDiscoveryFailed(type: String, code: Int) {}
                    override fun onStopDiscoveryFailed(type: String, code: Int) {}
                }
                runCatching { manager.discoverServices("$type._tcp.", NsdManager.PROTOCOL_DNS_SD, listener) }
                    .onSuccess { listeners.add(listener) }
            }
            delay(4000)
        } finally {
            queue.cancel()
            resolver.cancel()
            listeners.forEach { runCatching { manager.stopServiceDiscovery(it) } }
        }
    }

    private suspend fun resolveService(manager: NsdManager, info: NsdServiceInfo): ResolvedNsdService? {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE &&
            SdkExtensions.getExtensionVersion(Build.VERSION_CODES.TIRAMISU) >= 7
        ) {
            resolveServiceWithInfoCallback(manager, info)
        } else {
            resolveServiceLegacy(manager, info)
        }
    }

    private data class ResolvedNsdService(val info: NsdServiceInfo, val address: String?)

    @RequiresApi(Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
    @RequiresExtension(extension = Build.VERSION_CODES.TIRAMISU, version = 7)
    private suspend fun resolveServiceWithInfoCallback(
        manager: NsdManager,
        info: NsdServiceInfo,
    ): ResolvedNsdService? {
        var callbackToUnregister: NsdManager.ServiceInfoCallback? = null
        return try {
            withTimeoutOrNull(1000) {
                suspendCancellableCoroutine { continuation ->
                    val completed = AtomicBoolean(false)
                    fun finish(result: ResolvedNsdService?) {
                        if (completed.compareAndSet(false, true) && continuation.isActive) {
                            continuation.resume(result)
                        }
                    }
                    val callback = object : NsdManager.ServiceInfoCallback {
                        override fun onServiceInfoCallbackRegistrationFailed(errorCode: Int) = finish(null)
                        override fun onServiceInfoCallbackUnregistered() = finish(null)
                        override fun onServiceUpdated(serviceInfo: NsdServiceInfo) {
                            val address = serviceInfo.hostAddresses
                                .filterIsInstance<Inet4Address>()
                                .firstOrNull()
                                ?.hostAddress
                            // The first update may carry only IPv6; a later one brings IPv4.
                            if (address != null) finish(ResolvedNsdService(serviceInfo, address))
                        }
                        override fun onServiceLost() = finish(null)
                    }
                    callbackToUnregister = callback
                    try {
                        manager.registerServiceInfoCallback(info, app.mainExecutor, callback)
                    } catch (_: RuntimeException) {
                        finish(null)
                    }
                }
            }
        } finally {
            callbackToUnregister?.let { callback ->
                runCatching { manager.unregisterServiceInfoCallback(callback) }
            }
        }
    }

    @Suppress("DEPRECATION")
    private suspend fun resolveServiceLegacy(
        manager: NsdManager,
        info: NsdServiceInfo,
    ): ResolvedNsdService? = withTimeoutOrNull(1000) {
        suspendCancellableCoroutine { continuation ->
            try {
                manager.resolveService(info, object : NsdManager.ResolveListener {
                    override fun onResolveFailed(serviceInfo: NsdServiceInfo, errorCode: Int) {
                        if (continuation.isActive) continuation.resume(null)
                    }

                    override fun onServiceResolved(serviceInfo: NsdServiceInfo) {
                        if (continuation.isActive) {
                            continuation.resume(ResolvedNsdService(serviceInfo, serviceInfo.host?.hostAddress))
                        }
                    }
                })
            } catch (_: RuntimeException) {
                if (continuation.isActive) continuation.resume(null)
            }
        }
    }
}

internal fun mergeDiscoveredHosts(existing: DiscoveredHost, incoming: DiscoveredHost): DiscoveredHost {
    fun realName(host: DiscoveredHost) = host.displayName.isNotBlank() &&
        !host.displayName.equals(host.host, ignoreCase = true)
    val displayName = when {
        realName(incoming) && !realName(existing) -> incoming.displayName
        realName(existing) && !realName(incoming) -> existing.displayName
        realName(incoming) && realName(existing) -> if (incoming.displayName.length > existing.displayName.length) incoming.displayName else existing.displayName
        else -> incoming.displayName.ifBlank { existing.displayName }
    }
    val fingerprint = listOfNotNull(existing.deviceFingerprint, incoming.deviceFingerprint)
        .minByOrNull(::fingerprintPriority)
    return existing.copy(
        displayName = displayName,
        controlUrl = incoming.controlUrl?.takeIf { it.isNotBlank() } ?: existing.controlUrl,
        basePath = incoming.basePath.takeIf { it.isNotBlank() } ?: existing.basePath,
        detail = listOf(existing.detail, incoming.detail).flatMap { it.split(" · ") }
            .map { it.trim() }.filter { it.isNotBlank() }.distinct().joinToString(" · "),
        hostname = incoming.hostname?.takeIf { it.isNotBlank() } ?: existing.hostname,
        deviceTypeHint = incoming.deviceTypeHint.takeIf { it.isNotBlank() } ?: existing.deviceTypeHint,
        macAddress = incoming.macAddress?.takeIf { it.isNotBlank() } ?: existing.macAddress,
        deviceFingerprint = fingerprint,
    )
}

private fun fingerprintPriority(value: String): Int = when {
    value.startsWith("mac:") -> 0
    value.startsWith("smb-guid:") -> 1
    value.startsWith("rc-device:") -> 2
    value.startsWith("nbns:") -> 3
    value.startsWith("host:") -> 4
    value.startsWith("udn:") -> 5
    value.startsWith("mdns:") -> 6
    else -> 7
}
