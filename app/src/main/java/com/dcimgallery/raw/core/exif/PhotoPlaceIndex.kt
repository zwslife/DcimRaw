package com.dcimgallery.raw.core.exif

import android.content.Context
import java.util.zip.GZIPInputStream
import kotlin.math.cos
import kotlin.math.sin

/** Resolves GPS written into the photo without sending coordinates to another service. */
internal object PhotoPlaceIndex {
    private data class Point(val x: Double, val y: Double, val z: Double) {
        fun dot(other: Point): Double = x * other.x + y * other.y + z * other.z
    }
    private data class Place(val point: Point, val name: String)

    private val nearbyThreshold = cos(35.0 / 6371.0)
    @Volatile private var places: List<Place>? = null

    fun city(context: Context, coordinates: PhotoCoordinates): String? =
        label(context, coordinates, includeDistrict = false)?.let {
            PhotoDistrictIndex.cityName(context, coordinates, it)
        }

    fun label(context: Context, coordinates: PhotoCoordinates, includeDistrict: Boolean = true): String? {
        PhotoDistrictIndex.label(context, coordinates)?.let { return if (includeDistrict) it else it.substringBefore('-') }
        val target = point(coordinates.latitude, coordinates.longitude)
        val index = places ?: synchronized(this) {
            places ?: load(context).also { places = it }
        }
        return index.maxByOrNull { it.point.dot(target) }
            ?.takeIf { it.point.dot(target) >= nearbyThreshold }?.name
    }

    private fun load(context: Context): List<Place> = runCatching {
        context.assets.open("location/cities.tsv.bin").use { raw ->
            GZIPInputStream(raw).bufferedReader(Charsets.UTF_8).useLines { lines ->
                lines.map { line ->
                    val (lat, lon, name) = line.split('\t', limit = 3)
                    Place(point(lat.toDouble(), lon.toDouble()), name)
                }.toList()
            }
        }
    }.getOrDefault(emptyList())

    private fun point(latitude: Double, longitude: Double): Point {
        val lat = Math.toRadians(latitude)
        val lon = Math.toRadians(longitude)
        return Point(cos(lat) * cos(lon), cos(lat) * sin(lon), sin(lat))
    }
}
