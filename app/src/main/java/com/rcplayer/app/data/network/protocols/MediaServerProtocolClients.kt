package com.rcplayer.app.data.network.protocols

import com.rcplayer.app.core.model.NetworkAuthMode
import com.rcplayer.app.core.model.NetworkEntry
import com.rcplayer.app.core.model.NetworkHostProfile
import com.rcplayer.app.core.model.NetworkProtocol
import java.io.IOException
import java.net.URI
import java.net.URLEncoder

class JellyfinProtocolClient {
    suspend fun prepareProfile(profile: NetworkHostProfile): Result<NetworkHostProfile> = networkCall {
        require(profile.protocol == NetworkProtocol.JELLYFIN)
        if (profile.authMode == NetworkAuthMode.TOKEN) {
            require(profile.password.isNotBlank()) { "Enter a Jellyfin access token or API key." }
            profile
        } else {
            require(profile.username.isNotBlank() && profile.password.isNotBlank()) {
                "Enter a Jellyfin username and password, or choose API key."
            }
            val body = "{\"Username\":${jsonString(profile.username)},\"Pw\":${jsonString(profile.password)}}"
            val response = objectValue(httpRequest(
                profile.httpUri("/Users/AuthenticateByName"),
                method = "POST",
                headers = mapOf(
                    "Accept" to "application/json",
                    "Content-Type" to "application/json",
                    "Authorization" to "MediaBrowser Client=\"RC Player\", Device=\"Android\", DeviceId=\"rc-player\", Version=\"1.0\"",
                ),
                body = body.toByteArray(Charsets.UTF_8),
            ))
            val token = response.string("AccessToken")
                ?: throw IOException("Jellyfin did not return an access token.")
            profile.copy(password = token, authMode = NetworkAuthMode.TOKEN)
        }
    }

    suspend fun listDirectory(profile: NetworkHostProfile, path: String = ""): Result<List<NetworkEntry>> = browse {
        require(profile.protocol == NetworkProtocol.JELLYFIN)
        val headers = jellyfinHeaders(profile)
        val userId = objectValue(httpRequest(
            profile.httpUri("/Users/Me"), headers = headers,
        )).string("Id") ?: throw IOException("Jellyfin did not return the signed-in user.")
        val uri = if (path.isBlank()) {
            profile.httpUri("/Users/${urlPart(userId)}/Views")
        } else {
            withQuery(profile.httpUri("/Users/${urlPart(userId)}/Items"), listOf(
                "ParentId" to path,
                "Fields" to "Path,MediaSources,RunTimeTicks",
            ))
        }
        val items = objectValue(httpRequest(uri, headers = headers)).array("Items")
        items.mapNotNull { item -> (item as? Map<*, *>)?.let(::jellyfinEntry) }
    }

    private fun jellyfinEntry(item: Map<*, *>): NetworkEntry? {
        val type = item.string("Type")?.lowercase() ?: return null
        val id = item.string("Id") ?: return null
        val name = item.string("Name")?.takeIf { it.isNotBlank() } ?: return null
        val directory = type in JELLYFIN_DIRECTORIES
        if (!directory && type !in setOf("movie", "episode")) return null
        val mediaSource = item.array("MediaSources").firstOrNull() as? Map<*, *>
        val ticks = item.long("RunTimeTicks") ?: 0L
        return NetworkEntry(
            id = id,
            name = name,
            fullPath = id,
            isDirectory = directory,
            sizeBytes = mediaSource?.long("Size") ?: 0L,
            durationMs = ticks / 10_000L,
            mimeType = item.string("Container")?.let { "video/$it" },
        )
    }

    companion object {
        private val JELLYFIN_DIRECTORIES = setOf(
            "collectionfolder", "userview", "folder", "series", "season", "boxset", "playlist",
        )
    }
}

class PlexProtocolClient {
    suspend fun listDirectory(profile: NetworkHostProfile, path: String = ""): Result<List<NetworkEntry>> = browse {
        require(profile.protocol == NetworkProtocol.PLEX)
        require(profile.password.isNotBlank()) { "Enter the Plex X-Plex-Token." }
        val headers = plexHeaders(profile)
        val requestPath = path.ifBlank { "/library/sections" }
        val container = objectValue(httpRequest(
            profile.httpUri(requestPath), headers = headers + ("Accept" to "application/json"),
        ))
            .objectValue("MediaContainer") ?: throw IOException("Plex returned an invalid library response.")
        if (path.isBlank()) {
            container.array("Directory").mapNotNull { row -> plexSection(row) }
        } else {
            val directories = container.array("Directory").mapNotNull { row -> plexDirectory(row) }
            val videos = container.array("Metadata").mapNotNull { row -> plexMetadata(row) }
            (directories + videos).distinctBy { it.fullPath }
        }
    }

    private fun plexSection(value: Any?): NetworkEntry? {
        val section = value as? Map<*, *> ?: return null
        val key = section.string("key") ?: return null
        val name = section.string("title")?.takeIf { it.isNotBlank() } ?: return null
        val path = when {
            key.startsWith("/library/") && key.endsWith("/all") -> key
            key.startsWith("/library/") -> "$key/all"
            else -> "/library/sections/${urlPart(key)}/all"
        }
        return NetworkEntry("section:$key", name, path, true)
    }

    private fun plexDirectory(value: Any?): NetworkEntry? {
        val row = value as? Map<*, *> ?: return null
        val key = row.string("key") ?: return null
        val name = row.string("title")?.takeIf { it.isNotBlank() } ?: return null
        val type = row.string("type")?.lowercase().orEmpty()
        val path = if (type in setOf("show", "season", "artist", "album")) {
            key.takeIf { it.startsWith("/library/") }
                ?: "/library/metadata/${urlPart(row.string("ratingKey") ?: key)}/children"
        } else key
        return NetworkEntry(row.string("ratingKey") ?: key, name, path, true)
    }

    private fun plexMetadata(value: Any?): NetworkEntry? {
        val row = value as? Map<*, *> ?: return null
        val type = row.string("type")?.lowercase() ?: return null
        val key = row.string("ratingKey") ?: row.string("key") ?: return null
        val name = row.string("title")?.takeIf { it.isNotBlank() } ?: return null
        if (type in setOf("show", "season", "artist", "album", "collection")) {
            val path = row.string("childrenKey")
                ?: row.string("key")?.takeIf { it.startsWith("/library/") }
                ?: "/library/metadata/${urlPart(key)}/children"
            return NetworkEntry(key, name, path, true)
        }
        if (type !in setOf("movie", "episode")) return null
        val media = row.array("Media").firstOrNull() as? Map<*, *>
        val part = media?.array("Part")?.firstOrNull() as? Map<*, *>
        val streamPath = part?.string("key") ?: row.string("key") ?: return null
        return NetworkEntry(
            id = key,
            name = name,
            fullPath = streamPath,
            isDirectory = false,
            sizeBytes = part?.long("size") ?: 0L,
            durationMs = row.long("duration") ?: 0L,
            mimeType = media?.string("container")?.let { "video/$it" },
        )
    }
}

internal fun jellyfinHeaders(profile: NetworkHostProfile): Map<String, String> =
    if (profile.password.isBlank()) emptyMap() else mapOf("X-Emby-Token" to profile.password)

internal fun plexHeaders(profile: NetworkHostProfile): Map<String, String> =
    if (profile.password.isBlank()) emptyMap() else mapOf(
        "X-Plex-Token" to profile.password,
        "X-Plex-Client-Identifier" to "com.rcplayer.app",
        "X-Plex-Product" to "RC Player",
        "X-Plex-Platform" to "Android",
    )

internal fun providerHeaders(profile: NetworkHostProfile): Map<String, String> = when (profile.protocol) {
    NetworkProtocol.JELLYFIN -> jellyfinHeaders(profile)
    NetworkProtocol.PLEX -> plexHeaders(profile)
    else -> emptyMap()
}

private fun objectValue(json: String): Map<*, *> = JsonReader(json).value() as? Map<*, *>
    ?: throw IOException("Server returned an invalid JSON response.")

private fun Map<*, *>.objectValue(key: String) = this[key] as? Map<*, *>
private fun Map<*, *>.array(key: String) = this[key] as? List<*> ?: emptyList<Any?>()
private fun Map<*, *>.string(key: String) = this[key]?.toString()?.takeUnless { it == "null" }
private fun Map<*, *>.long(key: String) = this[key]?.toString()?.toLongOrNull()

private fun jsonString(value: String) = "\"" + value.replace("\\", "\\\\")
    .replace("\"", "\\\"").replace("\n", "\\n").replace("\r", "\\r") + "\""

private fun urlPart(value: String) = URLEncoder.encode(value, "UTF-8").replace("+", "%20")

private fun withQuery(uri: URI, parameters: List<Pair<String, String>>): URI {
    val query = parameters.joinToString("&") { (key, value) -> "${urlPart(key)}=${urlPart(value)}" }
    return URI(uri.scheme, uri.authority, uri.path, query, null)
}
