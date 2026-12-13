package com.dcimgallery.raw.ui

import android.net.Uri
import android.util.LruCache
import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Shader
import android.graphics.drawable.BitmapDrawable
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.changedToUp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.imageLoader
import com.dcimgallery.raw.core.coil.GalleryThumbnail
import com.dcimgallery.raw.core.coil.galleryPhotoRevision
import com.dcimgallery.raw.core.coil.galleryThumbnail
import com.dcimgallery.raw.core.coil.quickThumbnail
import com.dcimgallery.raw.core.geometry.PhotoGeometry
import com.dcimgallery.raw.core.exif.ExifInfo
import com.dcimgallery.raw.data.db.isVideo
import kotlinx.coroutines.CoroutineStart
import com.dcimgallery.raw.data.db.PhotoEntity
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.sign
import kotlin.math.tanh

internal const val TicketPreviewEdge = 768

internal fun ExifInfo.ticketSettings() = listOfNotNull(
    focal?.substringBefore("（"), aperture, exposure?.replace("″", "s"), iso,
).filter { it.isNotBlank() }.joinToString("  ·  ")

internal class TicketTransition {
    var progress by mutableFloatStateOf(0f)
    var entering by mutableStateOf(true)
    var leaving by mutableStateOf(false)
    var settling by mutableStateOf(false)

    fun settle(scope: CoroutineScope, open: Boolean, done: () -> Unit = {}) {
        if (settling) return
        settling = true
        leaving = !open
        entering = false
        val target = if (open) 1f else 0f
        val duration = (130 + 190 * abs(target - progress)).toInt()
        scope.launch {
            animate(progress, target, animationSpec = tween(duration)) { value, _ -> progress = value }
            settling = false
            leaving = false
            done()
        }
    }
}

internal class TicketImage(val bitmap: Bitmap, val geometry: PhotoGeometry = PhotoGeometry()) {
    val frame = geometry.frame(bitmap.width, bitmap.height)
    val shader = BitmapShader(bitmap, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
}

// Cache rendered prints by file version, edit revision and display size.
// Keep only the front print on the full decode path, even during rapid swipes.
private class TicketDetails : LruCache<GalleryThumbnail, TicketImage>(32 * 1024 * 1024) {
    override fun sizeOf(key: GalleryThumbnail, value: TicketImage) = value.bitmap.allocationByteCount
}

@Composable
private fun ticketImage(
    photo: PhotoEntity,
    front: Boolean,
    displayEdge: Int,
    details: TicketDetails,
    session: QuickSortSession,
    transition: TicketTransition,
    load: suspend (PhotoEntity, Int) -> Bitmap?,
    frame: (PhotoEntity) -> TicketImage?,
): TicketImage? {
    val revision = galleryPhotoRevision(photo.uri)
    val model = remember(photo, revision) { photo.galleryThumbnail(TicketPreviewEdge, revision) }
    val full = remember(model, displayEdge) { model.copy(edge = displayEdge) }
    val preview = ticketPreview(model, frame)
    if (!front || photo.isVideo) return details.get(full) ?: preview
    val detail by key(full) {
        produceState(details.get(full)) {
            if (value != null) return@produceState
            // Skip photos passed over in a burst. Cancellation also drops any
            // late result for a different URI before it can reach the canvas.
            delay(120)
            if (transition.leaving) return@produceState
            snapshotFlow { !transition.entering && session.horizontalDrag == 0f &&
                session.verticalDrag == 0f }.first { it }
            val bitmap = try {
                load(photo, displayEdge)
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (_: Exception) {
                null
            } ?: return@produceState
            // Decode alongside the outgoing animation, but never swap an
            // in-flight texture or a partially cropped transition frame.
            snapshotFlow { session.outgoing.isEmpty() && session.y == 0f && session.x == 0f &&
                transition.progress == 1f && !transition.leaving }.first { it }
            val image = TicketImage(bitmap)
            details.put(full, image)
            value = image
        }
    }
    return detail ?: preview
}

@Composable
private fun ticketPreview(model: GalleryThumbnail, frame: (PhotoEntity) -> TicketImage?): TicketImage? {
    val context = LocalContext.current
    val loader = context.imageLoader
    val ready = remember(model) {
        frame(model.photo) ?: loader.memoryCache?.get(model.memoryKey)?.bitmap?.let(::TicketImage)
    }
    if (ready != null) return ready
    val image by key(model) {
        val placeholder = remember { loader.memoryCache?.get(model.quickThumbnail().memoryKey)?.bitmap?.let(::TicketImage) }
        produceState(placeholder) {
            val result = loader.execute(model.request(context))
            (result.drawable as? BitmapDrawable)?.bitmap?.let { value = TicketImage(it) }
        }
    }
    return image
}

@Composable
internal fun QuickSortScreen(
    session: QuickSortSession,
    transition: TicketTransition,
    background: Color,
    onExit: () -> Unit,
    loadOriginal: suspend (PhotoEntity, Int) -> Bitmap?,
    settings: suspend (PhotoEntity) -> String,
    frame: (PhotoEntity) -> TicketImage?,
) {
    val scope = rememberCoroutineScope()
    val exit by rememberUpdatedState(onExit)
    val density = LocalDensity.current
    val navigation = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    BoxWithConstraints(Modifier.fillMaxSize().drawBehind {
        drawRect(lerp(background, Color(0xFFF8F7F4), transition.progress))
    }) {
        val button = (maxHeight * .078f).coerceIn(50.dp, 64.dp)
        val bottom = maxOf(navigation, minOf(maxHeight * .0625f, 56.dp))
        val gap = (maxHeight * .03f).coerceIn(18.dp, 32.dp)
        val layout = with(density) {
            TicketLayout(maxWidth.toPx(), maxHeight.toPx(), (button + bottom + gap).toPx())
        }
        val painter = remember { TicketPainter() }
        val details = remember(session) { TicketDetails() }
        val displayEdge = maxOf(layout.width, layout.height).toInt().coerceIn(1600, 3072)
        val current = session.current
        val context = LocalContext.current
        val player = remember(current?.uri, context) {
            current?.takeIf { it.isVideo }?.let { GalleryVideoPlayback(context, Uri.parse(it.uri)) }
        }
        val centered by remember(session, transition) {
            derivedStateOf {
                transition.progress == 1f && !transition.leaving && !transition.settling &&
                    session.outgoing.isEmpty() && session.x == 0f && session.y == 0f && session.lift == 0f
            }
        }
        // Capture once at drag start. From here the moving video uses the
        // exact same transforms, clipping and stacking order as a photo.
        var still by remember(session) { mutableStateOf<Pair<String, TicketImage>?>(null) }
        val freeze by rememberUpdatedState {
            if (player?.requested == true && current != null) {
                player.pause()
                player.snapshot()?.let { still = current.uri to TicketImage(it) }
            }
        }
        val tap by rememberUpdatedState {
            if (centered && player != null) player.toggle()
        }
        BackHandler(enabled = player?.requested == true && centered) {
            freeze()
            exit()
        }
        val summary = current == null && !transition.leaving
        val tickets = if (current == null && transition.leaving) {
            listOfNotNull(session.lastTicket?.let { session.cursor to it })
        } else session.visible()
        val flights = session.outgoing
        val visible = buildList {
            for (i in 0 until tickets.size + flights.size) {
                val flight = flights.getOrNull(i - tickets.size)
                val ticket = flight?.ticket ?: tickets[i].second
                if (flight != null && transition.leaving) continue
                val index = if (flight == null) tickets[i].first else -1
                key(ticket.photo.uri) {
                    val image = ticketImage(ticket.photo, ticket.photo.uri == current?.uri, displayEdge,
                        details, session, transition, loadOriginal, frame)
                    val info = remember(ticket) { mutableStateOf("") }
                    if (flight == null && !ticket.photo.isVideo && abs(index - session.cursor) <= 1) {
                        LaunchedEffect(ticket) { info.value = settings(ticket.photo) }
                    }
                    val label = remember(ticket, info.value) { TicketLabel(ticket, session.total, info.value) }
                    val frozen = still?.takeIf { it.first == ticket.photo.uri }?.second
                    add(VisibleTicket(index, label, frozen ?: image, flight))
                }
            }
        }
        if (summary) {
            Column(Modifier.align(Alignment.Center), horizontalAlignment = Alignment.CenterHorizontally) {
                Text("整理完成", fontSize = 30.sp, color = Color(0xFF211F1E))
                Text("收藏 ${session.favorites().size} 张 · 待删除 ${session.deletions().size} 张",
                    Modifier.padding(vertical = 18.dp), color = Color(0xFF77716B))
                Text("完成", Modifier.background(Color(0xFFFFDA58), CircleShape)
                    .clickable { exit() }.padding(horizontal = 24.dp, vertical = 12.dp), color = Color(0xFF211F1E))
            }
        }
        Canvas(Modifier.fillMaxSize()) {
            painter.draw(drawContext.canvas.nativeCanvas, layout, session, visible, transition.progress)
        }
        if (player != null && !transition.leaving) key(player) {
            val poster = visible.firstOrNull { it.index == session.cursor }?.image?.bitmap
            TicketVideo(player, layout, poster, centered)
        }
        // Keep a single hit target above the native view. A touch only becomes
        // a playback toggle on release if it never acquired a swipe axis.
        if (current != null) Box(Modifier.fillMaxSize().semantics {
            contentDescription = current.displayName + "，左滑收藏，右滑删除，上滑暂放，下滑取回，双指放大退出"
            if (player != null && centered) {
                onClick(if (player.playing) "暂停视频" else "播放视频") { tap(); true }
            }
        }.ticketGestures(session, layout, scope, transition, { tap() }, { freeze() }) { exit() })
        Row(Modifier.align(Alignment.BottomCenter).padding(bottom = bottom).graphicsLayer {
            alpha = transition.progress
            translationY = (1f - transition.progress) * size.height
        },
            horizontalArrangement = Arrangement.spacedBy((maxWidth * .09f).coerceIn(20.dp,42.dp)),
            verticalAlignment = Alignment.CenterVertically) {
            @Composable
            fun control(action: SortAction?, label: String, enabled: Boolean = true, onClick: () -> Unit) {
                val favorite = action == SortAction.Favorite
                val fill = if (favorite) listOf(Color(0xFFFFE67E),Color(0xFFFFD13D)) else listOf(Color.White,Color.White)
                Canvas(Modifier.size(if (action == null) 45.dp else button)
                    .alpha(if (enabled) 1f else .38f)
                    .shadow(6.dp, CircleShape, ambientColor = Color(0x55433622), spotColor = Color(0x55433622))
                    .background(Brush.verticalGradient(fill),CircleShape)
                    .semantics { contentDescription = label }
                    .clickable(enabled = enabled && !transition.settling && !transition.entering, role = Role.Button) {
                        freeze()
                        onClick()
                    }) {
                    painter.icon(drawContext.canvas.nativeCanvas, action, center.x, center.y,
                        (if (action == null) 19.dp else 24.dp).toPx())
                }
            }
            if (current != null) control(SortAction.Favorite, "收藏") { scope.launch { session.choose(SortAction.Favorite) } }
            control(null, "撤销", session.canUndo) { scope.launch { session.undo() } }
            if (current != null) control(SortAction.Delete, "删除") { scope.launch { session.choose(SortAction.Delete) } }
        }
    }
}

private fun Modifier.ticketGestures(
    session: QuickSortSession, layout: TicketLayout, scope: CoroutineScope, transition: TicketTransition,
    onMediaTap: () -> Unit, onDragStart: () -> Unit, exit: () -> Unit,
) = pointerInput(session, layout) {
    val slop = 7.dp.toPx()
    val flickSpeed = .8f * density
    val threshold = minOf(92.dp.toPx(), layout.travel * .19f)
    awaitEachGesture {
        val down = awaitFirstDown()
        if (transition.settling || transition.entering) return@awaitEachGesture
        val start = down.position
        val fromTop = session.canReturn && start.y < layout.peek + 9.dp.toPx() &&
            abs(start.x - layout.width / 2) < layout.width * .27f
        var horizontal: Boolean? = null
        var pinching = false
        var zoom = 1f
        var last = 0f
        var time = down.uptimeMillis
        var speed = 0f
        while (true) {
            val event = awaitPointerEvent()
            if (event.changes.count { it.pressed } > 1) {
                if (!pinching && horizontal == null) onDragStart()
                pinching = true
                zoom *= event.calculateZoom()
                session.drag()
            }
            if (pinching) {
                event.changes.forEach { it.consume() }
                transition.progress = (1f - (zoom - 1f) * 2.5f).coerceIn(0f, 1f)
                if (zoom > 1.13f) { exit(); break }
                if (event.changes.none { it.pressed }) {
                    transition.settle(scope, open = true)
                    break
                }
                continue
            }
            val change = event.changes.firstOrNull { it.id == down.id } ?: break
            if (!change.pressed || change.isConsumed) {
                val released = change.changedToUp()
                val flick = change.uptimeMillis - time < 85 && last.sign * speed > flickSpeed
                scope.launch(start = CoroutineStart.UNDISPATCHED) {
                    when {
                        !released -> session.turn(0)
                        horizontal == null -> {
                            if (fromTop) {
                                onDragStart()
                                session.turn(-1)
                            } else if (start in layout.media && change.position in layout.media) {
                                onMediaTap()
                            }
                        }
                        horizontal == true && (abs(session.horizontalDrag) >= .29f || (flick && abs(session.horizontalDrag) > .13f)) ->
                            session.choose(if (session.horizontalDrag < 0) SortAction.Favorite else SortAction.Delete)
                        session.verticalDrag != 0f && abs(last) > (if (flick) 32.dp.toPx() else threshold) ->
                            session.turn(session.verticalDrag.sign.toInt())
                        else -> session.turn(0)
                    }
                }
                break
            }
            val delta = change.position - start
            if (horizontal == null) {
                if (delta.getDistance() < slop) continue
                onDragStart()
                horizontal = !fromTop && abs(delta.x) > abs(delta.y)
            }
            change.consume()
            val distance = if (horizontal) delta.x else delta.y
            if (change.uptimeMillis > time) speed = (distance - last) / (change.uptimeMillis - time)
            time = change.uptimeMillis
            last = distance
            when {
                horizontal -> session.drag(delta.x / layout.w, dy = (delta.y / layout.h * .36f).coerceIn(-.08f,.08f))
                (delta.y > 0 && !session.canReturn) || (delta.y < 0 && (fromTop || !session.canAdvance)) ->
                    session.drag(dy = if (fromTop) 0f else .04f * tanh(delta.y / 90.dp.toPx()))
                else -> session.drag(vertical = (-delta.y / layout.travel).coerceIn(-1f,1f))
            }
        }
    }
}
