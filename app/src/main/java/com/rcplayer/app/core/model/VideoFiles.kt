package com.rcplayer.app.core.model

/** Extensions of the video files the player lists in folders and playlists. */
val VIDEO_EXTENSIONS: Set<String> = setOf(
    // MP4 and QuickTime
    "mp4", "m4v", "mov", "qt", "3gp", "3gpp", "3g2", "f4v",
    // Matroska
    "mkv", "mk3d", "webm",
    // Transport streams: broadcast, Blu-ray and camcorder recordings
    "ts", "m2ts", "mts", "m2t", "tp", "trp", "tod",
    // MPEG program streams and DVDs
    "mpg", "mpeg", "mpe", "m1v", "m2v", "vob", "evo",
    // Windows, Flash, RealMedia and Ogg
    "avi", "divx", "wmv", "asf", "dvr-ms", "flv", "rm", "rmvb", "ogv", "ogm",
    // Professional and raw streams
    "mxf", "dv", "nsv", "nuv", "ivf", "h264", "264", "h265", "265", "hevc", "vc1",
)

fun fileExtension(name: String): String = name.substringAfterLast('.', "").lowercase()

/** The media type to announce when a file is sent to another device. */
fun videoMimeType(name: String): String = when (fileExtension(name)) {
    "mkv", "mk3d" -> "video/x-matroska"
    "webm" -> "video/webm"
    "mov", "qt" -> "video/quicktime"
    "ts", "m2ts", "mts", "m2t", "tp", "trp", "tod" -> "video/mp2t"
    "mpg", "mpeg", "mpe", "m1v", "m2v", "vob", "evo" -> "video/mpeg"
    "avi", "divx" -> "video/x-msvideo"
    "wmv" -> "video/x-ms-wmv"
    "asf", "dvr-ms" -> "video/x-ms-asf"
    "flv" -> "video/x-flv"
    "ogv", "ogm" -> "video/ogg"
    "3gp", "3gpp" -> "video/3gpp"
    "3g2" -> "video/3gpp2"
    "m4v" -> "video/x-m4v"
    else -> "video/mp4"
}
