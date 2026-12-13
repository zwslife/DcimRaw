package com.dcimgallery.raw.data.db

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Index
import androidx.room.Insert
import androidx.room.PrimaryKey
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Entity(tableName = "albums", indices = [Index(value = ["source", "nameKey"], unique = true)])
data class SavedAlbum(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val source: String,
    val title: String,
    val nameKey: String = title.lowercase(),
)

// The photo index is rebuilt during scans and temporarily loses trashed items.
@Entity(tableName = "album_photos", primaryKeys = ["albumId", "position"])
data class AlbumPhoto(val albumId: Long, val position: Int, val uri: String)

data class AlbumRow(val id: Long, val title: String, val uri: String)

@Dao
interface AlbumDao {
    @Query("""SELECT albums.id, albums.title, album_photos.uri
        FROM albums JOIN album_photos ON albums.id = album_photos.albumId
        WHERE albums.source = :source ORDER BY albums.id DESC, album_photos.position""")
    fun observe(source: String): Flow<List<AlbumRow>>

    @Insert
    suspend fun insert(album: SavedAlbum): Long

    @Insert
    suspend fun insertPhotos(photos: List<AlbumPhoto>)

    @Query("UPDATE album_photos SET uri = :restored WHERE uri = :original")
    suspend fun transfer(original: String, restored: String)
}
