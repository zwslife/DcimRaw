package com.dcimgallery.raw.core.coil

import android.graphics.Bitmap
import androidx.compose.ui.unit.IntRect
import java.util.WeakHashMap
import kotlin.math.abs

/** Grid previews may omit letterboxing. The shared bitmap keeps its original proportions. */
internal object GalleryThumbnailBounds {
    private val bounds = WeakHashMap<Bitmap, IntRect>()

    fun remember(bitmap: Bitmap) {
        if (bitmap.config == Bitmap.Config.HARDWARE || bitmap.width < 24 || bitmap.height < 24) return
        val horizontal = pairedBands(bitmap.height, bitmap.width) { line, sample -> bitmap.getPixel(sample, line) }
        val top = horizontal?.first ?: 0
        val bottom = bitmap.height - (horizontal?.second ?: 0)
        val vertical = pairedBands(bitmap.width, bottom - top) { line, sample -> bitmap.getPixel(line, top + sample) }
        if (horizontal == null && vertical == null) return
        val crop = IntRect(vertical?.first ?: 0, top, bitmap.width - (vertical?.second ?: 0), bottom)
        synchronized(bounds) { bounds[bitmap] = crop }
    }

    fun get(bitmap: Bitmap): IntRect? = synchronized(bounds) { bounds[bitmap] }

    private inline fun pairedBands(
        lines: Int,
        across: Int,
        pixel: (line: Int, sample: Int) -> Int,
    ): Pair<Int, Int>? {
        if (!isBlankLine(0, across, pixel) || !isBlankLine(lines - 1, across, pixel)) return null
        val limit = lines / 3
        var start = 1
        while (start < limit && isBlankLine(start, across, pixel)) start++
        var end = 1
        while (end < limit && isBlankLine(lines - 1 - end, across, pixel)) end++
        if (start < 2 || end < 2 || start == limit || end == limit) return null
        // Only treat a matched pair as letterbox padding, with some tolerance for rounding.
        if (abs(start - end) > maxOf(3, minOf(start, end) / 3)) return null
        return start to end
    }

    private inline fun isBlankLine(line: Int, across: Int, pixel: (Int, Int) -> Int): Boolean {
        for (sample in 1..12) {
            val argb = pixel(line, sample * (across - 1) / 13)
            val opaque = argb ushr 24 >= 12
            val notBlack = (argb shr 16 and 255) > 22 || (argb shr 8 and 255) > 22 || (argb and 255) > 22
            if (opaque && notBlack) return false
        }
        return true
    }
}
