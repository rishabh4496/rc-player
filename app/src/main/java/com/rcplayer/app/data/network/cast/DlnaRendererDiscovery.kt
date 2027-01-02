package com.rcplayer.app.data.network.cast

import java.util.concurrent.TimeUnit
import java.util.concurrent.Future
import java.util.concurrent.Executors
import java.util.concurrent.Callable
import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.wifi.WifiManager
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.SocketTimeoutException
import java.net.URL
import java.util.LinkedHashMap

private const val DESCRIPTION_FETCHERS = 8
private const val DESCRIPTION_WAIT_MS = 4_000L

class DlnaRendererDiscovery(context: Context) {
    private val app = context.applicationContext

    fun scan(timeoutMs: Int = 3_000): List<DlnaRenderer> {
        val lock = runCatching {
            app.getSystemService(WifiManager::class.java)?.createMulticastLock("rcplayer-dlna-cast")?.apply { acquire() }
        }.getOrNull()
        val fetchers = Executors.newFixedThreadPool(DESCRIPTION_FETCHERS)
        try {
            val network = localNetwork()
            val found = LinkedHashMap<String, Future<DlnaRenderer?>>()
            DatagramSocket().use { socket ->
                runCatching { network?.bindSocket(socket) }
                socket.soTimeout = 200
                val group = InetAddress.getByName("239.255.255.250")
                val message = ("M-SEARCH * HTTP/1.1\r\nHOST: 239.255.255.250:1900\r\n" +
                    "MAN: \"ssdp:discover\"\r\nMX: 2\r\nST: urn:schemas-upnp-org:device:MediaRenderer:1\r\n\r\n").toByteArray()
                socket.send(DatagramPacket(message, message.size, group, 1900))
                val endAt = System.nanoTime() + timeoutMs.coerceAtLeast(500) * 1_000_000L
                val buffer = ByteArray(8192)
                while (System.nanoTime() < endAt && found.size < 32) {
                    val packet = DatagramPacket(buffer, buffer.size)
                    try { socket.receive(packet) } catch (_: SocketTimeoutException) { continue }
                    val location = parseRendererSsdpResponse(String(packet.data, 0, packet.length)) ?: continue
                    val sender = packet.address.hostAddress?.substringBefore('%')
                    val locationHost = runCatching { URL(location).host.trim('[', ']') }.getOrNull()
                    if (locationHost == null || sender == null || !locationHost.equals(sender, ignoreCase = true) ||
                        location in found
                    ) continue
                    found[location] = fetchers.submit(
                        Callable { runCatching { fetchDescription(location, network) }.getOrNull() },
                    )
                }
            }
            val deadline = System.nanoTime() + DESCRIPTION_WAIT_MS * 1_000_000L
            return found.values.mapNotNull {
                runCatching { it.get(deadline - System.nanoTime(), TimeUnit.NANOSECONDS) }.getOrNull()
            }
        } finally {
            fetchers.shutdownNow()
            runCatching { lock?.release() }
        }
    }

    private fun localNetwork(): Network? = runCatching {
        val manager = app.getSystemService(ConnectivityManager::class.java) ?: return null
        manager.allNetworks.firstOrNull { network ->
            val capabilities = manager.getNetworkCapabilities(network) ?: return@firstOrNull false
            !capabilities.hasTransport(NetworkCapabilities.TRANSPORT_VPN) &&
                (capabilities.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ||
                    capabilities.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET))
        }
    }.getOrNull()

    private fun fetchDescription(location: String, network: Network?): DlnaRenderer? {
        val url = URL(location)
        val connection = (network?.openConnection(url) ?: url.openConnection()) as HttpURLConnection
        try {
            connection.instanceFollowRedirects = false
            connection.connectTimeout = 1_500
            connection.readTimeout = 2_000
            if (connection.responseCode != 200) return null
            val xml = connection.inputStream.bufferedReader().use { reader ->
                val chars = CharArray(512 * 1024)
                var length = 0
                while (length < chars.size) {
                    val count = reader.read(chars, length, chars.size - length)
                    if (count < 0) break
                    length += count
                }
                String(chars, 0, length)
            }
            return parseRendererDescription(location, xml)
        } finally {
            connection.disconnect()
        }
    }
}
