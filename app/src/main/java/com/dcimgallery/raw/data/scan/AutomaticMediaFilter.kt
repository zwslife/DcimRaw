package com.dcimgallery.raw.data.scan

import java.util.Locale

private val generatedFolders = setOf(
    "cache", "caches", "code_cache", "thumbnail", "thumbnails", "temp", "tmp",
)

/** MediaStore already classifies the file type. Filter index entries without opening the media. */
internal fun includeAutomaticMedia(name: String, directory: String, sizeBytes: Long?): Boolean {
    if (name.isBlank() || name.startsWith('.') || sizeBytes == 0L) return false

    var insideAndroid = false
    for (segment in directory.split('/')) {
        if (segment.isEmpty()) continue
        if (segment.startsWith('.')) return false
        val folder = segment.lowercase(Locale.ROOT)
        if (folder in generatedFolders || insideAndroid && (folder == "data" || folder == "obb")) return false
        insideAndroid = folder == "android"
    }
    return true
}
