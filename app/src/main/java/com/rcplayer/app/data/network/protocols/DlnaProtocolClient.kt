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
        val body = """<?xml version="1.0" encoding="utf-8"?>
            <s:Envelope xmlns:s="http://schemas.xmlsoap.org/soap/envelope/"
                s:encodingStyle="http://schemas.xmlsoap.org/soap/encoding/">
              <s:Body><u:Browse xmlns:u="urn:schemas-upnp-org:service:ContentDirectory:1">
                <ObjectID>$objectId</ObjectID><BrowseFlag>BrowseDirectChildren</BrowseFlag>
                <Filter>*</Filter><StartingIndex>0</StartingIndex><RequestedCount>0</RequestedCount>
                <SortCriteria/>
              </u:Browse></s:Body>
            </s:Envelope>"""
        val response = request(control, soap = body)
        if (!response.hasTag("Result")) throw IOException("DLNA Browse failed. Check the ContentDirectory URL.")
        val didl = response.tag("Result")
        buildList {
            for (container in didl.elements("container")) {
                val id = container.attribute("id") ?: continue
                add(NetworkEntry(id, container.value.tag("title").ifEmpty { id }, id, true,
                    itemCountHint = container.attribute("childCount")?.toIntOrNull()))
            }
            for (item in didl.elements("item")) {
                val resource = item.value.elements("res").firstOrNull {
                    it.attribute("protocolInfo")?.contains("video/", ignoreCase = true) == true
                } ?: continue
                val url = control.webLink(resource.text()) ?: continue
                val id = item.attribute("id") ?: url.toString()
                add(NetworkEntry(id, item.value.tag("title").ifBlank { id }, id, false,
                    resource.attribute("size")?.toLongOrNull() ?: 0, url.toASCIIString(),
                    mimeType = resource.attribute("protocolInfo")?.split(':')?.getOrNull(2)))
            }
            // Some servers list one folder or video twice; the browser keys its rows by these.
        }.distinctBy { it.streamUri ?: it.fullPath }
    }

    private fun discover(description: URI): URI {
        val xml = request(description)
        val base = xml.tag("URLBase").takeIf(String::isNotBlank)?.let(description::webLink) ?: description
        val url = xml.elements("service").firstOrNull {
            it.value.tag("serviceType").contains(":ContentDirectory:")
        }?.value?.tag("controlURL")
        return url?.takeIf(String::isNotBlank)?.let(base::webLink)
            ?: throw IOException("No DLNA ContentDirectory service. Verify the device description URL.")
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

internal fun String.unescapeXml() = replace("&lt;", "<").replace("&gt;", ">")
    .replace("&quot;", "\"").replace("&apos;", "'").replace("&#39;", "'").replace("&amp;", "&")
