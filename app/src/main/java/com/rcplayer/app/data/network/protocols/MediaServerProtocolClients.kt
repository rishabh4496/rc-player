package com.rcplayer.app.data.network.protocols

import java.util.concurrent.ConcurrentHashMap
import com.rcplayer.app.core.model.NetworkAuthMode
import com.rcplayer.app.core.model.NetworkEntry
import com.rcplayer.app.core.model.NetworkHostProfile
import com.rcplayer.app.core.model.NetworkProtocol
import java.io.IOException
import java.net.URI
import java.net.URLEncoder

class JellyfinProtocolClient {
    private val userIds = ConcurrentHashMap<Triple<String, URI, String>, String>()

    suspend fun prepareProfile(profile: NetworkHostProfile): Result<NetworkHostProfile> = networkCall {
        require(profile.protocol == NetworkProtocol.JELLYFIN)
        profile.requireSecureOrOptedIn()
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
                    "Authorization" to jellyfinAuthorization(profile.id),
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
        profile.requireSecureOrOptedIn()
        val headers = jellyfinHeaders(profile)
        // Asked once per server and token: it costs one or two round trips before every folder.
        val account = Triple(profile.id, profile.httpUri(""), profile.password)
        val userId = userIds[account] ?: jellyfinUserId(profile, headers).also { userIds[account] = it }
        val uri = if (path.isBlank()) {
            withQuery(profile.httpUri("/UserViews"), listOf("userId" to userId))
        } else {
            withQuery(profile.httpUri("/Items"), listOf(
                "userId" to userId,
                "ParentId" to path,
                "Fields" to "Path,MediaSources,RunTimeTicks",
            ))
        }
        val items = try {
            objectValue(httpRequest(uri, headers = headers)).array("Items")
        } catch (e: HttpFailure) {
            // The user may be gone or the token revoked; ask again next time.
            userIds.remove(account)
            throw e
        }
        items.mapNotNull { item -> (item as? Map<*, *>)?.let(::jellyfinEntry) }
    }

    // Jellyfin reports every name ffmpeg has for a container, such as "mov,mp4,m4a".
    private fun jellyfinMimeType(container: String?): String? {
        val names = container?.split(',') ?: return null
        return "video/" + (names.firstOrNull { it == "mp4" } ?: names.first())
    }

    private fun jellyfinUserId(profile: NetworkHostProfile, headers: Map<String, String>): String {
        try {
            return objectValue(httpRequest(profile.httpUri("/Users/Me"), headers = headers)).string("Id")
                ?: throw IOException("Jellyfin did not return the signed-in user.")
        } catch (e: HttpFailure) {
            if (e.status != 400) throw e
        }
        // An API key belongs to no user. Browse as an administrator, who can see every library.
        val users = (JsonReader(httpRequest(profile.httpUri("/Users"), headers = headers)).value() as? List<*>)
            .orEmpty().filterIsInstance<Map<*, *>>()
        val user = users.firstOrNull { it.objectValue("Policy")?.get("IsAdministrator")?.toString() == "true" }
            ?: users.firstOrNull()
        return user?.string("Id") ?: throw IOException("This Jellyfin server has no users to browse as.")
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
            mimeType = jellyfinMimeType(item.string("Container")),
            dateModifiedEpochMs = item.string("DateModified").toEpochMillisOrZero(),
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
        profile.requireSecureOrOptedIn()
        require(profile.password.isNotBlank()) { "Enter the Plex X-Plex-Token." }
        val headers = plexHeaders(profile)
        val requestPath = path.ifBlank { "/library/sections" }
        val container = objectValue(httpRequest(
            profile.httpUri(requestPath.substringBefore('?'), requestPath.substringAfter('?', "")), headers = headers + ("Accept" to "application/json"),
        ))
            .objectValue("MediaContainer") ?: throw IOException("Plex returned an invalid library response.")
        if (path.isBlank()) {
            container.array("Directory").mapNotNull { row -> plexSection(row) }
        } else {
            val directories = container.array("Directory").mapNotNull { row -> plexDirectory(row, requestPath) }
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

    private fun plexDirectory(value: Any?, parent: String): NetworkEntry? {
        val row = value as? Map<*, *> ?: return null
        val key = row.string("key") ?: return null
        val name = row.string("title")?.takeIf { it.isNotBlank() } ?: return null
        val type = row.string("type")?.lowercase().orEmpty()
        val path = if (type in setOf("show", "season", "artist", "album")) {
            key.takeIf { it.startsWith("/library/") }
                ?: "/library/metadata/${urlPart(row.string("ratingKey") ?: key)}/children"
        } else if (key.startsWith("/")) {
            key
        } else {
            parent.substringBefore('?').trimEnd('/') + "/" + key
        }
        return NetworkEntry(
            row.string("ratingKey") ?: key, name, path, true,
            dateModifiedEpochMs = (row.long("updatedAt") ?: 0L) * 1_000L,
        )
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
            return NetworkEntry(
                id = key,
                name = name,
                fullPath = path,
                isDirectory = true,
                dateModifiedEpochMs = (row.long("updatedAt") ?: 0L) * 1_000L,
            )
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
            dateModifiedEpochMs = (row.long("updatedAt") ?: 0L) * 1_000L,
        )
    }
}

// Jellyfin 12 ignores the older X-Emby-Token header. This form also works on 10.x.
internal fun jellyfinHeaders(profile: NetworkHostProfile): Map<String, String> =
    if (profile.password.isBlank()) {
        emptyMap()
    } else {
        mapOf("Authorization" to jellyfinAuthorization(profile.id, profile.password.trim()))
    }

// The server drops a device's older sign-in, so each install needs its own device id.
private fun jellyfinAuthorization(profileId: String, token: String? = null): String =
    "MediaBrowser Client=\"RC Player\", Device=\"Android\", DeviceId=\"rc-player-$profileId\", Version=\"1.0\"" +
        token?.let { ", Token=\"$it\"" }.orEmpty()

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

private fun String?.toEpochMillisOrZero(): Long =
    this?.let { runCatching { java.time.Instant.parse(it).toEpochMilli() }.getOrDefault(0L) } ?: 0L

private fun jsonString(value: String) = "\"" + value.replace("\\", "\\\\")
    .replace("\"", "\\\"").replace("\n", "\\n").replace("\r", "\\r") + "\""

private fun urlPart(value: String) = URLEncoder.encode(value, "UTF-8").replace("+", "%20")

internal fun withQuery(uri: URI, parameters: List<Pair<String, String>>): URI {
    val query = parameters.joinToString("&") { (key, value) -> "${urlPart(key)}=${urlPart(value)}" }
    // The multi-argument URI constructor would encode the percent signs a second time.
    return URI("${uri.scheme}://${uri.rawAuthority}${uri.rawPath}?$query")
}
