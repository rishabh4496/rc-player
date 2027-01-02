package com.rcplayer.app.data.network.protocols

import com.rcplayer.app.core.model.NetworkEntry
import com.rcplayer.app.core.model.NetworkHostProfile
import java.io.IOException
import java.net.URI

class DlnaProtocolClient {
    suspend fun listDirectory(profile: NetworkHostProfile, path: String = "") = browse {
        val description = profile.httpUri("")
        val control = profile.controlUrl?.takeIf(String::isNotBlank)?.let(description::webLink)
            ?: discover(description)
        val objectId = path.ifBlank { "0" }.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
        val collected = mutableListOf<NetworkEntry>()
        var startingIndex = 0
        for (page in 0 until MAX_BROWSE_PAGES) {
            val body = """<?xml version="1.0" encoding="utf-8"?>
                <s:Envelope xmlns:s="http://schemas.xmlsoap.org/soap/envelope/"
                    s:encodingStyle="http://schemas.xmlsoap.org/soap/encoding/">
                  <s:Body><u:Browse xmlns:u="urn:schemas-upnp-org:service:ContentDirectory:1">
                    <ObjectID>$objectId</ObjectID><BrowseFlag>BrowseDirectChildren</BrowseFlag>
                    <Filter>*</Filter><StartingIndex>$startingIndex</StartingIndex><RequestedCount>0</RequestedCount>
                    <SortCriteria/>
                  </u:Browse></s:Body>
                </s:Envelope>"""
            val response = request(control, soap = body)
            if (!response.hasTag("Result")) throw IOException("DLNA Browse failed. Check the ContentDirectory URL.")
            val didl = response.tag("Result")
            var pageItems = 0
            for (container in didl.elements("container")) {
                val id = container.attribute("id") ?: continue
                pageItems++
                collected += NetworkEntry(
                    id, container.value.tag("title").ifEmpty { id }, id, true,
                    itemCountHint = container.attribute("childCount")?.toIntOrNull(),
                )
            }
            for (item in didl.elements("item")) {
                val resource = item.value.elements("res").firstOrNull {
                    it.attribute("protocolInfo")?.contains("video/", ignoreCase = true) == true
                } ?: continue
                val url = control.webLink(resource.text()) ?: continue
                val id = item.attribute("id") ?: url.toString()
                pageItems++
                collected += NetworkEntry(
                    id, item.value.tag("title").ifBlank { id }, id, false,
                    resource.attribute("size")?.toLongOrNull() ?: 0, url.toASCIIString(),
                    mimeType = resource.attribute("protocolInfo")?.split(':')?.getOrNull(2),
                )
            }
            val numberReturned = response.tag("NumberReturned").toIntOrNull() ?: pageItems
            val totalMatches = response.tag("TotalMatches").toIntOrNull() ?: 0
            startingIndex += numberReturned
            if (numberReturned <= 0 || totalMatches <= 0 || startingIndex >= totalMatches || collected.size >= MAX_BROWSE_ITEMS) {
                break
            }
        }
        // Some servers list one folder or video twice; the browser keys its rows by these.
        collected.distinctBy { it.streamUri ?: it.fullPath }
    }

    private fun discover(description: URI): URI {
        val xml = request(description)
        val base = xml.tag("URLBase").takeIf(String::isNotBlank)?.let(description::webLink)
            ?.takeIf { it.host.equals(description.host, ignoreCase = true) }
            ?: description
        val url = xml.elements("service").firstOrNull {
            it.value.tag("serviceType").contains(":ContentDirectory:")
        }?.value?.tag("controlURL")
        return url?.takeIf(String::isNotBlank)?.let(base::webLink)
            ?.takeIf { it.host.equals(description.host, ignoreCase = true) }
            ?: throw IOException("No DLNA ContentDirectory service. Verify the device description URL.")
    }

    private companion object {
        const val MAX_BROWSE_PAGES = 100
        const val MAX_BROWSE_ITEMS = 5_000
    }
}

private const val PREFIX = """(?:[\w.-]+:)?"""
internal fun String.elements(name: String) =
    Regex("""<$PREFIX$name\b([^>]*)>(.*?)</$PREFIX$name\s*>""", RegexOption.DOT_MATCHES_ALL).findAll(this)

internal fun String.hasTag(name: String) = Regex("""<$PREFIX$name\b""").containsMatchIn(this)
internal fun String.tag(name: String) = elements(name).firstOrNull()?.text().orEmpty()
private fun MatchResult.attribute(name: String) =
    Regex("""(?:^|\s)$name\s*=\s*["']([^"']*)["']""").find(groupValues[1])?.groupValues?.get(1)?.unescapeXml()

private fun MatchResult.text(): String {
    val raw = groupValues[2].trim()
    return if (raw.startsWith("<![CDATA[")) raw.removeSurrounding("<![CDATA[", "]]>") else raw.unescapeXml()
}

private val XML_ENTITY = Regex("""&(?:#(?:x([0-9a-fA-F]{1,6})|(\d{1,7}))|(lt|gt|quot|apos|amp));""")

internal fun String.unescapeXml(): String = XML_ENTITY.replace(this) { match ->
    val named = match.groupValues[3]
    when {
        named == "lt" -> "<"
        named == "gt" -> ">"
        named == "quot" -> "\""
        named == "apos" -> "'"
        named == "amp" -> "&"
        else -> {
            val codePoint = match.groupValues[1].takeIf(String::isNotEmpty)?.toIntOrNull(16)
                ?: match.groupValues[2].toIntOrNull()
            if (codePoint != null && Character.isValidCodePoint(codePoint) && codePoint > 0) {
                String(Character.toChars(codePoint))
            } else {
                match.value
            }
        }
    }
}
