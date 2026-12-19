package com.dcimgallery.raw.data.db

import androidx.room.Dao
import androidx.room.Embedded
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

/** A null city records a checked file without a recognized city. */
@Entity(
    tableName = "photo_cities",
    foreignKeys = [ForeignKey(
        entity = PhotoEntity::class, parentColumns = ["uri"], childColumns = ["uri"],
        onDelete = ForeignKey.CASCADE,
    )],
    indices = [Index("city")],
)
data class PhotoCityEntity(
    @PrimaryKey val uri: String,
    val sizeBytes: Long,
    val lastModified: Long,
    val city: String?,
)

data class PhotoCityCover(@Embedded val photo: PhotoEntity, val city: String, val photoCount: Int)

data class PhotoCityMapping(val uri: String, val city: String)

@Dao
interface PhotoCityDao {
    @Query("""
        SELECT p.* FROM photos p
        LEFT JOIN photo_cities c USING (uri, sizeBytes, lastModified)
        WHERE p.source = :source AND p.videoMimeType IS NULL
          AND substr(p.uri, 1, length(:uriPrefix)) = :uriPrefix
          AND p.uri > :afterUri AND c.uri IS NULL
        ORDER BY p.uri LIMIT 32
    """)
    suspend fun pending(source: String, uriPrefix: String, afterUri: String): List<PhotoEntity>

    // A file may be replaced or deleted while EXIF is being read.
    @Query("""
        INSERT OR REPLACE INTO photo_cities (uri, sizeBytes, lastModified, city)
        SELECT uri, sizeBytes, lastModified, :city FROM photos
        WHERE uri = :uri AND sizeBytes = :sizeBytes AND lastModified = :lastModified AND videoMimeType IS NULL
    """)
    suspend fun save(uri: String, sizeBytes: Long, lastModified: Long, city: String?)

    @Query("""
        SELECT p.* FROM photos p JOIN photo_cities c USING (uri, sizeBytes, lastModified)
        WHERE p.source = :source AND p.videoMimeType IS NULL AND c.city = :city
          AND substr(p.uri, 1, length(:uriPrefix)) = :uriPrefix
        ORDER BY p.takenAt DESC, p.displayName DESC, p.uri DESC
    """)
    fun observeCity(source: String, uriPrefix: String, city: String): Flow<List<PhotoEntity>>

    @Query("""
        SELECT cover.*, counts.city, counts.photoCount
        FROM (
            SELECT c.city, COUNT(*) AS photoCount
            FROM photo_cities c JOIN photos p USING (uri, sizeBytes, lastModified)
            WHERE p.source = :source AND p.videoMimeType IS NULL AND c.city IS NOT NULL
              AND substr(p.uri, 1, length(:uriPrefix)) = :uriPrefix
            GROUP BY c.city
        ) counts
        JOIN photos cover ON cover.uri IN (
            SELECT p.uri
            FROM photo_cities c JOIN photos p USING (uri, sizeBytes, lastModified)
            WHERE p.source = :source AND p.videoMimeType IS NULL AND c.city = counts.city
              AND substr(p.uri, 1, length(:uriPrefix)) = :uriPrefix
            ORDER BY p.takenAt DESC, p.displayName DESC, p.uri DESC LIMIT 4
        )
        ORDER BY counts.photoCount DESC, counts.city, cover.takenAt DESC, cover.displayName DESC, cover.uri DESC
    """)
    fun observeCovers(source: String, uriPrefix: String): Flow<List<PhotoCityCover>>

    @Query("""
        SELECT c.uri, c.city
        FROM photo_cities c JOIN photos p USING (uri, sizeBytes, lastModified)
        WHERE p.source = :source AND p.videoMimeType IS NULL AND c.city IS NOT NULL
          AND substr(p.uri, 1, length(:uriPrefix)) = :uriPrefix
    """)
    fun observeCities(source: String, uriPrefix: String): Flow<List<PhotoCityMapping>>
}
