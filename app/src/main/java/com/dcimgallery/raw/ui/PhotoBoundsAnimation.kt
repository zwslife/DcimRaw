package com.dcimgallery.raw.ui

import android.graphics.Bitmap
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.lerp
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.unit.IntSize
import com.dcimgallery.raw.core.geometry.PhotoGeometry
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull

internal fun LazyGridState.photoTileBounds(uri: String): Rect? {
    val layout = layoutInfo
    val tile = layout.visibleItemsInfo.firstOrNull { it.key == uri } ?: return null
    val left = tile.offset.x
    val top = tile.offset.y + layout.beforeContentPadding
    val right = left + tile.size.width
    val bottom = top + tile.size.height
    return Rect(left.toFloat(), top.toFloat(), right.toFloat(), bottom.toFloat())
}

internal suspend fun LazyGridState.returnPhotoBounds(uri: String, index: Int, headerBottom: Int): Rect? {
    val layout = layoutInfo
    val bottom = layout.viewportSize.height - layout.afterContentPadding
    photoTileBounds(uri)?.let { bounds ->
        if (bounds.top >= headerBottom && bounds.bottom <= bottom) return bounds
    }
    return withTimeoutOrNull(400) {
        scrollToItem(index, scrollOffset = -maxOf(headerBottom, layout.viewportSize.height / 3))
        snapshotFlow { photoTileBounds(uri) }.filterNotNull().first()
    }
}

internal data class PhotoOpenOrigin(val uri: String, val bounds: Rect)

internal data class PhotoEditOrigin(val uri: String, val bitmap: Bitmap, val geometry: PhotoGeometry, val bounds: Rect)

internal data class PhotoBoundsMotion(
    val bitmap: Bitmap,
    val geometry: PhotoGeometry,
    val from: Rect,
    val to: Rect,
)

internal fun photoFitBounds(bitmap: Bitmap, geometry: PhotoGeometry, viewport: IntSize): Rect {
    val frame = geometry.frame(bitmap.width, bitmap.height)
    val width = frame.width * geometry.crop.width
    val height = frame.height * geometry.crop.height
    val scale = minOf(viewport.width / width, viewport.height / height)
    val fittedWidth = width * scale
    val fittedHeight = height * scale
    val left = (viewport.width - fittedWidth) / 2
    val top = (viewport.height - fittedHeight) / 2
    return Rect(left, top, left + fittedWidth, top + fittedHeight)
}

@Composable
internal fun AnimatedPhotoBounds(motion: PhotoBoundsMotion, opacity: () -> Float = { 1f }, progress: () -> Float) {
    val bitmap = remember(motion.bitmap) { motion.bitmap.asImageBitmap() }
    val frame = remember(motion) { motion.geometry.frame(bitmap.width, bitmap.height) }
    val crop = motion.geometry.crop
    Canvas(Modifier.fillMaxSize()) {
        val bounds = lerp(motion.from, motion.to, progress())
        val scale = maxOf(bounds.width / (frame.width * crop.width), bounds.height / (frame.height * crop.height))
        val centerX = bounds.center.x - (crop.centerX - .5f) * frame.width * scale
        val centerY = bounds.center.y - (crop.centerY - .5f) * frame.height * scale
        clipRect(bounds.left, bounds.top, bounds.right, bounds.bottom) {
            withTransform({
                translate(centerX, centerY)
                rotate(motion.geometry.rotation, Offset.Zero)
                scale(scale, scale, Offset.Zero)
            }) {
                drawImage(bitmap, topLeft = Offset(-bitmap.width / 2f, -bitmap.height / 2f), alpha = opacity())
            }
        }
    }
}
