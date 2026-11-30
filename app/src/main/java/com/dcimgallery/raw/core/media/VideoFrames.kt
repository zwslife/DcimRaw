package com.dcimgallery.raw.core.media

import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.os.Build

internal fun MediaMetadataRetriever.readScaledVideoFrame(timeUs: Long, option: Int, edge: Int): Bitmap? {
    if (Build.VERSION.SDK_INT >= 27) return getScaledFrameAtTime(timeUs, option, edge, edge)
    val bitmap = getFrameAtTime(timeUs, option) ?: return null
    val scale = edge.toFloat() / maxOf(bitmap.width, bitmap.height)
    if (scale >= 1f) return bitmap
    val resized = Bitmap.createScaledBitmap(
        bitmap, (bitmap.width * scale).toInt().coerceAtLeast(1),
        (bitmap.height * scale).toInt().coerceAtLeast(1), true,
    )
    if (resized !== bitmap) bitmap.recycle()
    return resized
}
