package com.dcimgallery.raw.core.collage

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Shared high-precision Android Canvas renderer used identically by the live Compose preview
 * and the high-resolution JPEG exporter (100% WYSIWYG).
 */
object CollageCanvasDrawer {

    fun drawComplete(
        canvas: Canvas,
        layout: CollageComputedLayout,
        frame: CollageFrameSpec,
        solidColorOverride: Int?,
        bitmaps: List<Bitmap?>,
        transforms: List<CellTransform>,
        assetLoader: (packId: String, relativePath: String?) -> Bitmap?,
    ) {
        drawBackdropAndOuterFrame(canvas, layout, frame, solidColorOverride, assetLoader)
        layout.cellRects.forEachIndexed { idx, rect ->
            drawPhotoCell(
                canvas = canvas,
                cellRect = rect,
                cornerRadiusPx = layout.cellCornerRadiusPx,
                bitmap = bitmaps.getOrNull(idx),
                transform = transforms.getOrNull(idx) ?: CellTransform(),
                cellStyle = frame.cellStyle,
                shortEdge = min(layout.canvasWidth, layout.canvasHeight),
            )
        }
        drawForegroundBandsAndOrnaments(canvas, layout, frame, assetLoader)
    }

    fun drawBackdropAndOuterFrame(
        canvas: Canvas,
        layout: CollageComputedLayout,
        frame: CollageFrameSpec,
        solidColorOverride: Int?,
        assetLoader: (packId: String, relativePath: String?) -> Bitmap?,
    ) {
        val fullRect = RectF(0f, 0f, layout.canvasWidth, layout.canvasHeight)
        val shortEdge = min(layout.canvasWidth, layout.canvasHeight).coerceAtLeast(1f)
        val border = frame.outerBorder

        // 1. Outer frame shell (e.g. Walnut wood or pastel block outer border)
        if (border != null && layout.outerBorderThickness > 0.5f && solidColorOverride == null) {
            val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG)
            val borderTex = assetLoader(frame.packId, border.textureAsset)
            if (borderTex != null) {
                borderPaint.shader = BitmapShader(borderTex, Shader.TileMode.REPEAT, Shader.TileMode.REPEAT)
            } else if (border.colors.size >= 2) {
                borderPaint.shader = angledLinearGradient(fullRect, border.colors, border.angleDegrees)
            } else {
                borderPaint.color = border.colors.firstOrNull() ?: Color.DKGRAY
            }
            canvas.drawRect(fullRect, borderPaint)

            if (border.woodGrain && borderTex == null) {
                drawProceduralWoodGrain(canvas, fullRect, shortEdge)
            }
        }

        // 2. Inner mat / main background
        val matRectF = layout.matRect.toRectF()
        val matRadius = (border?.innerMatCornerRadiusRatio ?: 0f) * shortEdge
        val saveCount = canvas.save()
        if (matRadius > 0.5f) {
            val clip = Path().apply { addRoundRect(matRectF, matRadius, matRadius, Path.Direction.CW) }
            canvas.clipPath(clip)
        } else {
            canvas.clipRect(matRectF)
        }

        val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG)
        if (solidColorOverride != null) {
            bgPaint.color = solidColorOverride
            canvas.drawRect(matRectF, bgPaint)
        } else {
            val bg = frame.background
            val matFill = border?.innerMatColor
            if (matFill != null) {
                bgPaint.color = matFill
                canvas.drawRect(matRectF, bgPaint)
            } else {
                when (bg.type) {
                    FrameBackgroundType.SOLID -> {
                        bgPaint.color = bg.colors.firstOrNull() ?: Color.WHITE
                        canvas.drawRect(matRectF, bgPaint)
                    }
                    FrameBackgroundType.GRADIENT -> {
                        if (bg.colors.size >= 2) {
                            bgPaint.shader = angledLinearGradient(matRectF, bg.colors, bg.angleDegrees)
                        } else {
                            bgPaint.color = bg.colors.firstOrNull() ?: Color.WHITE
                        }
                        canvas.drawRect(matRectF, bgPaint)
                    }
                    FrameBackgroundType.TEXTURE -> {
                        bgPaint.color = bg.colors.firstOrNull() ?: Color.WHITE
                        canvas.drawRect(matRectF, bgPaint)
                    }
                }
            }

            // Optional radial aura blobs (for dreamy pastel aura style)
            for (blob in bg.auraBlobs) {
                val cx = matRectF.left + blob.centerX * matRectF.width()
                val cy = matRectF.top + blob.centerY * matRectF.height()
                val r = (blob.radiusRatio * max(matRectF.width(), matRectF.height())).coerceAtLeast(1f)
                val transparent = Color.argb(0, Color.red(blob.color), Color.green(blob.color), Color.blue(blob.color))
                val blobPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    shader = RadialGradient(cx, cy, r, intArrayOf(blob.color, transparent), floatArrayOf(0f, 1f), Shader.TileMode.CLAMP)
                }
                canvas.drawRect(matRectF, blobPaint)
            }

            // Optional external/bundled texture image overlay
            val tex = assetLoader(frame.packId, bg.textureAsset)
            if (tex != null) {
                drawTextureOverlay(canvas, matRectF, tex, bg.textureMode, bg.textureAlpha)
            }

            // Subtle procedural fine-art paper/film grain
            if (bg.grainAlpha > 0.005f) {
                drawProceduralPaperGrain(canvas, matRectF, shortEdge, bg.grainAlpha)
            }

            // Background-layer ornaments (polka dots, grid lines, brushed metal)
            for (orn in frame.ornaments) {
                when (orn) {
                    is FrameOrnamentSpec.PolkaDots -> drawPolkaDots(canvas, matRectF, shortEdge, orn)
                    is FrameOrnamentSpec.GridLines -> drawGridLines(canvas, matRectF, shortEdge, orn)
                    is FrameOrnamentSpec.BrushedMetalLines -> drawBrushedLines(canvas, matRectF, shortEdge, orn)
                    else -> Unit
                }
            }

            // Inner bevel mat shadow (e.g. Walnut gallery recessed card mat)
            if (border?.innerBevelShadow == true) {
                drawInnerBevelShadow(canvas, matRectF, shortEdge)
            }
        }
        canvas.restoreToCount(saveCount)
    }

    fun drawPhotoCell(
        canvas: Canvas,
        cellRect: LayoutRect,
        cornerRadiusPx: Float,
        bitmap: Bitmap?,
        transform: CellTransform,
        cellStyle: FrameCellStyleSpec,
        shortEdge: Float,
    ) {
        val rect = cellRect.toRectF()
        if (rect.width() <= 0.5f || rect.height() <= 0.5f) return

        // Soft elevation shadow behind the photo card
        if (cellStyle.shadowRadiusRatio > 0f) {
            val blur = (cellStyle.shadowRadiusRatio * shortEdge).coerceAtLeast(1f)
            val shadowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = cellStyle.shadowColor
                setShadowLayer(blur, 0f, blur * 0.35f, cellStyle.shadowColor)
            }
            canvas.drawRoundRect(rect, cornerRadiusPx, cornerRadiusPx, shadowPaint)
        }

        val save = canvas.save()
        val clipPath = Path().apply { addRoundRect(rect, cornerRadiusPx, cornerRadiusPx, Path.Direction.CW) }
        canvas.clipPath(clipPath)

        if (bitmap != null && !bitmap.isRecycled && bitmap.width > 0 && bitmap.height > 0) {
            val matrix = computeCellImageMatrix(rect, bitmap.width.toFloat(), bitmap.height.toFloat(), transform)
            val bmpPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
            canvas.drawBitmap(bitmap, matrix, bmpPaint)
        } else {
            val placeholderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF282A30.toInt() }
            canvas.drawRect(rect, placeholderPaint)
        }
        canvas.restoreToCount(save)

        // Optional photo cell border stroke
        if (cellStyle.borderWidthRatio > 0f && Color.alpha(cellStyle.borderColor) > 0) {
            val strokePx = (cellStyle.borderWidthRatio * shortEdge).coerceAtLeast(1f)
            val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE
                strokeWidth = strokePx
                color = cellStyle.borderColor
            }
            val inset = strokePx * 0.5f
            val borderRect = RectF(rect.left + inset, rect.top + inset, rect.right - inset, rect.bottom - inset)
            canvas.drawRoundRect(borderRect, cornerRadiusPx, cornerRadiusPx, borderPaint)
        }
    }

    fun drawForegroundBandsAndOrnaments(
        canvas: Canvas,
        layout: CollageComputedLayout,
        frame: CollageFrameSpec,
        assetLoader: (packId: String, relativePath: String?) -> Bitmap?,
    ) {
        val shortEdge = min(layout.canvasWidth, layout.canvasHeight).coerceAtLeast(1f)
        val matRectF = layout.matRect.toRectF()

        // 1. Header band (magazine masthead / kids banner / festive title)
        val headerSpec = frame.headerBand
        val headerRect = layout.headerRect?.toRectF()
        if (headerSpec != null && headerRect != null) {
            drawHeaderBand(canvas, headerRect, shortEdge, headerSpec)
        }

        // 2. Footer band (editorial caption / film imprint / festive greeting)
        val footerSpec = frame.footerBand
        val footerRect = layout.footerRect?.toRectF()
        if (footerSpec != null && footerRect != null) {
            drawFooterBand(canvas, footerRect, shortEdge, footerSpec)
        }

        // 3. Foreground ornaments
        for (orn in frame.ornaments) {
            when (orn) {
                is FrameOrnamentSpec.Sprockets -> drawSprockets(canvas, matRectF, layout.footerRect?.height ?: 0f, shortEdge, orn)
                is FrameOrnamentSpec.DoubleLine -> drawDoubleLine(canvas, matRectF, shortEdge, orn)
                is FrameOrnamentSpec.CornerBrackets -> drawCornerBrackets(canvas, matRectF, shortEdge, orn)
                is FrameOrnamentSpec.DecorativeBadge -> drawDecorativeBadge(canvas, matRectF, shortEdge, orn)
                is FrameOrnamentSpec.WashiTape -> drawWashiTape(canvas, matRectF, shortEdge, orn)
                is FrameOrnamentSpec.Sticker -> {
                    val bmp = assetLoader(frame.packId, orn.assetPath)
                    if (bmp != null) drawAnchoredSticker(canvas, matRectF, shortEdge, bmp, orn)
                }
                is FrameOrnamentSpec.NineSliceBorder -> {
                    val bmp = assetLoader(frame.packId, orn.assetPath)
                    if (bmp != null) drawNineSlice(canvas, RectF(0f, 0f, layout.canvasWidth, layout.canvasHeight), bmp, orn.capInsetRatio)
                }
                else -> Unit
            }
        }
    }

    /**
     * Computes a CenterCrop + user zoom/pan/rotate/flip matrix whose pan offsets are
     * clamped strictly inside the image edges so white gaps never appear.
     */
    fun computeCellImageMatrix(
        cell: RectF,
        srcW: Float,
        srcH: Float,
        transform: CellTransform,
    ): Matrix {
        val quarter = transform.normalizedQuarter
        val rotatedW = if (quarter % 2 == 1) srcH else srcW
        val rotatedH = if (quarter % 2 == 1) srcW else srcH
        val baseScale = max(cell.width() / rotatedW, cell.height() / rotatedH)
        val totalScale = baseScale * transform.scale.coerceIn(1f, 4f)

        val drawnW = rotatedW * totalScale
        val drawnH = rotatedH * totalScale
        val maxPanX = ((drawnW - cell.width()) * 0.5f).coerceAtLeast(0f)
        val maxPanY = ((drawnH - cell.height()) * 0.5f).coerceAtLeast(0f)
        val panX = (transform.offsetX * cell.width()).coerceIn(-maxPanX, maxPanX)
        val panY = (transform.offsetY * cell.height()).coerceIn(-maxPanY, maxPanY)

        return Matrix().apply {
            postTranslate(-srcW * 0.5f, -srcH * 0.5f)
            if (transform.flipH) postScale(-1f, 1f)
            if (quarter != 0) postRotate(quarter * 90f)
            postScale(totalScale, totalScale)
            postTranslate(cell.centerX() + panX, cell.centerY() + panY)
        }
    }

    private fun drawHeaderBand(
        canvas: Canvas,
        rect: RectF,
        shortEdge: Float,
        spec: FrameHeaderBandSpec,
    ) {
        val horizPad = shortEdge * 0.045f
        val hasSubs = !spec.subtitleLeft.isNullOrBlank() || !spec.subtitleRight.isNullOrBlank()
        val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = spec.textColor
            typeface = resolveTypeface(spec.fontStyle, bold = spec.boldTitle, italic = false)
            letterSpacing = spec.letterSpacingEm
            textAlign = if (hasSubs && spec.subtitleLeft.isNullOrBlank()) Paint.Align.LEFT else Paint.Align.CENTER
            textSize = if (hasSubs && !spec.subtitleLeft.isNullOrBlank()) {
                (rect.height() * 0.54f).coerceAtMost(shortEdge * 0.11f)
            } else {
                (rect.height() * 0.42f).coerceAtMost(shortEdge * 0.055f)
            }
        }

        // Auto-fit title width inside header band
        val maxTitleW = (rect.width() - horizPad * 2f).coerceAtLeast(10f)
        val measured = titlePaint.measureText(spec.title)
        if (measured > maxTitleW) {
            titlePaint.textSize = titlePaint.textSize * (maxTitleW / measured)
        }

        if (hasSubs && !spec.subtitleLeft.isNullOrBlank()) {
            // Magazine masthead layout: bold centered masthead + split subtitle row below
            val titleY = rect.top + rect.height() * 0.60f
            canvas.drawText(spec.title, rect.centerX(), titleY, titlePaint)

            val subPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = spec.subtitleColor ?: spec.textColor
                typeface = resolveTypeface(FrameFontStyle.SANS, bold = true, italic = false)
                textSize = (rect.height() * 0.165f).coerceAtLeast(shortEdge * 0.018f)
                letterSpacing = 0.12f
            }
            val subY = rect.bottom - rect.height() * 0.14f
            subPaint.textAlign = Paint.Align.LEFT
            canvas.drawText(spec.subtitleLeft, rect.left + horizPad, subY, subPaint)
            if (!spec.subtitleRight.isNullOrBlank()) {
                subPaint.textAlign = Paint.Align.RIGHT
                canvas.drawText(spec.subtitleRight, rect.right - horizPad, subY, subPaint)
            }
        } else if (!spec.subtitleRight.isNullOrBlank()) {
            // Editorial split header: title left, subtitle right
            val baseline = rect.centerY() - (titlePaint.descent() + titlePaint.ascent()) * 0.5f
            titlePaint.textAlign = Paint.Align.LEFT
            canvas.drawText(spec.title, rect.left + horizPad, baseline, titlePaint)

            val subPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = spec.subtitleColor ?: spec.textColor
                typeface = resolveTypeface(FrameFontStyle.SANS, bold = false, italic = false)
                textSize = (rect.height() * 0.28f).coerceAtLeast(shortEdge * 0.018f)
                letterSpacing = 0.12f
                textAlign = Paint.Align.RIGHT
            }
            canvas.drawText(spec.subtitleRight, rect.right - horizPad, baseline, subPaint)
        } else {
            val baseline = rect.centerY() - (titlePaint.descent() + titlePaint.ascent()) * 0.5f
            titlePaint.textAlign = Paint.Align.CENTER
            canvas.drawText(spec.title, rect.centerX(), baseline, titlePaint)
        }

        spec.dividerColor?.let { divColor ->
            val divPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = divColor
                strokeWidth = (shortEdge * 0.004f).coerceAtLeast(1f)
            }
            canvas.drawLine(rect.left + horizPad, rect.bottom - divPaint.strokeWidth, rect.right - horizPad, rect.bottom - divPaint.strokeWidth, divPaint)
        }
    }

    private fun drawFooterBand(
        canvas: Canvas,
        rect: RectF,
        shortEdge: Float,
        spec: FrameFooterBandSpec,
    ) {
        val horizPad = shortEdge * 0.045f
        spec.dividerColor?.let { divColor ->
            val divPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = divColor
                strokeWidth = (shortEdge * 0.003f).coerceAtLeast(1f)
            }
            canvas.drawLine(rect.left + horizPad, rect.top + divPaint.strokeWidth, rect.right - horizPad, rect.top + divPaint.strokeWidth, divPaint)
        }

        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = spec.textColor
            typeface = resolveTypeface(spec.fontStyle, bold = spec.fontStyle == FrameFontStyle.MONO, italic = spec.italic)
            textSize = (rect.height() * 0.36f).coerceIn(shortEdge * 0.02f, shortEdge * 0.044f)
            letterSpacing = spec.letterSpacingEm
        }
        val baseline = rect.centerY() - (paint.descent() + paint.ascent()) * 0.5f

        if (!spec.rightText.isNullOrBlank()) {
            paint.textAlign = Paint.Align.LEFT
            canvas.drawText(spec.leftText, rect.left + horizPad, baseline, paint)
            paint.textAlign = Paint.Align.RIGHT
            canvas.drawText(spec.rightText, rect.right - horizPad, baseline, paint)
        } else if (spec.leftText.isNotBlank()) {
            paint.textAlign = Paint.Align.CENTER
            canvas.drawText(spec.leftText, rect.centerX(), baseline, paint)
        }
    }

    private fun drawSprockets(
        canvas: Canvas,
        mat: RectF,
        footerHeight: Float,
        shortEdge: Float,
        orn: FrameOrnamentSpec.Sprockets,
    ) {
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = orn.color }
        val holeW = shortEdge * 0.028f
        val holeH = shortEdge * 0.040f
        val holeR = holeW * 0.22f
        val leftX = mat.left + shortEdge * 0.015f
        val rightX = mat.right - shortEdge * 0.015f - holeW
        val topY = mat.top + shortEdge * 0.026f
        val bottomY = (mat.bottom - footerHeight - shortEdge * 0.026f).coerceAtLeast(topY + holeH)
        val count = ((bottomY - topY) / (holeH * 2.1f)).roundToInt().coerceIn(orn.holeCount, 36)
        val step = if (count <= 1) 0f else (bottomY - topY - holeH) / (count - 1)
        for (i in 0 until count) {
            val y = topY + i * step
            canvas.drawRoundRect(leftX, y, leftX + holeW, y + holeH, holeR, holeR, paint)
            canvas.drawRoundRect(rightX, y, rightX + holeW, y + holeH, holeR, holeR, paint)
        }
    }

    private fun drawDoubleLine(
        canvas: Canvas,
        mat: RectF,
        shortEdge: Float,
        orn: FrameOrnamentSpec.DoubleLine,
    ) {
        val stroke = (orn.strokeRatio * shortEdge).coerceAtLeast(1f)
        val outerInset = orn.insetRatio * shortEdge
        val innerInset = outerInset + orn.doubleGapRatio * shortEdge
        val outerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = stroke
            color = orn.color
        }
        val innerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = stroke * 0.65f
            color = Color.argb((Color.alpha(orn.color) * 0.55f).roundToInt(), Color.red(orn.color), Color.green(orn.color), Color.blue(orn.color))
        }
        canvas.drawRect(mat.left + outerInset, mat.top + outerInset, mat.right - outerInset, mat.bottom - outerInset, outerPaint)
        canvas.drawRect(mat.left + innerInset, mat.top + innerInset, mat.right - innerInset, mat.bottom - innerInset, innerPaint)
    }

    private fun drawCornerBrackets(
        canvas: Canvas,
        mat: RectF,
        shortEdge: Float,
        orn: FrameOrnamentSpec.CornerBrackets,
    ) {
        val inset = orn.insetRatio * shortEdge
        val arm = orn.sizeRatio * shortEdge
        val stroke = (orn.strokeRatio * shortEdge).coerceAtLeast(1.2f)
        val l = mat.left + inset
        val t = mat.top + inset
        val r = mat.right - inset
        val b = mat.bottom - inset

        val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = stroke
            strokeCap = Paint.Cap.SQUARE
            color = orn.color
        }
        // Top-left
        canvas.drawLine(l, t, l + arm, t, strokePaint)
        canvas.drawLine(l, t, l, t + arm, strokePaint)
        // Top-right
        canvas.drawLine(r - arm, t, r, t, strokePaint)
        canvas.drawLine(r, t, r, t + arm, strokePaint)
        // Bottom-left
        canvas.drawLine(l, b - arm, l, b, strokePaint)
        canvas.drawLine(l, b, l + arm, b, strokePaint)
        // Bottom-right
        canvas.drawLine(r - arm, b, r, b, strokePaint)
        canvas.drawLine(r, b - arm, r, b, strokePaint)

        if (orn.cornerDot) {
            val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = orn.color }
            val d = stroke * 1.45f
            canvas.drawRect(l - d * 0.5f, t - d * 0.5f, l + d * 0.5f, t + d * 0.5f, dotPaint)
            canvas.drawRect(r - d * 0.5f, t - d * 0.5f, r + d * 0.5f, t + d * 0.5f, dotPaint)
            canvas.drawRect(l - d * 0.5f, b - d * 0.5f, l + d * 0.5f, b + d * 0.5f, dotPaint)
            canvas.drawRect(r - d * 0.5f, b - d * 0.5f, r + d * 0.5f, b + d * 0.5f, dotPaint)
        }
    }

    private fun drawPolkaDots(
        canvas: Canvas,
        mat: RectF,
        shortEdge: Float,
        orn: FrameOrnamentSpec.PolkaDots,
    ) {
        val step = (orn.spacingRatio * shortEdge).coerceAtLeast(8f)
        val radius = (orn.dotRadiusRatio * shortEdge).coerceAtLeast(1.2f)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        var row = 0
        var y = mat.top + step * 0.45f
        while (y < mat.bottom) {
            var col = 0
            val offsetX = if (row % 2 == 1) step * 0.5f else 0f
            var x = mat.left + step * 0.35f + offsetX
            while (x < mat.right) {
                paint.color = orn.colors[(row * 3 + col) % orn.colors.size]
                canvas.drawCircle(x, y, radius, paint)
                x += step
                col++
            }
            y += step
            row++
        }
    }

    private fun drawGridLines(
        canvas: Canvas,
        mat: RectF,
        shortEdge: Float,
        orn: FrameOrnamentSpec.GridLines,
    ) {
        val step = (orn.stepRatio * shortEdge).coerceAtLeast(8f)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = orn.color
            strokeWidth = (shortEdge * 0.002f).coerceAtLeast(1f)
        }
        var x = mat.left + step
        while (x < mat.right) {
            canvas.drawLine(x, mat.top, x, mat.bottom, paint)
            x += step
        }
        var y = mat.top + step
        while (y < mat.bottom) {
            canvas.drawLine(mat.left, y, mat.right, y, paint)
            y += step
        }
    }

    private fun drawBrushedLines(
        canvas: Canvas,
        mat: RectF,
        shortEdge: Float,
        orn: FrameOrnamentSpec.BrushedMetalLines,
    ) {
        val step = (orn.stepRatio * shortEdge).coerceAtLeast(2f)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = orn.color
            strokeWidth = (step * 0.33f).coerceAtLeast(1f)
        }
        var y = mat.top
        while (y < mat.bottom) {
            canvas.drawLine(mat.left, y, mat.right, y, paint)
            y += step
        }
    }

    private fun drawDecorativeBadge(
        canvas: Canvas,
        mat: RectF,
        shortEdge: Float,
        orn: FrameOrnamentSpec.DecorativeBadge,
    ) {
        val size = orn.sizeRatio * shortEdge
        val inset = orn.insetRatio * shortEdge
        val (cx, cy) = anchorCenter(mat, orn.anchor, size, size, inset)
        orn.fillColor?.let { fill ->
            val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = fill }
            canvas.drawCircle(cx, cy, size * 0.52f, bgPaint)
        }
        val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = orn.color
            textSize = size * 0.68f
            typeface = Typeface.create(Typeface.SERIF, Typeface.BOLD)
            textAlign = Paint.Align.CENTER
        }
        val baseline = cy - (textPaint.descent() + textPaint.ascent()) * 0.5f
        canvas.drawText(orn.symbol, cx, baseline, textPaint)
    }

    private fun drawWashiTape(
        canvas: Canvas,
        mat: RectF,
        shortEdge: Float,
        orn: FrameOrnamentSpec.WashiTape,
    ) {
        val w = orn.widthRatio * shortEdge
        val h = orn.heightRatio * shortEdge
        val (cx, cy) = anchorCenter(mat, orn.anchor, w, h, shortEdge * 0.025f)
        val save = canvas.save()
        canvas.rotate(orn.angleDegrees, cx, cy)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = orn.color }
        canvas.drawRect(cx - w * 0.5f, cy - h * 0.5f, cx + w * 0.5f, cy + h * 0.5f, paint)
        canvas.restoreToCount(save)
    }

    private fun drawAnchoredSticker(
        canvas: Canvas,
        mat: RectF,
        shortEdge: Float,
        bitmap: Bitmap,
        orn: FrameOrnamentSpec.Sticker,
    ) {
        val targetMax = orn.sizeRatio * shortEdge
        val scale = targetMax / max(bitmap.width, bitmap.height).coerceAtLeast(1)
        val w = bitmap.width * scale
        val h = bitmap.height * scale
        val inset = orn.insetRatio * shortEdge
        val (cx, cy) = anchorCenter(mat, orn.anchor, w, h, inset)
        val dst = RectF(cx - w * 0.5f, cy - h * 0.5f, cx + w * 0.5f, cy + h * 0.5f)
        canvas.drawBitmap(bitmap, null, dst, Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG))
    }

    private fun drawNineSlice(
        canvas: Canvas,
        dst: RectF,
        src: Bitmap,
        capInsetRatio: Float,
    ) {
        val sw = src.width
        val sh = src.height
        val sCapX = (sw * capInsetRatio).roundToInt().coerceIn(1, sw / 2 - 1)
        val sCapY = (sh * capInsetRatio).roundToInt().coerceIn(1, sh / 2 - 1)
        val dCap = (min(dst.width(), dst.height()) * capInsetRatio).coerceAtLeast(1f)

        val sx = intArrayOf(0, sCapX, sw - sCapX, sw)
        val sy = intArrayOf(0, sCapY, sh - sCapY, sh)
        val dx = floatArrayOf(dst.left, dst.left + dCap, dst.right - dCap, dst.right)
        val dy = floatArrayOf(dst.top, dst.top + dCap, dst.bottom - dCap, dst.bottom)

        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        for (row in 0 until 3) {
            for (col in 0 until 3) {
                if (row == 1 && col == 1) continue // Leave center clear for photos
                val srcRect = Rect(sx[col], sy[row], sx[col + 1], sy[row + 1])
                val dstRect = RectF(dx[col], dy[row], dx[col + 1], dy[row + 1])
                canvas.drawBitmap(src, srcRect, dstRect, paint)
            }
        }
    }

    private fun drawTextureOverlay(
        canvas: Canvas,
        dst: RectF,
        bitmap: Bitmap,
        mode: FrameTextureMode,
        alpha: Float,
    ) {
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
            this.alpha = (alpha * 255f).roundToInt().coerceIn(0, 255)
        }
        when (mode) {
            FrameTextureMode.TILE -> {
                paint.shader = BitmapShader(bitmap, Shader.TileMode.REPEAT, Shader.TileMode.REPEAT)
                canvas.drawRect(dst, paint)
            }
            FrameTextureMode.COVER -> {
                val matrix = computeCellImageMatrix(dst, bitmap.width.toFloat(), bitmap.height.toFloat(), CellTransform())
                val save = canvas.save()
                canvas.clipRect(dst)
                canvas.drawBitmap(bitmap, matrix, paint)
                canvas.restoreToCount(save)
            }
        }
    }

    private fun drawProceduralWoodGrain(canvas: Canvas, rect: RectF, shortEdge: Float) {
        val step = (shortEdge * 0.014f).coerceAtLeast(2f)
        val lightLine = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0x12FFD2A5
            strokeWidth = (step * 0.35f).coerceAtLeast(1f)
        }
        val darkLine = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0x24120904
            strokeWidth = (step * 0.28f).coerceAtLeast(1f)
        }
        var x = rect.left
        var i = 0
        while (x < rect.right) {
            canvas.drawLine(x, rect.top, x + shortEdge * 0.02f, rect.bottom, if (i % 2 == 0) lightLine else darkLine)
            x += step
            i++
        }
    }

    private fun drawProceduralPaperGrain(canvas: Canvas, rect: RectF, shortEdge: Float, alpha: Float) {
        val step = (shortEdge * 0.024f).coerceAtLeast(4f)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb((alpha * 255f).roundToInt().coerceIn(4, 90), 115, 102, 84)
        }
        val dotR = (step * 0.14f).coerceAtLeast(0.75f)
        var y = rect.top
        var row = 0
        while (y < rect.bottom) {
            var x = rect.left + ((row * 37) % 11) * (step * 0.1f)
            var col = 0
            while (x < rect.right) {
                val jitter = (((row * 73 + col * 41) % 7) - 3) * (step * 0.08f)
                canvas.drawCircle(x + jitter, y - jitter, dotR, paint)
                x += step
                col++
            }
            y += step
            row++
        }
    }

    private fun drawInnerBevelShadow(canvas: Canvas, mat: RectF, shortEdge: Float) {
        val depth = (shortEdge * 0.022f).coerceAtLeast(3f)
        val dark = 0x44000000
        val clear = 0x00000000
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        // Top shadow
        p.shader = LinearGradient(mat.left, mat.top, mat.left, mat.top + depth, dark, clear, Shader.TileMode.CLAMP)
        canvas.drawRect(mat.left, mat.top, mat.right, mat.top + depth, p)
        // Left shadow
        p.shader = LinearGradient(mat.left, mat.top, mat.left + depth, mat.top, dark, clear, Shader.TileMode.CLAMP)
        canvas.drawRect(mat.left, mat.top, mat.left + depth, mat.bottom, p)
        // Bottom subtle highlight
        p.shader = LinearGradient(mat.left, mat.bottom - depth * 0.5f, mat.left, mat.bottom, clear, 0x20000000, Shader.TileMode.CLAMP)
        canvas.drawRect(mat.left, mat.bottom - depth * 0.5f, mat.right, mat.bottom, p)
    }

    private fun angledLinearGradient(rect: RectF, colors: List<Int>, angleDegrees: Float): LinearGradient {
        val rad = angleDegrees * (PI / 180.0)
        val dx = sin(rad).toFloat()
        val dy = -cos(rad).toFloat()
        val halfW = rect.width() * 0.5f
        val halfH = rect.height() * 0.5f
        val extent = abs(dx * halfW) + abs(dy * halfH)
        return LinearGradient(
            rect.centerX() - dx * extent,
            rect.centerY() - dy * extent,
            rect.centerX() + dx * extent,
            rect.centerY() + dy * extent,
            colors.toIntArray(),
            null,
            Shader.TileMode.CLAMP,
        )
    }

    private fun anchorCenter(
        mat: RectF,
        anchor: OrnamentAnchor,
        itemW: Float,
        itemH: Float,
        inset: Float,
    ): Pair<Float, Float> = when (anchor) {
        OrnamentAnchor.TOP_LEFT -> (mat.left + inset + itemW * 0.5f) to (mat.top + inset + itemH * 0.5f)
        OrnamentAnchor.TOP_RIGHT -> (mat.right - inset - itemW * 0.5f) to (mat.top + inset + itemH * 0.5f)
        OrnamentAnchor.BOTTOM_LEFT -> (mat.left + inset + itemW * 0.5f) to (mat.bottom - inset - itemH * 0.5f)
        OrnamentAnchor.BOTTOM_RIGHT -> (mat.right - inset - itemW * 0.5f) to (mat.bottom - inset - itemH * 0.5f)
        OrnamentAnchor.TOP_CENTER -> mat.centerX() to (mat.top + inset + itemH * 0.5f)
        OrnamentAnchor.BOTTOM_CENTER -> mat.centerX() to (mat.bottom - inset - itemH * 0.5f)
    }

    private fun resolveTypeface(style: FrameFontStyle, bold: Boolean, italic: Boolean): Typeface {
        val base = when (style) {
            FrameFontStyle.SERIF -> Typeface.SERIF
            FrameFontStyle.MONO -> Typeface.MONOSPACE
            FrameFontStyle.SANS, FrameFontStyle.ROUNDED -> Typeface.SANS_SERIF
        }
        val mode = when {
            bold && italic -> Typeface.BOLD_ITALIC
            bold -> Typeface.BOLD
            italic -> Typeface.ITALIC
            else -> Typeface.NORMAL
        }
        return Typeface.create(base, mode)
    }

    private fun LayoutRect.toRectF(): RectF = RectF(left, top, right, bottom)
}
