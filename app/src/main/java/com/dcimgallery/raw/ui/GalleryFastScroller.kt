package com.dcimgallery.raw.ui

import android.util.LruCache
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.shape.AbsoluteRoundedCornerShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.systemGestureExclusion
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.AbsoluteAlignment
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.dcimgallery.raw.data.db.PhotoEntity
import java.time.LocalDate
import kotlin.math.roundToInt
import kotlin.math.roundToLong
import kotlinx.coroutines.withContext

internal const val GalleryColumnCount = 4
private val ThumbWidth = 28.dp
private val ThumbHeight = 44.dp
private val TouchHeight = 48.dp
private val DateGap = 12.dp
private val ThumbShape = AbsoluteRoundedCornerShape(topLeft = 14.dp, bottomLeft = 14.dp)
private val DateShape = RoundedCornerShape(14.dp)

private data class GalleryScrollExtent(val rowPitch: Int, val maximum: Long) {
    fun fraction(state: LazyGridState): Float {
        val scroll = state.firstVisibleItemIndex / GalleryColumnCount * rowPitch.toLong() +
            state.firstVisibleItemScrollOffset
        return (scroll.toDouble() / maximum).toFloat().coerceIn(0f, 1f)
    }

    fun seek(state: LazyGridState, fraction: Float) {
        val scroll = (fraction.toDouble() * maximum).roundToLong()
        val firstIndex = (scroll / rowPitch * GalleryColumnCount).toInt()
        state.requestScrollToItem(firstIndex, (scroll % rowPitch).toInt())
    }
}

private fun LazyGridState.scrollExtent(photoCount: Int): GalleryScrollExtent? {
    val layout = layoutInfo
    if (layout.totalItemsCount != photoCount) return null
    val height = layout.visibleItemsInfo.maxOfOrNull { it.size.height } ?: return null
    val pitch = height + layout.mainAxisItemSpacing
    val rows = (photoCount.toLong() + GalleryColumnCount - 1) / GalleryColumnCount
    val total = rows * pitch - layout.mainAxisItemSpacing + layout.beforeContentPadding + layout.afterContentPadding
    val maximum = total - layout.viewportSize.height
    return if (pitch > 0 && maximum > 0) GalleryScrollExtent(pitch, maximum) else null
}

@Composable
internal fun GalleryFastScroller(
    photos: List<PhotoEntity>,
    grid: LazyGridState,
    dark: Boolean,
    top: Dp,
    bottom: Dp,
    enabled: Boolean = true,
    onDraggingChanged: (Boolean) -> Unit,
) {
    val extent by remember(grid, photos.size) { derivedStateOf { grid.scrollExtent(photos.size) } }
    val scrollExtent = extent ?: return
    val draggingChanged by rememberUpdatedState(onDraggingChanged)
    var dragFraction by remember(grid) { mutableStateOf<Float?>(null) }
    val dragging = dragFraction != null
    val context = LocalContext.current.applicationContext
    val dateCache = remember(context) { LruCache<PhotoEntity, CaptureDay>(256) }
    val topPhoto by remember(grid, photos) {
        derivedStateOf {
            val layout = grid.layoutInfo
            layout.visibleItemsInfo.asSequence()
                .filter { it.offset.y + it.size.height > layout.viewportStartOffset && it.offset.y < layout.viewportEndOffset }
                .minByOrNull { it.index }
                ?.let { tile -> photos.getOrNull(tile.index)?.takeIf { it.uri == tile.key } }
        }
    }
    val photo = topPhoto
    val indexedDay = photo?.captureTimeMillis?.captureDay()
    val cachedDay = photo?.let(dateCache::get)
    val loadedDay by produceState<CaptureDay?>(null, if (dragging && indexedDay == null && cachedDay == null) photo else null) {
        value = null
        if (dragging && indexedDay == null && cachedDay == null && photo != null) {
            val day = withContext(CaptureWorkers) { CaptureDay(photo, readGalleryCaptureDay(context, photo)) }
            dateCache.put(photo, day)
            value = day
        }
    }
    val date = (indexedDay ?: cachedDay?.day ?: loadedDay?.takeIf { it.photo == photo }?.day)?.let {
        formatFastScrollDate(it, LocalDate.now())
    }
    var lastDate by remember { mutableStateOf("") }
    SideEffect { if (dragging && date != null) lastDate = date }
    val scale by animateFloatAsState(if (dragging) 1f else .87f, tween(130), label = "快滚滑块缩放")
    val opacity by animateFloatAsState(if (dragging) 1f else .83f, tween(130), label = "快滚滑块透明度")
    val density = LocalDensity.current
    var coordinates by remember { mutableStateOf<LayoutCoordinates?>(null) }

    BoxWithConstraints(Modifier.fillMaxSize().padding(
        top = (top - TouchHeight / 2).coerceAtLeast(0.dp),
        bottom = (bottom - TouchHeight / 2).coerceAtLeast(0.dp),
    )) {
        val travel = with(density) { (maxHeight - TouchHeight).toPx() }
        if (travel <= 0f) return@BoxWithConstraints
        val offset = { IntOffset(0, ((dragFraction ?: scrollExtent.fraction(grid)) * travel).roundToInt()) }
        if (!dragging || date != null) {
            Box(Modifier.align(AbsoluteAlignment.TopRight).offset { offset() }
                .height(TouchHeight).padding(end = ThumbWidth + DateGap),
                contentAlignment = Alignment.Center) {
                AnimatedVisibility(
                    visible = dragging && date != null,
                    enter = fadeIn(tween(130)) + slideInHorizontally(tween(130)) { it / 12 },
                    exit = fadeOut(tween(130)) + slideOutHorizontally(tween(130)) { it / 12 },
                ) {
                    Text(
                        if (dragging) date.orEmpty() else lastDate,
                        Modifier.shadow(5.dp, DateShape)
                            .background(StudioColors.Accent, DateShape)
                            .padding(horizontal = 14.dp, vertical = 10.dp),
                        color = StudioColors.OnAccent, fontSize = 14.sp, lineHeight = 19.sp,
                        fontWeight = FontWeight(650), maxLines = 1,
                    )
                }
            }
        }
        Box(
            Modifier.align(AbsoluteAlignment.TopRight).offset { offset() }.size(44.dp, TouchHeight)
                .onGloballyPositioned { coordinates = it }
                .systemGestureExclusion()
                .semantics {
                    contentDescription = "快速浏览照片日期"
                    date?.let { stateDescription = it }
                    progressBarRangeInfo = ProgressBarRangeInfo(dragFraction ?: scrollExtent.fraction(grid), 0f..1f)
                    setProgress {
                        scrollExtent.seek(grid, it.coerceIn(0f, 1f))
                        true
                    }
                }
                .pointerInput(grid, scrollExtent, travel, enabled) {
                    if (!enabled) return@pointerInput
                    try {
                        awaitEachGesture {
                            val down = awaitFirstDown()
                            val hit = coordinates?.takeIf { it.isAttached } ?: return@awaitEachGesture
                            val startY = hit.localToRoot(down.position).y
                            val start = scrollExtent.fraction(grid)
                            var last = start
                            down.consume()
                            dragFraction = start
                            draggingChanged(true)
                            do {
                                val change = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                                if (!change.pressed) break
                                val currentHit = coordinates?.takeIf { it.isAttached } ?: break
                                val delta = currentHit.localToRoot(change.position).y - startY
                                val next = (start + delta / travel).coerceIn(0f, 1f)
                                if (next != last) {
                                    scrollExtent.seek(grid, next)
                                    last = next
                                    dragFraction = next
                                }
                                change.consume()
                            } while (true)
                            dragFraction = null
                            draggingChanged(false)
                        }
                    } finally {
                        dragFraction = null
                        draggingChanged(false)
                    }
                },
            contentAlignment = AbsoluteAlignment.CenterRight,
        ) {
            val ink = galleryControlInk(dark)
            Canvas(Modifier.size(ThumbWidth, ThumbHeight).graphicsLayer {
                transformOrigin = TransformOrigin(1f, .5f)
                scaleX = scale
                scaleY = scale
                alpha = opacity
            }.shadow(4.dp, ThumbShape).background(galleryControlFill(dark), ThumbShape)) {
                val halfGrip = 4.dp.toPx()
                val gap = 4.dp.toPx()
                for (line in -1..1) {
                    val y = center.y + line * gap
                    drawLine(ink.copy(alpha = .75f), Offset(center.x - halfGrip, y), Offset(center.x + halfGrip, y),
                        strokeWidth = 2.dp.toPx(), cap = StrokeCap.Round)
                }
            }
        }
    }
}

private data class CaptureDay(val photo: PhotoEntity, val day: LocalDate?)

internal fun formatFastScrollDate(date: LocalDate, today: LocalDate): String = when (date) {
    today -> "今天"
    today.minusDays(1) -> "昨天"
    today.minusDays(2) -> "前天"
    else -> (if (date.year == today.year) "" else "${date.year}年") + "${date.monthValue}月${date.dayOfMonth}日"
}
