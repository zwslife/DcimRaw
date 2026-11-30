package com.dcimgallery.raw.core.media

import java.util.Locale

private val videoTypes = mapOf(
    "mp4" to "video/mp4", "m4v" to "video/mp4", "mov" to "video/quicktime",
    "3gp" to "video/3gpp", "3g2" to "video/3gpp2", "webm" to "video/webm",
    "mkv" to "video/x-matroska", "avi" to "video/x-msvideo", "mpeg" to "video/mpeg",
    "mpg" to "video/mpeg", "ts" to "video/mp2t", "mts" to "video/mp2t", "m2ts" to "video/mp2t",
)

internal fun videoMimeType(name: String, providerMime: String?): String? =
    providerMime?.lowercase(Locale.ROOT)?.takeIf { it.startsWith("video/") }
        ?: videoTypes[name.substringAfterLast('.', "").lowercase(Locale.ROOT)]

internal fun videoTime(milliseconds: Long): String {
    val seconds = (milliseconds / 1000).coerceAtLeast(0)
    val minutes = seconds / 60
    val clock = "${(minutes % 60).toString().padStart(2, '0')}:${(seconds % 60).toString().padStart(2, '0')}"
    return if (minutes >= 60) "${minutes / 60}:$clock" else clock
}
