package com.dcimgallery.raw.data.scan

import android.content.Context
import androidx.room.withTransaction
import com.dcimgallery.raw.core.exif.PhotoPlaceIndex
import com.dcimgallery.raw.core.exif.readPhotoExif
import com.dcimgallery.raw.data.db.AppDatabase
import com.dcimgallery.raw.data.db.PhotoCityEntity
import com.dcimgallery.raw.data.db.PhotoEntity
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

internal data class PhotoCitySource(val source: String, val uriPrefix: String = "")

/** Reads only the photos that lack an index entry for their current file version. */
internal class PhotoCityIndex(private val context: Context, private val database: AppDatabase) {
    suspend fun scan(source: PhotoCitySource, onReading: () -> Unit) = withContext(Dispatchers.IO) {
        val dao = database.photoCityDao()
        var afterUri = ""
        while (true) {
            val batch = dao.pending(source.source, source.uriPrefix, afterUri)
            if (batch.isEmpty()) return@withContext
            onReading()
            val checked = batch.mapNotNull { photo ->
                currentCoroutineContext().ensureActive()
                readCity(photo)
            }
            if (checked.isNotEmpty()) database.withTransaction {
                for (entry in checked) dao.save(entry.uri, entry.sizeBytes, entry.lastModified, entry.city)
            }
            afterUri = batch.last().uri
        }
    }

    private suspend fun readCity(photo: PhotoEntity): PhotoCityEntity? {
        val exif = try {
            readPhotoExif(context, photo, originalMedia = true)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            null
        } ?: return null // A file that cannot be read yet can be retried on the next sync.
        val name = exif.coordinates?.takeUnless { it.latitude == 0.0 && it.longitude == 0.0 }
            ?.let { PhotoPlaceIndex.city(context, it) }
        return PhotoCityEntity(photo.uri, photo.sizeBytes, photo.lastModified, name)
    }
}
