package com.dcimgallery.raw.ui

import android.os.Build
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Stable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.isSpecified
import androidx.compose.ui.graphics.BlurEffect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.dcimgallery.raw.ui.theme.LocalDarkAppearance
import kotlin.math.ceil

@Stable
internal class GalleryGlassBackdrop(val layer: GraphicsLayer) {
    var origin by mutableStateOf(Offset.Unspecified)
}

internal val LocalGalleryGlassBackdrop = compositionLocalOf<GalleryGlassBackdrop?> { null }

@Composable
internal fun rememberGalleryGlassBackdrop(enabled: Boolean): GalleryGlassBackdrop? {
    if (!enabled || Build.VERSION.SDK_INT < 31) return null
    val layer = rememberGraphicsLayer()
    return remember(layer) { GalleryGlassBackdrop(layer) }
}

@Composable
internal fun GalleryGlassBox(
    modifier: Modifier,
    backdrop: GalleryGlassBackdrop?,
    content: @Composable BoxScope.() -> Unit,
) {
    CompositionLocalProvider(LocalGalleryGlassBackdrop provides backdrop) {
        Box(modifier, content = content)
    }
}

internal fun Modifier.galleryGlassSource(backdrop: GalleryGlassBackdrop?): Modifier {
    if (backdrop == null) return this
    return onGloballyPositioned { backdrop.origin = it.positionInWindow() }
        .drawWithContent {
            if (drawContext.canvas.nativeCanvas.isHardwareAccelerated) {
                val content = this
                backdrop.layer.record { content.drawContent() }
                drawLayer(backdrop.layer)
            } else drawContent()
        }
}

/** Samples the media layer into a padded, half-resolution buffer the size of this control. */
@Composable
internal fun Modifier.galleryGlass(
    tint: Color,
    backdrop: GalleryGlassBackdrop? = LocalGalleryGlassBackdrop.current,
    insetHighlight: Boolean = false,
): Modifier {
    val dark = LocalDarkAppearance.current
    val sampled = if (insetHighlight) null else backdrop
    var origin by remember(sampled) { mutableStateOf(Offset.Unspecified) }
    val position = if (sampled == null) Modifier else Modifier.onGloballyPositioned {
        origin = it.positionInWindow()
    }
    val depth = if (insetHighlight) Modifier else Modifier.shadow(4.dp, CircleShape, clip = false,
        ambientColor = Color.Black.copy(alpha = .25f), spotColor = Color.Black.copy(alpha = .32f))
    return then(position).then(depth).drawWithCache {
        val radius = size.minDimension / 2f
        val shape = Path().apply { addRoundRect(RoundRect(0f, 0f, size.width, size.height, CornerRadius(radius))) }
        val gleam = if (dark) Color.White.copy(alpha = .36f) else Color.White.copy(alpha = .92f)
        val edge = Brush.linearGradient(
            0f to gleam, .45f to gleam.copy(alpha = gleam.alpha * .28f),
            .7f to Color.Black.copy(alpha = if (dark) .24f else .10f),
            1f to gleam.copy(alpha = gleam.alpha * .65f),
            start = Offset.Zero, end = Offset(size.width * .66f, size.height),
        )
        val sourceOffset = sampled?.origin
        val hasBackdrop = sampled != null && origin.isSpecified && sourceOffset?.isSpecified == true &&
            size.width > 0f && size.height > 0f
        val padding = 18.dp.toPx()
        val downscale = .5f
        val blur = if (hasBackdrop) {
            val relative = origin - sourceOffset
            val lensCenter = relative + Offset(size.width / 2f, size.height / 2f)
            val buffer = obtainGraphicsLayer()
            buffer.clip = true
            buffer.renderEffect = BlurEffect(6.dp.toPx() * downscale, 6.dp.toPx() * downscale, TileMode.Clamp)
            buffer.record(
                size = IntSize(ceil((size.width + padding * 2f) * downscale).toInt(),
                    ceil((size.height + padding * 2f) * downscale).toInt()),
            ) {
                scale(downscale, downscale, pivot = Offset.Zero) {
                    translate(padding - relative.x, padding - relative.y) {
                        scale(1.045f, 1.045f, pivot = lensCenter) { drawLayer(sampled.layer) }
                    }
                }
            }
            buffer
        } else null
        val opacity = when {
            insetHighlight -> .17f
            blur != null && dark -> .60f
            blur != null -> .47f
            dark -> .68f
            else -> .63f
        }
        val fill = Brush.verticalGradient(
            0f to tint.copy(alpha = tint.alpha * (opacity + .10f).coerceAtMost(1f)),
            .55f to tint.copy(alpha = tint.alpha * opacity),
            1f to tint.copy(alpha = tint.alpha * (opacity + .04f).coerceAtMost(1f)),
        )
        val line = if (insetHighlight) .65.dp.toPx() else .85.dp.toPx()
        val inset = line / 2f
        onDrawBehind {
            if (blur != null && drawContext.canvas.nativeCanvas.isHardwareAccelerated) {
                clipPath(shape) {
                    translate(-padding, -padding) {
                        scale(1f / downscale, 1f / downscale, pivot = Offset.Zero) { drawLayer(blur) }
                    }
                }
            }
            drawRoundRect(fill, cornerRadius = CornerRadius(radius))
            if (size.minDimension > line) {
                drawRoundRect(edge, topLeft = Offset(inset, inset), size = Size(size.width - line, size.height - line),
                    cornerRadius = CornerRadius(radius - inset), style = Stroke(line))
            }
        }
    }
}
