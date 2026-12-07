package com.dcimgallery.raw.core.tone

import android.content.res.AssetManager
import android.graphics.Bitmap
import android.util.Log
import android.util.LruCache
import com.dcimgallery.raw.core.raw.RawDecoder
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder

internal class CubeLuts(private val assets: AssetManager) {
    private class Cube(val size: Int, val domain: FloatArray, val rgb: FloatArray)

    private val tables = object : LruCache<String, Cube>(16 * 1024 * 1024) {
        override fun sizeOf(key: String, value: Cube): Int = (value.domain.size + value.rgb.size) * Float.SIZE_BYTES

        override fun create(key: String): Cube? = try {
            read(key)
        } catch (error: IOException) {
            Log.e("CubeLuts", "Could not read bundled filter $key", error)
            null
        } catch (error: IllegalArgumentException) {
            Log.e("CubeLuts", "Invalid bundled filter $key", error)
            null
        }
    }

    fun apply(bitmap: Bitmap, filter: FilterSelection?): Boolean {
        if (filter == null || !filter.hasEffect) return true
        val cube = tables.get(FilterCatalog.canonicalId(filter.id)) ?: return false
        return RawDecoder.applyCubeLut(bitmap, cube.size, cube.domain, cube.rgb,
            filter.strength.coerceAtMost(100) / 100f)
    }

    private fun read(id: String): Cube {
        // AAPT expands .gz input assets and drops the .gz suffix when packaging them.
        val bytes = assets.open("filters/tables/$id.lut").use { it.readBytes() }
        val data = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        require(data.remaining() >= HeaderBytes && data.int == Magic)
        val size = data.get().toInt()
        val componentBytes = data.get().toInt()
        require(size in 2..65 && (componentBytes == 1 || componentBytes == Float.SIZE_BYTES))
        val domain = FloatArray(6) { data.float }
        require((0..2).all { domain[it].isFinite() && domain[it + 3].isFinite() && domain[it + 3] > domain[it] })
        val count = size * size * size * 3
        require(data.remaining() == count * componentBytes)
        val rgb = FloatArray(count)
        if (componentBytes == 1) {
            val start = data.position()
            for (i in rgb.indices) rgb[i] = rgb8Values[bytes[start + i].toInt() and 255]
        } else {
            data.asFloatBuffer().get(rgb)
        }
        return Cube(size, domain, rgb)
    }

    private companion object {
        const val Magic = 0x31544c44 // DLT1 in little-endian order
        const val HeaderBytes = 4 + 2 + 6 * Float.SIZE_BYTES

        // The PixCake export writes RGB8 nodes rounded to four decimal places.
        val rgb8Values = FloatArray(256) { ((it * 10000 + 127) / 255) / 10000f }
    }
}
