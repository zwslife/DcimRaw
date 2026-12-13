package com.dcimgallery.raw.data.db

import android.content.Context
import androidx.room.Dao
import androidx.room.ColumnInfo
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Index
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

/** 本机相册或授权目录内的一项媒体。 */
@Entity(tableName = "photos", indices = [Index(value = ["takenAt", "displayName", "uri"])])
data class PhotoEntity(
    /** 本机为 MediaStore content uri，外接为 SAF document uri */
    @PrimaryKey val uri: String,
    val displayName: String,
    val sizeBytes: Long,
    val lastModified: Long,
    /** 排序时间，没有拍摄时间时使用入库时间或文件修改时间。 */
    val takenAt: Long,
    /** 所在目录名 */
    val folder: String,
    /** 来源："local"（本机存储）| "external"（外接存储） */
    val source: String,
    @ColumnInfo(defaultValue = "NULL") val videoMimeType: String? = null,
    @ColumnInfo(defaultValue = "NULL") val videoDurationMs: Long? = null,
    @ColumnInfo(defaultValue = "NULL") val captureTimeMillis: Long? = null,
    @ColumnInfo(defaultValue = "NULL") val folderPath: String? = null,
    @ColumnInfo(defaultValue = "NULL") val parentDocumentUri: String? = null,
)

internal val PhotoEntity.isVideo: Boolean get() = videoMimeType != null

@Entity(tableName = "favorite_photos")
data class FavoritePhoto(@PrimaryKey val uri: String)

@Entity(tableName = "trashed_photo_ids")
data class TrashedPhotoId(@PrimaryKey val uri: String)

@Dao
interface TrashedPhotoDao {
    @Query("SELECT uri FROM trashed_photo_ids")
    suspend fun getUris(): List<String>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun add(items: List<TrashedPhotoId>)

    @Query("DELETE FROM trashed_photo_ids WHERE uri IN (:uris)")
    suspend fun removeAll(uris: List<String>)
}

@Dao
interface FavoritePhotoDao {
    @Query("SELECT uri FROM favorite_photos")
    fun observeUris(): Flow<List<String>>

    @Query("DELETE FROM favorite_photos WHERE uri = :uri")
    suspend fun remove(uri: String): Int

    @Query("DELETE FROM favorite_photos WHERE uri IN (:uris)")
    suspend fun removeAll(uris: List<String>)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun add(photo: FavoritePhoto)
}

@Dao
interface PhotoDao {

    @Query("SELECT * FROM photos ORDER BY takenAt DESC, displayName DESC, uri DESC")
    fun observeAll(): Flow<List<PhotoEntity>>

    @Query("SELECT * FROM photos")
    suspend fun getAll(): List<PhotoEntity>

    @Query("SELECT * FROM photos WHERE source = :source")
    suspend fun getBySource(source: String): List<PhotoEntity>

    @Upsert
    suspend fun upsertAll(items: List<PhotoEntity>)

    @Query("DELETE FROM photos WHERE uri = :uri")
    suspend fun deleteByUri(uri: String)

    @Query("DELETE FROM photos WHERE uri IN (:uris)")
    suspend fun deleteByUris(uris: List<String>)

    @Query("DELETE FROM photos")
    suspend fun clear()

    @Query("SELECT COUNT(*) FROM photos")
    suspend fun count(): Int
}

@Database(entities = [PhotoEntity::class, PhotoFormatEntity::class, FavoritePhoto::class, TrashedPhotoId::class,
    SavedAlbum::class, AlbumPhoto::class, PhotoCityEntity::class],
    version = 9, exportSchema = false)
abstract class AppDatabase : RoomDatabase() {

    abstract fun photoDao(): PhotoDao
    abstract fun albumDao(): AlbumDao
    abstract fun photoFormatDao(): PhotoFormatDao
    abstract fun photoCityDao(): PhotoCityDao
    abstract fun favoritePhotoDao(): FavoritePhotoDao
    abstract fun trashedPhotoDao(): TrashedPhotoDao

    companion object {
        @Volatile
        private var instance: AppDatabase? = null

        private val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("CREATE INDEX IF NOT EXISTS index_photos_takenAt_displayName_uri ON photos(takenAt, displayName, uri)")
                db.execSQL("CREATE TABLE IF NOT EXISTS photo_formats (uri TEXT NOT NULL PRIMARY KEY, sizeBytes INTEGER NOT NULL, lastModified INTEGER NOT NULL, format TEXT NOT NULL)")
            }
        }

        private val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE photos ADD COLUMN videoMimeType TEXT DEFAULT NULL")
                db.execSQL("ALTER TABLE photos ADD COLUMN videoDurationMs INTEGER DEFAULT NULL")
            }
        }

        private val MIGRATION_4_5 = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE photos ADD COLUMN captureTimeMillis INTEGER DEFAULT NULL")
            }
        }

        private val MIGRATION_5_6 = object : Migration(5, 6) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE photos ADD COLUMN folderPath TEXT DEFAULT NULL")
                db.execSQL("CREATE TABLE IF NOT EXISTS favorite_photos (uri TEXT NOT NULL PRIMARY KEY)")
            }
        }

        private val MIGRATION_6_7 = object : Migration(6, 7) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("CREATE TABLE IF NOT EXISTS trashed_photo_ids (uri TEXT NOT NULL PRIMARY KEY)")
                db.execSQL("ALTER TABLE photos ADD COLUMN parentDocumentUri TEXT DEFAULT NULL")
            }
        }

        private val MIGRATION_7_8 = object : Migration(7, 8) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("CREATE TABLE albums (id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, source TEXT NOT NULL, title TEXT NOT NULL, nameKey TEXT NOT NULL)")
                db.execSQL("CREATE UNIQUE INDEX index_albums_source_nameKey ON albums(source, nameKey)")
                db.execSQL("CREATE TABLE album_photos (albumId INTEGER NOT NULL, position INTEGER NOT NULL, uri TEXT NOT NULL, PRIMARY KEY(albumId, position))")
            }
        }

        private val MIGRATION_8_9 = object : Migration(8, 9) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("CREATE TABLE photo_cities (uri TEXT NOT NULL PRIMARY KEY, sizeBytes INTEGER NOT NULL, lastModified INTEGER NOT NULL, city TEXT, FOREIGN KEY(uri) REFERENCES photos(uri) ON UPDATE NO ACTION ON DELETE CASCADE)")
                db.execSQL("CREATE INDEX index_photo_cities_city ON photo_cities(city)")
            }
        }

        fun build(context: Context): AppDatabase =
            instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(
                    context.applicationContext,
                    AppDatabase::class.java,
                    "dcimraw.db",
                ).addMigrations(MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5, MIGRATION_5_6, MIGRATION_6_7,
                    MIGRATION_7_8, MIGRATION_8_9)
                    .fallbackToDestructiveMigration().build().also { instance = it }
            }
    }
}
