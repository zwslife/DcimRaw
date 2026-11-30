package com.dcimgallery.raw.data.scan

import com.dcimgallery.raw.data.db.PhotoEntity
import com.dcimgallery.raw.data.db.isVideo
import java.util.Locale

internal enum class AlbumKind(val title: String) {
    ALL("全部"), FAVORITES("收藏"), PHOTOS("照片"), VIDEOS("视频"), SCREENSHOTS("截图"),
}

internal sealed interface AlbumFilter {
    val title: String

    data class Common(val kind: AlbumKind) : AlbumFilter {
        override val title get() = kind.title
    }

    data class Folder(val path: String, override val title: String) : AlbumFilter
}

internal data class AlbumCard(val filter: AlbumFilter, val cover: PhotoEntity?, val count: Int)
internal data class GalleryAlbums(val common: List<AlbumCard>, val folders: List<AlbumCard>)

private val screenshotFolders = setOf("screenshot", "screenshots", "screen captures", "截图", "截屏")
private val screenshotNames = listOf("screenshot_", "screenshot-", "screenshot ", "截屏", "截图")

private fun PhotoEntity.isScreenshot(): Boolean {
    if (isVideo) return false
    val path = (folderPath ?: folder).lowercase(Locale.ROOT)
    val name = displayName.lowercase(Locale.ROOT)
    return path.split('/').any { it in screenshotFolders } || screenshotNames.any(name::startsWith)
}

internal fun AlbumFilter.includes(photo: PhotoEntity, favorites: Set<String>): Boolean = when (this) {
    is AlbumFilter.Common -> when (kind) {
        AlbumKind.ALL -> true
        AlbumKind.FAVORITES -> photo.uri in favorites
        AlbumKind.PHOTOS -> !photo.isVideo
        AlbumKind.VIDEOS -> photo.isVideo
        AlbumKind.SCREENSHOTS -> photo.isScreenshot()
    }
    is AlbumFilter.Folder -> (photo.folderPath ?: photo.folder) == path
}

internal fun galleryAlbums(photos: List<PhotoEntity>, favorites: Set<String>): GalleryAlbums {
    class Contents(val cover: PhotoEntity) { var count = 0 }
    val common = AlbumKind.entries.map { AlbumFilter.Common(it) }
    val counts = IntArray(common.size)
    val covers = arrayOfNulls<PhotoEntity>(common.size)
    val folders = mutableMapOf<String, Contents>()
    for (photo in photos) {
        common.forEachIndexed { index, album ->
            if (album.includes(photo, favorites)) {
                if (counts[index]++ == 0) covers[index] = photo
            }
        }
        // Rows from an older schema get their full paths when the next scan completes.
        val path = photo.folderPath ?: continue
        folders.getOrPut(path) { Contents(photo) }.count++
    }
    return GalleryAlbums(
        common.mapIndexed { index, filter -> AlbumCard(filter, covers[index], counts[index]) },
        folders.entries.sortedBy { it.key.lowercase(Locale.ROOT) }.map { (path, contents) ->
            val title = directoryAlbumTitle(contents.cover.folder)
            AlbumCard(AlbumFilter.Folder(path, title), contents.cover, contents.count)
        },
    )
}
