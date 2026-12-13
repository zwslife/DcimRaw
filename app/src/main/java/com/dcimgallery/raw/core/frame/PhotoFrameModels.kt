package com.dcimgallery.raw.core.frame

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
