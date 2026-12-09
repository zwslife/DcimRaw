package com.dcimgallery.raw.core.collage

import android.content.ContentValues
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.ColorSpace
import android.graphics.Matrix
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import androidx.exifinterface.media.ExifInterface
import com.dcimgallery.raw.GalleryApp
import com.dcimgallery.raw.core.cr3.Cr3Parser
import com.dcimgallery.raw.core.cr3.extractFullJpegPreview
import com.dcimgallery.raw.core.raw.PhotoFileType
import com.dcimgallery.raw.core.raw.PhotoFormatProbe
import com.dcimgallery.raw.core.raw.RawDecodeRepository
import com.dcimgallery.raw.core.tone.PhotoEdits
import com.dcimgallery.raw.core.tone.hasVisibleChanges
import com.dcimgallery.raw.core.tone.render
import com.dcimgallery.raw.data.db.PhotoEntity
import java.io.ByteArrayInputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Loads preview/export source bitmaps (supporting standard images, CR3 RAW, and saved PhotoEdits)
 * and renders high-resolution collages directly into the system gallery (`Pictures/CR3相册`).
 */
class CollageExporter(
    private val app: GalleryApp,
    private val rawRepository: RawDecodeRepository,
    private val frameRepository: FramePackRepository,
) {

    /** Decodes a memory-friendly preview bitmap (maxEdge ~1080px) with existing non-destructive edits applied. */
    suspend fun loadPreviewBitmap(
        photo: PhotoEntity,
        edits: PhotoEdits?,
        maxEdge: Int = 1080,
    ): Bitmap? = withContext(Dispatchers.IO) {
        runCatching {
            val base = decodeScaledPhoto(photo, maxEdge = maxEdge, allowCr3EmbeddedFastPath = true) ?: return@runCatching null
            applyEditsIfNeeded(base, edits)
        }.getOrNull()
    }

    /** Renders the complete collage at high resolution and saves it as a JPEG to `Pictures/CR3相册`. */
    suspend fun exportToGallery(
        photos: List<PhotoEntity>,
        editsByUri: Map<String, PhotoEdits>,
        template: CollageLayoutTemplate,
        aspectRatio: CollageAspectRatio,
        frame: CollageFrameSpec,
        solidColorOverride: Int?,
        outerPaddingRatio: Float,
        cellGapRatio: Float,
        cornerRadiusRatio: Float,
        transforms: List<CellTransform>,
        previewAspects: List<Float>,
    ): Result<Uri> = withContext(Dispatchers.Default) {
        try {
            val (outW, outH) = CollageLayouts.computeCanvasSize(
                template = template,
                aspectRatio = aspectRatio,
                photoAspects = previewAspects,
                frame = frame,
                outerPaddingRatio = outerPaddingRatio,
                cellGapRatio = cellGapRatio,
                gridLongEdge = 2800,
                stitchCrossAxis = 1600,
                stitchMaxMainAxis = 12000,
            )
            val computed = CollageLayouts.computeLayout(
                canvasWidth = outW.toFloat(),
                canvasHeight = outH.toFloat(),
                template = template,
                photoAspects = previewAspects,
                frame = frame,
                outerPaddingRatio = outerPaddingRatio,
                cellGapRatio = cellGapRatio,
                cornerRadiusRatio = cornerRadiusRatio,
            )

            val outputBitmap = Bitmap.createBitmap(outW, outH, Bitmap.Config.ARGB_8888)
            try {
                val canvas = Canvas(outputBitmap)
                val shortEdge = min(outW.toFloat(), outH.toFloat())
                CollageCanvasDrawer.drawBackdropAndOuterFrame(
                    canvas = canvas,
                    layout = computed,
                    frame = frame,
                    solidColorOverride = solidColorOverride,
                    assetLoader = frameRepository::loadAssetBitmap,
                )

                // Decode, apply edits, draw, and recycle one cell at a time to prevent OOM.
                computed.cellRects.forEachIndexed { idx, cellRect ->
                    val photo = photos.getOrNull(idx) ?: return@forEachIndexed
                    val transform = transforms.getOrNull(idx) ?: CellTransform()
                    val targetEdge = (max(cellRect.width, cellRect.height) * transform.scale.coerceIn(1f, 3f) * 1.15f)
                        .roundToInt()
                        .coerceIn(600, 3200)
                    val decoded = withContext(Dispatchers.IO) {
                        decodeScaledPhoto(photo, maxEdge = targetEdge, allowCr3EmbeddedFastPath = false)
                    }
                    val rendered = decoded?.let { applyEditsIfNeeded(it, editsByUri[photo.uri]) }
                    try {
                        CollageCanvasDrawer.drawPhotoCell(
                            canvas = canvas,
                            cellRect = cellRect,
                            cornerRadiusPx = computed.cellCornerRadiusPx,
                            bitmap = rendered,
                            transform = transform,
                            cellStyle = frame.cellStyle,
                            shortEdge = shortEdge,
                        )
                    } finally {
                        if (rendered != null && !rendered.isRecycled) rendered.recycle()
                    }
                }

                CollageCanvasDrawer.drawForegroundBandsAndOrnaments(
                    canvas = canvas,
                    layout = computed,
                    frame = frame,
                    assetLoader = frameRepository::loadAssetBitmap,
                )

                val savedUri = withContext(Dispatchers.IO) { publishCollageJpeg(outputBitmap) }
                Result.success(savedUri)
            } finally {
                if (!outputBitmap.isRecycled) outputBitmap.recycle()
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    private fun applyEditsIfNeeded(source: Bitmap, edits: PhotoEdits?): Bitmap {
        if (edits == null || !edits.hasVisibleChanges) return source
        val rendered = edits.render(source, app.cubeLuts, includeFrame = false)
        if (rendered !== source && !source.isRecycled) source.recycle()
        return rendered
    }

    private suspend fun decodeScaledPhoto(
        photo: PhotoEntity,
        maxEdge: Int,
        allowCr3EmbeddedFastPath: Boolean,
    ): Bitmap? {
        val uri = Uri.parse(photo.uri)
        val type = PhotoFormatProbe.read(app, photo.uri, photo.sizeBytes, photo.lastModified)
        if (type == PhotoFileType.CR3) {
            if (allowCr3EmbeddedFastPath) {
                val embedded = runCatching {
                    app.contentResolver.openFileDescriptor(uri, "r")?.use { pfd ->
                        Cr3Parser.open(pfd).extractFullJpegPreview()
                    }
                }.getOrNull()
                if (embedded != null) {
                    return decodeByteArrayScaled(embedded, maxEdge)
                }
            }
            val full = rawRepository.decode(photo.uri) ?: return null
            return downscaleCopy(full, maxEdge)
        }

        // Standard JPEG / PNG / WebP / HEIC with EXIF orientation & inSampleSize
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        app.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
        val srcW = bounds.outWidth
        val srcH = bounds.outHeight
        if (srcW <= 0 || srcH <= 0) return null

        val sample = computeInSampleSize(srcW, srcH, maxEdge)
        val opts = BitmapFactory.Options().apply {
            inSampleSize = sample
            inPreferredConfig = Bitmap.Config.ARGB_8888
            inPreferredColorSpace = ColorSpace.get(ColorSpace.Named.SRGB)
        }
        val decoded = app.contentResolver.openInputStream(uri)?.use {
            BitmapFactory.decodeStream(it, null, opts)
        } ?: return null

        val orientationMatrix = runCatching {
            app.contentResolver.openInputStream(uri)?.use { input ->
                val exif = ExifInterface(input)
                Matrix().apply {
                    if (exif.isFlipped) postScale(-1f, 1f)
                    postRotate(exif.rotationDegrees.toFloat())
                }
            }
        }.getOrNull()

        val oriented = if (orientationMatrix != null && !orientationMatrix.isIdentity) {
            Bitmap.createBitmap(decoded, 0, 0, decoded.width, decoded.height, orientationMatrix, true).also {
                if (it !== decoded) decoded.recycle()
            }
        } else decoded

        return shrinkIfLarger(oriented, maxEdge)
    }

    private fun decodeByteArrayScaled(bytes: ByteArray, maxEdge: Int): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        val opts = BitmapFactory.Options().apply {
            inSampleSize = computeInSampleSize(bounds.outWidth, bounds.outHeight, maxEdge)
            inPreferredConfig = Bitmap.Config.ARGB_8888
            inPreferredColorSpace = ColorSpace.get(ColorSpace.Named.SRGB)
        }
        val decoded = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts) ?: return null
        val matrix = runCatching {
            val exif = ExifInterface(ByteArrayInputStream(bytes))
            Matrix().apply {
                if (exif.isFlipped) postScale(-1f, 1f)
                postRotate(exif.rotationDegrees.toFloat())
            }
        }.getOrNull()
        val oriented = if (matrix != null && !matrix.isIdentity) {
            Bitmap.createBitmap(decoded, 0, 0, decoded.width, decoded.height, matrix, true).also {
                if (it !== decoded) decoded.recycle()
            }
        } else decoded
        return shrinkIfLarger(oriented, maxEdge)
    }

    private fun downscaleCopy(source: Bitmap, maxEdge: Int): Bitmap {
        val longest = max(source.width, source.height)
        if (longest <= maxEdge) {
            return source.copy(Bitmap.Config.ARGB_8888, false)
        }
        val scale = maxEdge.toFloat() / longest
        val w = (source.width * scale).roundToInt().coerceAtLeast(1)
        val h = (source.height * scale).roundToInt().coerceAtLeast(1)
        return Bitmap.createScaledBitmap(source, w, h, true)
    }

    private fun shrinkIfLarger(bitmap: Bitmap, maxEdge: Int): Bitmap {
        val longest = max(bitmap.width, bitmap.height)
        if (longest <= maxEdge) return bitmap
        val scale = maxEdge.toFloat() / longest
        val w = (bitmap.width * scale).roundToInt().coerceAtLeast(1)
        val h = (bitmap.height * scale).roundToInt().coerceAtLeast(1)
        return Bitmap.createScaledBitmap(bitmap, w, h, true).also {
            if (it !== bitmap) bitmap.recycle()
        }
    }

    private fun computeInSampleSize(width: Int, height: Int, maxEdge: Int): Int {
        var sample = 1
        var longest = max(width, height)
        while (longest / 2 >= maxEdge) {
            sample *= 2
            longest /= 2
        }
        return sample
    }

    private fun publishCollageJpeg(bitmap: Bitmap): Uri {
        val resolver = app.contentResolver
        val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
        val values = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, "Collage_$stamp.jpg")
            put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
            put(MediaStore.Images.Media.DATE_TAKEN, System.currentTimeMillis())
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/CR3相册")
                put(MediaStore.Images.Media.IS_PENDING, 1)
            }
        }
        val item = checkNotNull(resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)) {
            "系统相册写入被拒绝"
        }
        var published = false
        try {
            check(resolver.openOutputStream(item)?.use { bitmap.compress(Bitmap.CompressFormat.JPEG, 95, it) } == true) {
                "拼图 JPEG 写入失败"
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val ready = ContentValues().apply { put(MediaStore.Images.Media.IS_PENDING, 0) }
                check(resolver.update(item, ready, null, null) > 0) { "无法发布拼图文件到相册" }
            }
            published = true
            return item
        } finally {
            if (!published) runCatching { resolver.delete(item, null, null) }
        }
    }
}
