package com.dcimgallery.raw.core.exif

import android.content.Context
import android.net.Uri
import com.dcimgallery.raw.core.coil.hasRawName
import com.dcimgallery.raw.core.raw.PhotoFileType
import com.dcimgallery.raw.core.raw.PhotoFormatProbe
import com.dcimgallery.raw.data.db.PhotoEntity

internal suspend fun readPhotoExif(context: Context, photo: PhotoEntity, originalMedia: Boolean): ExifInfo? {
    val type = if (photo.hasRawName()) PhotoFormatProbe.read(context, photo.uri, photo.sizeBytes, photo.lastModified)
        else PhotoFormatProbe.cached(photo.uri, photo.sizeBytes, photo.lastModified)
    return ExifReader.read(context, Uri.parse(photo.uri), type == PhotoFileType.CR3,
        originalMedia = photo.source == "local" && originalMedia)
}
