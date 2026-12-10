package com.dcimgallery.raw.core.collage

import kotlin.math.max
import kotlin.math.roundToInt

/** Normalized cell rectangle within [0f, 1f] content space. */
data class NormalizedRect(
    val left: Float,
    val top: Float,
    val right: Float,
    val bottom: Float,
) {
    val width: Float get() = right - left
    val height: Float get() = bottom - top
}

enum class CollageLayoutMode {
    GRID,
    STITCH_VERTICAL,
    STITCH_HORIZONTAL,
}

enum class CollageAspectRatio(val id: String, val label: String, val ratio: Float) {
    RATIO_3_4("3:4", "3:4", 3f / 4f),
    RATIO_1_1("1:1", "1:1", 1f),
    RATIO_4_5("4:5", "4:5", 4f / 5f),
    RATIO_2_3("2:3", "2:3", 2f / 3f),
    RATIO_4_3("4:3", "4:3", 4f / 3f),
    RATIO_9_16("9:16", "9:16", 9f / 16f),
    RATIO_16_9("16:9", "16:9", 16f / 9f),
}

data class CollageLayoutTemplate(
    val id: String,
    val name: String,
    val photoCount: Int,
    val mode: CollageLayoutMode,
    val slots: List<NormalizedRect>,
) {
    val isStitch: Boolean get() = mode != CollageLayoutMode.GRID
}

/** Pure float rectangle (JVM-safe so layout geometry can be unit-tested without Android framework stubs). */
data class LayoutRect(
    val left: Float,
    val top: Float,
    val right: Float,
    val bottom: Float,
) {
    val width: Float get() = (right - left).coerceAtLeast(0f)
    val height: Float get() = (bottom - top).coerceAtLeast(0f)
    val centerX: Float get() = (left + right) * 0.5f
    val centerY: Float get() = (top + bottom) * 0.5f
}

/** Per-cell interactive photo transform state. */
data class CellTransform(
    val scale: Float = 1f,
    val offsetX: Float = 0f,
    val offsetY: Float = 0f,
    val rotationQuarter: Int = 0,
    val flipH: Boolean = false,
) {
    val normalizedQuarter: Int get() = ((rotationQuarter % 4) + 4) % 4
    val isIdentity: Boolean
        get() = scale == 1f && offsetX == 0f && offsetY == 0f && normalizedQuarter == 0 && !flipH
}

data class CollageComputedLayout(
    val canvasWidth: Float,
    val canvasHeight: Float,
    val outerBorderThickness: Float,
    val matRect: LayoutRect,
    val headerRect: LayoutRect?,
    val footerRect: LayoutRect?,
    val contentRect: LayoutRect,
    val cellRects: List<LayoutRect>,
    val cellCornerRadiusPx: Float,
)

object CollageLayouts {

    private fun r(l: Float, t: Float, ri: Float, b: Float) = NormalizedRect(l, t, ri, b)

    private fun evenRows(n: Int): List<NormalizedRect> =
        List(n) { i -> r(0f, i.toFloat() / n, 1f, (i + 1f) / n) }

    private fun evenCols(n: Int): List<NormalizedRect> =
        List(n) { i -> r(i.toFloat() / n, 0f, (i + 1f) / n, 1f) }

    private fun grid(cols: Int, rows: Int): List<NormalizedRect> = buildList(cols * rows) {
        for (row in 0 until rows) {
            for (col in 0 until cols) {
                add(
                    r(
                        col.toFloat() / cols,
                        row.toFloat() / rows,
                        (col + 1f) / cols,
                        (row + 1f) / rows,
                    ),
                )
            }
        }
    }

    private fun rowBands(vararg countsAndWeights: Pair<Int, Float>): List<NormalizedRect> {
        val totalWeight = countsAndWeights.sumOf { it.second.toDouble() }.toFloat()
        var y = 0f
        return buildList {
            for ((count, weight) in countsAndWeights) {
                val h = weight / totalWeight
                val nextY = (y + h).coerceAtMost(1f)
                for (i in 0 until count) {
                    add(r(i.toFloat() / count, y, (i + 1f) / count, nextY))
                }
                y = nextY
            }
        }
    }

    val allTemplates: List<CollageLayoutTemplate> = listOf(
        // === 2 Photos (6) ===
        CollageLayoutTemplate("2-lr", "左右均分", 2, CollageLayoutMode.GRID, evenCols(2)),
        CollageLayoutTemplate("2-tb", "上下均分", 2, CollageLayoutMode.GRID, evenRows(2)),
        CollageLayoutTemplate(
            "2-l2r1", "左大右小", 2, CollageLayoutMode.GRID,
            listOf(r(0f, 0f, 2f / 3f, 1f), r(2f / 3f, 0f, 1f, 1f)),
        ),
        CollageLayoutTemplate(
            "2-t2b1", "上大下小", 2, CollageLayoutMode.GRID,
            listOf(r(0f, 0f, 1f, 2f / 3f), r(0f, 2f / 3f, 1f, 1f)),
        ),
        CollageLayoutTemplate("2-sv", "竖拼长图", 2, CollageLayoutMode.STITCH_VERTICAL, evenRows(2)),
        CollageLayoutTemplate("2-sh", "横拼长图", 2, CollageLayoutMode.STITCH_HORIZONTAL, evenCols(2)),

        // === 3 Photos (7) ===
        CollageLayoutTemplate(
            "3-l1r2", "左1右2", 3, CollageLayoutMode.GRID,
            listOf(r(0f, 0f, 0.56f, 1f), r(0.56f, 0f, 1f, 0.5f), r(0.56f, 0.5f, 1f, 1f)),
        ),
        CollageLayoutTemplate(
            "3-t1b2", "上1下2", 3, CollageLayoutMode.GRID,
            rowBands(1 to 1.25f, 2 to 1f),
        ),
        CollageLayoutTemplate(
            "3-t2b1", "上2下1", 3, CollageLayoutMode.GRID,
            rowBands(2 to 1f, 1 to 1.25f),
        ),
        CollageLayoutTemplate("3-film", "电影三格", 3, CollageLayoutMode.GRID, evenRows(3)),
        CollageLayoutTemplate("3-cols", "三列竖排", 3, CollageLayoutMode.GRID, evenCols(3)),
        CollageLayoutTemplate("3-sv", "竖拼长图", 3, CollageLayoutMode.STITCH_VERTICAL, evenRows(3)),
        CollageLayoutTemplate("3-sh", "横拼长图", 3, CollageLayoutMode.STITCH_HORIZONTAL, evenCols(3)),

        // === 4 Photos (6) ===
        CollageLayoutTemplate("4-grid", "田字 2×2", 4, CollageLayoutMode.GRID, grid(2, 2)),
        CollageLayoutTemplate(
            "4-t1b3", "上1下3", 4, CollageLayoutMode.GRID,
            rowBands(1 to 1.6f, 3 to 1f),
        ),
        CollageLayoutTemplate(
            "4-l1r3", "左1右3", 4, CollageLayoutMode.GRID,
            listOf(
                r(0f, 0f, 0.6f, 1f),
                r(0.6f, 0f, 1f, 1f / 3f),
                r(0.6f, 1f / 3f, 1f, 2f / 3f),
                r(0.6f, 2f / 3f, 1f, 1f),
            ),
        ),
        CollageLayoutTemplate(
            "4-asym", "错落画册", 4, CollageLayoutMode.GRID,
            listOf(
                r(0f, 0f, 0.56f, 0.58f),
                r(0.56f, 0f, 1f, 0.42f),
                r(0f, 0.58f, 0.56f, 1f),
                r(0.56f, 0.42f, 1f, 1f),
            ),
        ),
        CollageLayoutTemplate("4-rows", "四格横条", 4, CollageLayoutMode.GRID, evenRows(4)),
        CollageLayoutTemplate("4-sv", "竖拼长图", 4, CollageLayoutMode.STITCH_VERTICAL, evenRows(4)),

        // === 5 Photos (5) ===
        CollageLayoutTemplate(
            "5-t2b3", "上2下3", 5, CollageLayoutMode.GRID,
            rowBands(2 to 1.15f, 3 to 1f),
        ),
        CollageLayoutTemplate(
            "5-l1r4", "左1右4", 5, CollageLayoutMode.GRID,
            listOf(
                r(0f, 0f, 0.42f, 1f),
                r(0.42f, 0f, 0.71f, 0.5f),
                r(0.71f, 0f, 1f, 0.5f),
                r(0.42f, 0.5f, 0.71f, 1f),
                r(0.71f, 0.5f, 1f, 1f),
            ),
        ),
        CollageLayoutTemplate(
            "5-t1b4", "上1下4", 5, CollageLayoutMode.GRID,
            rowBands(1 to 1.3f, 2 to 1f, 2 to 1f),
        ),
        CollageLayoutTemplate(
            "5-mid", "主图居中", 5, CollageLayoutMode.GRID,
            rowBands(2 to 1f, 1 to 1.35f, 2 to 1f),
        ),
        CollageLayoutTemplate("5-sv", "竖拼长图", 5, CollageLayoutMode.STITCH_VERTICAL, evenRows(5)),

        // === 6 Photos (5) ===
        CollageLayoutTemplate("6-2x3", "2×3 经典", 6, CollageLayoutMode.GRID, grid(2, 3)),
        CollageLayoutTemplate("6-3x2", "3×2 横格", 6, CollageLayoutMode.GRID, grid(3, 2)),
        CollageLayoutTemplate(
            "6-hero", "左上主图", 6, CollageLayoutMode.GRID,
            listOf(
                r(0f, 0f, 2f / 3f, 2f / 3f),
                r(2f / 3f, 0f, 1f, 1f / 3f),
                r(2f / 3f, 1f / 3f, 1f, 2f / 3f),
                r(0f, 2f / 3f, 1f / 3f, 1f),
                r(1f / 3f, 2f / 3f, 2f / 3f, 1f),
                r(2f / 3f, 2f / 3f, 1f, 1f),
            ),
        ),
        CollageLayoutTemplate(
            "6-123", "1+2+3", 6, CollageLayoutMode.GRID,
            rowBands(1 to 1.25f, 2 to 1f, 3 to 1f),
        ),
        CollageLayoutTemplate("6-sv", "竖拼长图", 6, CollageLayoutMode.STITCH_VERTICAL, evenRows(6)),

        // === 7 Photos (4) ===
        CollageLayoutTemplate(
            "7-133", "上1+下6", 7, CollageLayoutMode.GRID,
            rowBands(1 to 1.25f, 3 to 1f, 3 to 1f),
        ),
        CollageLayoutTemplate(
            "7-232", "2+3+2", 7, CollageLayoutMode.GRID,
            rowBands(2 to 1f, 3 to 1f, 2 to 1f),
        ),
        CollageLayoutTemplate(
            "7-hero", "主图+6", 7, CollageLayoutMode.GRID,
            listOf(
                r(0f, 0f, 2f / 3f, 0.5f),
                r(2f / 3f, 0f, 1f, 0.25f),
                r(2f / 3f, 0.25f, 1f, 0.5f),
                r(0f, 0.5f, 1f / 3f, 0.75f),
                r(1f / 3f, 0.5f, 1f, 0.75f),
                r(0f, 0.75f, 0.5f, 1f),
                r(0.5f, 0.75f, 1f, 1f),
            ),
        ),
        CollageLayoutTemplate("7-sv", "竖拼长图", 7, CollageLayoutMode.STITCH_VERTICAL, evenRows(7)),

        // === 8 Photos (4) ===
        CollageLayoutTemplate("8-2x4", "2×4 网格", 8, CollageLayoutMode.GRID, grid(2, 4)),
        CollageLayoutTemplate(
            "8-323", "3+2+3", 8, CollageLayoutMode.GRID,
            rowBands(3 to 1f, 2 to 1.15f, 3 to 1f),
        ),
        CollageLayoutTemplate(
            "8-hero", "顶大图+7", 8, CollageLayoutMode.GRID,
            listOf(
                r(0f, 0f, 2f / 3f, 0.4f),
                r(2f / 3f, 0f, 1f, 0.4f),
                r(0f, 0.4f, 1f / 3f, 0.7f),
                r(1f / 3f, 0.4f, 2f / 3f, 0.7f),
                r(2f / 3f, 0.4f, 1f, 0.7f),
                r(0f, 0.7f, 1f / 3f, 1f),
                r(1f / 3f, 0.7f, 2f / 3f, 1f),
                r(2f / 3f, 0.7f, 1f, 1f),
            ),
        ),
        CollageLayoutTemplate("8-sv", "竖拼长图", 8, CollageLayoutMode.STITCH_VERTICAL, evenRows(8)),

        // === 9 Photos (4) ===
        CollageLayoutTemplate("9-3x3", "九宫格", 9, CollageLayoutMode.GRID, grid(3, 3)),
        CollageLayoutTemplate(
            "9-center", "中心主图", 9, CollageLayoutMode.GRID,
            listOf(
                r(0f, 0f, 0.25f, 0.25f),
                r(0.25f, 0f, 0.75f, 0.25f),
                r(0.75f, 0f, 1f, 0.25f),
                r(0f, 0.25f, 0.25f, 0.75f),
                r(0.25f, 0.25f, 0.75f, 0.75f),
                r(0.75f, 0.25f, 1f, 0.75f),
                r(0f, 0.75f, 0.25f, 1f),
                r(0.25f, 0.75f, 0.75f, 1f),
                r(0.75f, 0.75f, 1f, 1f),
            ),
        ),
        CollageLayoutTemplate(
            "9-234", "2+3+4", 9, CollageLayoutMode.GRID,
            rowBands(2 to 1.15f, 3 to 1f, 4 to 0.9f),
        ),
        CollageLayoutTemplate("9-sv", "竖拼长图", 9, CollageLayoutMode.STITCH_VERTICAL, evenRows(9)),
    )

    fun forCount(photoCount: Int): List<CollageLayoutTemplate> =
        allTemplates.filter { it.photoCount == photoCount }

    fun defaultForCount(photoCount: Int): CollageLayoutTemplate =
        forCount(photoCount).firstOrNull() ?: allTemplates.first()

    /** Computes target canvas dimensions (in pixels) for export or normalized preview sizing. */
    fun computeCanvasSize(
        template: CollageLayoutTemplate,
        aspectRatio: CollageAspectRatio,
        photoAspects: List<Float>,
        frame: CollageFrameSpec,
        outerPaddingRatio: Float,
        cellGapRatio: Float,
        gridLongEdge: Int = 2800,
        stitchCrossAxis: Int = 1600,
        stitchMaxMainAxis: Int = 12000,
    ): Pair<Int, Int> {
        val safeAspects = List(template.photoCount) { idx ->
            (photoAspects.getOrNull(idx) ?: 1f).coerceIn(0.25f, 4f)
        }
        return when (template.mode) {
            CollageLayoutMode.GRID -> {
                val r = aspectRatio.ratio
                val (w, h) = if (r >= 1f) {
                    gridLongEdge to (gridLongEdge / r).roundToInt()
                } else {
                    (gridLongEdge * r).roundToInt() to gridLongEdge
                }
                max(64, w) to max(64, h)
            }
            CollageLayoutMode.STITCH_VERTICAL -> {
                val width = stitchCrossAxis.toFloat()
                val border = (frame.outerBorder?.thicknessRatio ?: 0f) * width
                val sideSprocket = if (frame.hasSideSprockets) width * 0.06f else 0f
                val outerPad = outerPaddingRatio.coerceIn(0f, 0.16f) * width
                val gap = cellGapRatio.coerceIn(0f, 0.08f) * width
                val innerWidth = (width - 2f * (border + sideSprocket + outerPad)).coerceAtLeast(width * 0.4f)
                val photosHeight = safeAspects.sumOf { (innerWidth / it).toDouble() }.toFloat()
                val gapsHeight = gap * (safeAspects.size - 1).coerceAtLeast(0)
                val headerH = (frame.headerBand?.heightRatio ?: 0f) * width
                val footerH = (frame.footerBand?.heightRatio ?: 0f) * width
                val rawHeight = 2f * border + headerH + footerH + 2f * outerPad + photosHeight + gapsHeight
                if (rawHeight <= stitchMaxMainAxis) {
                    width.roundToInt() to rawHeight.roundToInt().coerceAtLeast(64)
                } else {
                    val scale = stitchMaxMainAxis / rawHeight
                    (width * scale).roundToInt().coerceAtLeast(64) to stitchMaxMainAxis
                }
            }
            CollageLayoutMode.STITCH_HORIZONTAL -> {
                val height = stitchCrossAxis.toFloat()
                val border = (frame.outerBorder?.thicknessRatio ?: 0f) * height
                val outerPad = outerPaddingRatio.coerceIn(0f, 0.16f) * height
                val gap = cellGapRatio.coerceIn(0f, 0.08f) * height
                val headerH = (frame.headerBand?.heightRatio ?: 0f) * height
                val footerH = (frame.footerBand?.heightRatio ?: 0f) * height
                val innerHeight = (height - 2f * border - headerH - footerH - 2f * outerPad).coerceAtLeast(height * 0.4f)
                val photosWidth = safeAspects.sumOf { (innerHeight * it).toDouble() }.toFloat()
                val gapsWidth = gap * (safeAspects.size - 1).coerceAtLeast(0)
                val rawWidth = 2f * border + 2f * outerPad + photosWidth + gapsWidth
                if (rawWidth <= stitchMaxMainAxis) {
                    rawWidth.roundToInt().coerceAtLeast(64) to height.roundToInt()
                } else {
                    val scale = stitchMaxMainAxis / rawWidth
                    stitchMaxMainAxis to (height * scale).roundToInt().coerceAtLeast(64)
                }
            }
        }
    }

    /** Computes exact pixel layout geometry for both preview and export. */
    fun computeLayout(
        canvasWidth: Float,
        canvasHeight: Float,
        template: CollageLayoutTemplate,
        photoAspects: List<Float>,
        frame: CollageFrameSpec,
        outerPaddingRatio: Float,
        cellGapRatio: Float,
        cornerRadiusRatio: Float,
    ): CollageComputedLayout {
        val shortEdge = minOf(canvasWidth, canvasHeight).coerceAtLeast(1f)
        val borderPx = (frame.outerBorder?.thicknessRatio ?: 0f) * shortEdge
        val matRect = LayoutRect(
            left = borderPx,
            top = borderPx,
            right = (canvasWidth - borderPx).coerceAtLeast(borderPx),
            bottom = (canvasHeight - borderPx).coerceAtLeast(borderPx),
        )
        val sideSprocketPx = if (frame.hasSideSprockets) shortEdge * 0.06f else 0f
        val headerHeightPx = (frame.headerBand?.heightRatio ?: 0f) * shortEdge
        val footerHeightPx = (frame.footerBand?.heightRatio ?: 0f) * shortEdge

        val headerRect = if (headerHeightPx > 0.5f) {
            LayoutRect(matRect.left, matRect.top, matRect.right, matRect.top + headerHeightPx)
        } else null
        val footerRect = if (footerHeightPx > 0.5f) {
            LayoutRect(matRect.left, matRect.bottom - footerHeightPx, matRect.right, matRect.bottom)
        } else null

        val outerPadPx = outerPaddingRatio.coerceIn(0f, 0.16f) * shortEdge
        val gapPx = cellGapRatio.coerceIn(0f, 0.08f) * shortEdge
        val radiusPx = cornerRadiusRatio.coerceIn(0f, 0.08f) * shortEdge

        val contentRect = LayoutRect(
            left = matRect.left + sideSprocketPx + outerPadPx,
            top = matRect.top + headerHeightPx + outerPadPx,
            right = (matRect.right - sideSprocketPx - outerPadPx).coerceAtLeast(matRect.left + sideSprocketPx + outerPadPx + 1f),
            bottom = (matRect.bottom - footerHeightPx - outerPadPx).coerceAtLeast(matRect.top + headerHeightPx + outerPadPx + 1f),
        )

        val safeAspects = List(template.photoCount) { idx ->
            (photoAspects.getOrNull(idx) ?: 1f).coerceIn(0.25f, 4f)
        }
        val cells = when (template.mode) {
            CollageLayoutMode.GRID -> {
                val halfGap = gapPx * 0.5f
                template.slots.map { slot ->
                    val rawL = contentRect.left + slot.left * contentRect.width
                    val rawT = contentRect.top + slot.top * contentRect.height
                    val rawR = contentRect.left + slot.right * contentRect.width
                    val rawB = contentRect.top + slot.bottom * contentRect.height
                    val insetL = if (slot.left > 0.001f) halfGap else 0f
                    val insetT = if (slot.top > 0.001f) halfGap else 0f
                    val insetR = if (slot.right < 0.999f) halfGap else 0f
                    val insetB = if (slot.bottom < 0.999f) halfGap else 0f
                    LayoutRect(
                        left = rawL + insetL,
                        top = rawT + insetT,
                        right = (rawR - insetR).coerceAtLeast(rawL + insetL + 1f),
                        bottom = (rawB - insetB).coerceAtLeast(rawT + insetT + 1f),
                    )
                }
            }
            CollageLayoutMode.STITCH_VERTICAL -> {
                val count = safeAspects.size
                val totalGap = gapPx * (count - 1).coerceAtLeast(0)
                val availH = (contentRect.height - totalGap).coerceAtLeast(1f)
                val weights = safeAspects.map { 1f / it }
                val sumWeights = weights.sum().coerceAtLeast(0.001f)
                var y = contentRect.top
                weights.mapIndexed { idx, w ->
                    val h = availH * (w / sumWeights)
                    val bottom = if (idx == count - 1) contentRect.bottom else y + h
                    LayoutRect(contentRect.left, y, contentRect.right, bottom.coerceAtLeast(y + 1f)).also {
                        y = bottom + gapPx
                    }
                }
            }
            CollageLayoutMode.STITCH_HORIZONTAL -> {
                val count = safeAspects.size
                val totalGap = gapPx * (count - 1).coerceAtLeast(0)
                val availW = (contentRect.width - totalGap).coerceAtLeast(1f)
                val sumWeights = safeAspects.sum().coerceAtLeast(0.001f)
                var x = contentRect.left
                safeAspects.mapIndexed { idx, w ->
                    val width = availW * (w / sumWeights)
                    val right = if (idx == count - 1) contentRect.right else x + width
                    LayoutRect(x, contentRect.top, right.coerceAtLeast(x + 1f), contentRect.bottom).also {
                        x = right + gapPx
                    }
                }
            }
        }

        return CollageComputedLayout(
            canvasWidth = canvasWidth,
            canvasHeight = canvasHeight,
            outerBorderThickness = borderPx,
            matRect = matRect,
            headerRect = headerRect,
            footerRect = footerRect,
            contentRect = contentRect,
            cellRects = cells,
            cellCornerRadiusPx = radiusPx,
        )
    }
}
