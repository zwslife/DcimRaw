package com.dcimgallery.raw.data.repo

import android.net.Uri
import androidx.room.invalidationTrackerFlow
import androidx.room.withTransaction
import com.dcimgallery.raw.GalleryApp
import com.dcimgallery.raw.core.media.PrivatePhotoTrash
import com.dcimgallery.raw.data.db.FavoritePhoto
import com.dcimgallery.raw.data.db.SavedAlbum
import com.dcimgallery.raw.data.db.AlbumPhoto
import com.dcimgallery.raw.data.db.PhotoEntity
import com.dcimgallery.raw.data.db.TrashedPhotoId
import com.dcimgallery.raw.data.scan.LocalMediaScanner
import com.dcimgallery.raw.data.scan.MediaScanner
import com.dcimgallery.raw.data.scan.PhotoCityIndex
import com.dcimgallery.raw.data.scan.PhotoCitySource
import com.dcimgallery.raw.data.scan.TrashedPhoto
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** 照片索引仓库：合并本机相册（MediaStore）与授权目录（SAF）两个来源。 */
class PhotoRepository(private val app: GalleryApp) {

    private val dao get() = app.db.photoDao()
    private val externalScanner = MediaScanner(app)
    private val localScanner = LocalMediaScanner(app)
    private val indexing = Mutex()
    private val cityIndex = PhotoCityIndex(app, app.db)

    val photos: Flow<List<PhotoEntity>> = dao.observeAll()
    val favorites = app.db.favoritePhotoDao().observeUris()
    fun savedAlbums(source: String) = app.db.albumDao().observe(source)
    internal fun observePhotoChanges() = app.db.invalidationTrackerFlow("photos")
    internal fun cityCovers(source: PhotoCitySource) = app.db.photoCityDao().observeCovers(source.source, source.uriPrefix)
    internal fun photoCities(source: PhotoCitySource) = app.db.photoCityDao().observeCities(source.source, source.uriPrefix)
    internal fun cityPhotos(source: PhotoCitySource, city: String) =
        app.db.photoCityDao().observeCity(source.source, source.uriPrefix, city)
    internal suspend fun indexCities(source: PhotoCitySource, onReading: () -> Unit) = cityIndex.scan(source, onReading)

    suspend fun createAlbum(source: String, name: String, uris: List<String>) = app.db.withTransaction {
        require(name.isNotBlank() && uris.isNotEmpty())
        val albums = app.db.albumDao()
        val id = albums.insert(SavedAlbum(source = source, title = name))
        albums.insertPhotos(uris.mapIndexed { index, uri -> AlbumPhoto(id, index, uri) })
        id
    }

    suspend fun addFavorites(uris: List<String>) = app.db.withTransaction {
        val favorites = app.db.favoritePhotoDao()
        uris.forEach { favorites.add(FavoritePhoto(it)) }
    }

    suspend fun updateFavorite(uri: String, addOnly: Boolean) = app.db.withTransaction {
        val favorites = app.db.favoritePhotoDao()
        if (addOnly || favorites.remove(uri) == 0) favorites.add(FavoritePhoto(uri))
    }

    internal suspend fun recentlyDeleted(): List<TrashedPhoto> = withContext(Dispatchers.IO) {
        (localScanner.scanTrashed(app.db.trashedPhotoDao().getUris()) + PrivatePhotoTrash(app).entries())
            .sortedByDescending { it.expiresAt }
    }

    internal suspend fun clearSystemTrashTracking(items: List<TrashedPhoto>, purged: Boolean) {
        val uris = items.filter { it.privateId == null }.map { it.originalUri }
        if (uris.isEmpty()) return
        app.db.withTransaction {
            uris.chunked(400).forEach { batch ->
                app.db.trashedPhotoDao().removeAll(batch)
                if (purged) app.db.favoritePhotoDao().removeAll(batch)
            }
        }
    }

    suspend fun transferPhotoReferences(original: String, restored: String) = app.db.withTransaction {
        if (original == restored) return@withTransaction
        app.db.albumDao().transfer(original, restored)
        if (app.db.favoritePhotoDao().remove(original) > 0) {
            app.db.favoritePhotoDao().add(FavoritePhoto(restored))
        }
    }

    suspend fun syncDirectory(treeUri: Uri, onProgress: (Int) -> Unit = {}): Int =
        syncSource("external", onProgress) { publish ->
            externalScanner.scan(treeUri) { batch ->
                publish(batch.map { PhotoEntity(it.uri.toString(), it.name, it.size,
                    it.lastModified, it.lastModified, it.folder.substringAfterLast('/'), "external",
                    videoMimeType = it.videoMimeType, folderPath = it.folder, parentDocumentUri = it.parentDocumentUri) })
            }
        }

    suspend fun syncLocal(onProgress: (Int) -> Unit = {}): Int =
        syncSource("local", onProgress) { publish -> localScanner.scan(publish) }

    private suspend fun syncSource(
        source: String,
        onProgress: (found: Int) -> Unit = {},
        scan: suspend (suspend (List<PhotoEntity>) -> Unit) -> Unit,
    ): Int = withContext(Dispatchers.IO) {
        indexing.withLock {
            updateIndex(dao.getBySource(source), PhotoEntity::uri, dao::upsertAll, prune = { missing ->
                app.db.withTransaction {
                    missing.chunked(400).forEach { dao.deleteByUris(it) }
                    app.db.photoFormatDao().deleteOrphans()
                }
            }, onProgress = onProgress, scan = scan)
        }
    }

    suspend fun remove(uris: Set<String>, systemTrash: Set<String>) = indexing.withLock {
        app.db.withTransaction {
            if (systemTrash.isNotEmpty()) app.db.trashedPhotoDao().add(systemTrash.map(::TrashedPhotoId))
            uris.toList().chunked(400).forEach { dao.deleteByUris(it) }
            app.db.photoFormatDao().deleteOrphans()
        }
    }
}
