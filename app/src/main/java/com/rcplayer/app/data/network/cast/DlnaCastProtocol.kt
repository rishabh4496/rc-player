package com.rcplayer.app.data.network.cast

import com.rcplayer.app.core.model.VideoItem
import com.rcplayer.app.core.model.videoMimeType
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.io.StringReader
import java.net.HttpURLConnection
import java.net.URL
import javax.xml.parsers.DocumentBuilderFactory
import org.w3c.dom.Element
import org.xml.sax.InputSource

data class DlnaRenderer(
    val name: String,
    val controlUrl: String,
    val serviceType: String = "urn:schemas-upnp-org:service:AVTransport:1",
)

data class DlnaPositionInfo(val positionMs: Long, val durationMs: Long)

internal fun parseRendererSsdpResponse(raw: String): String? {
    val headers = raw.lineSequence().takeWhile { it.isNotBlank() }.mapNotNull { line ->
        val colon = line.indexOf(':')
        if (colon <= 0) null else line.substring(0, colon).trim().lowercase() to line.substring(colon + 1).trim()
    }.toMap()
    val location = headers["location"] ?: return null
    val type = headers["st"] ?: headers["nt"] ?: return null
    if (!Regex("urn:schemas-upnp-org:device:MediaRenderer:\\d+", RegexOption.IGNORE_CASE).matches(type)) return null
    return safeHttpUrl(location)?.toString()
}

internal fun parseRendererDescription(location: String, xml: String): DlnaRenderer? {
    val locationUrl = safeHttpUrl(location) ?: return null
    if ("<!DOCTYPE" in xml.uppercase()) return null
    return runCatching {
        val factory = DocumentBuilderFactory.newInstance().apply { isNamespaceAware = true }
        runCatching { factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true) }
        runCatching { factory.setFeature("http://xml.org/sax/features/external-general-entities", false) }
        runCatching { factory.setFeature("http://xml.org/sax/features/external-parameter-entities", false) }
        val builder = factory.newDocumentBuilder().apply { setEntityResolver { _, _ -> InputSource(StringReader("")) } }
        val root = builder.parse(InputSource(StringReader(xml))).documentElement
        fun Element.field(name: String) = getElementsByTagNameNS("*", name).item(0)?.textContent?.trim().orEmpty()
        val services = root.getElementsByTagNameNS("*", "service")
        val service = (0 until services.length).asSequence().map { services.item(it) as Element }
            .firstOrNull { it.field("serviceType").startsWith("urn:schemas-upnp-org:service:AVTransport:", true) }
            ?: return null
        val serviceType = service.field("serviceType")
        val controlPath = service.field("controlURL").takeIf { it.isNotBlank() } ?: return null
        val base = safeHttpUrl(root.field("URLBase"))
            ?.takeIf { it.host.equals(locationUrl.host, ignoreCase = true) }
            ?: locationUrl
        val control = safeHttpUrl(URL(base, controlPath).toString())
            ?.takeIf { it.host.equals(locationUrl.host, ignoreCase = true) }
            ?: return null
        DlnaRenderer(root.field("friendlyName").ifBlank { control.host }, control.toString(), serviceType)
    }.getOrNull()
}

internal fun buildAvTransportSoap(
    action: String,
    arguments: Map<String, String>,
    serviceType: String = "urn:schemas-upnp-org:service:AVTransport:1",
): String = buildString {
    append("<?xml version=\"1.0\" encoding=\"utf-8\"?>")
    append("<s:Envelope xmlns:s=\"http://schemas.xmlsoap.org/soap/envelope/\" s:encodingStyle=\"http://schemas.xmlsoap.org/soap/encoding/\">")
    append("<s:Body><u:").append(action).append(" xmlns:u=\"").append(xmlEscape(serviceType)).append("\">")
    arguments.forEach { (name, value) -> append('<').append(name).append('>').append(xmlEscape(value)).append("</").append(name).append('>') }
    append("</u:").append(action).append("></s:Body></s:Envelope>")
}

internal fun parsePositionInfoResponse(xml: String): DlnaPositionInfo? {
    if ("<!DOCTYPE" in xml.uppercase()) return null
    return runCatching {
        val factory = DocumentBuilderFactory.newInstance().apply { isNamespaceAware = true }
        runCatching { factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true) }
        val builder = factory.newDocumentBuilder().apply { setEntityResolver { _, _ -> InputSource(StringReader("")) } }
        val root = builder.parse(InputSource(StringReader(xml))).documentElement
        fun field(name: String) = root.getElementsByTagNameNS("*", name).item(0)?.textContent?.trim().orEmpty()
        val position = parseUpnpTime(field("RelTime")) ?: return null
        val duration = parseUpnpTime(field("TrackDuration")) ?: 0L
        DlnaPositionInfo(position, duration)
    }.getOrNull()
}

internal fun parseTransportState(xml: String): String? {
    if ("<!DOCTYPE" in xml.uppercase()) return null
    return runCatching {
        val factory = DocumentBuilderFactory.newInstance().apply { isNamespaceAware = true }
        runCatching { factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true) }
        val builder = factory.newDocumentBuilder().apply { setEntityResolver { _, _ -> InputSource(StringReader("")) } }
        val root = builder.parse(InputSource(StringReader(xml))).documentElement
        root.getElementsByTagNameNS("*", "CurrentTransportState").item(0)
            ?.textContent?.trim()?.takeIf { it.isNotEmpty() }
    }.getOrNull()
}

private fun parseUpnpTime(value: String): Long? {
    val parts = value.split(':')
    if (parts.size != 3) return null
    val hours = parts[0].toLongOrNull() ?: return null
    val minutes = parts[1].toLongOrNull() ?: return null
    val seconds = parts[2].toDoubleOrNull() ?: return null
    if (hours < 0 || minutes !in 0..59 || seconds !in 0.0..<60.0) return null
    return ((hours * 3600 + minutes * 60) * 1000 + (seconds * 1000).toLong())
}

class DlnaSoapClient(
    private val connectTimeoutMs: Int = 3_000,
    private val readTimeoutMs: Int = 5_000,
) {
    fun setTransportUri(renderer: DlnaRenderer, uri: String, metadata: String) {
        invoke(renderer, "SetAVTransportURI", mapOf("InstanceID" to "0", "CurrentURI" to uri, "CurrentURIMetaData" to metadata))
    }

    fun play(renderer: DlnaRenderer) { invoke(renderer, "Play", mapOf("InstanceID" to "0", "Speed" to "1")) }
    fun pause(renderer: DlnaRenderer) { invoke(renderer, "Pause", mapOf("InstanceID" to "0")) }
    fun stop(renderer: DlnaRenderer) { invoke(renderer, "Stop", mapOf("InstanceID" to "0")) }
    fun seek(renderer: DlnaRenderer, positionMs: Long) {
        invoke(renderer, "Seek", mapOf("InstanceID" to "0", "Unit" to "REL_TIME", "Target" to formatUpnpTime(positionMs)))
    }

    fun getPositionInfo(renderer: DlnaRenderer): DlnaPositionInfo? =
        parsePositionInfoResponse(invoke(renderer, "GetPositionInfo", mapOf("InstanceID" to "0")))

    /** PLAYING, PAUSED_PLAYBACK, STOPPED, TRANSITIONING or NO_MEDIA_PRESENT. */
    fun getTransportState(renderer: DlnaRenderer): String? =
        parseTransportState(invoke(renderer, "GetTransportInfo", mapOf("InstanceID" to "0")))

    private fun invoke(renderer: DlnaRenderer, action: String, arguments: Map<String, String>): String {
        val connection = URL(renderer.controlUrl).openConnection() as HttpURLConnection
        try {
            connection.requestMethod = "POST"
            // The control URL comes from whatever answered discovery; do not follow it elsewhere.
            connection.instanceFollowRedirects = false
            connection.connectTimeout = connectTimeoutMs
            connection.readTimeout = readTimeoutMs
            connection.doOutput = true
            connection.setRequestProperty("Content-Type", "text/xml; charset=\"utf-8\"")
            connection.setRequestProperty("SOAPAction", "\"${renderer.serviceType}#$action\"")
            val request = buildAvTransportSoap(action, arguments, renderer.serviceType).toByteArray(Charsets.UTF_8)
            connection.setFixedLengthStreamingMode(request.size)
            connection.outputStream.use { it.write(request) }
            val code = connection.responseCode
            val stream = if (code in 200..299) connection.inputStream else connection.errorStream
            val response = stream?.use { it.readAtMost(MAX_SOAP_RESPONSE_BYTES) }.orEmpty()
            if (code !in 200..299) {
                val fault = Regex("<errorDescription>(.*?)</errorDescription>", RegexOption.DOT_MATCHES_ALL)
                    .find(response)?.groupValues?.get(1)?.let(::xmlUnescape)
                throw IllegalStateException(fault ?: "TV rejected $action (HTTP $code)")
            }
            return response
        } finally {
            connection.disconnect()
        }
    }
}

private const val MAX_SOAP_RESPONSE_BYTES = 256 * 1024

private fun InputStream.readAtMost(limit: Int): String {
    val out = ByteArrayOutputStream()
    val buffer = ByteArray(8 * 1024)
    while (true) {
        val count = read(buffer)
        if (count < 0) break
        check(out.size() + count <= limit) { "The TV sent an oversized response" }
        out.write(buffer, 0, count)
    }
    return out.toString("UTF-8")
}

internal data class DlnaSubtitleFormat(
    val extension: String,
    val mimeType: String,
    val secType: String,
)

internal fun subtitleFormatFor(uriOrName: String, contentPreview: ByteArray? = null): DlnaSubtitleFormat? {
    val clean = uriOrName.substringBefore('?').substringBefore('#')
    val ext = clean.substringAfterLast('.', "").lowercase()
    if (ext == "sup" || isPgsBinarySubtitle(contentPreview)) return null
    val detected = when (ext) {
        "vtt", "ass", "ssa", "srt" -> ext
        else -> sniffSubtitleExtension(contentPreview) ?: "srt"
    }
    return when (detected) {
        "vtt" -> DlnaSubtitleFormat("vtt", "text/vtt", "vtt")
        "ass" -> DlnaSubtitleFormat("ass", "text/x-ssa", "ass")
        "ssa" -> DlnaSubtitleFormat("ssa", "text/x-ssa", "ssa")
        else -> DlnaSubtitleFormat("srt", "text/srt", "srt")
    }
}

private fun isPgsBinarySubtitle(bytes: ByteArray?): Boolean =
    bytes != null && bytes.size >= 2 && bytes[0] == 'P'.code.toByte() && bytes[1] == 'G'.code.toByte()

private fun sniffSubtitleExtension(bytes: ByteArray?): String? {
    if (bytes == null || bytes.isEmpty()) return null
    val sample = bytes.copyOfRange(0, minOf(bytes.size, 512))
        .decodeToString()
        .trimStart('\uFEFF', ' ', '\t', '\r', '\n')
    return when {
        sample.startsWith("WEBVTT", ignoreCase = true) -> "vtt"
        sample.contains("[Script Info]", ignoreCase = true) -> "ass"
        else -> null
    }
}

internal fun buildDidlLite(video: VideoItem, uri: String, subtitleUrl: String? = null): String {
    val mime = videoMimeType(video.title)
    val subtitle = subtitleUrl?.takeIf { safeHttpUrl(it) != null }?.let { url ->
        val format = subtitleFormatFor(url) ?: return@let null
        "<res protocolInfo=\"http-get:*:${format.mimeType}:*\">${xmlEscape(url)}</res>" +
            "<sec:CaptionInfoEx sec:type=\"${format.secType}\">${xmlEscape(url)}</sec:CaptionInfoEx>" +
            "<sec:CaptionInfo sec:type=\"${format.secType}\">${xmlEscape(url)}</sec:CaptionInfo>"
    }.orEmpty()
    val duration = if (video.durationMs > 0) " duration=\"${formatUpnpTime(video.durationMs)}\"" else ""
    return """<DIDL-Lite xmlns="urn:schemas-upnp-org:metadata-1-0/DIDL-Lite/" xmlns:dc="http://purl.org/dc/elements/1.1/" xmlns:upnp="urn:schemas-upnp-org:metadata-1-0/upnp/" xmlns:sec="http://www.sec.co.kr/" ><item id="0" parentID="0" restricted="1"><dc:title>${xmlEscape(video.title)}</dc:title><upnp:class>object.item.videoItem</upnp:class><res protocolInfo="http-get:*:$mime:*"$duration>${xmlEscape(uri)}</res>$subtitle</item></DIDL-Lite>"""
}

private fun formatUpnpTime(positionMs: Long): String {
    val total = positionMs.coerceAtLeast(0L) / 1000
    return "%02d:%02d:%02d".format(total / 3600, (total / 60) % 60, total % 60)
}

private fun safeHttpUrl(value: String): URL? = runCatching {
    URL(value).takeIf { it.protocol in listOf("http", "https") && it.host.isNotBlank() && it.userInfo == null }
}.getOrNull()

private fun xmlEscape(value: String) = value.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;").replace("'", "&apos;")
private fun xmlUnescape(value: String) = value.replace("&lt;", "<").replace("&gt;", ">").replace("&quot;", "\"").replace("&apos;", "'").replace("&amp;", "&")
