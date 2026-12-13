package com.dcimgallery.raw.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.lerp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImagePainter
import com.dcimgallery.raw.data.scan.AlbumFilter
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.math.roundToInt

private val Unfold = CubicBezierEasing(.29f, .42f, .32f, 1f)
private val Fold = CubicBezierEasing(.28f, .48f, .48f, 1f)

internal fun coverEdge(index: Int) = if (index == 0) 480 else 240

private fun albumPhase(progress: Float, start: Float, end: Float) =
    ((progress - start) / (end - start)).coerceIn(0f, 1f)

// Each cover gets its own landing and handoff. A fixed reveal time exposed the
// destination behind the trailing photos while they were still moving.
private fun landing(index: Int) = .75f + index * .05f

internal fun coverProgress(progress: Float, index: Int) =
    Unfold.transform(albumPhase(progress, index * .05f, landing(index)))

internal fun coverTileAlpha(progress: Float, index: Int) =
    if (progress >= landing(index)) 1f else 0f

internal fun coverOverlayAlpha(progress: Float, index: Int) =
    1f - albumPhase(progress, landing(index), landing(index) + .10f)

internal class CoverAnchor(
    val uri: String, val index: Int, val count: Int, val angle: Float, val radius: Float,
    val painter: AsyncImagePainter,
) {
    var coordinates by mutableStateOf<LayoutCoordinates?>(null)
}

internal data class CoverFlight(val anchor: CoverAnchor, val pocket: Rect, val tile: Rect, val offscreen: Boolean)

internal class AlbumTransition(val filter: AlbumFilter, returning: Boolean = false) {
    val progress = Animatable(if (returning) 1f else 0f)
    var closing by mutableStateOf(returning)
    val anchors = mutableStateMapOf<Int, CoverAnchor>()
    var flights by mutableStateOf<List<CoverFlight>>(emptyList())
    fun listAlpha() = 1f - albumPhase(progress.value, .03f, .52f)
    fun gridAlpha() = albumPhase(progress.value, .12f, .62f)
}

internal fun Modifier.albumTileMotion(motion: AlbumTransition?, uri: String, index: Int): Modifier {
    if (motion == null) return this
    return graphicsLayer {
        val t = motion.progress.value
        val flight = motion.flights.firstOrNull { it.anchor.uri == uri && !it.offscreen }
        if (flight != null) {
            alpha = coverTileAlpha(t, flight.anchor.index)
            translationY = 0f
        } else {
            val delay = .28f + (index / GalleryColumnCount).coerceAtMost(6) * .044f
            val reveal = Unfold.transform(albumPhase(t, delay, delay + .45f))
            alpha = reveal
            translationY = (1f - reveal) * 26.dp.toPx()
        }
    }
}

private fun AlbumTransition.measureFlights(grid: LazyGridState, origin: Offset): List<CoverFlight> {
    val cells = grid.layoutInfo.visibleItemsInfo
    return anchors.values.sortedBy { it.index }.mapNotNull { anchor ->
        val coordinates = anchor.coordinates?.takeIf { it.isAttached } ?: return@mapNotNull null
        if (anchor.painter.state !is AsyncImagePainter.State.Success) return@mapNotNull null
        val size = coordinates.size
        val start = Rect(coordinates.localToRoot(Offset.Zero) - origin,
            coordinates.localToRoot(Offset(size.width.toFloat(), size.height.toFloat())) - origin)
        val target = grid.photoTileBounds(anchor.uri)
        if (target != null) return@mapNotNull CoverFlight(anchor, start, target, false)
        // After scrolling, bring the actual covers back from above the viewport. Never borrow a
        // visible cell with a different URI or jump the grid to its first row.
        if (!closing) return@mapNotNull null
        val column = cells.firstOrNull { it.column == anchor.index } ?: return@mapNotNull null
        val x = column.offset.x.toFloat()
        val side = column.size.width.toFloat()
        CoverFlight(anchor, start, Rect(x, -side, x + side, 0f), true)
    }
}

@Composable
internal fun AlbumTransitionLayer(
    motion: AlbumTransition, grid: LazyGridState, loading: Boolean, onFinished: (Boolean) -> Unit,
) {
    var origin by remember { mutableStateOf<Offset?>(null) }
    val finish by rememberUpdatedState(onFinished)
    val closing = motion.closing
    val path = remember { Path() }
    BackHandler { motion.closing = true }
    LaunchedEffect(motion, closing, loading) {
        if (loading && !closing) return@LaunchedEffect
        if (motion.flights.isEmpty() && !(closing && motion.progress.value == 0f)) {
            // Both lazy grids need to place their children. A failed thumbnail must not block navigation.
            withTimeoutOrNull(180) {
                snapshotFlow {
                    val first = motion.anchors[0]
                    first != null && motion.anchors.size == first.count && origin != null &&
                        grid.layoutInfo.visibleItemsInfo.isNotEmpty() &&
                        motion.anchors.values.all {
                            it.coordinates?.isAttached == true && it.painter.state is AsyncImagePainter.State.Success
                        }
                }.first { it }
            }
            motion.flights = origin?.let { motion.measureFlights(grid, it) }.orEmpty()
        }
        val target = if (closing) 0f else 1f
        val duration = if (closing) 410 else 440
        val remaining = kotlin.math.abs(target - motion.progress.value)
        if (remaining > 0f) {
            motion.progress.animateTo(target, tween((duration * remaining).roundToInt(),
                easing = if (closing) Fold else LinearEasing))
        }
        finish(closing)
    }
    Canvas(Modifier.fillMaxSize().onGloballyPositioned { origin = it.localToRoot(Offset.Zero) }
        .pointerInput(Unit) { detectTapGestures {} }) {
        val t = motion.progress.value
        for (flight in motion.flights) {
            val cover = flight.anchor
            val p = coverProgress(t, cover.index)
            val rect = lerp(flight.pocket, flight.tile, p)
            val radius = cover.radius * (1f - p)
            val opacity = if (flight.offscreen) 1f - albumPhase(p, .62f, .96f)
                else coverOverlayAlpha(t, cover.index)
            if (opacity <= 0f) continue
            rotate(cover.angle * (1f - p), rect.center) {
                path.reset()
                path.addRoundRect(RoundRect(rect, CornerRadius(radius)))
                clipPath(path) {
                    val edge = maxOf(rect.width, rect.height)
                    val bias = if (cover.index == 0) 1f - p / 2f else .5f
                    translate(rect.center.x - edge / 2f, rect.top + (rect.height - edge) * bias) {
                        with(cover.painter) { draw(Size(edge, edge), alpha = opacity) }
                    }
                    if (cover.index > 0 && p < 1f) {
                        drawRoundRect(Color.White, rect.topLeft, rect.size, CornerRadius(radius),
                            alpha = opacity * (1f - p), style = Stroke(4.8.dp.toPx() * (1f - p)))
                    }
                }
            }
        }
    }
}
