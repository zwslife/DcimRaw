package com.dcimgallery.raw.core.frame

import android.content.Context
import android.net.Uri
import com.dcimgallery.raw.core.exif.ExifInfo
import com.dcimgallery.raw.core.exif.ExifReader
import com.dcimgallery.raw.core.raw.PhotoFileType
import com.dcimgallery.raw.core.raw.PhotoFormatProbe
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

enum class PhotoFrameCategory(val id: String, val label: String) {
    ALL("all", "全部"),
    EXIF("exif", "摄影水印"),
    GALLERY("gallery", "极简画廊"),
    FILM("film", "胶片拍立得"),
    PAPER("paper", "艺术纸艺");

    companion object {
        fun fromId(raw: String?): PhotoFrameCategory =
            entries.firstOrNull { it.id.equals(raw?.trim(), ignoreCase = true) } ?: ALL
    }
}

enum class PhotoFrameCaptionMode(val id: String) {
    FULL("full"),
    MINIMAL("minimal"),
    HIDDEN("hidden");

    companion object {
        fun fromId(raw: String?): PhotoFrameCaptionMode =
            entries.firstOrNull { it.id.equals(raw?.trim(), ignoreCase = true) } ?: FULL
    }
}

data class PhotoFrameSpec(
    val id: String,
    val name: String,
    val subtitle: String,
    val category: PhotoFrameCategory,
    val captionModes: List<PhotoFrameCaptionMode>,
    val showExifBadge: Boolean = false,
) {
    fun normalizeCaption(mode: PhotoFrameCaptionMode): PhotoFrameCaptionMode {
        if (captionModes.isEmpty()) return PhotoFrameCaptionMode.HIDDEN
        return if (mode in captionModes) mode else captionModes.first()
    }

    fun nextCaption(current: PhotoFrameCaptionMode): PhotoFrameCaptionMode {
        if (captionModes.isEmpty()) return PhotoFrameCaptionMode.HIDDEN
        val normalized = normalizeCaption(current)
        val idx = captionModes.indexOf(normalized)
        return captionModes[(idx + 1) % captionModes.size]
    }
}

const val DefaultPhotoFrameWidthScale = 1.0f
const val MinPhotoFrameWidthScale = 0.6f
const val MaxPhotoFrameWidthScale = 1.6f

data class PhotoFrameSelection(
    val id: String,
    val widthScale: Float = DefaultPhotoFrameWidthScale,
    val captionMode: PhotoFrameCaptionMode = PhotoFrameCaptionMode.FULL,
) {
    fun normalized(): PhotoFrameSelection {
        val spec = PhotoFrameCatalog[id]
        val clampedWidth = widthScale.coerceIn(MinPhotoFrameWidthScale, MaxPhotoFrameWidthScale)
        val normalizedCaption = spec?.normalizeCaption(captionMode) ?: captionMode
        return copy(widthScale = clampedWidth, captionMode = normalizedCaption)
    }
}

val PhotoFrameSelection?.hasEffect: Boolean
    get() = this != null && PhotoFrameCatalog[id] != null

object PhotoFrameCatalog {
    val frames: List<PhotoFrameSpec> = listOf(
        PhotoFrameSpec(
            id = "exif-gallery-white",
            name = "徕卡白签",
            subtitle = "纯白画廊 · 双栏 EXIF 参数",
            category = PhotoFrameCategory.EXIF,
            captionModes = listOf(PhotoFrameCaptionMode.FULL, PhotoFrameCaptionMode.MINIMAL, PhotoFrameCaptionMode.HIDDEN),
            showExifBadge = true,
        ),
        PhotoFrameSpec(
            id = "exif-darkroom-black",
            name = "哈苏暗房",
            subtitle = "暗房炭黑 · 暖金居中参数",
            category = PhotoFrameCategory.EXIF,
            captionModes = listOf(PhotoFrameCaptionMode.FULL, PhotoFrameCaptionMode.MINIMAL, PhotoFrameCaptionMode.HIDDEN),
            showExifBadge = true,
        ),
        PhotoFrameSpec(
            id = "exif-frosted-blur",
            name = "柔焦光晕",
            subtitle = "同色柔焦 · 悬空立体阴影",
            category = PhotoFrameCategory.EXIF,
            captionModes = listOf(PhotoFrameCaptionMode.FULL, PhotoFrameCaptionMode.MINIMAL, PhotoFrameCaptionMode.HIDDEN),
            showExifBadge = true,
        ),
        PhotoFrameSpec(
            id = "gallery-wide-mat",
            name = "美术馆宽白",
            subtitle = "无酸宽留白 · 压痕卡纸线",
            category = PhotoFrameCategory.GALLERY,
            captionModes = listOf(PhotoFrameCaptionMode.MINIMAL, PhotoFrameCaptionMode.HIDDEN),
        ),
        PhotoFrameSpec(
            id = "editorial-masthead",
            name = "独立画报",
            subtitle = "暖纸刊头 · 细线杂志排版",
            category = PhotoFrameCategory.GALLERY,
            captionModes = listOf(PhotoFrameCaptionMode.FULL, PhotoFrameCaptionMode.MINIMAL, PhotoFrameCaptionMode.HIDDEN),
        ),
        PhotoFrameSpec(
            id = "cinema-letterbox",
            name = "电影宽银幕",
            subtitle = "纯黑上下遮幅 · 影院字幕风",
            category = PhotoFrameCategory.GALLERY,
            captionModes = listOf(PhotoFrameCaptionMode.FULL, PhotoFrameCaptionMode.MINIMAL, PhotoFrameCaptionMode.HIDDEN),
        ),
        PhotoFrameSpec(
            id = "polaroid-classic",
            name = "经典拍立得",
            subtitle = "暖白微纤维纸 · 经典宽下巴",
            category = PhotoFrameCategory.FILM,
            captionModes = listOf(PhotoFrameCaptionMode.MINIMAL, PhotoFrameCaptionMode.HIDDEN),
        ),
        PhotoFrameSpec(
            id = "film-cinema-35mm",
            name = "35mm 胶片",
            subtitle = "自适应齿孔 · 琥珀边印",
            category = PhotoFrameCategory.FILM,
            captionModes = listOf(PhotoFrameCaptionMode.MINIMAL, PhotoFrameCaptionMode.HIDDEN),
        ),
        PhotoFrameSpec(
            id = "washi-gold-leaf",
            name = "金箔宣纸",
            subtitle = "手工桑皮宣纸 · 烫金双线朱印",
            category = PhotoFrameCategory.PAPER,
            captionModes = listOf(PhotoFrameCaptionMode.MINIMAL, PhotoFrameCaptionMode.HIDDEN),
        ),
        PhotoFrameSpec(
            id = "vintage-stamp-atelier",
            name = "复古手账",
            subtitle = "冷压棉纸 · 水彩植物与邮戳",
            category = PhotoFrameCategory.PAPER,
            captionModes = listOf(PhotoFrameCaptionMode.MINIMAL, PhotoFrameCaptionMode.HIDDEN),
        ),
    )

    private val byId = frames.associateBy { it.id }

    operator fun get(id: String?): PhotoFrameSpec? = id?.let(byId::get)

    fun byCategory(category: PhotoFrameCategory): List<PhotoFrameSpec> =
        if (category == PhotoFrameCategory.ALL) frames else frames.filter { it.category == category }
}

/**
 * Rendering-ready dynamic EXIF data extracted from the photo itself via [ExifReader].
 * Every field falls back cleanly when missing so photos without EXIF never show fake specs.
 */
data class PhotoFrameExif(
    val camera: String = "",
    val lens: String = "",
    val focal: String = "",
    val aperture: String = "",
    val shutter: String = "",
    val iso: String = "",
    val dateLine: String = "",
    val shortDate: String = "",
    val filmDate: String = "",
    val accentDotColor: Int = 0xFF1E2026.toInt(),
) {
    val hasCameraSpecs: Boolean
        get() = camera.isNotBlank() || focal.isNotBlank() || aperture.isNotBlank() || shutter.isNotBlank() || iso.isNotBlank()

    val exposureSummary: String
        get() = listOf(focal, aperture, shutter, iso).filter { it.isNotBlank() }.joinToString("  ")

    companion object {
        private val cnDateTimeRegex = Regex("""(\d{4})年(\d{1,2})月(\d{1,2})日(?:\s+(\d{2}:\d{2}))?""")
        private val englishMonths = arrayOf(
            "Jan", "Feb", "Mar", "Apr", "May", "Jun",
            "Jul", "Aug", "Sep", "Oct", "Nov", "Dec",
        )
        private val fallbackDateFormat = DateTimeFormatter.ofPattern("uuuu.MM.dd", Locale.US)

        fun from(exif: ExifInfo?, fallbackTakenAt: Long = 0L): PhotoFrameExif {
            val rawCamera = cleanCameraName(exif?.camera)
            val lens = exif?.lens?.trim().orEmpty()
            val focal = exif?.focal?.trim().orEmpty()
            val aperture = exif?.aperture?.trim().orEmpty()
            val shutter = exif?.exposure?.trim().orEmpty()
            val iso = exif?.iso?.trim().orEmpty()
            val (dateLine, shortDate, filmDate) = parseDisplayDate(exif?.dateTimeText, fallbackTakenAt)
            return PhotoFrameExif(
                camera = rawCamera,
                lens = lens,
                focal = focal,
                aperture = aperture,
                shutter = shutter,
                iso = iso,
                dateLine = dateLine,
                shortDate = shortDate,
                filmDate = filmDate,
                accentDotColor = detectBrandDotColor(rawCamera),
            )
        }

        suspend fun readForPhoto(
            context: Context,
            uriString: String,
            isCr3: Boolean? = null,
            takenAt: Long = 0L,
            sizeBytes: Long = 0L,
            lastModified: Long = 0L,
        ): PhotoFrameExif {
            val uri = Uri.parse(uriString)
            val cr3 = isCr3 ?: (PhotoFormatProbe.read(context, uriString, sizeBytes, lastModified) == PhotoFileType.CR3)
            val info = ExifReader.read(context, uri, isCr3 = cr3, originalMedia = false)
            val dateText = info?.dateTimeText ?: ExifReader.readMediaCaptureDate(context, uri)
            return from(info?.copy(dateTimeText = dateText) ?: ExifInfo(dateTimeText = dateText), takenAt)
        }

        internal fun cleanCameraName(raw: String?): String {
            val trimmed = raw?.trim().orEmpty()
            if (trimmed.isEmpty()) return ""
            // Avoid duplicated brand prefixes like "Canon Canon EOS R5"
            val parts = trimmed.split(Regex("\\s+")).filter { it.isNotBlank() }
            val deduped = if (parts.size >= 2 && parts[0].equals(parts[1], ignoreCase = true)) {
                parts.drop(1).joinToString(" ")
            } else {
                parts.joinToString(" ")
            }
            return deduped.uppercase(Locale.US)
        }

        internal fun detectBrandDotColor(cameraUpper: String): Int = when {
            cameraUpper.contains("LEICA") ||
                cameraUpper.contains("CANON") ||
                cameraUpper.contains("FUJI") ||
                cameraUpper.contains("RICOH") -> 0xFFD62828.toInt()
            cameraUpper.contains("SONY") ||
                cameraUpper.contains("HASSELBLAD") -> 0xFFE07A2F.toInt()
            cameraUpper.contains("NIKON") -> 0xFFE5B822.toInt()
            else -> 0xFF1E2026.toInt()
        }

        internal fun parseDisplayDate(dateTimeText: String?, fallbackTakenAt: Long): Triple<String, String, String> {
            val match = dateTimeText?.let { cnDateTimeRegex.find(it) }
            if (match != null) {
                val y = match.groupValues[1]
                val m = match.groupValues[2].toIntOrNull()?.coerceIn(1, 12) ?: 1
                val d = match.groupValues[3].toIntOrNull()?.coerceIn(1, 31) ?: 1
                val hm = match.groupValues[4]
                val mm = m.toString().padStart(2, '0')
                val dd = d.toString().padStart(2, '0')
                val dateLine = if (hm.isNotBlank()) "$y.$mm.$dd · $hm" else "$y.$mm.$dd"
                val shortDate = "${englishMonths[m - 1]} $dd, $y"
                val filmDate = "${y.takeLast(2)} $mm $dd"
                return Triple(dateLine, shortDate, filmDate)
            }
            if (fallbackTakenAt > 0L) {
                val dt = LocalDateTime.ofInstant(Instant.ofEpochMilli(fallbackTakenAt), ZoneId.systemDefault())
                val y = dt.year.toString()
                val mm = dt.monthValue.toString().padStart(2, '0')
                val dd = dt.dayOfMonth.toString().padStart(2, '0')
                val hm = "${dt.hour.toString().padStart(2, '0')}:${dt.minute.toString().padStart(2, '0')}"
                val dateLine = "$y.$mm.$dd · $hm"
                val shortDate = "${englishMonths[dt.monthValue - 1]} $dd, $y"
                val filmDate = "${y.takeLast(2)} $mm $dd"
                return Triple(dateLine, shortDate, filmDate)
            }
            val today = LocalDateTime.now()
            val y = today.year.toString()
            val mm = today.monthValue.toString().padStart(2, '0')
            val dd = today.dayOfMonth.toString().padStart(2, '0')
            return Triple(
                today.format(fallbackDateFormat),
                "${englishMonths[today.monthValue - 1]} $dd, $y",
                "${y.takeLast(2)} $mm $dd",
            )
        }
    }
}
