package com.dcimgallery.raw.data.scan

import com.dcimgallery.raw.data.db.PhotoEntity
import com.dcimgallery.raw.data.db.PhotoCityCover
import org.junit.Assert.assertEquals
import org.junit.Test

class GalleryLocationAlbumsTest {
    private fun photo(name: String, folder: String = "Camera") =
        PhotoEntity(name, "$name.jpg", 10, 1, 1, folder, "local", folderPath = folder)

    @Test fun displaysIndexCountAndPreservesCoverOrderAcrossFolders() {
        val shenzhen = List(4) { photo("shenzhen-$it", if (it % 2 == 0) "Camera" else "Trip") }
        val chengdu = photo("chengdu")
        val albums = cityAlbumCards(
            shenzhen.map { PhotoCityCover(it, "深圳市", 5) } + PhotoCityCover(chengdu, "成都市", 1)
        )

        assertEquals(listOf(AlbumFilter.City("深圳市"), AlbumFilter.City("成都市")), albums.map { it.filter })
        assertEquals(5, albums.first().count)
        assertEquals(shenzhen, albums.first().covers)
    }
}
