package com.dcimgallery.raw.data.scan

import android.content.ContentUris
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.MediaStore
import android.provider.MediaStore.MediaColumns
import com.dcimgallery.raw.core.media.localMediaAccess
import com.dcimgallery.raw.core.media.videoMimeType
import com.dcimgallery.raw.data.db.PhotoEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

internal data class TrashedPhoto(
    val photo: PhotoEntity,
    val expiresAt: Long,
    val privateId: String? = null,
    val originalUri: String = photo.uri,
)

/** Scans the authorized MediaStore collections across all mounted shared volumes. */
class LocalMediaScanner(private val context: Context) {

    suspend fun scan(onBatch: suspend (List<PhotoEntity>) -> Unit): Int = withContext(Dispatchers.IO) {
        val batches = ScanBatcher(onBatch)
        val access = localMediaAccess(context)
        var count = 0
        if (access.photos) count += scanCollection(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, false) { photo, _ -> batches.add(photo) }
        if (access.videos) count += scanCollection(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, true) { photo, _ -> batches.add(photo) }
        batches.flush()
        count
    }

    internal suspend fun scanTrashed(knownUris: List<String>): List<TrashedPhoto> = withContext(Dispatchers.IO) {
        if (Build.VERSION.SDK_INT < 30) return@withContext emptyList()
        val access = localMediaAccess(context)
        val result = mutableListOf<TrashedPhoto>()
        if (access.photos) scanCollection(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, false, trashed = true) { photo, expires ->
            result.add(TrashedPhoto(photo, expires))
        }
        if (access.videos) scanCollection(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, true, trashed = true) { photo, expires ->
            result.add(TrashedPhoto(photo, expires))
        }
        // Some providers omit trashed items from collection queries but still expose an authorized item by URI.
        val visible = result.mapTo(HashSet()) { it.photo.uri }
        for (raw in knownUris) {
            if (raw in visible) continue
            val uri = Uri.parse(raw)
            val video = uri.pathSegments.getOrNull(1) == "video"
            if (if (video) access.videos else access.photos) {
                try {
                    scanCollection(uri, video, trashed = true, singleItem = true) { photo, expires ->
                        result.add(TrashedPhoto(photo, expires))
                    }
                } catch (_: SecurityException) {
                    // A removable volume or user-selected permission may temporarily hide the item.
                } catch (_: IllegalArgumentException) {
                    // The media provider no longer recognizes this item URI.
                }
            }
        }
        result.sortedWith(compareByDescending<TrashedPhoto> { it.expiresAt }.thenByDescending { it.photo.takenAt })
    }

    private suspend fun scanCollection(collection: Uri, video: Boolean, trashed: Boolean = false, singleItem: Boolean = false,
        publish: suspend (PhotoEntity, Long) -> Unit): Int {
        val relativePath = Build.VERSION.SDK_INT >= 29
        val pathColumn = if (relativePath) MediaColumns.RELATIVE_PATH else MediaColumns.DATA
        var projection = arrayOf(MediaColumns._ID, MediaColumns.DISPLAY_NAME, MediaColumns.DATE_TAKEN,
            MediaColumns.DATE_ADDED, MediaColumns.DATE_MODIFIED, MediaColumns.SIZE, pathColumn)
        if (relativePath) projection += MediaColumns.VOLUME_NAME
        if (video) projection += arrayOf(MediaColumns.MIME_TYPE, MediaStore.Video.Media.DURATION)
        if (trashed) projection += arrayOf(MediaColumns.DATE_EXPIRES, MediaColumns.IS_TRASHED)
        val selection = when {
            Build.VERSION.SDK_INT >= 30 -> "${MediaColumns.IS_PENDING} = 0 AND ${MediaColumns.IS_TRASHED} = 0"
            relativePath -> "${MediaColumns.IS_PENDING} = 0"
            else -> null
        }
        val result = if (trashed && Build.VERSION.SDK_INT >= 30) {
            context.contentResolver.query(collection, projection, Bundle().apply {
                putInt(MediaStore.QUERY_ARG_MATCH_TRASHED, MediaStore.MATCH_ONLY)
            }, null)
        } else context.contentResolver.query(collection, projection, selection, null, "${MediaColumns.DATE_TAKEN} DESC")
        var count = 0
        if (result == null && singleItem) return 0
        (result ?: error("无法读取系统相册")).use { cursor ->
            val idCol = cursor.getColumnIndexOrThrow(MediaColumns._ID)
            val nameCol = cursor.getColumnIndexOrThrow(MediaColumns.DISPLAY_NAME)
            val takenCol = cursor.getColumnIndexOrThrow(MediaColumns.DATE_TAKEN)
            val addedCol = cursor.getColumnIndexOrThrow(MediaColumns.DATE_ADDED)
            val modifiedCol = cursor.getColumnIndexOrThrow(MediaColumns.DATE_MODIFIED)
            val sizeCol = cursor.getColumnIndexOrThrow(MediaColumns.SIZE)
            val dataCol = cursor.getColumnIndexOrThrow(pathColumn)
            val mimeCol = cursor.getColumnIndex(MediaColumns.MIME_TYPE)
            val durationCol = cursor.getColumnIndex(MediaStore.Video.Media.DURATION)
            val volumeCol = cursor.getColumnIndex(MediaColumns.VOLUME_NAME)
            val expiryCol = cursor.getColumnIndex(MediaColumns.DATE_EXPIRES)
            val trashedCol = cursor.getColumnIndex(MediaColumns.IS_TRASHED)
            while (cursor.moveToNext()) {
                currentCoroutineContext().ensureActive()
                if (trashed && (trashedCol < 0 || cursor.getInt(trashedCol) != 1)) continue
                val rawName = cursor.getString(nameCol).orEmpty()
                val name = if (trashed && rawName.startsWith(".trashed-")) rawName.substringAfter('-', "").substringAfter('-', rawName)
                    else rawName
                val path = cursor.getString(dataCol).orEmpty()
                val directory = if (relativePath) path.trimEnd('/') else path.substringBeforeLast('/', "")
                val size = if (cursor.isNull(sizeCol)) null else cursor.getLong(sizeCol)
                if (!trashed && !includeAutomaticMedia(name, directory, size)) continue
                val mime = if (video) videoMimeType(name, cursor.getString(mimeCol)) ?: "video/*" else null
                val duration = if (durationCol < 0) null else cursor.getLong(durationCol).takeIf { it > 0 }
                val captureTime = cursor.getLong(takenCol).takeIf { it > 0 }
                val volume = if (volumeCol >= 0) cursor.getString(volumeCol) else null
                val albumPath = if (volume != null && volume != "external_primary") "$volume/$directory".trimEnd('/') else directory
                publish(PhotoEntity(
                    uri = (if (singleItem) collection else ContentUris.withAppendedId(collection, cursor.getLong(idCol))).toString(),
                    displayName = name,
                    sizeBytes = size ?: 0L,
                    lastModified = cursor.getLong(modifiedCol) * 1000,
                    takenAt = captureTime ?: cursor.getLong(addedCol) * 1000,
                    folder = directory.substringAfterLast('/'),
                    source = "local",
                    videoMimeType = mime,
                    videoDurationMs = duration,
                    captureTimeMillis = captureTime,
                    folderPath = albumPath,
                ), if (expiryCol >= 0) cursor.getLong(expiryCol) * 1000L else 0L)
                count++
            }
        }
        return count
    }
}
