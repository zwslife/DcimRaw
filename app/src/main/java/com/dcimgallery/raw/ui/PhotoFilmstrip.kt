package com.dcimgallery.raw.ui

import android.graphics.Bitmap
import android.util.LruCache
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.rememberSplineBasedDecay
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.rememberScrollableState
import androidx.compose.foundation.gestures.scrollable
import androidx.compose.foundation.gestures.snapping.SnapLayoutInfoProvider
import androidx.compose.foundation.gestures.snapping.snapFlingBehavior
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.layout.LazyLayout
import androidx.compose.foundation.lazy.layout.LazyLayoutItemProvider
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.ScrollAxisRange
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.horizontalScrollAxisRange
import androidx.compose.ui.semantics.scrollBy
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.lerp
import coil.compose.AsyncImage
import coil.imageLoader
import com.dcimgallery.raw.GalleryApp
import com.dcimgallery.raw.core.coil.galleryThumbnail
import com.dcimgallery.raw.core.coil.preferQuick
import com.dcimgallery.raw.core.coil.quickThumbnail
import com.dcimgallery.raw.data.db.PhotoEntity
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.roundToInt
import kotlin.math.sign
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.launch

private val ThumbWidth = 20.dp
internal val FilmstripThumbnailHeight = 36.dp
private val ThumbSpacing = 2.dp
private val OpenSideGap = 9.dp
private const val SnapDuration = 125

/** Persists known filmstrip thumbnail aspect ratios across viewer sessions to avoid frame-0 width jumps. */
private val PersistentFilmstripAspects = LruCache<String, Float>(512)

private fun filmstripAspectCacheKey(photo: PhotoEntity, revision: Long): String =
    "${photo.uri}|${photo.sizeBytes}|${photo.lastModified}|$revision"

private data class ThumbSize(val width: Float, val height: Float, val gap: Float = 0f) {
    val slotWidth: Float get() = width + gap * 2

    fun expandToward(open: ThumbSize, fraction: Float) = ThumbSize(
        width + (open.width - width) * fraction,
        height + (open.height - height) * fraction,
        gap + (open.gap - gap) * fraction,
    )
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun PhotoFilmstrip(
    photos: List<PhotoEntity>,
    pager: PagerState,
    pendingPage: Int?,
    decoded: Map<String, Bitmap>,
    thumbnailEdge: Int,
    enabled: Boolean,
    timeline: VideoTimeline?,
    centerAspectHint: Pair<String, Float>? = null,
    onTravel: (Double) -> Unit,
    onScrub: (Int) -> Unit,
    onSelect: (Int) -> Unit,
) {
    val lastIndex = photos.lastIndex
    val forcedPage by rememberUpdatedState(pendingPage)
    val select by rememberUpdatedState(onSelect)
    val scrub by rememberUpdatedState(onScrub)
    val travel by rememberUpdatedState(onTravel)
    val step = with(LocalDensity.current) { (ThumbWidth + ThumbSpacing).toPx() }
    val rightToLeft = LocalLayoutDirection.current == LayoutDirection.Rtl
    val scope = rememberCoroutineScope()
    val app = LocalContext.current.applicationContext as GalleryApp
    val imageLoader = LocalContext.current.imageLoader
    val revisions by app.photoEdits.thumbnailRevisions.collectAsState()
    val aspects = remember { LruCache<Pair<PhotoEntity, Long>, MutableState<Float?>>(64) }
    val latestAspectHint by rememberUpdatedState(centerAspectHint)
    var stripPosition by remember(photos) { mutableDoubleStateOf(0.0) }
    var tracking by remember(photos) { mutableStateOf(false) }
    var snapIndex by remember(photos) { mutableStateOf<Int?>(null) }
    var scrubbedIndex by remember(photos) { mutableIntStateOf(-1) }
    var widthPx by remember { mutableIntStateOf(0) }
    val expansionAmount = remember { Animatable(1f) }
    val expanding = !tracking || snapIndex != null
    LaunchedEffect(expanding) {
        expansionAmount.animateTo(if (expanding) 1f else 0f,
            tween(if (expanding) SnapDuration else 70, easing = LinearOutSlowInEasing))
    }

    fun pagerPosition(): Double = forcedPage?.toDouble()
        ?: pager.currentPage.toDouble() + pager.currentPageOffsetFraction

    fun position(): Double = (if (tracking) stripPosition else pagerPosition())
        .coerceIn(0.0, lastIndex.toDouble())

    if (timeline == null) PrefetchGalleryThumbnails(photos, thumbnailEdge, ahead = 18, behind = 8) {
        if (widthPx == 0) IntRange.EMPTY else {
            val reach = ceil(widthPx / (2f * step)).toInt()
            val center = floor(position()).toInt()
            (center - reach).coerceAtLeast(0)..(center + reach + 1).coerceAtMost(lastIndex)
        }
    }

    fun settle() {
        if (!tracking) return
        val index = stripPosition.roundToInt().coerceIn(0, lastIndex)
        tracking = false
        snapIndex = null
        scrubbedIndex = -1
        select(index)
    }

    val scrollState = rememberScrollableState { delta ->
        if (delta == 0f) 0f else {
            val previous = position()
            tracking = true
            stripPosition = (previous - delta / step).coerceIn(0.0, lastIndex.toDouble())
            travel(stripPosition)
            ((previous - stripPosition) * step).toFloat()
        }
    }
    val snapLayout = remember(photos, step) {
        object : SnapLayoutInfoProvider {
            override fun calculateApproachOffset(velocity: Float, decayOffset: Float): Float =
                (abs(decayOffset) - step).coerceAtLeast(0f) * decayOffset.sign

            override fun calculateSnapOffset(velocity: Float): Float {
                // The decay carries compact thumbnails. Only the final snap opens its destination.
                val target = stripPosition.roundToInt().coerceIn(0, lastIndex)
                snapIndex = target
                return ((stripPosition - target) * step).toFloat()
            }
        }
    }
    val decay = rememberSplineBasedDecay<Float>()
    val fling = remember(snapLayout, decay) {
        snapFlingBehavior(snapLayout, decay, tween(SnapDuration, easing = LinearOutSlowInEasing))
    }
    val selection = remember(photos) {
        object : NestedScrollConnection {
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                if (source == NestedScrollSource.UserInput) snapIndex = null
                return Offset.Zero
            }

            override suspend fun onPostFling(consumed: Velocity, available: Velocity): Velocity {
                settle()
                return Velocity.Zero
            }
        }
    }
    LaunchedEffect(scrollState, photos) {
        snapshotFlow { tracking && !scrollState.isScrollInProgress }.collectLatest { idle ->
            if (idle) {
                // Accessibility scroll and interrupted input may finish without dispatching a fling.
                withFrameNanos { }
                if (!scrollState.isScrollInProgress) settle()
            }
        }
    }
    LaunchedEffect(photos) {
        snapshotFlow { stripPosition.roundToInt().takeIf { tracking } }
            .filterNotNull().collect { index ->
                if (tracking && index != scrubbedIndex) {
                    scrubbedIndex = index
                    scrub(index)
                }
            }
    }

    val activeIndex by rememberUpdatedState(if (tracking) scrubbedIndex else pendingPage ?: pager.currentPage)
    val enabledForItems by rememberUpdatedState(enabled && timeline == null)
    val scrolling by rememberUpdatedState((tracking && snapIndex == null) || pager.isScrollInProgress)
    val currentTimeline by rememberUpdatedState(timeline)
    val timelineIndex = remember(photos, timeline?.uri) {
        timeline?.uri?.toString()?.let { uri -> photos.indexOfFirst { it.uri == uri } } ?: -1
    }
    val items = remember(photos, thumbnailEdge) {
        val timelineKey = "video-timeline"
        object : LazyLayoutItemProvider {
            override val itemCount: Int get() = photos.size + 1
            override fun getKey(index: Int): Any = if (index == photos.size) timelineKey else photos[index].uri

            @Composable
            override fun Item(index: Int, key: Any) {
                if (key == timelineKey) {
                    Box(Modifier.fillMaxSize()) {
                        currentTimeline?.let { VideoTimelineTrack(it, Modifier.fillMaxSize()) }
                    }
                    return
                }
                val photo = photos[index]
                val revision = revisions[photo.uri] ?: 0
                FilmstripThumbnail(photo, activeIndex == index, enabled = enabledForItems, revision,
                    thumbnailEdge, scrolling,
                    aspect = aspects.aspectState(photo to revision)) {
                    tracking = false
                    snapIndex = null
                    scrubbedIndex = -1
                    select(index)
                }
            }
        }
    }
    // A change in the photo list also moves the extra timeline slot.
    key(items) {
        LazyLayout(
            itemProvider = { items },
            modifier = Modifier.fillMaxWidth().height(44.dp).onSizeChanged { widthPx = it.width }.clipToBounds().selectableGroup()
                .semantics {
                    if (timeline == null) {
                        horizontalScrollAxisRange = ScrollAxisRange({ position().toFloat() },
                            { lastIndex.toFloat() }, reverseScrolling = rightToLeft)
                        scrollBy { x, _ ->
                            if (!enabled || pager.isScrollInProgress || x == 0f) false else {
                                scope.launch { scrollState.scroll { scrollBy(-x) } }
                                true
                            }
                        }
                    }
                }
                .nestedScroll(selection)
                .scrollable(
                    state = scrollState,
                    orientation = Orientation.Horizontal,
                    enabled = enabled && !pager.isScrollInProgress && timeline == null,
                    reverseDirection = rightToLeft,
                    flingBehavior = fling,
                ),
        ) { constraints ->
            val width = constraints.maxWidth
            val height = constraints.maxHeight
            val compact = ThumbSize(ThumbWidth.toPx(), FilmstripThumbnailHeight.toPx())
            val spacing = ThumbSpacing.toPx()
            if (timeline != null && timelineIndex >= 0) {
                val center = timelineIndex
                val bounds = timeline.bounds(width.toFloat(), compact.height, TimelineDistancePerSecond.toPx())
                val gap = lerp(OpenSideGap.toPx(), spacing, timeline.expansion.value) + spacing
                val reach = ceil(width / (2f * step)).toInt() + 2
                val thumbWidth = compact.width.roundToInt().coerceAtLeast(1)
                val thumbHeight = compact.height.roundToInt().coerceIn(1, height.coerceAtLeast(1))
                val visible = ((center - reach).coerceAtLeast(0)..(center + reach).coerceAtMost(lastIndex))
                    .mapNotNull { index ->
                        val x = when {
                            index < center -> bounds.left - gap - compact.width - (center - index - 1) * step
                            index > center -> bounds.right + gap + (index - center - 1) * step
                            else -> return@mapNotNull null
                        }.roundToInt()
                        if (x >= width || x + thumbWidth <= 0) return@mapNotNull null
                        x to measure(index, Constraints.fixed(thumbWidth, thumbHeight)).single()
                    }
                val track = measure(photos.size, Constraints.fixed(width, height)).single()
                return@LazyLayout layout(width, height) {
                    // Video time always runs left to right, including next to an RTL photo list.
                    visible.forEach { (x, item) -> item.place(x, (height - item.height) / 2) }
                    track.place(0, 0)
                }
            }
            val position = position()
            val left = floor(position).toInt()
            val right = (left + 1).coerceAtMost(lastIndex)
            val progress = (position - left).toFloat()
            fun openSize(index: Int): ThumbSize {
                val photo = photos[index]
                val revision = revisions[photo.uri] ?: 0L
                val cacheKey = filmstripAspectCacheKey(photo, revision)
                val stateRatio = aspects.aspectState(photo to revision).value
                val hintedRatio = latestAspectHint?.takeIf { it.first == photo.uri }?.second
                val memRatio = if (stateRatio == null && hintedRatio == null) {
                    val full = photo.galleryThumbnail(thumbnailEdge, revision)
                    val memBmp = imageLoader.memoryCache?.get(full.memoryKey)?.bitmap
                        ?: imageLoader.memoryCache?.get(full.quickThumbnail().memoryKey)?.bitmap
                    memBmp?.takeIf { it.width > 0 && it.height > 0 }?.let { it.width.toFloat() / it.height }
                } else null
                val resolved = stateRatio
                    ?: PersistentFilmstripAspects.get(cacheKey)
                    ?: hintedRatio
                    ?: memRatio
                    ?: decoded[photo.uri]?.takeIf { revision == 0L && it.width > 0 && it.height > 0 }?.let {
                        it.width.toFloat() / it.height
                    }
                    ?: 1f
                if (resolved != 1f || stateRatio != null || hintedRatio != null || memRatio != null) {
                    PersistentFilmstripAspects.put(cacheKey, resolved)
                }
                val ratio = resolved.coerceIn(0.4f, 2.5f)
                val openWidth = minOf(compact.height * ratio, width * .55f)
                val openHeight = openWidth / ratio
                return ThumbSize(openWidth, openHeight, OpenSideGap.toPx())
            }

            val expansion = progress * progress * (3f - 2f * progress)
            val amount = expansionAmount.value
            fun size(index: Int, share: Float): ThumbSize {
                val fraction = if (tracking && snapIndex != null) {
                    if (snapIndex == index) amount else 0f
                } else share * amount
                return if (fraction == 0f) compact else compact.expandToward(openSize(index), fraction)
            }
            val leadingSize = size(left, 1f - expansion)
            val trailingSize = if (left == right) leadingSize else size(right, expansion)
            val distance = (leadingSize.slotWidth + trailingSize.slotWidth) / 2 + spacing
            val leadingCenter = width / 2f - progress * distance
            val trailingCenter = leadingCenter + distance
            val reach = ceil(width / (2f * step)).toInt() + 2
            val visible = ((left - reach).coerceAtLeast(0)..(right + reach).coerceAtMost(lastIndex))
                .mapNotNull { index ->
                    val thumb = when (index) {
                        left -> leadingSize
                        right -> trailingSize
                        else -> compact
                    }
                    val center = when {
                        index < left -> leadingCenter - (leadingSize.slotWidth + compact.width) / 2 -
                            spacing - (left - index - 1) * step
                        index == left -> leadingCenter
                        index == right -> trailingCenter
                        else -> trailingCenter + (trailingSize.slotWidth + compact.width) / 2 +
                            spacing + (index - right - 1) * step
                    }
                    val x = (center - thumb.width / 2).roundToInt()
                    val itemWidth = thumb.width.roundToInt().coerceAtLeast(1)
                    if (x >= width || x + itemWidth <= 0) return@mapNotNull null
                    val itemHeight = thumb.height.roundToInt().coerceIn(1, height.coerceAtLeast(1))
                    val placeable = measure(index, Constraints.fixed(itemWidth, itemHeight)).single()
                    x to placeable
                }
            layout(width, height) {
                visible.forEach { (x, item) -> item.placeRelative(x, (height - item.height) / 2) }
            }
        }
    }
}

private fun LruCache<Pair<PhotoEntity, Long>, MutableState<Float?>>.aspectState(key: Pair<PhotoEntity, Long>): MutableState<Float?> =
    get(key) ?: mutableStateOf(PersistentFilmstripAspects.get(filmstripAspectCacheKey(key.first, key.second)))
        .also { put(key, it) }

@Composable
private fun FilmstripThumbnail(
    photo: PhotoEntity,
    selected: Boolean,
    enabled: Boolean,
    revision: Long,
    edge: Int,
    scrolling: Boolean,
    aspect: MutableState<Float?>,
    onSelect: () -> Unit,
) {
    val context = LocalContext.current
    val request = remember(context, photo, revision, edge, scrolling) {
        val full = photo.galleryThumbnail(edge, revision)
        val model = if (scrolling) full.preferQuick(context.imageLoader.memoryCache) else full
        model.request(context, placeholder = full.quickThumbnail())
    }
    Box(Modifier.fillMaxSize().clip(RoundedCornerShape(4.dp)).background(StudioColors.Tint)
        .selectable(selected, enabled = enabled, role = Role.Button, onClick = onSelect)
        .semantics { contentDescription = photo.displayName }) {
        AsyncImage(request, contentDescription = null, contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize(), onSuccess = {
                val drawable = it.result.drawable
                if (drawable.intrinsicWidth > 0 && drawable.intrinsicHeight > 0) {
                    val ratio = drawable.intrinsicWidth.toFloat() / drawable.intrinsicHeight
                    PersistentFilmstripAspects.put(filmstripAspectCacheKey(photo, revision), ratio)
                    aspect.value = ratio
                }
            })
    }
}
