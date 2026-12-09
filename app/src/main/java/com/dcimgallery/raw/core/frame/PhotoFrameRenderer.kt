package com.dcimgallery.raw.core.frame

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt

data class PhotoFrameMetrics(
    val totalWidth: Float,
    val totalHeight: Float,
    val photoLeft: Float,
    val photoTop: Float,
    val photoWidth: Float,
    val photoHeight: Float,
    val horizontalTrack: Boolean = false,
) {
    val photoRight: Float get() = photoLeft + photoWidth
    val photoBottom: Float get() = photoTop + photoHeight
    val shortEdge: Float get() = min(photoWidth, photoHeight).coerceAtLeast(1f)
    val photoRect: RectF get() = RectF(photoLeft, photoTop, photoRight, photoBottom)
}

/**
 * Shared 100% WYSIWYG single-photo frame renderer used identically by:
 * 1) Live Compose preview (PhotoEditorScreen & PhotoPagerScreen)
 * 2) High-resolution JPEG export, share, overwrite, and gallery thumbnails
 */
object PhotoFrameRenderer {

    fun computeMetrics(
        photoWidth: Float,
        photoHeight: Float,
        selection: PhotoFrameSelection,
    ): PhotoFrameMetrics {
        val pw = photoWidth.coerceAtLeast(1f)
        val ph = photoHeight.coerceAtLeast(1f)
        val norm = selection.normalized()
        val s = min(pw, ph)
        val k = norm.widthScale
        val showCaption = norm.captionMode != PhotoFrameCaptionMode.HIDDEN

        var left = 0f
        var top = 0f
        var right = 0f
        var bottom = 0f
        var horizontalTrack = false

        when (norm.id) {
            "exif-gallery-white" -> {
                val side = s * 0.055f * k
                left = side; top = side; right = side
                bottom = if (showCaption) max(s * 0.165f * k.pow(0.72f), s * 0.125f) else side
            }
            "exif-darkroom-black" -> {
                val side = s * 0.064f * k
                left = side; top = side; right = side
                bottom = if (showCaption) max(s * 0.175f * k.pow(0.72f), s * 0.13f) else side
            }
            "exif-frosted-blur" -> {
                val side = s * 0.095f * k
                left = side; top = side; right = side
                bottom = if (showCaption) max(s * 0.195f * k.pow(0.75f), s * 0.145f) else side
            }
            "gallery-wide-mat" -> {
                val side = s * 0.128f * k
                left = side; top = side; right = side
                bottom = s * (if (showCaption) 0.155f else 0.128f) * k
            }
            "editorial-masthead" -> {
                val side = s * 0.068f * k
                left = side; right = side
                top = if (showCaption) max(s * 0.115f * k.pow(0.70f), s * 0.092f) else side
                bottom = if (showCaption) max(s * 0.132f * k.pow(0.70f), s * 0.105f) else side
            }
            "cinema-letterbox" -> {
                val side = s * 0.012f * k
                val bar = s * 0.135f * k.pow(0.78f)
                left = side; right = side; top = bar; bottom = bar
            }
            "polaroid-classic" -> {
                val side = s * 0.058f * k
                left = side; top = side; right = side
                bottom = s * (if (showCaption) 0.235f else 0.20f) * k.pow(0.75f)
            }
            "film-cinema-35mm" -> {
                val isLandscape = pw >= ph * 1.08f
                val track = s * 0.125f * k.pow(0.80f)
                val edge = s * 0.042f * k
                if (isLandscape) {
                    left = edge; right = edge; top = track; bottom = track
                    horizontalTrack = true
                } else {
                    left = track; right = track; top = edge
                    bottom = if (showCaption) s * 0.088f * k.pow(0.70f) else edge
                    horizontalTrack = false
                }
            }
            "washi-gold-leaf" -> {
                val side = s * 0.088f * k
                left = side; top = side; right = side
                bottom = if (showCaption) max(s * 0.155f * k.pow(0.75f), s * 0.12f) else side
            }
            "vintage-stamp-atelier" -> {
                val side = s * 0.115f * k
                left = side; top = side; right = side
                bottom = if (showCaption) max(s * 0.175f * k.pow(0.75f), s * 0.135f) else side
            }
        }

        return PhotoFrameMetrics(
            totalWidth = pw + left + right,
            totalHeight = ph + top + bottom,
            photoLeft = left,
            photoTop = top,
            photoWidth = pw,
            photoHeight = ph,
            horizontalTrack = horizontalTrack,
        )
    }

    /** Returns the corner radius ratio (relative to photo shortEdge) if the frame clips the photo with rounded corners. */
    fun photoCornerRadiusPx(selection: PhotoFrameSelection, metrics: PhotoFrameMetrics): Float = when (selection.id) {
        "exif-frosted-blur" -> metrics.shortEdge * 0.024f
        "film-cinema-35mm" -> metrics.shortEdge * 0.012f
        else -> 0f
    }

    /** Renders a complete standalone framed bitmap (used by export, share, overwrite, thumbnails, and mini previews). */
    fun renderBitmap(
        source: Bitmap,
        selection: PhotoFrameSelection?,
        exif: PhotoFrameExif?,
        assets: PhotoFrameAssets?,
        maxOutputEdge: Int = 4096,
    ): Bitmap {
        if (selection == null || PhotoFrameCatalog[selection.id] == null) return source
        val norm = selection.normalized()
        val rawMetrics = computeMetrics(source.width.toFloat(), source.height.toFloat(), norm)
        val scaleDown = min(1f, maxOutputEdge.toFloat() / max(rawMetrics.totalWidth, rawMetrics.totalHeight))
        val outW = (rawMetrics.totalWidth * scaleDown).roundToInt().coerceAtLeast(16)
        val outH = (rawMetrics.totalHeight * scaleDown).roundToInt().coerceAtLeast(16)
        val scaledMetrics = PhotoFrameMetrics(
            totalWidth = outW.toFloat(),
            totalHeight = outH.toFloat(),
            photoLeft = rawMetrics.photoLeft * scaleDown,
            photoTop = rawMetrics.photoTop * scaleDown,
            photoWidth = rawMetrics.photoWidth * scaleDown,
            photoHeight = rawMetrics.photoHeight * scaleDown,
            horizontalTrack = rawMetrics.horizontalTrack,
        )

        val blurredBg = if (norm.id == "exif-frosted-blur") buildFrostedBackdrop(source) else null
        val output = Bitmap.createBitmap(outW, outH, Bitmap.Config.ARGB_8888)
        try {
            val canvas = Canvas(output)
            drawBackdrop(canvas, scaledMetrics, norm, assets, blurredBg)
            val radius = photoCornerRadiusPx(norm, scaledMetrics)
            val save = canvas.save()
            if (radius > 0.5f) {
                val clip = Path().apply { addRoundRect(scaledMetrics.photoRect, radius, radius, Path.Direction.CW) }
                canvas.clipPath(clip)
            }
            val bmpPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
            canvas.drawBitmap(source, null, scaledMetrics.photoRect, bmpPaint)
            canvas.restoreToCount(save)
            drawForeground(canvas, scaledMetrics, norm, exif ?: PhotoFrameExif(), assets)
            return output
        } catch (e: Throwable) {
            output.recycle()
            throw e
        } finally {
            blurredBg?.recycle()
        }
    }

    /** Draws layers behind the photo viewport (paper/solid/gradient/frosted blur/outer border/photo drop shadow). */
    fun drawBackdrop(
        canvas: Canvas,
        m: PhotoFrameMetrics,
        selection: PhotoFrameSelection,
        assets: PhotoFrameAssets?,
        blurredPhoto: Bitmap? = null,
    ) {
        val norm = selection.normalized()
        val full = RectF(0f, 0f, m.totalWidth, m.totalHeight)
        val s = m.shortEdge
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)

        when (norm.id) {
            "exif-gallery-white" -> {
                paint.color = Color.WHITE
                canvas.drawRect(full, paint)
            }
            "exif-darkroom-black" -> {
                paint.shader = LinearGradient(0f, 0f, 0f, m.totalHeight, 0xFF121317.toInt(), 0xFF0A0B0D.toInt(), Shader.TileMode.CLAMP)
                canvas.drawRect(full, paint)
                val inset = max(3f, s * 0.022f)
                val rulePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    style = Paint.Style.STROKE
                    color = 0x14FFFFFF
                    strokeWidth = max(0.8f, s * 0.002f)
                }
                canvas.drawRect(inset, inset, m.totalWidth - inset, m.totalHeight - inset, rulePaint)
            }
            "exif-frosted-blur" -> {
                paint.color = 0xFF121318.toInt()
                canvas.drawRect(full, paint)
                if (blurredPhoto != null && !blurredPhoto.isRecycled) {
                    drawCoverBitmap(canvas, blurredPhoto, full, alpha = 255, extraScale = 1.08f)
                }
                val scrim = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    shader = LinearGradient(
                        0f, 0f, 0f, m.totalHeight,
                        intArrayOf(0x2808090C, 0x3808090C, 0x7A06070A),
                        floatArrayOf(0f, 0.72f, 1f),
                        Shader.TileMode.CLAMP,
                    )
                }
                canvas.drawRect(full, scrim)
                // Soft layered shadow under floating photo card
                drawSoftRectShadow(
                    canvas = canvas,
                    rect = m.photoRect,
                    cornerRadius = s * 0.024f,
                    spread = s * 0.042f,
                    offsetY = s * 0.018f,
                    baseColor = 0xFF000000.toInt(),
                    maxAlpha = 0x5A,
                )
            }
            "gallery-wide-mat" -> {
                paint.color = 0xFFFAF9F6.toInt()
                canvas.drawRect(full, paint)
                val platePad = max(4f, s * 0.036f)
                val platePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    style = Paint.Style.STROKE
                    color = 0x1428241E
                    strokeWidth = max(0.8f, s * 0.002f)
                }
                canvas.drawRect(
                    m.photoLeft - platePad, m.photoTop - platePad,
                    m.photoRight + platePad, m.photoBottom + platePad,
                    platePaint,
                )
            }
            "editorial-masthead" -> {
                paint.color = 0xFFF5F1E9.toInt()
                canvas.drawRect(full, paint)
                assets?.vintageCotton?.let { drawCoverBitmap(canvas, it, full, alpha = 46) }
            }
            "cinema-letterbox" -> {
                paint.color = 0xFF070709.toInt()
                canvas.drawRect(full, paint)
            }
            "polaroid-classic" -> {
                paint.shader = LinearGradient(0f, 0f, m.totalWidth, m.totalHeight, 0xFFFAF7F0.toInt(), 0xFFF1ECE1.toInt(), Shader.TileMode.CLAMP)
                canvas.drawRect(full, paint)
                assets?.vintageCotton?.let { drawCoverBitmap(canvas, it, full, alpha = 82) }
            }
            "film-cinema-35mm" -> {
                paint.color = 0xFF0C0C0E.toInt()
                canvas.drawRect(full, paint)
            }
            "washi-gold-leaf" -> {
                paint.color = 0xFFF6F1E6.toInt()
                canvas.drawRect(full, paint)
                assets?.washiGold?.let { drawCoverBitmap(canvas, it, full, alpha = 255) }
                val outIn = max(4f, s * 0.028f)
                val gap = max(2f, s * 0.011f)
                val outerRule = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    style = Paint.Style.STROKE
                    color = 0xA6BA944A.toInt()
                    strokeWidth = max(0.9f, s * 0.0028f)
                }
                val innerRule = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    style = Paint.Style.STROKE
                    color = 0x57BA944A
                    strokeWidth = max(0.6f, s * 0.0018f)
                }
                canvas.drawRect(outIn, outIn, m.totalWidth - outIn, m.totalHeight - outIn, outerRule)
                canvas.drawRect(outIn + gap, outIn + gap, m.totalWidth - outIn - gap, m.totalHeight - outIn - gap, innerRule)
                drawSoftRectShadow(
                    canvas = canvas,
                    rect = m.photoRect,
                    cornerRadius = 0f,
                    spread = s * 0.022f,
                    offsetY = s * 0.008f,
                    baseColor = 0xFF423420.toInt(),
                    maxAlpha = 0x34,
                )
            }
            "vintage-stamp-atelier" -> {
                paint.color = 0xFFF4EDE0.toInt()
                canvas.drawRect(full, paint)
                assets?.vintageCotton?.let { drawCoverBitmap(canvas, it, full, alpha = 255) }
                val ruleIn = max(5f, s * 0.032f)
                val rulePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    style = Paint.Style.STROKE
                    color = 0x3D807058
                    strokeWidth = max(0.75f, s * 0.0022f)
                }
                canvas.drawRect(ruleIn, ruleIn, m.totalWidth - ruleIn, m.totalHeight - ruleIn, rulePaint)
                // Botanical watercolor corner stickers (anchored 1:1, never stretched!)
                val stickerMax = s * 0.34f
                val stickerPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
                assets?.vintageStickerTopLeft?.takeIf { !it.isRecycled }?.let { bmp ->
                    val sc = stickerMax / max(bmp.width, bmp.height).coerceAtLeast(1)
                    val sw = bmp.width * sc
                    val sh = bmp.height * sc
                    val inset = ruleIn * 0.45f
                    canvas.drawBitmap(bmp, null, RectF(inset, inset, inset + sw, inset + sh), stickerPaint)
                }
                assets?.vintageStickerBottomRight?.takeIf { !it.isRecycled }?.let { bmp ->
                    val sc = stickerMax / max(bmp.width, bmp.height).coerceAtLeast(1)
                    val sw = bmp.width * sc
                    val sh = bmp.height * sc
                    val inset = ruleIn * 0.45f
                    canvas.drawBitmap(
                        bmp,
                        null,
                        RectF(m.totalWidth - sw - inset, m.totalHeight - sh - inset, m.totalWidth - inset, m.totalHeight - inset),
                        stickerPaint,
                    )
                }
                val trim = max(2f, s * 0.016f)
                val cardRect = RectF(m.photoLeft - trim, m.photoTop - trim, m.photoRight + trim, m.photoBottom + trim)
                drawSoftRectShadow(
                    canvas = canvas,
                    rect = cardRect,
                    cornerRadius = 0f,
                    spread = s * 0.025f,
                    offsetY = s * 0.009f,
                    baseColor = 0xFF483A28.toInt(),
                    maxAlpha = 0x34,
                )
                paint.color = 0xFFFCF9F2.toInt()
                canvas.drawRect(cardRect, paint)
            }
        }
    }

    /** Draws layers over/around the photo (inner border lines, bevels, film sprockets, dynamic EXIF typography, seals). */
    fun drawForeground(
        canvas: Canvas,
        m: PhotoFrameMetrics,
        selection: PhotoFrameSelection,
        exif: PhotoFrameExif,
        assets: PhotoFrameAssets? = null,
    ) {
        val norm = selection.normalized()
        val s = m.shortEdge
        val W = m.totalWidth
        val H = m.totalHeight
        val px = m.photoLeft
        val py = m.photoTop
        val pw = m.photoWidth
        val ph = m.photoHeight
        val captionMode = norm.captionMode
        val hasExif = exif.hasCameraSpecs
        val exifLine = exif.exposureSummary

        when (norm.id) {
            "exif-gallery-white" -> {
                drawHairlineRect(canvas, m.photoRect, 0x11000000, max(0.75f, s * 0.002f))
                if (captionMode != PhotoFrameCaptionMode.HIDDEN) {
                    val bandY = m.photoBottom
                    val bandH = H - bandY
                    val cy = bandY + bandH * 0.5f
                    val padX = px
                    val mainSize = max(7.5f, min(bandH * 0.27f, s * 0.044f))
                    val subSize = max(6f, mainSize * 0.72f)

                    if (captionMode == PhotoFrameCaptionMode.FULL && hasExif) {
                        val dotR = mainSize * 0.26f
                        val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = exif.accentDotColor }
                        canvas.drawCircle(padX + dotR, cy - subSize * 0.56f, dotR, dotPaint)

                        val camPaint = textPaint(0xFF141518.toInt(), mainSize, Typeface.SANS_SERIF, bold = true, align = Paint.Align.LEFT)
                        val camText = exif.camera.ifBlank { "PHOTOGRAPHY" }
                        val leftStart = padX + dotR * 2f + mainSize * 0.42f
                        val rightExifPaint = textPaint(0xFF1D1F24.toInt(), mainSize * 0.88f, Typeface.MONOSPACE, bold = true, align = Paint.Align.RIGHT)
                        val rightDatePaint = textPaint(0xFF8B8F99.toInt(), subSize * 0.94f, Typeface.SANS_SERIF, align = Paint.Align.RIGHT)

                        val rightW = max(rightDatePaint.measureText(exif.dateLine), rightExifPaint.measureText(exifLine))
                        val divX = W - padX - rightW - mainSize * 0.85f
                        val maxLeftW = (divX - leftStart - mainSize * 0.6f).coerceAtLeast(pw * 0.28f)
                        fitTextWidth(camPaint, camText, maxLeftW)
                        drawTextCenteredY(canvas, camText, leftStart, cy - subSize * 0.55f, camPaint)

                        if (exif.lens.isNotBlank()) {
                            val lensPaint = textPaint(0xFF7A7E87.toInt(), subSize, Typeface.SANS_SERIF, align = Paint.Align.LEFT)
                            fitTextWidth(lensPaint, exif.lens, maxLeftW)
                            drawTextCenteredY(canvas, exif.lens, leftStart, cy + subSize * 0.85f, lensPaint)
                        }

                        if (exifLine.isNotBlank()) {
                            drawTextCenteredY(canvas, exifLine, W - padX, cy - subSize * 0.55f, rightExifPaint)
                        }
                        if (exif.dateLine.isNotBlank()) {
                            drawTextCenteredY(canvas, exif.dateLine, W - padX, cy + subSize * 0.85f, rightDatePaint)
                        }

                        if (divX > padX + pw * 0.40f && (exifLine.isNotBlank() || exif.dateLine.isNotBlank())) {
                            val divPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                                color = 0x29141518
                                strokeWidth = max(0.8f, s * 0.0022f)
                            }
                            canvas.drawLine(divX, cy - mainSize * 0.95f, divX, cy + mainSize * 0.95f, divPaint)
                        }
                    } else {
                        val titlePaint = textPaint(0xFF18191D.toInt(), mainSize * 0.92f, Typeface.SERIF, bold = true, align = Paint.Align.CENTER)
                        val title = if (hasExif && exif.camera.isNotBlank()) exif.camera else "ARCHIVE PRINT"
                        fitTextWidth(titlePaint, title, pw * 0.9f)
                        drawTextCenteredY(canvas, title, W * 0.5f, cy - subSize * 0.42f, titlePaint)

                        val datePaint = textPaint(0xFF8A8E96.toInt(), subSize * 0.92f, Typeface.MONOSPACE, align = Paint.Align.CENTER)
                        drawTextCenteredY(canvas, exif.dateLine, W * 0.5f, cy + subSize * 0.85f, datePaint)
                    }
                }
            }

            "exif-darkroom-black" -> {
                drawHairlineRect(canvas, m.photoRect, 0x2EFFFFFF, max(0.8f, s * 0.0025f))
                if (captionMode != PhotoFrameCaptionMode.HIDDEN) {
                    val bandY = m.photoBottom
                    val bandH = H - bandY
                    val cy = bandY + bandH * 0.52f
                    val mainSize = max(7.2f, min(bandH * 0.24f, s * 0.040f))
                    val subSize = max(5.8f, mainSize * 0.76f)

                    val headPaint = textPaint(0xFFDFC48A.toInt(), mainSize, Typeface.SERIF, bold = true, align = Paint.Align.CENTER).apply {
                        letterSpacing = 0.14f
                    }
                    val headText = if (hasExif && exif.camera.isNotBlank()) exif.camera else "DARKROOM EDITION"
                    fitTextWidth(headPaint, headText, pw * 0.9f)
                    val hasSub = (captionMode == PhotoFrameCaptionMode.FULL && hasExif && exifLine.isNotBlank()) || !hasExif
                    drawTextCenteredY(canvas, headText, W * 0.5f, cy - if (hasSub) subSize * 0.65f else 0f, headPaint)

                    if (captionMode == PhotoFrameCaptionMode.FULL && hasExif) {
                        val line = listOf(exifLine, exif.shortDate).filter { it.isNotBlank() }.joinToString("  ·  ")
                        if (line.isNotBlank()) {
                            val subPaint = textPaint(0x9EEBEEF4.toInt(), subSize, Typeface.MONOSPACE, align = Paint.Align.CENTER)
                            fitTextWidth(subPaint, line, pw * 0.94f)
                            drawTextCenteredY(canvas, line, W * 0.5f, cy + subSize * 0.85f, subPaint)
                        }
                    } else if (!hasExif && exif.dateLine.isNotBlank()) {
                        val subPaint = textPaint(0x7AEBEEF4, subSize, Typeface.MONOSPACE, align = Paint.Align.CENTER)
                        drawTextCenteredY(canvas, exif.dateLine, W * 0.5f, cy + subSize * 0.9f, subPaint)
                    }
                }
            }

            "exif-frosted-blur" -> {
                val r = s * 0.024f
                val rimPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    style = Paint.Style.STROKE
                    color = 0x38FFFFFF
                    strokeWidth = max(0.8f, s * 0.0022f)
                }
                canvas.drawRoundRect(m.photoRect, r, r, rimPaint)
                if (captionMode != PhotoFrameCaptionMode.HIDDEN) {
                    val bandY = m.photoBottom
                    val bandH = H - bandY
                    val cy = bandY + bandH * 0.54f
                    val mainSize = max(7.2f, min(bandH * 0.23f, s * 0.039f))
                    val subSize = max(5.8f, mainSize * 0.78f)

                    val headPaint = textPaint(0xF0FFFFFF.toInt(), mainSize, Typeface.SANS_SERIF, bold = true, align = Paint.Align.CENTER)
                    val headText = if (hasExif && exif.camera.isNotBlank()) exif.camera else "AMBIENT GALLERY"
                    fitTextWidth(headPaint, headText, pw * 0.92f)
                    val hasSub = (captionMode == PhotoFrameCaptionMode.FULL && hasExif && exifLine.isNotBlank()) || !hasExif
                    drawTextCenteredY(canvas, headText, W * 0.5f, cy - if (hasSub) subSize * 0.62f else 0f, headPaint)

                    if (captionMode == PhotoFrameCaptionMode.FULL && hasExif && exifLine.isNotBlank()) {
                        val subPaint = textPaint(0xB8FFFFFF.toInt(), subSize, Typeface.MONOSPACE, align = Paint.Align.CENTER)
                        fitTextWidth(subPaint, exifLine, pw * 0.94f)
                        drawTextCenteredY(canvas, exifLine, W * 0.5f, cy + subSize * 0.85f, subPaint)
                    } else if (!hasExif && exif.dateLine.isNotBlank()) {
                        val subPaint = textPaint(0xA6FFFFFF.toInt(), subSize, Typeface.MONOSPACE, align = Paint.Align.CENTER)
                        drawTextCenteredY(canvas, exif.dateLine, W * 0.5f, cy + subSize * 0.85f, subPaint)
                    }
                }
            }

            "gallery-wide-mat" -> {
                drawInnerBevelShadow(canvas, m.photoRect, max(1.8f, s * 0.012f))
                drawHairlineRect(canvas, m.photoRect, 0x17141414, max(0.7f, s * 0.0018f))
                if (captionMode != PhotoFrameCaptionMode.HIDDEN) {
                    val platePad = max(4f, s * 0.036f)
                    val fs = max(6f, s * 0.024f)
                    val ty = m.photoBottom + platePad + (H - m.photoBottom - platePad) * 0.45f
                    val leftLabel = if (hasExif && exif.camera.isNotBlank()) exif.camera else "FINE ART PRINT"
                    val rightLabel = if (hasExif && (exif.focal.isNotBlank() || exif.aperture.isNotBlank())) {
                        listOf(exif.focal, exif.aperture).filter { it.isNotBlank() }.joinToString(" ")
                    } else {
                        exif.dateLine.substringBefore(" · ")
                    }
                    val leftPaint = textPaint(0xFF7E7A72.toInt(), fs, Typeface.MONOSPACE, align = Paint.Align.LEFT)
                    val rightPaint = textPaint(0xFF7E7A72.toInt(), fs, Typeface.MONOSPACE, align = Paint.Align.RIGHT)
                    fitTextWidth(leftPaint, leftLabel, pw * 0.62f)
                    drawTextCenteredY(canvas, leftLabel, px, ty, leftPaint)
                    drawTextCenteredY(canvas, rightLabel, m.photoRight, ty, rightPaint)
                }
            }

            "editorial-masthead" -> {
                if (captionMode != PhotoFrameCaptionMode.HIDDEN) {
                    val padX = px
                    val topH = py
                    val cyTop = topH * 0.54f
                    val fsTop = max(6.4f, min(topH * 0.28f, s * 0.032f))
                    val mastPaint = textPaint(0xFF24221F.toInt(), fsTop, Typeface.SERIF, bold = true, align = Paint.Align.LEFT).apply {
                        letterSpacing = 0.08f
                    }
                    drawTextCenteredY(canvas, "ISSUE  ·  ARCHIVE", padX, cyTop, mastPaint)

                    val dateTopPaint = textPaint(0xFF787166.toInt(), fsTop * 0.82f, Typeface.MONOSPACE, bold = true, align = Paint.Align.RIGHT)
                    drawTextCenteredY(canvas, exif.shortDate.uppercase(), W - padX, cyTop, dateTopPaint)

                    val topRuleY = py - max(4f, s * 0.02f)
                    val topRulePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                        color = 0x3D24221F
                        strokeWidth = max(0.8f, s * 0.0022f)
                    }
                    canvas.drawLine(padX, topRuleY, W - padX, topRuleY, topRulePaint)

                    val bandY = m.photoBottom
                    val bandH = H - bandY
                    val botRuleY = bandY + max(4f, s * 0.02f)
                    val botRulePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                        color = 0x2E24221F
                        strokeWidth = max(0.7f, s * 0.0018f)
                    }
                    canvas.drawLine(padX, botRuleY, W - padX, botRuleY, botRulePaint)

                    val cyBot = botRuleY + (H - botRuleY) * 0.48f
                    val fsMain = max(6.6f, min(bandH * 0.26f, s * 0.033f))
                    val fsSub = max(5.6f, fsMain * 0.8f)

                    val leftText = if (hasExif && exif.camera.isNotBlank()) "Shot on ${exif.camera}" else "Quiet Light & Moments"
                    val leftPaint = textPaint(0xFF2B2824.toInt(), fsMain, Typeface.SERIF, italic = true, align = Paint.Align.LEFT)
                    val maxLeftW = if (captionMode == PhotoFrameCaptionMode.FULL && exifLine.isNotBlank()) pw * 0.52f else pw * 0.92f
                    fitTextWidth(leftPaint, leftText, maxLeftW)
                    drawTextCenteredY(canvas, leftText, padX, cyBot, leftPaint)

                    if (captionMode == PhotoFrameCaptionMode.FULL && hasExif && exifLine.isNotBlank()) {
                        val rightPaint = textPaint(0xFF6E685E.toInt(), fsSub, Typeface.MONOSPACE, align = Paint.Align.RIGHT)
                        fitTextWidth(rightPaint, exifLine, pw * 0.45f)
                        drawTextCenteredY(canvas, exifLine, W - padX, cyBot, rightPaint)
                    }
                }
            }

            "cinema-letterbox" -> {
                drawHairlineRect(canvas, m.photoRect, 0x14FFFFFF, max(0.6f, s * 0.0018f))
                if (captionMode != PhotoFrameCaptionMode.HIDDEN) {
                    val bandY = m.photoBottom
                    val bandH = H - bandY
                    val cy = bandY + bandH * 0.52f
                    val fsMain = max(6.6f, min(bandH * 0.27f, s * 0.034f))
                    val fsSub = max(5.6f, fsMain * 0.78f)

                    if (captionMode == PhotoFrameCaptionMode.FULL && hasExif) {
                        val headPaint = textPaint(0xE6F6EFE0.toInt(), fsMain, Typeface.SERIF, align = Paint.Align.CENTER).apply {
                            letterSpacing = 0.08f
                        }
                        val title = exif.camera.ifBlank { "CINEMA STILL" }
                        fitTextWidth(headPaint, title, pw * 0.9f)
                        drawTextCenteredY(canvas, title, W * 0.5f, cy - fsSub * 0.58f, headPaint)

                        val subPaint = textPaint(0x80F6EFE0.toInt(), fsSub, Typeface.MONOSPACE, align = Paint.Align.CENTER)
                        val sub = exifLine.ifBlank { exif.dateLine }
                        fitTextWidth(subPaint, sub, pw * 0.92f)
                        drawTextCenteredY(canvas, sub, W * 0.5f, cy + fsSub * 0.85f, subPaint)
                    } else {
                        val monoPaint = textPaint(0xC7F6EFE0.toInt(), fsMain * 0.92f, Typeface.MONOSPACE, align = Paint.Align.CENTER)
                        val line = if (hasExif && exif.focal.isNotBlank()) {
                            listOf(exif.focal, exif.aperture.ifBlank { exif.dateLine }).filter { it.isNotBlank() }.joinToString("  ·  ")
                        } else {
                            exif.dateLine
                        }
                        fitTextWidth(monoPaint, line, pw * 0.9f)
                        drawTextCenteredY(canvas, line, W * 0.5f, cy, monoPaint)
                    }
                }
            }

            "polaroid-classic" -> {
                drawInnerBevelShadow(canvas, m.photoRect, max(3f, s * 0.022f))
                drawHairlineRect(canvas, m.photoRect, 0x1F28221A, max(0.75f, s * 0.0022f))
                if (captionMode != PhotoFrameCaptionMode.HIDDEN) {
                    val bandY = m.photoBottom
                    val bandH = H - bandY
                    val cy = bandY + bandH * 0.52f
                    val mainSize = max(7.8f, min(bandH * 0.22f, s * 0.044f))
                    val subSize = max(5.8f, mainSize * 0.68f)

                    val datePaint = textPaint(0xFF3A352E.toInt(), mainSize, Typeface.SERIF, italic = true, align = Paint.Align.CENTER)
                    drawTextCenteredY(canvas, exif.shortDate, W * 0.5f, cy - subSize * 0.35f, datePaint)

                    val sub = if (hasExif) {
                        listOf(exif.focal, exif.aperture, exif.iso).filter { it.isNotBlank() }.joinToString(" · ")
                            .ifBlank { "INSTANT FILM 600" }
                    } else {
                        "INSTANT FILM 600"
                    }
                    val subPaint = textPaint(0xFF8B8377.toInt(), subSize, Typeface.MONOSPACE, align = Paint.Align.CENTER)
                    fitTextWidth(subPaint, sub, pw * 0.9f)
                    drawTextCenteredY(canvas, sub, W * 0.5f, cy + subSize * 1.05f, subPaint)
                }
            }

            "film-cinema-35mm" -> {
                val r = s * 0.012f
                val gatePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    style = Paint.Style.STROKE
                    color = 0x1FFFFFFF
                    strokeWidth = max(0.65f, s * 0.002f)
                }
                canvas.drawRoundRect(m.photoRect, r, r, gatePaint)

                val holePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x38F4F2EB }
                if (m.horizontalTrack) {
                    val holeW = s * 0.056f
                    val holeH = s * 0.040f
                    val holeR = holeH * 0.22f
                    val topY = (py - holeH) * 0.54f
                    val botY = m.photoBottom + (H - m.photoBottom - holeH) * 0.46f
                    val count = max(6, (W / (holeW * 2.15f)).roundToInt())
                    val margin = s * 0.04f
                    val step = if (count <= 1) 0f else (W - margin * 2f - holeW) / (count - 1)
                    for (i in 0 until count) {
                        val hx = margin + i * step
                        canvas.drawRoundRect(hx, topY, hx + holeW, topY + holeH, holeR, holeR, holePaint)
                        canvas.drawRoundRect(hx, botY, hx + holeW, botY + holeH, holeR, holeR, holePaint)
                    }
                    if (captionMode != PhotoFrameCaptionMode.HIDDEN) {
                        val fs = max(6.4f, s * 0.027f)
                        val leftPaint = textPaint(0xFFEB9E4C.toInt(), fs, Typeface.MONOSPACE, bold = true, align = Paint.Align.LEFT)
                        val rightPaint = textPaint(0xFFEB9E4C.toInt(), fs, Typeface.MONOSPACE, bold = true, align = Paint.Align.RIGHT)
                        val filmStock = if (hasExif && exif.iso.isNotBlank()) "PORTRA · ${exif.iso}" else "KODAK PORTRA 400"
                        drawTextCenteredY(canvas, filmStock, margin, py * 0.2f, leftPaint)
                        drawTextCenteredY(canvas, "▸ 24A", W - margin, py * 0.2f, rightPaint)
                        val botTextY = H - (H - m.photoBottom) * 0.18f
                        drawTextCenteredY(canvas, exif.filmDate, margin, botTextY, leftPaint)
                        val rightSpec = if (hasExif) listOf(exif.focal, exif.aperture).filter { it.isNotBlank() }.joinToString("  ").ifBlank { "35MM CINE" } else "35MM CINE"
                        drawTextCenteredY(canvas, rightSpec, W - margin, botTextY, rightPaint)
                    }
                } else {
                    val holeW = s * 0.044f
                    val holeH = s * 0.060f
                    val holeR = holeW * 0.22f
                    val leftX = (px - holeW) * 0.5f
                    val rightX = m.photoRight + (W - m.photoRight - holeW) * 0.5f
                    val count = max(6, (ph / (holeH * 2.0f)).roundToInt())
                    val step = if (count <= 1) 0f else (ph - holeH) / (count - 1)
                    for (i in 0 until count) {
                        val hy = py + i * step
                        canvas.drawRoundRect(leftX, hy, leftX + holeW, hy + holeH, holeR, holeR, holePaint)
                        canvas.drawRoundRect(rightX, hy, rightX + holeW, hy + holeH, holeR, holeR, holePaint)
                    }
                    if (captionMode != PhotoFrameCaptionMode.HIDDEN) {
                        val bandY = m.photoBottom
                        val bandH = H - bandY
                        val fs = max(6.4f, min(bandH * 0.42f, s * 0.032f))
                        val leftPaint = textPaint(0xFFEB9E4C.toInt(), fs, Typeface.MONOSPACE, bold = true, align = Paint.Align.LEFT)
                        val rightPaint = textPaint(0xFFEB9E4C.toInt(), fs, Typeface.MONOSPACE, bold = true, align = Paint.Align.RIGHT)
                        val filmStock = if (hasExif && exif.iso.isNotBlank()) "PORTRA · ${exif.iso} · 24A" else "PORTRA 400 · 24A"
                        drawTextCenteredY(canvas, filmStock, px, bandY + bandH * 0.52f, leftPaint)
                        drawTextCenteredY(canvas, exif.filmDate, m.photoRight, bandY + bandH * 0.52f, rightPaint)
                    }
                }
            }

            "washi-gold-leaf" -> {
                drawHairlineRect(canvas, m.photoRect, 0x47A68648, max(0.75f, s * 0.002f))
                if (captionMode != PhotoFrameCaptionMode.HIDDEN) {
                    val bandY = m.photoBottom
                    val bandH = H - bandY
                    val cy = bandY + bandH * 0.48f
                    val fs = max(7f, min(bandH * 0.28f, s * 0.036f))
                    val captionPaint = textPaint(0xFF5B5041.toInt(), fs, Typeface.SERIF, align = Paint.Align.CENTER)
                    val dateOnly = exif.dateLine.substringBefore(" · ")
                    val text = "$dateOnly  ·  拾 光 集"
                    val textW = captionPaint.measureText(text)
                    val textCx = W * 0.5f - fs * 0.6f
                    drawTextCenteredY(canvas, text, textCx, cy, captionPaint)

                    val seal = max(8.5f, fs * 1.18f)
                    val sx = textCx + textW * 0.5f + fs * 0.3f
                    val sy = cy - seal * 0.5f
                    val sealBg = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFB8332A.toInt() }
                    canvas.drawRoundRect(sx, sy, sx + seal, sy + seal, seal * 0.14f, seal * 0.14f, sealBg)
                    val sealChar = textPaint(0xFFFAF4E8.toInt(), seal * 0.62f, Typeface.SERIF, bold = true, align = Paint.Align.CENTER)
                    drawTextCenteredY(canvas, "糖", sx + seal * 0.5f, cy, sealChar)
                }
            }

            "vintage-stamp-atelier" -> {
                if (captionMode != PhotoFrameCaptionMode.HIDDEN) {
                    val trim = max(2f, s * 0.016f)
                    val bandY = m.photoBottom + trim
                    val bandH = H - bandY
                    val cy = bandY + bandH * 0.5f
                    val fs = max(7f, min(bandH * 0.27f, s * 0.036f))
                    val paint = textPaint(0xFF5D5242.toInt(), fs, Typeface.SERIF, italic = true, align = Paint.Align.CENTER)
                    val text = "Atelier Journal  ·  ${exif.shortDate}"
                    fitTextWidth(paint, text, pw * 0.92f)
                    drawTextCenteredY(canvas, text, W * 0.5f, cy, paint)
                }
            }
        }
    }

    /**
     * Generates a silky, fast downscaled frosted-glass background bitmap from the source photo.
     * Pure Kotlin 3-pass separable box blur on ~120px buffer (< 2ms, zero RenderScript deprecation).
     */
    fun buildFrostedBackdrop(source: Bitmap): Bitmap {
        val targetShort = 112
        val scale = targetShort.toFloat() / min(source.width, source.height).coerceAtLeast(1)
        val w = (source.width * scale).roundToInt().coerceIn(24, 220)
        val h = (source.height * scale).roundToInt().coerceIn(24, 220)
        val small = Bitmap.createScaledBitmap(source, w, h, true)
        val pixels = IntArray(w * h)
        small.getPixels(pixels, 0, w, 0, 0, w, h)
        if (small !== source) small.recycle()

        // Slight saturation boost & darkening before blur (matches CSS saturate(1.22) brightness(0.78))
        for (i in pixels.indices) {
            val c = pixels[i]
            val r = ((c ushr 16) and 0xFF).toFloat()
            val g = ((c ushr 8) and 0xFF).toFloat()
            val b = (c and 0xFF).toFloat()
            val lum = 0.299f * r + 0.587f * g + 0.114f * b
            val nr = ((lum + (r - lum) * 1.24f) * 0.78f).roundToInt().coerceIn(0, 255)
            val ng = ((lum + (g - lum) * 1.24f) * 0.78f).roundToInt().coerceIn(0, 255)
            val nb = ((lum + (b - lum) * 1.24f) * 0.78f).roundToInt().coerceIn(0, 255)
            pixels[i] = (0xFF shl 24) or (nr shl 16) or (ng shl 8) or nb
        }

        val scratch = IntArray(w * h)
        val radius = max(4, min(w, h) / 10)
        repeat(3) {
            boxBlurHorizontal(pixels, scratch, w, h, radius)
            boxBlurVertical(scratch, pixels, w, h, radius)
        }
        return Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).apply {
            setPixels(pixels, 0, w, 0, 0, w, h)
        }
    }

    private fun boxBlurHorizontal(src: IntArray, dst: IntArray, w: Int, h: Int, r: Int) {
        val div = r * 2 + 1
        for (y in 0 until h) {
            val row = y * w
            var sr = 0; var sg = 0; var sb = 0
            for (k in -r..r) {
                val c = src[row + k.coerceIn(0, w - 1)]
                sr += (c ushr 16) and 0xFF
                sg += (c ushr 8) and 0xFF
                sb += c and 0xFF
            }
            for (x in 0 until w) {
                dst[row + x] = (0xFF shl 24) or ((sr / div) shl 16) or ((sg / div) shl 8) or (sb / div)
                val add = src[row + (x + r + 1).coerceAtMost(w - 1)]
                val rem = src[row + (x - r).coerceAtLeast(0)]
                sr += ((add ushr 16) and 0xFF) - ((rem ushr 16) and 0xFF)
                sg += ((add ushr 8) and 0xFF) - ((rem ushr 8) and 0xFF)
                sb += (add and 0xFF) - (rem and 0xFF)
            }
        }
    }

    private fun boxBlurVertical(src: IntArray, dst: IntArray, w: Int, h: Int, r: Int) {
        val div = r * 2 + 1
        for (x in 0 until w) {
            var sr = 0; var sg = 0; var sb = 0
            for (k in -r..r) {
                val c = src[k.coerceIn(0, h - 1) * w + x]
                sr += (c ushr 16) and 0xFF
                sg += (c ushr 8) and 0xFF
                sb += c and 0xFF
            }
            for (y in 0 until h) {
                dst[y * w + x] = (0xFF shl 24) or ((sr / div) shl 16) or ((sg / div) shl 8) or (sb / div)
                val add = src[(y + r + 1).coerceAtMost(h - 1) * w + x]
                val rem = src[(y - r).coerceAtLeast(0) * w + x]
                sr += ((add ushr 16) and 0xFF) - ((rem ushr 16) and 0xFF)
                sg += ((add ushr 8) and 0xFF) - ((rem ushr 8) and 0xFF)
                sb += (add and 0xFF) - (rem and 0xFF)
            }
        }
    }

    private fun drawCoverBitmap(canvas: Canvas, bitmap: Bitmap, dst: RectF, alpha: Int, extraScale: Float = 1f) {
        if (bitmap.isRecycled || bitmap.width <= 0 || bitmap.height <= 0) return
        val scale = max(dst.width() / bitmap.width, dst.height() / bitmap.height) * extraScale
        val matrix = Matrix().apply {
            postTranslate(-bitmap.width * 0.5f, -bitmap.height * 0.5f)
            postScale(scale, scale)
            postTranslate(dst.centerX(), dst.centerY())
        }
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply { this.alpha = alpha }
        val save = canvas.save()
        canvas.clipRect(dst)
        canvas.drawBitmap(bitmap, matrix, paint)
        canvas.restoreToCount(save)
    }

    private fun drawSoftRectShadow(
        canvas: Canvas,
        rect: RectF,
        cornerRadius: Float,
        spread: Float,
        offsetY: Float,
        baseColor: Int,
        maxAlpha: Int,
    ) {
        val steps = 6
        val r = Color.red(baseColor)
        val g = Color.green(baseColor)
        val b = Color.blue(baseColor)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        for (i in steps downTo 1) {
            val t = i.toFloat() / steps
            val expand = spread * t
            val alpha = (maxAlpha * (1f - t * 0.85f) / (steps * 0.42f)).roundToInt().coerceIn(2, maxAlpha)
            paint.color = Color.argb(alpha, r, g, b)
            val sr = RectF(
                rect.left - expand,
                rect.top - expand * 0.6f + offsetY,
                rect.right + expand,
                rect.bottom + expand + offsetY,
            )
            if (cornerRadius > 0.5f) {
                canvas.drawRoundRect(sr, cornerRadius + expand * 0.4f, cornerRadius + expand * 0.4f, paint)
            } else {
                canvas.drawRect(sr, paint)
            }
        }
    }

    private fun drawInnerBevelShadow(canvas: Canvas, rect: RectF, depth: Float) {
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        p.shader = LinearGradient(rect.left, rect.top, rect.left, rect.top + depth, 0x38000000, 0x00000000, Shader.TileMode.CLAMP)
        canvas.drawRect(rect.left, rect.top, rect.right, rect.top + depth, p)
        p.shader = LinearGradient(rect.left, rect.top, rect.left + depth, rect.top, 0x29000000, 0x00000000, Shader.TileMode.CLAMP)
        canvas.drawRect(rect.left, rect.top, rect.left + depth, rect.bottom, p)
    }

    private fun drawHairlineRect(canvas: Canvas, rect: RectF, color: Int, width: Float) {
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            this.color = color
            strokeWidth = width
        }
        canvas.drawRect(rect, paint)
    }

    private fun textPaint(
        color: Int,
        sizePx: Float,
        family: Typeface,
        bold: Boolean = false,
        italic: Boolean = false,
        align: Paint.Align = Paint.Align.LEFT,
    ): Paint {
        val style = when {
            bold && italic -> Typeface.BOLD_ITALIC
            bold -> Typeface.BOLD
            italic -> Typeface.ITALIC
            else -> Typeface.NORMAL
        }
        return Paint(Paint.ANTI_ALIAS_FLAG).apply {
            this.color = color
            textSize = sizePx
            typeface = Typeface.create(family, style)
            textAlign = align
        }
    }

    private fun fitTextWidth(paint: Paint, text: String, maxWidth: Float) {
        if (text.isEmpty() || maxWidth <= 8f) return
        val w = paint.measureText(text)
        if (w > maxWidth) {
            paint.textSize = (paint.textSize * (maxWidth / w)).coerceAtLeast(4f)
        }
    }

    private fun drawTextCenteredY(canvas: Canvas, text: String, x: Float, cy: Float, paint: Paint) {
        if (text.isEmpty()) return
        val baseline = cy - (paint.descent() + paint.ascent()) * 0.5f
        canvas.drawText(text, x, baseline, paint)
    }
}
