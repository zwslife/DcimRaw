package com.dcimgallery.raw.core.frame

import android.content.res.AssetManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import java.util.concurrent.ConcurrentHashMap

/**
 * Lazy thread-safe cache for bundled single-photo paper textures and botanical corner stickers.
 * Keeps total memory footprint tiny (~4 compact assets, < 2 MB decoded).
 */
class PhotoFrameAssets(private val assets: AssetManager) {
    private val cache = ConcurrentHashMap<String, Bitmap>()

    val washiGold: Bitmap? get() = load("photo_frames/tex-washi-gold.jpg")
    val vintageCotton: Bitmap? get() = load("photo_frames/tex-vintage-cotton.jpg")
    val vintageStickerTopLeft: Bitmap? get() = load("photo_frames/sticker-vintage-tl.png")
    val vintageStickerBottomRight: Bitmap? get() = load("photo_frames/sticker-vintage-br.png")

    private fun load(path: String): Bitmap? {
        cache[path]?.takeIf { !it.isRecycled }?.let { return it }
        val decoded = runCatching {
            assets.open(path).use { input ->
                BitmapFactory.decodeStream(input, null, BitmapFactory.Options().apply {
                    inPreferredConfig = Bitmap.Config.ARGB_8888
                })
            }
        }.getOrNull() ?: return null
        val existing = cache.putIfAbsent(path, decoded)
        return if (existing != null && !existing.isRecycled) {
            decoded.recycle()
            existing
        } else {
            decoded
        }
    }
}
