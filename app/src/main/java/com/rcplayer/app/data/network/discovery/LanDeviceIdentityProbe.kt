package com.rcplayer.app.data.network.discovery

import com.rcplayer.app.core.model.NetworkProtocol
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import java.net.URL
import java.net.URLConnection
import java.util.Locale
import java.util.UUID
import java.util.concurrent.ThreadLocalRandom

data class DeviceIdentity(
    val friendlyName: String?,
    val hostname: String?,
    val workgroup: String?,
    val macAddress: String?,
    val smbServerGuid: String?,
    val rcDeviceId: String?,
    val deviceTypeHint: String,
    val netbiosHostname: String? = null,
) {
    val deviceFingerprint: String?
        get() = when {
            !macAddress.isNullOrBlank() -> "mac:$macAddress"
            !smbServerGuid.isNullOrBlank() -> "smb-guid:$smbServerGuid"
            !rcDeviceId.isNullOrBlank() -> "rc-device:$rcDeviceId"
            !netbiosHostname.isNullOrBlank() -> "nbns:${netbiosHostname.uppercase(Locale.ROOT)}"
            !hostname.isNullOrBlank() && hostname.any { it.isLetter() } -> "host:${hostname.lowercase(Locale.ROOT)}"
            else -> null
        }
}

data class NbnsIdentity(val hostname: String?, val workgroup: String?, val macAddress: String?)

data class RcShareInfo(val deviceId: String, val deviceName: String, val model: String, val port: Int)

private const val NBNS_PORT = 137
private const val NBNS_WILDCARD = "CKAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA"
private val SMB2_SIGNATURE = byteArrayOf(0xfe.toByte(), 'S'.code.toByte(), 'M'.code.toByte(), 'B'.code.toByte())

fun buildNbnsNodeStatusRequest(transactionId: Int): ByteArray = ByteArray(50).also { packet ->
    packet[0] = (transactionId ushr 8).toByte()
    packet[1] = transactionId.toByte()
    packet[5] = 1 // one question
    packet[12] = 32
    NBNS_WILDCARD.encodeToByteArray().copyInto(packet, 13)
    packet[45] = 0
    packet[46] = 0
    packet[47] = 0x21
    packet[48] = 0
    packet[49] = 1
}

fun parseNbnsNodeStatusResponse(packet: ByteArray, length: Int = packet.size): NbnsIdentity? {
    val end = length.coerceIn(0, packet.size)
    if (end < 12) return null
    var cursor = 12
    val questionCount = u16(packet, 4, end) ?: return null
    val answerCount = u16(packet, 6, end) ?: return null
    repeat(questionCount) {
        cursor = skipDnsName(packet, cursor, end) ?: return null
        if (cursor + 4 > end) return null
        cursor += 4
    }
    repeat(answerCount) {
        cursor = skipDnsName(packet, cursor, end) ?: return null
        if (cursor + 10 > end) return null
        val type = u16(packet, cursor, end) ?: return null
        val dataLength = u16(packet, cursor + 8, end) ?: return null
        val dataStart = cursor + 10
        val dataEnd = dataStart + dataLength
        if (dataEnd > end) return null
        if (type == 0x0021 && dataLength >= 1) {
            val count = packet[dataStart].toInt() and 0xff
            val tableEnd = dataStart + 1 + count * 18
            if (tableEnd + 6 > dataEnd) return null
            var hostname: String? = null
            var hostnameSuffix: Int? = null
            var workgroup: String? = null
            repeat(count) { index ->
                val entry = dataStart + 1 + index * 18
                val name = String(packet, entry, 15, Charsets.US_ASCII)
                    .trimEnd(' ', '\u0000')
                    .trim()
                    .takeIf { it.isNotEmpty() }
                val suffix = packet[entry + 15].toInt() and 0xff
                val flags = u16(packet, entry + 16, dataEnd) ?: return null
                val isGroup = flags and 0x8000 != 0
                if (suffix == 0x00 && isGroup) {
                    if (workgroup == null) workgroup = name
                } else if (!isGroup && (suffix == 0x00 || suffix == 0x20)) {
                    if (name != null && (hostname == null || (suffix == 0x00 && hostnameSuffix != 0x00))) {
                        hostname = name
                        hostnameSuffix = suffix
                    }
                }
            }
            val macBytes = packet.copyOfRange(tableEnd, tableEnd + 6)
            val mac = macBytes.takeIf { bytes -> bytes.any { it.toInt() != 0 } }
                ?.joinToString(":") { "%02X".format(Locale.ROOT, it.toInt() and 0xff) }
            return NbnsIdentity(hostname, workgroup, mac)
        }
        cursor = dataEnd
    }
    return null
}

private fun skipDnsName(packet: ByteArray, start: Int, end: Int): Int? {
    var cursor = start
    while (cursor < end) {
        val size = packet[cursor].toInt() and 0xff
        when {
            size == 0 -> return cursor + 1
            size and 0xc0 == 0xc0 -> return if (cursor + 1 < end) cursor + 2 else null
            size and 0xc0 != 0 || cursor + 1 + size > end -> return null
            else -> cursor += size + 1
        }
    }
    return null
}

private fun u16(bytes: ByteArray, offset: Int, end: Int): Int? =
    if (offset < 0 || offset + 2 > end) null
    else ((bytes[offset].toInt() and 0xff) shl 8) or (bytes[offset + 1].toInt() and 0xff)

/** How probes leave the device: discovery binds them to the Wi-Fi network, so a VPN cannot take them. */
internal class LanRoute(
    val socket: () -> Socket = ::Socket,
    val bind: (DatagramSocket) -> Unit = {},
    val open: (URL) -> URLConnection = URL::openConnection,
)

fun queryNbns(ip: String, timeoutMs: Int = 350, bind: (DatagramSocket) -> Unit = {}): NbnsIdentity? = runCatching {
    val txId = ThreadLocalRandom.current().nextInt(0x10000)
    val request = buildNbnsNodeStatusRequest(txId)
    DatagramSocket().use { socket ->
        bind(socket)
        socket.soTimeout = timeoutMs.coerceAtLeast(1)
        val address = InetAddress.getByName(ip)
        socket.send(DatagramPacket(request, request.size, address, NBNS_PORT))
        val buffer = ByteArray(2048)
        val deadline = System.nanoTime() + timeoutMs.coerceAtLeast(1) * 1_000_000L
        while (System.nanoTime() < deadline) {
            val response = DatagramPacket(buffer, buffer.size)
            socket.receive(response)
            if (response.address != address || response.length < 2) continue
            val replyTxId = ((buffer[0].toInt() and 0xff) shl 8) or (buffer[1].toInt() and 0xff)
            if (replyTxId != txId) continue
            return@runCatching parseNbnsNodeStatusResponse(buffer, response.length)
        }
        null
    }
}.getOrNull()

fun buildSmb2NegotiateRequest(): ByteArray {
    val payload = ByteArray(64 + 36 + 8)
    SMB2_SIGNATURE.copyInto(payload)
    payload[4] = 64
    payload[12] = 0 // SMB2 NEGOTIATE command
    val body = 64
    payload[body] = 36
    payload[body + 2] = 4
    payload[body + 4] = 1 // signing enabled
    UUID.randomUUID().let { uuid ->
        val parts = uuid.toString().replace("-", "").chunked(2).map { it.toInt(16).toByte() }
        parts.forEachIndexed { index, byte -> payload[body + 12 + index] = byte }
    }
    val dialects = intArrayOf(0x0202, 0x0210, 0x0300, 0x0302)
    dialects.forEachIndexed { index, dialect ->
        payload[body + 36 + index * 2] = dialect.toByte()
        payload[body + 37 + index * 2] = (dialect ushr 8).toByte()
    }
    return ByteArray(4 + payload.size).also { frame ->
        frame[1] = ((payload.size ushr 16) and 0xff).toByte()
        frame[2] = ((payload.size ushr 8) and 0xff).toByte()
        frame[3] = payload.size.toByte()
        payload.copyInto(frame, 4)
    }
}

fun parseSmb2NegotiateServerGuid(response: ByteArray, length: Int = response.size): String? {
    val end = length.coerceIn(0, response.size)
    val lastHeader = end - 64 - 24
    if (lastHeader < 0) return null
    for (header in 0..lastHeader) {
        if (!SMB2_SIGNATURE.indices.all { response[header + it] == SMB2_SIGNATURE[it] }) continue
        if (u16LittleEndian(response, header + 4, end) != 64 || u16LittleEndian(response, header + 12, end) != 0) continue
        val flags = readU32LittleEndian(response, header + 16, end) ?: continue
        if (flags and 0x00000001L == 0L) continue
        val body = header + 64
        if (u16LittleEndian(response, body, end) != 65 || body + 24 > end) continue
        val guid = response.copyOfRange(body + 8, body + 24)
        if (guid.all { it.toInt() == 0 }) return null
        val hex = guid.joinToString("") { "%02x".format(Locale.ROOT, it.toInt() and 0xff) }
        return "${hex.substring(0, 8)}-${hex.substring(8, 12)}-${hex.substring(12, 16)}-${hex.substring(16, 20)}-${hex.substring(20)}"
    }
    return null
}

private fun readU32LittleEndian(bytes: ByteArray, offset: Int, end: Int): Long? =
    if (offset < 0 || offset + 4 > end) null
    else (bytes[offset].toLong() and 0xff) or
        ((bytes[offset + 1].toLong() and 0xff) shl 8) or
        ((bytes[offset + 2].toLong() and 0xff) shl 16) or
        ((bytes[offset + 3].toLong() and 0xff) shl 24)

private fun u16LittleEndian(bytes: ByteArray, offset: Int, end: Int): Int? =
    if (offset < 0 || offset + 2 > end) null
    else (bytes[offset].toInt() and 0xff) or ((bytes[offset + 1].toInt() and 0xff) shl 8)

data class SmbProbe(val serverGuid: String?)

/**
 * Null unless [ip] really answers as an SMB server. An open TCP port is not enough: VPNs, proxies and
 * some routers accept connections for addresses where no device exists.
 */
fun probeSmbServer(
    ip: String,
    port: Int = 445,
    connectTimeoutMs: Int = 600,
    readTimeoutMs: Int = 1000,
    newSocket: () -> Socket = ::Socket,
): SmbProbe? = runCatching {
    newSocket().use { socket ->
        socket.connect(InetSocketAddress(ip, port), connectTimeoutMs.coerceAtLeast(1))
        socket.soTimeout = readTimeoutMs.coerceAtLeast(1)
        socket.getOutputStream().write(buildSmb2NegotiateRequest())
        socket.getOutputStream().flush()
        val input = socket.getInputStream()
        val netbios = ByteArray(4)
        if (!readFully(input, netbios)) return@runCatching null
        val frameLength = ((netbios[1].toInt() and 0xff) shl 16) or
            ((netbios[2].toInt() and 0xff) shl 8) or (netbios[3].toInt() and 0xff)
        if (netbios[0].toInt() != 0 || frameLength !in 32..65535) return@runCatching null
        val response = ByteArray(4 + frameLength)
        netbios.copyInto(response)
        if (!readFully(input, response, 4, frameLength)) return@runCatching null
        val smbHeader = (response[4] == 0xfe.toByte() || response[4] == 0xff.toByte()) &&
            String(response, 5, 3, Charsets.US_ASCII) == "SMB"
        if (smbHeader) SmbProbe(parseSmb2NegotiateServerGuid(response)) else null
    }
}.getOrNull()

fun querySmb2ServerGuid(ip: String, port: Int = 445, timeoutMs: Int = 400): String? =
    probeSmbServer(ip, port, timeoutMs, timeoutMs)?.serverGuid

private fun readFully(input: InputStream, target: ByteArray, offset: Int = 0, size: Int = target.size): Boolean {
    var cursor = offset
    val end = offset + size
    while (cursor < end) {
        val read = input.read(target, cursor, end - cursor)
        if (read < 0) return false
        cursor += read
    }
    return true
}

fun parseRcShareInfo(json: String): RcShareInfo? {
    val deviceId = jsonStringField(json, "deviceId")?.takeIf { it.isNotBlank() } ?: return null
    val deviceName = jsonStringField(json, "deviceName")?.takeIf { it.isNotBlank() } ?: return null
    val model = jsonStringField(json, "model")?.takeIf { it.isNotBlank() } ?: return null
    val port = Regex("\\\"port\\\"\\s*:\\s*(\\d+)").find(json)?.groupValues?.get(1)?.toIntOrNull()
        ?: return null
    return RcShareInfo(deviceId, deviceName, model, port)
}

private fun jsonStringField(json: String, field: String): String? {
    val escapedName = Regex.escape(field)
    val raw = Regex("\\\"$escapedName\\\"\\s*:\\s*\\\"((?:\\\\.|[^\\\"\\\\])*)\\\"")
        .find(json)?.groupValues?.get(1) ?: return null
    val out = StringBuilder()
    var i = 0
    while (i < raw.length) {
        val ch = raw[i++]
        if (ch != '\\' || i == raw.length) {
            out.append(ch)
            continue
        }
        when (val escaped = raw[i++]) {
            '"', '\\', '/' -> out.append(escaped)
            'b' -> out.append('\b')
            'f' -> out.append('\u000c')
            'n' -> out.append('\n')
            'r' -> out.append('\r')
            't' -> out.append('\t')
            'u' -> {
                if (i + 4 > raw.length) return null
                out.append(raw.substring(i, i + 4).toIntOrNull(16)?.toChar() ?: return null)
                i += 4
            }
            else -> return null
        }
    }
    return out.toString()
}

fun queryRcShareInfo(
    ip: String,
    port: Int = 8090,
    timeoutMs: Int = 400,
    open: (URL) -> URLConnection = URL::openConnection,
): RcShareInfo? = runCatching {
    val host = if (':' in ip) "[$ip]" else ip
    val connection = open(URL("http://$host:$port/api/info")) as HttpURLConnection
    try {
        connection.instanceFollowRedirects = false
        connection.connectTimeout = timeoutMs.coerceAtLeast(1)
        connection.readTimeout = timeoutMs.coerceAtLeast(1)
        connection.requestMethod = "GET"
        if (connection.responseCode != HttpURLConnection.HTTP_OK) return@runCatching null
        val body = connection.inputStream.use { readLimited(it, 64 * 1024) }
        parseRcShareInfo(body.decodeToString())
    } finally {
        connection.disconnect()
    }
}.getOrNull()

private fun readLimited(input: InputStream, maxBytes: Int): ByteArray {
    val output = ByteArrayOutputStream()
    val buffer = ByteArray(4096)
    while (output.size() < maxBytes) {
        val read = input.read(buffer, 0, minOf(buffer.size, maxBytes - output.size()))
        if (read < 0) break
        output.write(buffer, 0, read)
    }
    return output.toByteArray()
}

fun probeHostIdentity(ip: String, port: Int, protocol: NetworkProtocol): DeviceIdentity =
    probeHostIdentity(ip, port, protocol, null)

internal fun probeHostIdentity(
    ip: String,
    port: Int,
    protocol: NetworkProtocol,
    cachedIdentity: DeviceIdentity?,
    route: LanRoute = LanRoute(),
    // The answers that proved the machine is there, so it is not asked again.
    knownSmb: SmbProbe? = null,
    knownShare: RcShareInfo? = null,
): DeviceIdentity {
    val cachedNbns = cachedIdentity?.let { cached ->
        if (cached.netbiosHostname != null || cached.workgroup != null || cached.macAddress != null) {
            NbnsIdentity(cached.netbiosHostname, cached.workgroup, cached.macAddress)
        } else null
    }
    val nbns = cachedNbns ?: if (cachedIdentity == null &&
        protocol in setOf(NetworkProtocol.SMB, NetworkProtocol.FTP, NetworkProtocol.SFTP)
    ) queryNbns(ip, bind = route.bind) else null
    val smbGuid = cachedIdentity?.smbServerGuid ?: if (protocol == NetworkProtocol.SMB) {
        (knownSmb ?: probeSmbServer(ip, port, 400, 400, route.socket))?.serverGuid
    } else {
        null
    }
    val rcInfo = if (protocol == NetworkProtocol.RC_SHARE) knownShare ?: queryRcShareInfo(ip, port, open = route.open) else null
    // Avoid unbounded reverse DNS (canonicalHostName) on the discovery hot path; NBNS/mDNS/UPnP/RC info
    // provide deterministic local device names within strict socket timeouts.
    val dnsName = cachedIdentity?.hostname
    val nbnsName = nbns?.hostname?.takeIf { it.isNotBlank() } ?: cachedIdentity?.netbiosHostname
    val hostname = nbnsName ?: dnsName
    val friendlyName = rcInfo?.deviceName?.takeIf { it.isNotBlank() }
        ?: cachedIdentity?.friendlyName?.takeIf { it.isNotBlank() } ?: nbnsName ?: dnsName
    val hint = when (protocol) {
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
    return DeviceIdentity(friendlyName, hostname, nbns?.workgroup ?: cachedIdentity?.workgroup,
        nbns?.macAddress ?: cachedIdentity?.macAddress, smbGuid, rcInfo?.deviceId ?: cachedIdentity?.rcDeviceId,
        hint, nbnsName)
}

internal fun cleanHostName(value: String?, ip: String): String? {
    val clean = value?.trim()?.trimEnd('.')?.takeIf { it.isNotEmpty() } ?: return null
    if (clean.equals(ip, ignoreCase = true)) return null
    val withoutLocal = clean.removeSuffixIgnoreCase(".local")
    val short = withoutLocal.substringBefore('.').trim().takeIf { it.isNotEmpty() } ?: return null
    return short.takeUnless { it.equals(ip, ignoreCase = true) }
}

private fun String.removeSuffixIgnoreCase(suffix: String): String =
    if (endsWith(suffix, ignoreCase = true)) dropLast(suffix.length) else this
