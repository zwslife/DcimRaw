package com.dcimgallery.raw.core.collage

import org.json.JSONArray
import org.json.JSONObject

const val COLLAGE_FRAME_ENGINE_VERSION = 1

enum class FrameCategory(val id: String, val label: String) {
    ALL("all", "全部"),
    MINIMAL("minimal", "极简"),
    MAGAZINE("magazine", "杂志"),
    KIDS("kids", "少儿"),
    FESTIVAL("festival", "新年"),
    FILM("film", "胶片"),
    GALLERY("gallery", "画廊"),
    MOOD("mood", "氛围"),
    CUSTOM("custom", "扩展");

    companion object {
        fun fromId(raw: String?): FrameCategory =
            entries.firstOrNull { it.id.equals(raw?.trim(), ignoreCase = true) } ?: CUSTOM
    }
}

enum class FramePackSource {
    BUILTIN,
    EXTERNAL_LOCAL,
    REMOTE_CACHE,
}

enum class FrameFontStyle {
    SERIF,
    SANS,
    MONO,
    ROUNDED;

    companion object {
        fun fromId(raw: String?): FrameFontStyle = when (raw?.lowercase()) {
            "serif" -> SERIF
            "mono" -> MONO
            "rounded" -> ROUNDED
            else -> SANS
        }
    }
}

enum class FrameBackgroundType {
    SOLID,
    GRADIENT,
    TEXTURE;

    companion object {
        fun fromId(raw: String?): FrameBackgroundType = when (raw?.lowercase()) {
            "gradient" -> GRADIENT
            "texture" -> TEXTURE
            else -> SOLID
        }
    }
}

enum class FrameTextureMode {
    TILE,
    COVER;

    companion object {
        fun fromId(raw: String?): FrameTextureMode =
            if (raw.equals("cover", ignoreCase = true)) COVER else TILE
    }
}

enum class OrnamentAnchor {
    TOP_LEFT,
    TOP_RIGHT,
    BOTTOM_LEFT,
    BOTTOM_RIGHT,
    TOP_CENTER,
    BOTTOM_CENTER;

    companion object {
        fun fromId(raw: String?): OrnamentAnchor = when (raw?.lowercase()) {
            "top_left" -> TOP_LEFT
            "top_right" -> TOP_RIGHT
            "bottom_left" -> BOTTOM_LEFT
            "bottom_right" -> BOTTOM_RIGHT
            "top_center" -> TOP_CENTER
            else -> BOTTOM_CENTER
        }
    }
}

data class FrameDefaults(
    val outerPaddingRatio: Float = 0.036f,
    val cellGapRatio: Float = 0.016f,
    val cellCornerRadiusRatio: Float = 0f,
)

data class FrameBackgroundSpec(
    val type: FrameBackgroundType = FrameBackgroundType.SOLID,
    val colors: List<Int> = listOf(0xFFFFFFFF.toInt()),
    val angleDegrees: Float = 160f,
    val textureAsset: String? = null,
    val textureMode: FrameTextureMode = FrameTextureMode.TILE,
    val textureAlpha: Float = 1f,
    val auraBlobs: List<AuraBlobSpec> = emptyList(),
    val grainAlpha: Float = 0f,
)

data class AuraBlobSpec(
    val centerX: Float,
    val centerY: Float,
    val radiusRatio: Float,
    val color: Int,
)

data class FrameOuterBorderSpec(
    val thicknessRatio: Float,
    val colors: List<Int>,
    val angleDegrees: Float = 135f,
    val textureAsset: String? = null,
    val woodGrain: Boolean = false,
    val innerMatColor: Int? = null,
    val innerMatCornerRadiusRatio: Float = 0f,
    val innerBevelShadow: Boolean = false,
)

data class FrameCellStyleSpec(
    val borderWidthRatio: Float = 0f,
    val borderColor: Int = 0x00000000,
    val shadowRadiusRatio: Float = 0f,
    val shadowColor: Int = 0x33000000,
)

data class FrameHeaderBandSpec(
    val heightRatio: Float,
    val title: String,
    val subtitleLeft: String? = null,
    val subtitleRight: String? = null,
    val fontStyle: FrameFontStyle = FrameFontStyle.SERIF,
    val textColor: Int = 0xFF191A1D.toInt(),
    val subtitleColor: Int? = null,
    val dividerColor: Int? = null,
    val letterSpacingEm: Float = 0.14f,
    val boldTitle: Boolean = true,
)

data class FrameFooterBandSpec(
    val heightRatio: Float,
    val leftText: String,
    val rightText: String? = null,
    val fontStyle: FrameFontStyle = FrameFontStyle.SERIF,
    val textColor: Int = 0xFF4A4339.toInt(),
    val dividerColor: Int? = null,
    val letterSpacingEm: Float = 0.12f,
    val italic: Boolean = false,
)

sealed interface FrameOrnamentSpec {
    data class Sprockets(
        val color: Int,
        val holeCount: Int = 10,
    ) : FrameOrnamentSpec

    data class DoubleLine(
        val color: Int,
        val insetRatio: Float = 0.018f,
        val doubleGapRatio: Float = 0.008f,
        val strokeRatio: Float = 0.003f,
    ) : FrameOrnamentSpec

    data class CornerBrackets(
        val color: Int,
        val insetRatio: Float = 0.03f,
        val sizeRatio: Float = 0.05f,
        val strokeRatio: Float = 0.0035f,
        val cornerDot: Boolean = true,
    ) : FrameOrnamentSpec

    data class PolkaDots(
        val colors: List<Int>,
        val spacingRatio: Float = 0.095f,
        val dotRadiusRatio: Float = 0.008f,
    ) : FrameOrnamentSpec

    data class GridLines(
        val color: Int,
        val stepRatio: Float = 0.055f,
    ) : FrameOrnamentSpec

    data class BrushedMetalLines(
        val color: Int,
        val stepRatio: Float = 0.01f,
    ) : FrameOrnamentSpec

    data class DecorativeBadge(
        val anchor: OrnamentAnchor,
        val symbol: String,
        val color: Int,
        val fillColor: Int? = null,
        val sizeRatio: Float = 0.048f,
        val insetRatio: Float = 0.03f,
    ) : FrameOrnamentSpec

    data class WashiTape(
        val anchor: OrnamentAnchor,
        val color: Int,
        val angleDegrees: Float = -8f,
        val widthRatio: Float = 0.14f,
        val heightRatio: Float = 0.042f,
    ) : FrameOrnamentSpec

    data class Sticker(
        val anchor: OrnamentAnchor,
        val assetPath: String,
        val sizeRatio: Float = 0.12f,
        val insetRatio: Float = 0.025f,
    ) : FrameOrnamentSpec

    data class NineSliceBorder(
        val assetPath: String,
        val capInsetRatio: Float = 0.18f,
    ) : FrameOrnamentSpec
}

data class CollageFrameSpec(
    val id: String,
    val packId: String,
    val name: String,
    val subtitle: String = "",
    val category: FrameCategory,
    val thumbnailAsset: String? = null,
    val defaults: FrameDefaults = FrameDefaults(),
    val background: FrameBackgroundSpec = FrameBackgroundSpec(),
    val outerBorder: FrameOuterBorderSpec? = null,
    val cellStyle: FrameCellStyleSpec = FrameCellStyleSpec(),
    val headerBand: FrameHeaderBandSpec? = null,
    val footerBand: FrameFooterBandSpec? = null,
    val ornaments: List<FrameOrnamentSpec> = emptyList(),
) {
    val qualifiedId: String get() = "$packId:$id"
    val hasSideSprockets: Boolean get() = ornaments.any { it is FrameOrnamentSpec.Sprockets }

    /** Collects relative asset paths referenced by this frame for pack validation. */
    fun referencedAssets(): List<String> = buildList {
        thumbnailAsset?.let(::add)
        background.textureAsset?.let(::add)
        outerBorder?.textureAsset?.let(::add)
        ornaments.forEach { orn ->
            when (orn) {
                is FrameOrnamentSpec.Sticker -> add(orn.assetPath)
                is FrameOrnamentSpec.NineSliceBorder -> add(orn.assetPath)
                else -> Unit
            }
        }
    }
}

data class InstalledFramePack(
    val packId: String,
    val packName: String,
    val packVersion: Int,
    val schemaVersion: Int,
    val minEngineVersion: Int,
    val source: FramePackSource,
    val rootPath: String,
    val frames: List<CollageFrameSpec>,
)

object CollageFrameManifestParser {

    fun parse(
        jsonText: String,
        source: FramePackSource,
        rootPath: String,
    ): InstalledFramePack {
        val root = JSONObject(jsonText)
        val schemaVersion = root.optInt("schemaVersion", 1)
        val minEngineVersion = root.optInt("minEngineVersion", 1)
        require(minEngineVersion <= COLLAGE_FRAME_ENGINE_VERSION) {
            "此相框包需要更新应用版本（需要引擎 v$minEngineVersion，当前 v$COLLAGE_FRAME_ENGINE_VERSION）"
        }
        val packId = root.optString("packId").trim()
        require(packId.isNotEmpty() && packId.all { it.isLetterOrDigit() || it == '-' || it == '_' }) {
            "相框包缺少合法的 packId"
        }
        val packName = root.optString("packName").trim().ifEmpty { packId }
        val packVersion = root.optInt("packVersion", 1).coerceAtLeast(1)
        val framesJson = root.optJSONArray("frames") ?: throw IllegalArgumentException("相框包缺少 frames 列表")
        require(framesJson.length() > 0) { "相框包内未定义任何相框" }

        val frames = buildList(framesJson.length()) {
            for (i in 0 until framesJson.length()) {
                val obj = framesJson.getJSONObject(i)
                add(parseFrame(obj, packId))
            }
        }
        return InstalledFramePack(
            packId = packId,
            packName = packName,
            packVersion = packVersion,
            schemaVersion = schemaVersion,
            minEngineVersion = minEngineVersion,
            source = source,
            rootPath = rootPath,
            frames = frames,
        )
    }

    private fun parseFrame(obj: JSONObject, packId: String): CollageFrameSpec {
        val id = obj.optString("id").trim()
        require(id.isNotEmpty()) { "相框条目缺少 id" }
        val name = obj.optString("name").trim().ifEmpty { id }
        val subtitle = obj.optString("subtitle").trim()
        val category = FrameCategory.fromId(obj.optString("category", "custom"))
        val thumbnail = obj.optNullableString("thumbnail")

        val defaultsObj = obj.optJSONObject("defaults")
        val defaults = FrameDefaults(
            outerPaddingRatio = defaultsObj?.optDouble("outerPaddingRatio", 0.036)?.toFloat()?.coerceIn(0f, 0.16f) ?: 0.036f,
            cellGapRatio = defaultsObj?.optDouble("cellGapRatio", 0.016)?.toFloat()?.coerceIn(0f, 0.08f) ?: 0.016f,
            cellCornerRadiusRatio = defaultsObj?.optDouble("cellCornerRadiusRatio", 0.0)?.toFloat()?.coerceIn(0f, 0.08f) ?: 0f,
        )

        val background = obj.optJSONObject("background")?.let(::parseBackground) ?: FrameBackgroundSpec()
        val outerBorder = obj.optJSONObject("outerBorder")?.let(::parseOuterBorder)
        val cellStyle = obj.optJSONObject("cellStyle")?.let(::parseCellStyle) ?: FrameCellStyleSpec()
        val headerBand = obj.optJSONObject("headerBand")?.let(::parseHeaderBand)
        val footerBand = obj.optJSONObject("footerBand")?.let(::parseFooterBand)
        val ornaments = obj.optJSONArray("ornaments")?.let(::parseOrnaments).orEmpty()

        return CollageFrameSpec(
            id = id,
            packId = packId,
            name = name,
            subtitle = subtitle,
            category = category,
            thumbnailAsset = thumbnail,
            defaults = defaults,
            background = background,
            outerBorder = outerBorder,
            cellStyle = cellStyle,
            headerBand = headerBand,
            footerBand = footerBand,
            ornaments = ornaments,
        )
    }

    private fun parseBackground(obj: JSONObject): FrameBackgroundSpec {
        val type = FrameBackgroundType.fromId(obj.optString("type", "solid"))
        val colors = obj.optJSONArray("colors")?.let(::parseColorList).orEmpty()
            .ifEmpty {
                listOf(parseHexColor(obj.optString("color", "#FFFFFF"), 0xFFFFFFFF.toInt()))
            }
        val blobsJson = obj.optJSONArray("auraBlobs")
        val blobs = buildList {
            if (blobsJson != null) {
                for (i in 0 until blobsJson.length()) {
                    val b = blobsJson.optJSONObject(i) ?: continue
                    add(
                        AuraBlobSpec(
                            centerX = b.optDouble("centerX", 0.5).toFloat(),
                            centerY = b.optDouble("centerY", 0.5).toFloat(),
                            radiusRatio = b.optDouble("radiusRatio", 0.6).toFloat(),
                            color = parseHexColor(b.optString("color", "#80FFE050"), 0x80FFE050.toInt()),
                        ),
                    )
                }
            }
        }
        return FrameBackgroundSpec(
            type = type,
            colors = colors,
            angleDegrees = obj.optDouble("angleDegrees", 160.0).toFloat(),
            textureAsset = obj.optNullableString("textureAsset"),
            textureMode = FrameTextureMode.fromId(obj.optString("textureMode", "tile")),
            textureAlpha = obj.optDouble("textureAlpha", 1.0).toFloat().coerceIn(0f, 1f),
            auraBlobs = blobs,
            grainAlpha = obj.optDouble("grainAlpha", 0.0).toFloat().coerceIn(0f, 0.4f),
        )
    }

    private fun parseOuterBorder(obj: JSONObject): FrameOuterBorderSpec {
        val colors = obj.optJSONArray("colors")?.let(::parseColorList).orEmpty()
            .ifEmpty {
                listOf(parseHexColor(obj.optString("color", "#3E2414"), 0xFF3E2414.toInt()))
            }
        return FrameOuterBorderSpec(
            thicknessRatio = obj.optDouble("thicknessRatio", 0.032).toFloat().coerceIn(0f, 0.14f),
            colors = colors,
            angleDegrees = obj.optDouble("angleDegrees", 135.0).toFloat(),
            textureAsset = obj.optNullableString("textureAsset"),
            woodGrain = obj.optBoolean("woodGrain", false),
            innerMatColor = obj.optNullableString("innerMatColor")?.let { parseHexColor(it, 0xFFF6F3EC.toInt()) },
            innerMatCornerRadiusRatio = obj.optDouble("innerMatCornerRadiusRatio", 0.0).toFloat().coerceIn(0f, 0.08f),
            innerBevelShadow = obj.optBoolean("innerBevelShadow", false),
        )
    }

    private fun parseCellStyle(obj: JSONObject): FrameCellStyleSpec = FrameCellStyleSpec(
        borderWidthRatio = obj.optDouble("borderWidthRatio", 0.0).toFloat().coerceIn(0f, 0.025f),
        borderColor = parseHexColor(obj.optString("borderColor", "#00000000"), 0),
        shadowRadiusRatio = obj.optDouble("shadowRadiusRatio", 0.0).toFloat().coerceIn(0f, 0.04f),
        shadowColor = parseHexColor(obj.optString("shadowColor", "#33000000"), 0x33000000),
    )

    private fun parseHeaderBand(obj: JSONObject): FrameHeaderBandSpec = FrameHeaderBandSpec(
        heightRatio = obj.optDouble("heightRatio", 0.08).toFloat().coerceIn(0.02f, 0.24f),
        title = obj.optString("title", ""),
        subtitleLeft = obj.optNullableString("subtitleLeft"),
        subtitleRight = obj.optNullableString("subtitleRight"),
        fontStyle = FrameFontStyle.fromId(obj.optString("fontStyle", "serif")),
        textColor = parseHexColor(obj.optString("textColor", "#191A1D"), 0xFF191A1D.toInt()),
        subtitleColor = obj.optNullableString("subtitleColor")?.let { parseHexColor(it, 0xFF55575F.toInt()) },
        dividerColor = obj.optNullableString("dividerColor")?.let { parseHexColor(it, 0x33191A1D) },
        letterSpacingEm = obj.optDouble("letterSpacingEm", 0.14).toFloat(),
        boldTitle = obj.optBoolean("boldTitle", true),
    )

    private fun parseFooterBand(obj: JSONObject): FrameFooterBandSpec = FrameFooterBandSpec(
        heightRatio = obj.optDouble("heightRatio", 0.068).toFloat().coerceIn(0.02f, 0.22f),
        leftText = obj.optString("leftText", ""),
        rightText = obj.optNullableString("rightText"),
        fontStyle = FrameFontStyle.fromId(obj.optString("fontStyle", "serif")),
        textColor = parseHexColor(obj.optString("textColor", "#4A4339"), 0xFF4A4339.toInt()),
        dividerColor = obj.optNullableString("dividerColor")?.let { parseHexColor(it, 0x264A4339) },
        letterSpacingEm = obj.optDouble("letterSpacingEm", 0.12).toFloat(),
        italic = obj.optBoolean("italic", false),
    )

    private fun parseOrnaments(array: JSONArray): List<FrameOrnamentSpec> = buildList {
        for (i in 0 until array.length()) {
            val obj = array.optJSONObject(i) ?: continue
            when (obj.optString("type").lowercase()) {
                "sprockets" -> add(
                    FrameOrnamentSpec.Sprockets(
                        color = parseHexColor(obj.optString("color", "#2EFFFFFF"), 0x2EFFFFFF),
                        holeCount = obj.optInt("holeCount", 10).coerceIn(4, 24),
                    ),
                )
                "doubleline" -> add(
                    FrameOrnamentSpec.DoubleLine(
                        color = parseHexColor(obj.optString("color", "#C8A662"), 0xFFC8A662.toInt()),
                        insetRatio = obj.optDouble("insetRatio", 0.018).toFloat(),
                        doubleGapRatio = obj.optDouble("doubleGapRatio", 0.008).toFloat(),
                        strokeRatio = obj.optDouble("strokeRatio", 0.003).toFloat(),
                    ),
                )
                "cornerbrackets" -> add(
                    FrameOrnamentSpec.CornerBrackets(
                        color = parseHexColor(obj.optString("color", "#C8A662"), 0xFFC8A662.toInt()),
                        insetRatio = obj.optDouble("insetRatio", 0.03).toFloat(),
                        sizeRatio = obj.optDouble("sizeRatio", 0.05).toFloat(),
                        strokeRatio = obj.optDouble("strokeRatio", 0.0035).toFloat(),
                        cornerDot = obj.optBoolean("cornerDot", true),
                    ),
                )
                "polkadots" -> add(
                    FrameOrnamentSpec.PolkaDots(
                        colors = obj.optJSONArray("colors")?.let(::parseColorList).orEmpty()
                            .ifEmpty { listOf(0xFFFFD166.toInt(), 0xFFFF9F9F.toInt(), 0xFF8ECAE6.toInt()) },
                        spacingRatio = obj.optDouble("spacingRatio", 0.095).toFloat().coerceIn(0.03f, 0.3f),
                        dotRadiusRatio = obj.optDouble("dotRadiusRatio", 0.008).toFloat().coerceIn(0.002f, 0.03f),
                    ),
                )
                "gridlines" -> add(
                    FrameOrnamentSpec.GridLines(
                        color = parseHexColor(obj.optString("color", "#24948670"), 0x24948670),
                        stepRatio = obj.optDouble("stepRatio", 0.055).toFloat().coerceIn(0.02f, 0.2f),
                    ),
                )
                "brushedmetallines" -> add(
                    FrameOrnamentSpec.BrushedMetalLines(
                        color = parseHexColor(obj.optString("color", "#18FFFFFF"), 0x18FFFFFF),
                        stepRatio = obj.optDouble("stepRatio", 0.01).toFloat().coerceIn(0.004f, 0.04f),
                    ),
                )
                "decorativebadge" -> add(
                    FrameOrnamentSpec.DecorativeBadge(
                        anchor = OrnamentAnchor.fromId(obj.optString("anchor", "top_left")),
                        symbol = obj.optString("symbol", "★"),
                        color = parseHexColor(obj.optString("color", "#FFE050"), 0xFFFFE050.toInt()),
                        fillColor = obj.optNullableString("fillColor")?.let { parseHexColor(it, 0x00000000) },
                        sizeRatio = obj.optDouble("sizeRatio", 0.048).toFloat(),
                        insetRatio = obj.optDouble("insetRatio", 0.03).toFloat(),
                    ),
                )
                "washitape" -> add(
                    FrameOrnamentSpec.WashiTape(
                        anchor = OrnamentAnchor.fromId(obj.optString("anchor", "top_left")),
                        color = parseHexColor(obj.optString("color", "#C8EBD6B0"), 0xC8EBD6B0.toInt()),
                        angleDegrees = obj.optDouble("angleDegrees", -8.0).toFloat(),
                        widthRatio = obj.optDouble("widthRatio", 0.14).toFloat(),
                        heightRatio = obj.optDouble("heightRatio", 0.042).toFloat(),
                    ),
                )
                "sticker" -> {
                    val path = obj.optNullableString("assetPath")
                    if (path != null) {
                        add(
                            FrameOrnamentSpec.Sticker(
                                anchor = OrnamentAnchor.fromId(obj.optString("anchor", "top_left")),
                                assetPath = path,
                                sizeRatio = obj.optDouble("sizeRatio", 0.12).toFloat().coerceIn(0.03f, 0.35f),
                                insetRatio = obj.optDouble("insetRatio", 0.025).toFloat().coerceIn(0f, 0.15f),
                            ),
                        )
                    }
                }
                "ninesliceborder" -> {
                    val path = obj.optNullableString("assetPath")
                    if (path != null) {
                        add(
                            FrameOrnamentSpec.NineSliceBorder(
                                assetPath = path,
                                capInsetRatio = obj.optDouble("capInsetRatio", 0.18).toFloat().coerceIn(0.05f, 0.45f),
                            ),
                        )
                    }
                }
                // Unknown ornament types are ignored for forward compatibility with newer frame packs.
            }
        }
    }

    private fun parseColorList(array: JSONArray): List<Int> = buildList(array.length()) {
        for (i in 0 until array.length()) {
            val raw = array.optString(i).trim()
            if (raw.isNotEmpty()) add(parseHexColor(raw, 0xFFFFFFFF.toInt()))
        }
    }

    private fun JSONObject.optNullableString(key: String): String? {
        if (!has(key) || isNull(key)) return null
        return optString(key).trim().takeIf { it.isNotEmpty() }
    }

    /** Parses #RGB, #RRGGBB, or #AARRGGBB without android.graphics.Color dependency (JVM-testable). */
    fun parseHexColor(raw: String, fallback: Int): Int {
        val cleaned = raw.trim().removePrefix("#")
        return when (cleaned.length) {
            6 -> cleaned.toLongOrNull(16)?.let { (0xFF000000L or it).toInt() } ?: fallback
            8 -> cleaned.toLongOrNull(16)?.toInt() ?: fallback
            3 -> {
                val expanded = buildString(6) { cleaned.forEach { c -> append(c); append(c) } }
                expanded.toLongOrNull(16)?.let { (0xFF000000L or it).toInt() } ?: fallback
            }
            else -> fallback
        }
    }
}
