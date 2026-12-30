package com.rcplayer.app.data.network.discovery

import java.net.HttpURLConnection
import java.net.URL
import java.net.URLConnection
import java.util.UUID

/** WS-Discovery is how Windows 10 and 11 PCs announce themselves (Explorer's "Network" view). */
internal const val WSD_PORT = 3702
internal const val WSD_GROUP = "239.255.255.250"

private const val SOAP = "http://www.w3.org/2003/05/soap-envelope"
private const val ADDRESSING = "http://schemas.xmlsoap.org/ws/2004/08/addressing"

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

private fun element(xml: String, name: String) =
    Regex("<(?:[\\w-]+:)?$name(?:\\s[^>]*)?>([^<]*)</").find(xml)?.groupValues?.get(1)?.trim()

internal fun parseWsdProbeMatch(xml: String): WsdDevice? {
    if ("ProbeMatch" !in xml) return null
    val endpoint = element(xml, "Address")?.takeIf { it.startsWith("urn:") }
        ?: Regex("<(?:[\\w-]+:)?Address>\\s*(urn:[^<\\s]+)").find(xml)?.groupValues?.get(1) ?: return null
    return WsdDevice(endpoint, element(xml, "XAddrs").orEmpty().split(' ').filter { it.startsWith("http://") })
}

/** The computer name from a metadata reply, e.g. `DESKTOP-1/Workgroup:WORKGROUP`. */
internal fun parseWsdComputerName(xml: String): String? =
    element(xml, "Computer")?.substringBefore('/')?.substringBefore('\\')?.takeIf { it.isNotBlank() }

/** Asks the device for its computer name; only ever contacts the address that answered the probe. */
internal fun queryWsdComputerName(device: WsdDevice, sender: String, open: (URL) -> URLConnection): String? =
    device.addresses.firstNotNullOfOrNull { address ->
        runCatching {
            val url = URL(address)
            if (url.host != sender) return@runCatching null
            val connection = open(url) as HttpURLConnection
            try {
                connection.connectTimeout = 800
                connection.readTimeout = 1200
                connection.requestMethod = "POST"
                connection.doOutput = true
                connection.setRequestProperty("Content-Type", "application/soap+xml")
                connection.outputStream.use {
                    it.write(envelope(device.endpoint, "http://schemas.xmlsoap.org/ws/2004/09/transfer/Get", "").toByteArray())
                }
                if (connection.responseCode != HttpURLConnection.HTTP_OK) return@runCatching null
                val reply = CharArray(64 * 1024)
                var size = 0
                connection.inputStream.bufferedReader().use { reader ->
                    while (size < reply.size) {
                        val count = reader.read(reply, size, reply.size - size)
                        if (count < 0) break
                        size += count
                    }
                }
                parseWsdComputerName(String(reply, 0, size))
            } finally {
                connection.disconnect()
            }
        }.getOrNull()
    }
