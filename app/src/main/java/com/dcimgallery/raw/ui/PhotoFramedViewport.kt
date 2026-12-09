package com.dcimgallery.raw.ui

import android.graphics.Bitmap
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.dcimgallery.raw.GalleryApp
import com.dcimgallery.raw.core.frame.PhotoFrameExif
import com.dcimgallery.raw.core.frame.PhotoFrameMetrics
import com.dcimgallery.raw.core.frame.PhotoFrameRenderer
import com.dcimgallery.raw.core.frame.PhotoFrameSelection
import com.dcimgallery.raw.core.frame.hasEffect
import com.dcimgallery.raw.core.geometry.PhotoGeometry
import kotlin.math.min
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Live WYSIWYG framed viewport wrapping [PhotoGeometryViewport] using the exact same
 * [PhotoFrameRenderer] math & Canvas drawer as JPEG export/share/thumbnails.
 */
@Composable
internal fun PhotoFramedViewport(
    bitmap: Bitmap,
    geometry: PhotoGeometry,
    frame: PhotoFrameSelection?,
    exif: PhotoFrameExif?,
    description: String?,
    modifier: Modifier = Modifier,
    alignment: Alignment = Alignment.Center,
    overlay: @Composable BoxScope.() -> Unit = {},
) {
    if (!frame.hasEffect) {
        PhotoGeometryViewport(bitmap, geometry, description, modifier, alignment, overlay)
        return
    }
    val selection = frame!!.normalized()
    val context = LocalContext.current
    val assets = remember(context) { (context.applicationContext as GalleryApp).photoFrameAssets }
    val needBlur = selection.id == "exif-frosted-blur"
    val blurredBackdrop by produceState<Bitmap?>(null, bitmap, needBlur) {
        value = if (needBlur && !bitmap.isRecycled) {
            withContext(Dispatchers.Default) {
                runCatching { PhotoFrameRenderer.buildFrostedBackdrop(bitmap) }.getOrNull()
            }
        } else null
    }
    DisposableEffect(blurredBackdrop) {
        val current = blurredBackdrop
        onDispose {
            if (current != null && !current.isRecycled) current.recycle()
        }
    }

    val density = LocalDensity.current
    BoxWithConstraints(modifier, contentAlignment = alignment) {
        val croppedFrame = geometry.frame(bitmap.width, bitmap.height)
        val photoLogicalW = (croppedFrame.width * geometry.crop.width).coerceAtLeast(1f)
        val photoLogicalH = (croppedFrame.height * geometry.crop.height).coerceAtLeast(1f)
        val rawMetrics = PhotoFrameRenderer.computeMetrics(photoLogicalW, photoLogicalH, selection)

        val maxWpx = with(density) { maxWidth.toPx() }.coerceAtLeast(1f)
        val maxHpx = with(density) { maxHeight.toPx() }.coerceAtLeast(1f)
        val fitScale = min(maxWpx / rawMetrics.totalWidth, maxHpx / rawMetrics.totalHeight)

        val totalWpx = (rawMetrics.totalWidth * fitScale).coerceAtLeast(1f)
        val totalHpx = (rawMetrics.totalHeight * fitScale).coerceAtLeast(1f)
        val scaledMetrics = PhotoFrameMetrics(
            totalWidth = totalWpx,
            totalHeight = totalHpx,
            photoLeft = rawMetrics.photoLeft * fitScale,
            photoTop = rawMetrics.photoTop * fitScale,
            photoWidth = rawMetrics.photoWidth * fitScale,
            photoHeight = rawMetrics.photoHeight * fitScale,
            horizontalTrack = rawMetrics.horizontalTrack,
        )

        val totalWdp = with(density) { totalWpx.toDp() }
        val totalHdp = with(density) { totalHpx.toDp() }
        val photoWdp = with(density) { scaledMetrics.photoWidth.toDp() }
        val photoHdp = with(density) { scaledMetrics.photoHeight.toDp() }
        val cornerDp = with(density) { PhotoFrameRenderer.photoCornerRadiusPx(selection, scaledMetrics).toDp() }
        val resolvedExif = exif ?: PhotoFrameExif()

        Box(Modifier.size(totalWdp, totalHdp).clipToBounds()) {
            // 1. Frame backdrop (paper, solid, gradient, frosted blur, drop shadows)
            Canvas(Modifier.fillMaxSize()) {
                PhotoFrameRenderer.drawBackdrop(
                    canvas = drawContext.canvas.nativeCanvas,
                    m = scaledMetrics,
                    selection = selection,
                    assets = assets,
                    blurredPhoto = blurredBackdrop,
                )
            }

            // 2. Live photo inside the exact frame window
            val photoModifier = Modifier
                .offset { IntOffset(scaledMetrics.photoLeft.roundToInt(), scaledMetrics.photoTop.roundToInt()) }
                .size(photoWdp, photoHdp)
                .let { if (cornerDp > 0.5.dp) it.clip(RoundedCornerShape(cornerDp)) else it.clipToBounds() }
            PhotoGeometryViewport(
                bitmap = bitmap,
                geometry = geometry,
                description = description,
                modifier = photoModifier,
                overlay = overlay,
            )

            // 3. Frame foreground (hairlines, bevels, film sprockets, dynamic EXIF typography, seals)
            Canvas(Modifier.fillMaxSize()) {
                PhotoFrameRenderer.drawForeground(
                    canvas = drawContext.canvas.nativeCanvas,
                    m = scaledMetrics,
                    selection = selection,
                    exif = resolvedExif,
                    assets = assets,
                )
            }
        }
    }
}
