package com.rcplayer.app.platform

import com.rcplayer.app.core.model.MediaSourceType
import java.net.URI

private val webSchemes = setOf("http", "https")

/**
 * What kind of video another app handed over, or null when it must not be opened. A file path
 * inside this app's own storage is refused so that no other app can point the player at it.
 */
fun externalVideoSource(scheme: String?, canonicalPath: String?, privateRoots: List<String>): MediaSourceType? =
    when (scheme?.lowercase()) {
        "content" -> MediaSourceType.LOCAL
        in webSchemes -> MediaSourceType.NETWORK
        "file" -> MediaSourceType.LOCAL.takeIf {
            canonicalPath != null && privateRoots.none { root ->
                val prefix = root.trimEnd('/')
                canonicalPath == prefix || canonicalPath.startsWith("$prefix/")
            }
        }
        else -> null
    }

/** A pasted http or https video link, tidied up, or null when it is not one. */
fun parseVideoLink(text: String): String? {
    val link = encodeLink(text) ?: return null
    val uri = runCatching { URI(link) }.getOrNull() ?: return null
    return link.takeIf { uri.scheme?.lowercase() in webSchemes && !uri.host.isNullOrBlank() }
}
