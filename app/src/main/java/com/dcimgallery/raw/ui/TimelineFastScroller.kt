package com.dcimgallery.raw.ui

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
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.shape.AbsoluteRoundedCornerShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.systemGestureExclusion
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.AbsoluteAlignment
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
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
import kotlin.math.roundToInt

private val TimelineThumbWidth = 26.dp
private val TimelineThumbHeight = 42.dp
private val TimelineTouchHeight = 48.dp
private val TimelineBubbleGap = 12.dp
private val TimelineThumbShape = AbsoluteRoundedCornerShape(topLeft = 14.dp, bottomLeft = 14.dp)
private val TimelineBubbleShape = RoundedCornerShape(14.dp)

@Composable
internal fun TimelineFastScroller(
    itemLabels: List<String>,
    listState: LazyListState,
    dark: Boolean,
    top: Dp,
    bottom: Dp,
    enabled: Boolean = true,
    onDraggingChanged: (Boolean) -> Unit,
) {
    val totalCount = itemLabels.size
    val scrollable by remember(listState, totalCount) {
        derivedStateOf {
            val layout = listState.layoutInfo
            totalCount > 2 && layout.totalItemsCount >= totalCount &&
                (listState.canScrollForward || listState.canScrollBackward)
        }
    }
    if (!scrollable) return

    val draggingChanged by rememberUpdatedState(onDraggingChanged)
    var dragFraction by remember(listState) { mutableStateOf<Float?>(null) }
    val dragging = dragFraction != null

    val currentFraction by remember(listState, totalCount) {
        derivedStateOf {
            val maxIndex = (totalCount - 1).coerceAtLeast(1)
            val visible = listState.layoutInfo.visibleItemsInfo
            val first = visible.firstOrNull()
            val intra = if (first != null && first.size > 0) {
                (listState.firstVisibleItemScrollOffset.toFloat() / first.size).coerceIn(0f, 1f)
            } else 0f
            ((listState.firstVisibleItemIndex + intra) / maxIndex).coerceIn(0f, 1f)
        }
    }

    val activeLabel by remember(listState, itemLabels, dragFraction) {
        derivedStateOf {
            if (itemLabels.isEmpty()) ""
            else {
                val idx = dragFraction?.let { (it * (itemLabels.lastIndex)).roundToInt() }
                    ?: listState.firstVisibleItemIndex
                itemLabels[idx.coerceIn(0, itemLabels.lastIndex)]
            }
        }
    }
    var lastLabel by remember { mutableStateOf("") }
    SideEffect { if (dragging && activeLabel.isNotEmpty()) lastLabel = activeLabel }

    val scale by animateFloatAsState(if (dragging) 1f else .87f, tween(130), label = "时间轴快滚缩放")
    val opacity by animateFloatAsState(if (dragging) 1f else .80f, tween(130), label = "时间轴快滚透明度")
    val density = LocalDensity.current
    var coordinates by remember { mutableStateOf<LayoutCoordinates?>(null) }

    fun seekTo(fraction: Float) {
        val targetIndex = (fraction * itemLabels.lastIndex).roundToInt().coerceIn(0, itemLabels.lastIndex)
        listState.requestScrollToItem(targetIndex)
    }

    BoxWithConstraints(
        Modifier
            .fillMaxSize()
            .padding(
                top = (top - TimelineTouchHeight / 2).coerceAtLeast(0.dp),
                bottom = (bottom - TimelineTouchHeight / 2).coerceAtLeast(0.dp),
            ),
    ) {
        val travel = with(density) { (maxHeight - TimelineTouchHeight).toPx() }
        if (travel <= 0f) return@BoxWithConstraints
        val fraction = dragFraction ?: currentFraction
        val offset = { IntOffset(0, (fraction * travel).roundToInt()) }

        Box(
            Modifier
                .align(AbsoluteAlignment.TopRight)
                .offset { offset() }
                .height(TimelineTouchHeight)
                .padding(end = TimelineThumbWidth + TimelineBubbleGap),
            contentAlignment = Alignment.Center,
        ) {
            AnimatedVisibility(
                visible = dragging && activeLabel.isNotEmpty(),
                enter = fadeIn(tween(130)) + slideInHorizontally(tween(130)) { it / 12 },
                exit = fadeOut(tween(130)) + slideOutHorizontally(tween(130)) { it / 12 },
            ) {
                Text(
                    text = if (dragging) activeLabel else lastLabel,
                    modifier = Modifier
                        .shadow(5.dp, TimelineBubbleShape)
                        .background(AlbumGold, TimelineBubbleShape)
                        .padding(horizontal = 14.dp, vertical = 9.dp),
                    color = AlbumAccentInk,
                    fontSize = 13.5.sp,
                    lineHeight = 18.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                )
            }
        }

        Box(
            Modifier
                .align(AbsoluteAlignment.TopRight)
                .offset { offset() }
                .size(44.dp, TimelineTouchHeight)
                .onGloballyPositioned { coordinates = it }
                .systemGestureExclusion()
                .semantics {
                    contentDescription = "快速定位时间轴年月"
                    if (activeLabel.isNotEmpty()) stateDescription = activeLabel
                    progressBarRangeInfo = ProgressBarRangeInfo(fraction, 0f..1f)
                    setProgress {
                        seekTo(it.coerceIn(0f, 1f))
                        true
                    }
                }
                .pointerInput(listState, itemLabels.size, travel, enabled) {
                    if (!enabled) return@pointerInput
                    try {
                        awaitEachGesture {
                            val down = awaitFirstDown()
                            val hit = coordinates?.takeIf { it.isAttached } ?: return@awaitEachGesture
                            val startY = hit.localToRoot(down.position).y
                            val start = currentFraction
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
                                    seekTo(next)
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
            Canvas(
                Modifier
                    .size(TimelineThumbWidth, TimelineThumbHeight)
                    .graphicsLayer {
                        transformOrigin = TransformOrigin(1f, .5f)
                        scaleX = scale
                        scaleY = scale
                        alpha = opacity
                    }
                    .shadow(4.dp, TimelineThumbShape)
                    .background(galleryControlFill(dark), TimelineThumbShape),
            ) {
                val halfGrip = 4.dp.toPx()
                val gap = 4.dp.toPx()
                for (line in -1..1) {
                    val y = center.y + line * gap
                    drawLine(
                        color = ink.copy(alpha = .75f),
                        start = Offset(center.x - halfGrip, y),
                        end = Offset(center.x + halfGrip, y),
                        strokeWidth = 2.dp.toPx(),
                        cap = StrokeCap.Round,
                    )
                }
            }
        }
    }
}
