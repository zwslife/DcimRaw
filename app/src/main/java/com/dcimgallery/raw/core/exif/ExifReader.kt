package com.dcimgallery.raw.core.exif

import android.content.Context
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import androidx.exifinterface.media.ExifInterface
import com.dcimgallery.raw.core.cr3.Cr3Parser
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.ResolverStyle
import java.util.Locale
import kotlin.math.roundToInt

/** 一张照片的常用拍摄参数，null 表示该字段缺失。 */
data class ExifInfo(
    val dateTimeText: String? = null,
    val camera: String? = null,
    val lens: String? = null,
    val exposure: String? = null,
    val aperture: String? = null,
    val iso: String? = null,
    val focal: String? = null,
    val flash: String? = null,
    val whiteBalance: String? = null,
    val imageWidth: Int = 0,
    val imageHeight: Int = 0,
    val coordinates: PhotoCoordinates? = null,
)

data class PhotoCoordinates(val latitude: Double, val longitude: Double) {
    companion object {
        fun of(latitude: Double, longitude: Double): PhotoCoordinates? =
            if (latitude in -90.0..90.0 && longitude in -180.0..180.0) PhotoCoordinates(latitude, longitude) else null
    }
}

/**
 * EXIF 读取器。
 * - CR3：解析 moov → uuid → CMT1/CMT2（小端 TIFF），权威来源
 *   （实测：内嵌预览不带 EXIF，XMP 盒可能为空）
 * - 普通照片（JPEG/HEIC）：直接用 androidx ExifInterface 读流
 */
object ExifReader {

    private const val TAG_IMAGE_WIDTH = 0x0100
    private const val TAG_IMAGE_LENGTH = 0x0101
    private const val TAG_MAKE = 0x010F
    private const val TAG_MODEL = 0x0110
    private const val TAG_EXPOSURE_TIME = 0x829A
    private const val TAG_FNUMBER = 0x829D
    private const val TAG_ISO = 0x8827
    private const val TAG_DATETIME_ORIGINAL = 0x9003
    private const val TAG_FOCAL_LENGTH = 0x920A
    private const val TAG_FLASH = 0x9209
    private const val TAG_WHITE_BALANCE = 0xA403
    private const val TAG_LENS_MODEL = 0xA434
    private const val TAG_FOCAL_35MM = 0xA405
    private val exifDate = DateTimeFormatter.ofPattern("uuuu:MM:dd HH:mm:ss", Locale.US)
        .withResolverStyle(ResolverStyle.STRICT)
    private val displayDate = DateTimeFormatter.ofPattern("uuuu年M月d日 HH:mm", Locale.CHINA)

    fun read(context: Context, uri: Uri, isCr3: Boolean, originalMedia: Boolean = false): ExifInfo? {
        fun readFile(file: Uri) = if (isCr3) readCr3(context, file) ?: readLocal(context, file) else readLocal(context, file)
        val original = if (Build.VERSION.SDK_INT >= 29 && originalMedia) {
            readFile(MediaStore.setRequireOriginal(uri))
        } else null
        return original ?: readFile(uri)
    }

    fun readMediaCaptureDate(context: Context, uri: Uri): String? = runCatching {
        context.contentResolver.query(uri, arrayOf(MediaStore.Images.Media.DATE_TAKEN), null, null, null)?.use { cursor ->
            if (!cursor.moveToFirst()) return@use null
            cursor.getLong(0).takeIf { it > 0 }?.let {
                Instant.ofEpochMilli(it).atZone(ZoneId.systemDefault()).format(displayDate)
            }
        }
    }.getOrNull()

    // ---- 外接 CR3：CMT 盒 TIFF ----

    private fun readCr3(context: Context, uri: Uri): ExifInfo? = runCatching {
        context.contentResolver.openFileDescriptor(uri, "r")?.use { pfd ->
            val parser = Cr3Parser.open(pfd)
            val cmt1 = parser.readCmtBox("CMT1")?.let(TiffReader::parse).orEmpty()
            val cmt2 = parser.readCmtBox("CMT2")?.let(TiffReader::parse).orEmpty()
            val gps = parser.readCmtBox("CMT4")?.let(TiffReader::parse).orEmpty()
            ExifInfo(
                dateTimeText = formatDate(cmt2[TAG_DATETIME_ORIGINAL] as? String),
                camera = listOfNotNull(cmt1[TAG_MAKE] as? String, cmt1[TAG_MODEL] as? String)
                    .joinToString(" ").trim().ifBlank { null },
                lens = cmt2[TAG_LENS_MODEL] as? String,
                exposure = (cmt2[TAG_EXPOSURE_TIME] as? Double)?.let(::formatShutter),
                aperture = (cmt2[TAG_FNUMBER] as? Double)
                    ?.let { "f/" + String.format(Locale.US, "%.1f", it) },
                iso = when (val v = cmt2[TAG_ISO]) {
                    is Long -> "ISO $v"
                    is LongArray -> v.firstOrNull()?.let { "ISO $it" }
                    else -> null
                },
                focal = formatFocal(
                    (cmt2[TAG_FOCAL_LENGTH] as? Double),
                    (cmt2[TAG_FOCAL_35MM] as? Long)?.toInt() ?: 0,
                ),
                flash = (cmt2[TAG_FLASH] as? Long)?.let { if (it and 1L == 1L) "闪光" else "未闪光" },
                whiteBalance = when ((cmt2[TAG_WHITE_BALANCE] as? Long)?.toInt()) {
                    0 -> "自动"
                    1 -> "手动"
                    else -> null
                },
                imageWidth = ((cmt1[TAG_IMAGE_WIDTH] as? Long) ?: 0L).toInt(),
                imageHeight = ((cmt1[TAG_IMAGE_LENGTH] as? Long) ?: 0L).toInt(),
                coordinates = cr3Coordinates(gps),
            )
        }
    }.getOrNull()

    // ---- 本机照片：系统 EXIF ----

    private fun readLocal(context: Context, uri: Uri): ExifInfo? = runCatching {
        context.contentResolver.openInputStream(uri)?.use { input ->
            val exif = ExifInterface(input)
            ExifInfo(
                dateTimeText = formatDate(exif.getAttribute(ExifInterface.TAG_DATETIME_ORIGINAL)),
                camera = listOfNotNull(
                    exif.getAttribute(ExifInterface.TAG_MAKE),
                    exif.getAttribute(ExifInterface.TAG_MODEL),
                ).joinToString(" ").trim().ifBlank { null },
                lens = exif.getAttribute(ExifInterface.TAG_LENS_MODEL),
                exposure = exif.getAttributeDouble(ExifInterface.TAG_EXPOSURE_TIME, Double.NaN)
                    .takeIf { !it.isNaN() }?.let(::formatShutter),
                aperture = exif.getAttributeDouble(ExifInterface.TAG_F_NUMBER, Double.NaN)
                    .takeIf { !it.isNaN() }
                    ?.let { "f/" + String.format(Locale.US, "%.1f", it) },
                iso = exif.getAttribute(ExifInterface.TAG_PHOTOGRAPHIC_SENSITIVITY)
                    ?.let { "ISO $it" },
                focal = formatFocal(
                    exif.getAttributeDouble(ExifInterface.TAG_FOCAL_LENGTH, Double.NaN)
                        .takeIf { !it.isNaN() },
                    exif.getAttributeInt(ExifInterface.TAG_FOCAL_LENGTH_IN_35MM_FILM, 0),
                ),
                flash = exif.getAttributeInt(ExifInterface.TAG_FLASH, -1)
                    .takeIf { it >= 0 }
                    ?.let { if (it and 1 == 1) "闪光" else "未闪光" },
                whiteBalance = when (exif.getAttributeInt(ExifInterface.TAG_WHITE_BALANCE, -1)) {
                    0 -> "自动"
                    1 -> "手动"
                    else -> null
                },
                imageWidth = exif.getAttributeInt(ExifInterface.TAG_IMAGE_WIDTH, 0),
                imageHeight = exif.getAttributeInt(ExifInterface.TAG_IMAGE_LENGTH, 0),
                coordinates = exif.latLong?.let { PhotoCoordinates.of(it[0], it[1]) },
            )
        }
    }.getOrNull()

    // ---- 格式化 ----

    private fun formatShutter(seconds: Double): String =
        if (seconds >= 1.0) {
            if (seconds % 1.0 == 0.0) "${seconds.toInt()}″"
            else String.format(Locale.US, "%.1f″", seconds)
        } else {
            "1/${(1.0 / seconds).roundToInt()}″"
        }

    private fun formatFocal(mm: Double?, eq35: Int): String? {
        mm ?: return null
        val base = "${mm.roundToInt()}mm"
        return if (eq35 > 0) "$base（等效 ${eq35}mm）" else base
    }

    private fun formatDate(raw: String?): String? {
        if (raw.isNullOrBlank()) return null
        return runCatching { LocalDateTime.parse(raw.trim(), exifDate).format(displayDate) }.getOrNull()
    }

    private fun cr3Coordinates(gps: Map<Int, Any>): PhotoCoordinates? {
        fun degrees(tag: Int, positive: String, negative: String): Double? {
            val components = gps[tag] as? DoubleArray ?: return null
            if (components.size != 3 || components.any { !it.isFinite() || it < 0 } ||
                components[1] >= 60 || components[2] >= 60) return null
            val value = components[0] + components[1] / 60 + components[2] / 3600
            return when ((gps[tag - 1] as? String)?.uppercase(Locale.US)) {
                positive -> value
                negative -> -value
                else -> null
            }
        }
        return PhotoCoordinates.of(degrees(2, "N", "S") ?: return null, degrees(4, "E", "W") ?: return null)
    }
}
