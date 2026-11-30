package com.dcimgallery.raw.core.exif

import android.content.Context
import java.io.DataInputStream
import java.util.zip.GZIPInputStream
import kotlin.math.roundToInt

/** Finds a district using bundled boundaries before falling back to nearby city names. */
internal object PhotoDistrictIndex {
    private const val Scale = 10_000

    private data class District(val label: String, val polygons: List<Polygon>)
    private data class Polygon(
        val left: Int, val bottom: Int, val right: Int, val top: Int, val rings: List<IntArray>,
    ) {
        fun contains(x: Int, y: Int): Boolean {
            if (x !in left..right || y !in bottom..top) return false
            return rings.first().containsPoint(x, y) && rings.asSequence().drop(1).none { it.containsPoint(x, y) }
        }
    }

    @Volatile private var districts: List<District>? = null

    fun label(context: Context, coordinates: PhotoCoordinates): String? {
        if (coordinates.latitude !in 17.0..54.0 || coordinates.longitude !in 73.0..136.0) return null
        val x = (coordinates.longitude * Scale).roundToInt()
        val y = (coordinates.latitude * Scale).roundToInt()
        val index = districts ?: synchronized(this) {
            districts ?: load(context).also { districts = it }
        }
        return index.firstOrNull { district -> district.polygons.any { it.contains(x, y) } }?.label
    }

    private fun load(context: Context): List<District> = runCatching {
        context.assets.open("location/china-districts.bin").use { raw ->
            DataInputStream(GZIPInputStream(raw).buffered()).use { data ->
                List(data.readInt()) {
                    val bytes = ByteArray(data.readUnsignedShort())
                    data.readFully(bytes)
                    District(bytes.toString(Charsets.UTF_8), List(data.readUnsignedShort()) {
                        val left = data.readInt()
                        val bottom = data.readInt()
                        val right = data.readInt()
                        val top = data.readInt()
                        val rings = List(data.readUnsignedShort()) { IntArray(data.readInt() * 2) { data.readInt() } }
                        Polygon(left, bottom, right, top, rings)
                    })
                }
            }
        }
    }.getOrDefault(emptyList())

    private fun IntArray.containsPoint(x: Int, y: Int): Boolean {
        var previousX = this[size - 2]
        var previousY = this[size - 1]
        var inside = false
        for (i in indices step 2) {
            val nextX = this[i]
            val nextY = this[i + 1]
            if ((previousY > y) != (nextY > y)) {
                val edgeX = previousX + (nextX - previousX).toDouble() * (y - previousY) / (nextY - previousY)
                if (x < edgeX) inside = !inside
            }
            previousX = nextX
            previousY = nextY
        }
        return inside
    }
}
