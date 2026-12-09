package com.dcimgallery.raw

import android.app.Application
import coil.ImageLoader
import coil.ImageLoaderFactory
import coil.disk.DiskCache
import coil.memory.MemoryCache
import com.dcimgallery.raw.core.coil.Cr3Fetcher
import com.dcimgallery.raw.core.coil.Cr3ImageKeyer
import com.dcimgallery.raw.core.coil.GalleryThumbnailFetcher
import com.dcimgallery.raw.core.coil.PreviewCache
import com.dcimgallery.raw.core.collage.FramePackRepository
import com.dcimgallery.raw.core.frame.PhotoFrameAssets
import com.dcimgallery.raw.core.raw.DecodedCache
import com.dcimgallery.raw.core.tone.CubeLuts
import com.dcimgallery.raw.core.tone.PhotoEditStore
import com.dcimgallery.raw.data.db.AppDatabase

class GalleryApp : Application(), ImageLoaderFactory {

    lateinit var db: AppDatabase
        private set

    lateinit var imageLoader: ImageLoader
        private set

    internal val photoEdits by lazy { PhotoEditStore(this) }
    internal val cubeLuts by lazy { CubeLuts(assets) }
    internal val photoFrameAssets by lazy { PhotoFrameAssets(assets) }
    internal val collageFrames by lazy { FramePackRepository(this) }

    internal val galleryThumbnails by lazy {
        DiskCache.Builder()
            .directory(cacheDir.resolve("gallery_thumbnails"))
            .maxSizeBytes(128L * 1024 * 1024)
            .build()
    }

    override fun onCreate() {
        super.onCreate()
        CrashRecord.install(this)
        db = AppDatabase.build(this)
        PreviewCache.init(this)
        DecodedCache.init(this)
        imageLoader = ImageLoader.Builder(this)
            .components {
                add(Cr3Fetcher.Factory(this@GalleryApp))
                add(Cr3ImageKeyer())
                add(GalleryThumbnailFetcher.Factory(this@GalleryApp) { galleryThumbnails })
            }
            .memoryCache {
                MemoryCache.Builder(this@GalleryApp)
                    .maxSizePercent(0.25)
                    .build()
            }
            .crossfade(true)
            .build()
    }

    override fun newImageLoader(): ImageLoader = imageLoader
}
