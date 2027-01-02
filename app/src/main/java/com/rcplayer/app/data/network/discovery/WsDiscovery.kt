package com.rcplayer.app.data.network.discovery

import java.io.StringReader
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLConnection
import java.util.UUID
import javax.xml.XMLConstants
import javax.xml.parsers.DocumentBuilderFactory
import org.w3c.dom.Element
import org.xml.sax.InputSource

/** WS-Discovery is how Windows 10 and 11 PCs announce themselves (Explorer's "Network" view). */
internal const val WSD_PORT = 3702
internal const val WSD_GROUP = "239.255.255.250"
internal const val WSD_MAX_XADDRS = 8
internal const val WSD_METADATA_TOTAL_TIMEOUT_MS = 3_000L

private const val SOAP = "http://www.w3.org/2003/05/soap-envelope"
private const val ADDRESSING = "http://schemas.xmlsoap.org/ws/2004/08/addressing"
private const val WSD_CONNECT_TIMEOUT_MS = 800L
private const val WSD_READ_TIMEOUT_MS = 1_200L
private const val WSD_MAX_REPLY_CHARS = 64 * 1024

private fun envelope(to: String, action: String, body: String) =
    """<?xml version="1.0" encoding="utf-8"?><soap:Envelope xmlns:soap="$SOAP" xmlns:wsa="$ADDRESSING" """ +
        """xmlns:wsd="http://schemas.xmlsoap.org/ws/2005/04/discovery" xmlns:wsdp="http://schemas.xmlsoap.org/ws/2006/02/devprof">""" +
        """<soap:Header><wsa:To>$to</wsa:To><wsa:Action>$action</wsa:Action>""" +
        """<wsa:MessageID>urn:uuid:${UUID.randomUUID()}</wsa:MessageID>""" +
        """<wsa:ReplyTo><wsa:Address>$ADDRESSING/role/anonymous</wsa:Address></wsa:ReplyTo>""" +
        """<wsa:From><wsa:Address>urn:uuid:${UUID.randomUUID()}</wsa:Address></wsa:From></soap:Header>""" +
        """<soap:Body>$body</soap:Body></soap:Envelope>"""

internal fun wsdProbe(): ByteArray = envelope(
    "urn:schemas-xmlsoap-org:ws:2005:04:discovery",
    "http://schemas.xmlsoap.org/ws/2005/04/discovery/Probe",
    "<wsd:Probe><wsd:Types>wsdp:Device</wsd:Types></wsd:Probe>",
).toByteArray()

internal data class WsdDevice(val endpoint: String, val addresses: List<String>)

private fun parseWsdXml(xml: String) = runCatching {
    if (xml.contains("<!DOCTYPE", ignoreCase = true)) return@runCatching null
    val factory = DocumentBuilderFactory.newInstance().apply {
        isNamespaceAware = true
    }
    runCatching { factory.isXIncludeAware = false }
    runCatching { factory.isExpandEntityReferences = false }
    runCatching { factory.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true) }
    runCatching { factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true) }
    runCatching { factory.setFeature("http://xml.org/sax/features/external-general-entities", false) }
    runCatching { factory.setFeature("http://xml.org/sax/features/external-parameter-entities", false) }
    runCatching { factory.setFeature("http://apache.org/xml/features/nonvalidating/load-external-dtd", false) }
    val builder = factory.newDocumentBuilder().apply {
        setEntityResolver { _, _ -> InputSource(StringReader("")) }
    }
    builder.parse(InputSource(StringReader(xml))).documentElement
}.getOrNull()

private fun Element.elements(localName: String): List<Element> {
    val nodes = getElementsByTagNameNS("*", localName)
    val found = mutableListOf<Element>()
    val ownName = this.localName ?: this.tagName.substringAfter(':')
    if (ownName == localName) found += this
    found += (0 until nodes.length).mapNotNull { nodes.item(it) as? Element }
    return found
}

private fun Element.firstText(localName: String): String? =
    elements(localName).firstOrNull()?.textContent?.trim()?.takeIf { it.isNotEmpty() }

internal fun boundedWsdAddresses(addresses: List<String>): List<String> = addresses.take(WSD_MAX_XADDRS)

internal fun wsdRemainingTimeoutMs(startedAtMs: Long, nowMs: Long, totalMs: Long): Long =
    (totalMs - (nowMs - startedAtMs)).coerceAtLeast(0L)

internal fun isValidWsdMetadataUrl(url: URL, sender: String): Boolean =
    url.protocol.equals("http", ignoreCase = true) &&
        url.host.equals(sender, ignoreCase = true) &&
        url.userInfo == null

internal fun parseWsdProbeMatch(xml: String): WsdDevice? {
    val root = parseWsdXml(xml) ?: return null
    val probeMatch = root.elements("ProbeMatch").firstOrNull() ?: return null
    val endpoint = probeMatch.elements("EndpointReference").firstOrNull()
        ?.firstText("Address")?.takeIf { it.startsWith("urn:") } ?: return null
    val addresses = probeMatch.firstText("XAddrs").orEmpty()
        .split(Regex("\\s+"))
        .filter { it.startsWith("http://", ignoreCase = true) }
    return WsdDevice(endpoint, boundedWsdAddresses(addresses))
}

/** The computer name from a metadata reply, e.g. `DESKTOP-1/Workgroup:WORKGROUP`. */
internal fun parseWsdComputerName(xml: String): String? =
    parseWsdXml(xml)?.firstText("Computer")
        ?.substringBefore('/')?.substringBefore('\\')?.takeIf { it.isNotBlank() }

/** Asks the device for its computer name; only ever contacts the address that answered the probe. */
internal fun queryWsdComputerName(device: WsdDevice, sender: String, open: (URL) -> URLConnection): String? {
    val startedAtMs = System.nanoTime() / 1_000_000L
    for (address in boundedWsdAddresses(device.addresses)) {
        val remainingMs = wsdRemainingTimeoutMs(
            startedAtMs,
            System.nanoTime() / 1_000_000L,
            WSD_METADATA_TOTAL_TIMEOUT_MS,
        )
        if (remainingMs <= 0L) break
        val url = runCatching { URL(address) }.getOrNull() ?: continue
        if (!isValidWsdMetadataUrl(url, sender)) continue
        val connection = runCatching { open(url) as? HttpURLConnection }.getOrNull() ?: continue
        try {
            val remaining = wsdRemainingTimeoutMs(
                startedAtMs,
                System.nanoTime() / 1_000_000L,
                WSD_METADATA_TOTAL_TIMEOUT_MS,
            )
            if (remaining <= 0L) break
            connection.instanceFollowRedirects = false
            connection.connectTimeout = minOf(WSD_CONNECT_TIMEOUT_MS, remaining).toInt().coerceAtLeast(1)
            connection.readTimeout = minOf(WSD_READ_TIMEOUT_MS, remaining).toInt().coerceAtLeast(1)
            connection.requestMethod = "POST"
            connection.doOutput = true
            connection.setRequestProperty("Content-Type", "application/soap+xml")
            connection.outputStream.use {
                it.write(envelope(device.endpoint, "http://schemas.xmlsoap.org/ws/2004/09/transfer/Get", "").toByteArray())
            }
            val responseRemainingMs = wsdRemainingTimeoutMs(
                startedAtMs,
                System.nanoTime() / 1_000_000L,
                WSD_METADATA_TOTAL_TIMEOUT_MS,
            )
            if (responseRemainingMs <= 0L) break
            connection.readTimeout = minOf(WSD_READ_TIMEOUT_MS, responseRemainingMs).toInt().coerceAtLeast(1)
            if (connection.responseCode != HttpURLConnection.HTTP_OK) continue
            val reply = CharArray(WSD_MAX_REPLY_CHARS)
            var size = 0
            connection.inputStream.bufferedReader().use { reader ->
                while (size < reply.size) {
                    val remainingReadMs = wsdRemainingTimeoutMs(
                        startedAtMs,
                        System.nanoTime() / 1_000_000L,
                        WSD_METADATA_TOTAL_TIMEOUT_MS,
                    )
                    if (remainingReadMs <= 0L) return null
                    connection.readTimeout = minOf(WSD_READ_TIMEOUT_MS, remainingReadMs).toInt().coerceAtLeast(1)
                    val count = reader.read(reply, size, reply.size - size)
                    if (count < 0) break
                    size += count
                }
            }
            return parseWsdComputerName(String(reply, 0, size))
        } catch (_: Exception) {
            // A missing/invalid metadata reply should not prevent trying another advertised address.
        } finally {
            connection.disconnect()
        }
    }
    return null
}
