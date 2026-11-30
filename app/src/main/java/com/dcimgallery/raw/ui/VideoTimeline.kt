package com.dcimgallery.raw.ui

import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.net.Uri
import androidx.compose.animation.core.AnimationState
import androidx.compose.animation.core.animateDecay
import androidx.compose.animation.core.exponentialDecay
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.FlingBehavior
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.ScrollScope
import androidx.compose.foundation.gestures.rememberScrollableState
import androidx.compose.foundation.gestures.scrollable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.util.lerp
import com.dcimgallery.raw.core.media.readScaledVideoFrame
import com.dcimgallery.raw.core.geometry.PhotoGeometry
import com.dcimgallery.raw.core.media.videoTime
import com.dcimgallery.raw.ui.theme.LocalDarkAppearance
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal val TimelineDistancePerSecond = 38.dp
private const val ThumbnailEdge = 192
private const val ScrubPictureEdge = 448
private const val ScrubPictureInterval = 240
private const val ScrubPictureLimit = 6

private class TimelineFrame(val bitmap: Bitmap) {
    val image = bitmap.asImageBitmap()
}

internal class VideoTimeline(
    val uri: Uri,
    val playback: GalleryVideoPlayback,
    val duration: Int,
    val poster: Bitmap?,
    val expansion: State<Float>,
) {
    val sampleMs = (duration / 4).coerceIn(100, 1800)
    val lastFrame = ((duration - 1) / sampleMs).coerceAtLeast(0)
    private val thumbnails = mutableStateMapOf<Int, TimelineFrame>()
    private val scrubPictures = mutableStateMapOf<Int, Bitmap>()
    private val posterImage = poster?.asImageBitmap()
    private val ratio = poster?.let { it.width.toFloat() / it.height } ?: playback.dimensions.let {
        if (it.width > 0 && it.height > 0) it.width.toFloat() / it.height else 1f
    }

    private fun posterWidth(viewport: Float, height: Float) = minOf(height * ratio, viewport * .55f)
    fun pixelsPerMs(viewport: Float, height: Float, distancePerSecond: Float): Float =
        maxOf(distancePerSecond / 1000f, posterWidth(viewport, height) / duration)

    fun bounds(viewport: Float, thumbnailHeight: Float, distancePerSecond: Float): TimelineBounds {
        val posterWidth = posterWidth(viewport, thumbnailHeight)
        val scale = pixelsPerMs(viewport, thumbnailHeight, distancePerSecond)
        val reveal = expansion.value
        val settledStart = viewport / 2f - playback.position * scale
        val start = lerp((viewport - posterWidth) / 2f, settledStart, reveal)
        val fullWidth = duration * scale
        // Keep the visible reveal at the same pace on long clips whose full track is off-screen.
        val width = if (reveal < 1f) {
            val visibleTarget = minOf(fullWidth, maxOf(posterWidth, viewport * 1.05f - settledStart))
            lerp(posterWidth, visibleTarget, reveal)
        } else fullWidth
        return TimelineBounds(
            start, start + width,
            lerp(posterWidth / ratio, thumbnailHeight, reveal), scale,
        )
    }

    fun sampleTime(index: Int) = (index * sampleMs).coerceAtMost(duration - 1)
    fun sampleIndex(position: Int) = (position / sampleMs).coerceIn(0, lastFrame)
    fun scrubPictureTime(): Int? = if (playback.scrubbing) {
        val bucket = ((playback.position.toLong() + ScrubPictureInterval / 2) / ScrubPictureInterval) * ScrubPictureInterval
        bucket.coerceIn(0, duration - 1L).toInt()
    } else null

    fun hasThumbnail(index: Int) = index in thumbnails
    fun hasScrubPicture(time: Int) = time in scrubPictures
    fun thumbnail(index: Int) = thumbnails[index]?.image

    fun retainThumbnails(range: IntRange) {
        thumbnails.keys.filterNot(range::contains).forEach(thumbnails::remove)
    }

    fun storeThumbnail(index: Int, bitmap: Bitmap) {
        thumbnails[index] = TimelineFrame(bitmap)
    }

    fun storeScrubPicture(time: Int, bitmap: Bitmap) {
        scrubPictures[time] = bitmap
        if (scrubPictures.size > ScrubPictureLimit) {
            scrubPictures.keys.maxByOrNull { abs(it - playback.position) }?.let(scrubPictures::remove)
        }
    }

    fun fallbackStripImage(): ImageBitmap? {
        val index = sampleIndex(playback.position)
        return thumbnail(index) ?: thumbnails.entries.minByOrNull { abs(it.key - index) }?.value?.image ?: posterImage
    }

    fun nearestScrubPicture(): Bitmap? {
        val position = playback.position
        val scrub = scrubPictures.entries.minByOrNull { abs(it.key - position) }
        val strip = thumbnails.entries.minByOrNull { abs(sampleTime(it.key) - position) }
        return if (scrub != null && (strip == null || abs(scrub.key - position) <= abs(sampleTime(strip.key) - position))) {
            scrub.value
        } else strip?.value?.bitmap
    }
}

internal data class TimelineBounds(val left: Float, val right: Float, val height: Float, val pixelsPerMs: Float)

@Composable
internal fun VideoTimelineScrubPicture(timeline: VideoTimeline) {
    if (!timeline.playback.showingScrubPicture) return
    val picture by remember(timeline) { derivedStateOf { timeline.nearestScrubPicture() } }
    picture?.let { PhotoGeometryViewport(it, PhotoGeometry(), null, Modifier.fillMaxSize()) }
}

private data class FrameWindow(val center: Int, val range: IntRange, val scrubTime: Int?, val settling: Boolean)

@Composable
internal fun VideoTimelineReadout(timeline: VideoTimeline, ink: Color) {
    val playback = timeline.playback
    val second by remember(playback) { derivedStateOf { playback.position / 1000L } }
    val fill = galleryControlFill(LocalDarkAppearance.current)
    val muted = if (LocalDarkAppearance.current) Color(0xFFB9BAC3) else Color(0xFF65676D)
    val timeStyle = TextStyle(fontSize = 14.sp, fontWeight = FontWeight.Medium, fontFeatureSettings = "tnum")
    Box(Modifier.height(44.dp).studioPressable(onClick = playback::toggle), contentAlignment = Alignment.Center) {
        Row(Modifier.height(32.dp).galleryGlass(fill).padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            StudioIcon(if (playback.playing) StudioSymbol.Pause else StudioSymbol.Play, Modifier.size(16.dp),
                label = if (playback.playing) "时间轴暂停" else "时间轴播放", tint = ink)
            Row(horizontalArrangement = Arrangement.spacedBy(3.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(videoTime(second * 1000), color = ink, style = timeStyle, maxLines = 1)
                Text("/ ${videoTime(timeline.duration.toLong())}", color = muted, style = timeStyle, maxLines = 1)
            }
        }
    }
}

@Composable
internal fun VideoTimelineTrack(timeline: VideoTimeline, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val playback = timeline.playback
    val density = LocalDensity.current
    val thumbnailHeight = with(density) { FilmstripThumbnailHeight.toPx() }
    val distancePerSecond = with(density) { TimelineDistancePerSecond.toPx() }
    var viewport by remember(timeline.uri) { mutableIntStateOf(0) }
    val poster = remember(timeline.poster) { timeline.poster?.asImageBitmap() }
    val tint = StudioColors.Tint

    LaunchedEffect(context, timeline, thumbnailHeight, distancePerSecond) {
        val retriever = runCatching { MediaMetadataRetriever() }.getOrNull() ?: return@LaunchedEffect
        try {
            val opened = withContext(Dispatchers.IO) {
                runCatching { retriever.setDataSource(context, timeline.uri) }.isSuccess
            }
            if (!opened) return@LaunchedEffect
            coroutineScope {
                // One native decode runs at a time. While it is busy, keep only the latest playhead request.
                val windows = Channel<FrameWindow>(Channel.CONFLATED)
                launch {
                    snapshotFlow {
                        if (viewport <= 0) return@snapshotFlow null
                        val scale = timeline.pixelsPerMs(viewport.toFloat(), thumbnailHeight, distancePerSecond)
                        val center = timeline.sampleIndex(playback.position)
                        val reach = ceil(viewport / (2f * scale * timeline.sampleMs)).toInt() + 2
                        FrameWindow(center, (center - reach).coerceAtLeast(0)..(center + reach).coerceAtMost(timeline.lastFrame),
                            timeline.scrubPictureTime(), playback.showingScrubPicture && !playback.scrubbing)
                    }.filterNotNull().collect { windows.trySend(it) }
                }
                val failedThumbnails = HashSet<Int>()
                val failedScrubPictures = HashSet<Int>()
                var retained: IntRange = IntRange.EMPTY
                var request = windows.receive()
                while (isActive) {
                    request = windows.tryReceive().getOrNull() ?: request
                    val range = (request.range.first - 6)..(request.range.last + 6)
                    if (range != retained) {
                        timeline.retainThumbnails(range)
                        failedThumbnails.removeAll { it !in range }
                        retained = range
                    }
                    val preview = request.scrubTime?.takeUnless {
                        timeline.hasScrubPicture(it) || it in failedScrubPictures
                    }
                    val index = if (preview != null || request.settling) null else request.range
                        .filterNot { timeline.hasThumbnail(it) || it in failedThumbnails }
                        .minByOrNull { abs(it - request.center) }
                    if (preview == null && index == null) {
                        request = windows.receive()
                        continue
                    }
                    val time = preview ?: timeline.sampleTime(checkNotNull(index))
                    val edge = if (preview == null) ThumbnailEdge else ScrubPictureEdge
                    val frame = withContext(Dispatchers.IO) {
                        runCatching {
                            retriever.readScaledVideoFrame(time * 1000L, MediaMetadataRetriever.OPTION_CLOSEST, edge)
                        }.getOrNull()
                    }
                    if (preview != null) {
                        failedScrubPictures.removeAll { abs(it - time) > 3000 }
                        if (frame != null) timeline.storeScrubPicture(time, frame) else failedScrubPictures.add(time)
                    } else {
                        val slot = checkNotNull(index)
                        if (frame != null) timeline.storeThumbnail(slot, frame) else failedThumbnails.add(slot)
                    }
                }
            }
        } finally {
            withContext(NonCancellable + Dispatchers.IO) {
                runCatching { retriever.release() }
            }
        }
    }

    val progressSeconds by remember(playback) { derivedStateOf {
        if (playback.position == timeline.duration) timeline.duration / 1000f
        else (playback.position / 1000).toFloat()
    } }
    val scroll = rememberScrollableState { delta ->
        val scale = timeline.pixelsPerMs(viewport.toFloat(), thumbnailHeight, distancePerSecond)
        playback.scrollScrubBy(delta, scale)
    }
    val maxVelocity = with(density) { 2600.dp.toPx() }
    val minVelocity = with(density) { 48.dp.toPx() }
    val fling = remember(maxVelocity, minVelocity) {
        val decay = exponentialDecay<Float>(frictionMultiplier = .55f, absVelocityThreshold = minVelocity)
        object : FlingBehavior {
            override suspend fun ScrollScope.performFling(initialVelocity: Float): Float {
                if (abs(initialVelocity) < minVelocity) return 0f
                var last = 0f
                AnimationState(0f, initialVelocity.coerceIn(-maxVelocity, maxVelocity)).animateDecay(decay) {
                    val step = value - last
                    last = value
                    if (abs(step - scrollBy(step)) > .5f) cancelAnimation()
                }
                return 0f
            }
        }
    }
    LaunchedEffect(playback, scroll) {
        snapshotFlow { playback.scrubbing && !scroll.isScrollInProgress }.collectLatest { idle ->
            if (idle) {
                withFrameNanos { }
                if (!scroll.isScrollInProgress) playback.endScrub()
            }
        }
    }
    DisposableEffect(playback) { onDispose { playback.endScrub() } }
    Canvas(modifier
        .onSizeChanged { viewport = it.width }
        .semantics {
            contentDescription = "视频时间轴"
            progressBarRangeInfo = ProgressBarRangeInfo(progressSeconds, 0f..timeline.duration / 1000f)
            setProgress { value -> playback.seek((value * 1000).roundToInt()); true }
        }
        .scrollable(scroll, Orientation.Horizontal, enabled = viewport > 0, flingBehavior = fling)) {
        val bounds = timeline.bounds(size.width, thumbnailHeight, distancePerSecond)
        val top = (size.height - bounds.height) / 2
        val bottom = top + bounds.height
        val reveal = timeline.expansion.value
        val corner = 4.dp.toPx()
        val clipped = Rect(bounds.left.coerceAtLeast(-corner), top, bounds.right.coerceAtMost(size.width + corner), bottom)
        if (clipped.width > 0f) {
            clipPath(Path().apply { addRoundRect(RoundRect(clipped, CornerRadius(corner))) }) {
                drawRect(tint)
                if (reveal < 1f && poster != null) drawTimelineFrame(poster, bounds.left, top, bounds.right, bottom)
                val cellWidth = bounds.pixelsPerMs * timeline.sampleMs
                val first = floor((0f - bounds.left) / cellWidth).toInt().coerceAtLeast(0)
                val last = ceil((size.width - bounds.left) / cellWidth).toInt().coerceAtMost(timeline.lastFrame)
                val fallback = timeline.fallbackStripImage()
                for (index in first..last) {
                    val x = bounds.left + index * cellWidth
                    if (x >= bounds.right) break
                    val frame = timeline.thumbnail(index) ?: fallback ?: continue
                    val alpha = (reveal * 1.6f).coerceAtMost(1f)
                    drawTimelineFrame(frame, x, top, minOf(x + cellWidth, bounds.right), bottom, alpha)
                }
            }
        }
        if (reveal > 0f) {
            val x = size.width / 2
            val start = Offset(x, top + 3.dp.toPx())
            val end = Offset(x, bottom - 3.dp.toPx())
            drawLine(Color.Black.copy(alpha = .35f * reveal), start, end, 4.dp.toPx(), StrokeCap.Round)
            drawLine(Color.White.copy(alpha = reveal), start, end, 2.dp.toPx(), StrokeCap.Round)
        }
    }
}

private fun DrawScope.drawTimelineFrame(
    frame: ImageBitmap, left: Float, top: Float, right: Float, bottom: Float, alpha: Float = 1f,
) {
    val width = right.roundToInt() - left.roundToInt()
    val height = bottom.roundToInt() - top.roundToInt()
    if (width <= 0 || height <= 0) return
    val scale = maxOf(width.toFloat() / frame.width, height.toFloat() / frame.height)
    val sourceWidth = (width / scale).roundToInt().coerceIn(1, frame.width)
    val sourceHeight = (height / scale).roundToInt().coerceIn(1, frame.height)
    drawImage(frame, srcOffset = IntOffset((frame.width - sourceWidth) / 2, (frame.height - sourceHeight) / 2),
        srcSize = IntSize(sourceWidth, sourceHeight), dstOffset = IntOffset(left.roundToInt(), top.roundToInt()),
        dstSize = IntSize(width, height), alpha = alpha)
}
