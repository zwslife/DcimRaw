package com.dcimgallery.raw.data.scan

import com.dcimgallery.raw.data.db.PhotoEntity
import com.dcimgallery.raw.data.db.PhotoCityCover
import com.dcimgallery.raw.data.db.isVideo
import com.dcimgallery.raw.data.db.AlbumRow
import java.time.LocalDate
import java.util.Locale

internal enum class AlbumKind(val title: String) {
    ALL("全部"), FAVORITES("收藏"), PHOTOS("照片"), VIDEOS("视频"), SCREENSHOTS("截图"),
}

internal sealed interface AlbumFilter {
    val title: String

    data class Common(val kind: AlbumKind) : AlbumFilter {
        override val title get() = kind.title
    }

    data class Saved(val id: Long, override val title: String, val uris: List<String>) : AlbumFilter

    data class Folder(val path: String, override val title: String) : AlbumFilter

    data class City(override val title: String) : AlbumFilter

    data class TimelineDay(
        val date: LocalDate,
        val cityFilter: String?,
        override val title: String,
        val subtitle: String? = null,
    ) : AlbumFilter
}

internal data class AlbumCard(val filter: AlbumFilter, val covers: List<PhotoEntity>, val count: Int)
internal data class GalleryAlbums(
    val common: List<AlbumCard>,
    val folders: List<AlbumCard>,
    val locations: List<AlbumCard> = emptyList(),
    val loadingLocations: Boolean = false,
)

private val screenshotFolders = setOf("screenshot", "screenshots", "screen captures", "截图", "截屏")
private val screenshotNames = listOf("screenshot_", "screenshot-", "screenshot ", "截屏", "截图")

private fun PhotoEntity.isScreenshot(): Boolean {
    if (isVideo) return false
    val path = (folderPath ?: folder).lowercase(Locale.ROOT)
    val name = displayName.lowercase(Locale.ROOT)
    return path.split('/').any { it in screenshotFolders } || screenshotNames.any(name::startsWith)
}

private fun AlbumFilter.includes(photo: PhotoEntity, favorites: Set<String>): Boolean = when (this) {
    is AlbumFilter.Common -> when (kind) {
        AlbumKind.ALL -> true
        AlbumKind.FAVORITES -> photo.uri in favorites
        AlbumKind.PHOTOS -> !photo.isVideo
        AlbumKind.VIDEOS -> photo.isVideo
        AlbumKind.SCREENSHOTS -> photo.isScreenshot()
    }
    is AlbumFilter.Saved -> photo.uri in uris
    is AlbumFilter.Folder -> (photo.folderPath ?: photo.folder) == path
    is AlbumFilter.City -> error("City albums are queried from the photo index")
    is AlbumFilter.TimelineDay -> error("Timeline days are filtered with photo city metadata")
}

internal fun AlbumFilter.contents(photos: List<PhotoEntity>, favorites: Set<String>): List<PhotoEntity> {
    if (this !is AlbumFilter.Saved) return photos.filter { includes(it, favorites) }
    val byUri = photos.associateBy { it.uri }
    return uris.mapNotNull(byUri::get)
}

internal fun galleryAlbums(
    photos: List<PhotoEntity>,
    favorites: Set<String>,
    saved: List<AlbumRow> = emptyList(),
): GalleryAlbums {
    class Contents(val filter: AlbumFilter) {
        val covers = ArrayList<PhotoEntity>(4)
        var count = 0
        fun add(photo: PhotoEntity) {
            if (count++ < 4) covers.add(photo)
        }
        fun card() = AlbumCard(filter, covers, count)
    }
    val common = AlbumKind.entries.map { Contents(AlbumFilter.Common(it)) }
    val folders = mutableMapOf<String, Contents>()
    val byUri = if (saved.isEmpty()) null else HashMap<String, PhotoEntity>()
    for (photo in photos) {
        byUri?.put(photo.uri, photo)
        common.forEach { if (it.filter.includes(photo, favorites)) it.add(photo) }
        val path = photo.folderPath ?: continue
        folders.getOrPut(path) { Contents(AlbumFilter.Folder(path, directoryAlbumTitle(photo.folder))) }.add(photo)
    }
    val personal = saved.groupBy { it.id }.map { (id, rows) ->
        val uris = rows.map { it.uri }.distinct()
        val contents = Contents(AlbumFilter.Saved(id, rows.first().title, uris))
        for (uri in uris) byUri?.get(uri)?.let(contents::add)
        contents.card()
    }
    return GalleryAlbums(
        personal + common.map { it.card() },
        folders.entries.sortedBy { it.key.lowercase(Locale.ROOT) }.map { it.value.card() },
    )
}

internal fun cityAlbumCards(rows: List<PhotoCityCover>): List<AlbumCard> =
    rows.groupBy { it.city }.map { (city, covers) ->
        AlbumCard(AlbumFilter.City(city), covers.map { it.photo }, covers.first().photoCount)
    }
