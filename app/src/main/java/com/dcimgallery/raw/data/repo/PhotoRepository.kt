package com.dcimgallery.raw.data.repo

import android.net.Uri
import androidx.room.withTransaction
import com.dcimgallery.raw.GalleryApp
import com.dcimgallery.raw.core.media.PrivatePhotoTrash
import com.dcimgallery.raw.data.db.FavoritePhoto
import com.dcimgallery.raw.data.db.PhotoEntity
import com.dcimgallery.raw.data.db.TrashedPhotoId
import com.dcimgallery.raw.data.scan.LocalMediaScanner
import com.dcimgallery.raw.data.scan.MediaScanner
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

    val photos: Flow<List<PhotoEntity>> = dao.observeAll()
    val favorites = app.db.favoritePhotoDao().observeUris()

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

    suspend fun transferFavorite(original: String, restored: String) = app.db.withTransaction {
        if (original != restored && app.db.favoritePhotoDao().remove(original) > 0) {
            app.db.favoritePhotoDao().add(FavoritePhoto(restored))
        }
    }

    /**
     * 分批增量更新；仅在两个来源均成功遍历后清理消失的记录。
     * @param treeUri 外接盘目录（null 表示未授权）
     * @param includeLocal 是否包含本机相册
     */
    suspend fun rescan(
        treeUri: Uri?,
        includeLocal: Boolean,
        onProgress: (found: Int) -> Unit = {},
    ): Int = withContext(Dispatchers.IO) {
        indexing.withLock {
        updateIndex(dao.getAll(), PhotoEntity::uri, dao::upsertAll, prune = { missing ->
            app.db.withTransaction {
                missing.chunked(400).forEach { dao.deleteByUris(it) }
                app.db.photoFormatDao().deleteOrphans()
            }
        }, onProgress = onProgress) { publish ->
            if (includeLocal) localScanner.scan(publish)
            if (treeUri != null) externalScanner.scan(treeUri) { batch ->
                publish(batch.map { PhotoEntity(it.uri.toString(), it.name, it.size,
                    it.lastModified, it.lastModified, it.folder.substringAfterLast('/'), "external",
                    videoMimeType = it.videoMimeType, folderPath = it.folder, parentDocumentUri = it.parentDocumentUri) })
            }
        }
        }
    }

    /** A MediaStore event must reconcile local rows even when an OTG volume is unavailable. */
    suspend fun syncLocal(): Int = withContext(Dispatchers.IO) {
        indexing.withLock {
            updateIndex(dao.getBySource("local"), PhotoEntity::uri, dao::upsertAll, prune = { missing ->
                app.db.withTransaction {
                    missing.chunked(400).forEach { dao.deleteByUris(it) }
                    app.db.photoFormatDao().deleteOrphans()
                }
            }, onProgress = {}) { publish -> localScanner.scan(publish) }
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
