package com.dcimgallery.raw.ui

import android.graphics.Bitmap
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.ClipOp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.geometry.lerp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.dcimgallery.raw.core.geometry.CropRect
import com.dcimgallery.raw.core.geometry.PhotoGeometry
import java.util.Locale
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

private val CropPresets = listOf("自由" to 0f, "原图" to -1f, "1:1" to 1f,
    "4:3" to 4f / 3f, "3:4" to 3f / 4f, "3:2" to 3f / 2f, "2:3" to 2f / 3f,
    "16:9" to 16f / 9f, "9:16" to 9f / 16f, "4:5" to 4f / 5f, "5:4" to 5f / 4f)

@Composable
internal fun CropEditorContent(photoKey: String, bitmap: Bitmap, geometry: PhotoGeometry,
    onChange: (PhotoGeometry) -> Unit, panelHeight: Dp, modifier: Modifier = Modifier,
    sourceWidth: Int = bitmap.width, sourceHeight: Int = bitmap.height,
    onPick: (EditTool) -> Unit, onGesture: (Boolean) -> Unit, menuActions: EditorMenuActions,
    viewportModifier: Modifier = Modifier, controlsModifier: Modifier = Modifier) {
    val draft = geometry.normalized()
    var previewCrop by remember(photoKey) { mutableStateOf<CropRect?>(null) }
    val targetAngle = draft.quarterTurns * 90f
    val displayedAngle = remember(photoKey) { Animatable(targetAngle) }
    LaunchedEffect(targetAngle) {
        val angle = displayedAngle.value
        val remaining = nearestAngle(angle - targetAngle)
        if (remaining != 0f) {
            displayedAngle.animateTo(angle - remaining,
                tween(260, easing = CubicBezierEasing(.22f, .8f, .28f, 1f)))
        }
        displayedAngle.snapTo(targetAngle)
    }
    val rotationSettled by remember(displayedAngle, targetAngle) {
        derivedStateOf { abs(nearestAngle(displayedAngle.value - targetAngle)) < .01f }
    }
    fun inferredAspect(value: PhotoGeometry): Float {
        if (value.crop == CropRect()) return -1f
        val frame = value.frame(sourceWidth, sourceHeight)
        val ratio = frame.width * value.crop.width / (frame.height * value.crop.height)
        return CropPresets.firstOrNull { it.second > 0f && abs(it.second - ratio) < .001f }?.second ?: 0f
    }
    var aspect by remember(photoKey) { mutableFloatStateOf(inferredAspect(draft)) }
    var framingRevision by remember(photoKey) { mutableIntStateOf(0) }
    var lastRequestedGeometry by remember(photoKey) { mutableStateOf(draft) }
    LaunchedEffect(draft) {
        if (draft != lastRequestedGeometry) {
            aspect = inferredAspect(draft)
            framingRevision++
        }
    }
    val latest by rememberUpdatedState(draft)
    val change by rememberUpdatedState<(PhotoGeometry) -> Unit> { next ->
        lastRequestedGeometry = next.normalized()
        onChange(next)
    }
    Column(modifier.fillMaxSize()) {
        val frame = draft.frame(sourceWidth, sourceHeight)
        val ratio = when {
            aspect == 0f -> 0f
            aspect < 0f -> 1f
            else -> aspect / (frame.width / frame.height)
        }
        CropPreview(
            photoKey, bitmap, draft, ratio, framingRevision, rotationSettled,
            rotationOffset = { nearestAngle(displayedAngle.value - targetAngle) },
            onCommit = { change(latest.copy(crop = it)) }, onPreviewCrop = { previewCrop = it },
            modifier = Modifier.fillMaxWidth().weight(1f).padding(start = 12.dp, end = 12.dp, bottom = 12.dp)
                .then(viewportModifier)
        )
        Column(Modifier.fillMaxWidth().height(panelHeight)
            .then(controlsModifier)
            .clip(RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp))
            .background(StudioColors.Surface)
            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal))
            .padding(horizontal = 16.dp, vertical = 12.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                EditorToolPicker(CropToolEntry, onPick, menuActions = menuActions)
                val (w, h) = draft.copy(crop = previewCrop ?: draft.crop).outputSize(sourceWidth, sourceHeight)
                Text("$w × $h", Modifier.weight(1f).padding(horizontal = 6.dp),
                    color = StudioColors.Muted, fontSize = 12.sp, maxLines = 1,
                    textAlign = TextAlign.Center, overflow = TextOverflow.Ellipsis)
                EditorAction(StudioSymbol.RotateCcw, "左转 90°", {
                    framingRevision++
                    change(draft.rotatedBy(-1)); if (aspect > 0f) aspect = 1f / aspect
                })
                EditorAction(StudioSymbol.RotateCw, "右转 90°", {
                    framingRevision++
                    change(draft.rotatedBy(1)); if (aspect > 0f) aspect = 1f / aspect
                })
            }
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
                ParameterSlider("自由旋转", String.format(Locale.US, "%.1f°", draft.straighten),
                    draft.straighten, -45f..45f, 0f, "$photoKey:straighten",
                    onChange = { change(latest.copy(straighten = it)) }, onGesture = onGesture, ruler = true)
                Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    CropPresets.forEach { (name, ratio) ->
                        CropRatioCard(name, ratio, abs(aspect - ratio) < .0001f) {
                            aspect = ratio
                            framingRevision++
                            val frame = draft.frame(sourceWidth, sourceHeight)
                            change(draft.copy(crop = when {
                                ratio == 0f -> draft.crop
                                ratio < 0f -> CropRect()
                                else -> CropRect().withAspect(ratio / (frame.width / frame.height))
                            }))
                        }
                    }
                }
            }
        }
    }
}

private val CropReframeEasing = CubicBezierEasing(.22f, .8f, .28f, 1f)
internal const val CropPreviewInsetFraction = .86f
private val CropShade = ColorFilter.lighting(Color(0xFF787878), Color.Black)

@Composable
private fun CropPreview(
    photoKey: String, bitmap: Bitmap, draft: PhotoGeometry, ratio: Float, framingRevision: Int,
    rotationSettled: Boolean, rotationOffset: () -> Float, onCommit: (CropRect) -> Unit,
    onPreviewCrop: (CropRect?) -> Unit, modifier: Modifier = Modifier
) {
    val image = remember(bitmap) { bitmap.asImageBitmap() }
    val imageFrame = draft.frame(bitmap.width, bitmap.height)
    val latestCrop by rememberUpdatedState(draft.crop)
    val commitCrop by rememberUpdatedState(onCommit)
    val showPreviewCrop by rememberUpdatedState(onPreviewCrop)
    val scope = rememberCoroutineScope()
    var preview by remember(photoKey, framingRevision) { mutableStateOf<CropPreviewTransform?>(null) }
    var gestureCrop by remember(photoKey, framingRevision) { mutableStateOf<CropRect?>(null) }
    var committedCrop by remember(photoKey, framingRevision) { mutableStateOf<CropRect?>(null) }
    var reframeJob by remember(photoKey, framingRevision) { mutableStateOf<Job?>(null) }
    DisposableEffect(photoKey, framingRevision) {
        onDispose {
            reframeJob?.cancel()
            showPreviewCrop(null)
        }
    }
    LaunchedEffect(draft.crop) {
        if (draft.crop == committedCrop) {
            gestureCrop = null
            committedCrop = null
            showPreviewCrop(null)
        }
    }

    BoxWithConstraints(modifier.clipToBounds()) {
        if (constraints.maxWidth == 0 || constraints.maxHeight == 0) return@BoxWithConstraints
        val viewport = Size(constraints.maxWidth.toFloat(), constraints.maxHeight.toFloat())
        val fit = min(viewport.width / imageFrame.width, viewport.height / imageFrame.height)
        val layout = CropPreviewLayout(viewport, Size(imageFrame.width * fit, imageFrame.height * fit))
        val latestLayout by rememberUpdatedState(layout)
        Canvas(Modifier.fillMaxSize().graphicsLayer {
            val angle = rotationOffset()
            rotationZ = angle
            if (abs(angle) < .01f) {
                scaleX = 1f
                scaleY = 1f
            } else {
                val transform = preview ?: layout.centered(latestCrop)
                val crop = layout.screenRect(transform.map(latestCrop))
                val radians = Math.toRadians(angle.toDouble())
                val cosine = abs(cos(radians)).toFloat()
                val sine = abs(sin(radians)).toFloat()
                val rotatedWidth = crop.width * cosine + crop.height * sine
                val rotatedHeight = crop.width * sine + crop.height * cosine
                val motionScale = minOf(1f, size.width / rotatedWidth, size.height / rotatedHeight)
                scaleX = motionScale
                scaleY = motionScale
            }
        }.semantics {
            contentDescription = "裁切框，单指移动照片，双指缩放，拖动四角或边缘调整裁切范围"
        }.pointerInput(photoKey, draft.quarterTurns, draft.straighten, ratio, framingRevision, rotationSettled) {
            if (!rotationSettled) return@pointerInput
            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = false)
                val gestureLayout = latestLayout
                val original = gestureCrop ?: latestCrop
                val start = preview ?: gestureLayout.centered(original)
                val wasReframing = reframeJob?.isActive == true
                reframeJob?.cancel()
                val handle = cropHandle(down.position, gestureLayout.screenRect(start.map(original)), 20.dp.toPx())
                val resizeBounds = gestureLayout.visibleSource(start, original)
                val unit = gestureLayout.baseSize
                var transform = start
                var crop = original
                var pinching = false
                var editing = false
                var released = false
                try {
                    while (true) {
                        val event = awaitPointerEvent()
                        val pressed = event.changes.filter { it.pressed }
                        if (pressed.isEmpty()) {
                            released = true
                            break
                        }
                        if (pressed.any { it.isConsumed }) break

                        val next = if (pressed.size >= 2) {
                            pinching = true
                            if (pressed.count { it.previousPressed } < 2) continue
                            val zoom = event.calculateZoom()
                            val pan = event.calculatePan()
                            if (zoom == 1f && pan == Offset.Zero) continue
                            val midpoint = event.calculateCentroid(useCurrent = false)
                            val focus = transform.unmap(gestureLayout.framePoint(midpoint))
                            crop.zoomed(zoom, focus.x, focus.y,
                                pan.x / (unit.width * transform.scale), pan.y / (unit.height * transform.scale))
                        } else if (!pinching) {
                            val delta = pressed.single().position - down.position
                            if (!editing && delta.getDistance() < viewConfiguration.touchSlop) continue
                            val dx = delta.x / (unit.width * start.scale)
                            val dy = delta.y / (unit.height * start.scale)
                            if (handle >= 0) original.dragged(handle, dx, dy, ratio, resizeBounds)
                            else original.moved(-dx, -dy)
                        } else continue
                        if (next == crop) continue

                        editing = true
                        committedCrop = null
                        pressed.forEach { it.consume() }
                        transform = when {
                            pinching -> transform.keepingFrame(crop, next, transform.scale * crop.width / next.width)
                            handle < 0 -> start.keepingFrame(original, next, start.scale)
                            else -> start
                        }
                        crop = next
                        preview = transform
                        gestureCrop = next
                        showPreviewCrop(next)
                    }
                } finally {
                    if (!released && editing) {
                        preview = null
                        gestureCrop = null
                        showPreviewCrop(null)
                    }
                }
                if (released && (editing || wasReframing)) {
                    val from = transform
                    val selected = crop.normalized()
                    if (editing && selected != latestCrop) {
                        // Keep the drawn selection until the committed geometry returns from the editor.
                        gestureCrop = selected
                        committedCrop = selected
                        commitCrop(selected)
                    } else if (editing) {
                        gestureCrop = null
                        showPreviewCrop(null)
                    }
                    val to = latestLayout.centered(selected)
                    reframeJob = scope.launch {
                        if (abs(from.scale - to.scale) > .0001f || (from.offset - to.offset).getDistance() > .0001f) {
                            animate(0f, 1f, animationSpec = tween(240, easing = CropReframeEasing)) { fraction, _ ->
                                preview = from.interpolate(to, fraction)
                            }
                        }
                        preview = null
                    }
                }
            }
        }) {
            val selection = gestureCrop ?: draft.crop
            val transform = preview ?: layout.centered(selection)
            val crop = layout.screenRect(transform.map(selection))
            val photo = layout.screenRect(transform.map(CropRect()))
            val bitmapScale = photo.width / imageFrame.width
            val bitmapTopLeft = Offset(-image.width / 2f, -image.height / 2f)

            fun drawPhoto(shade: ColorFilter?) {
                withTransform({
                    translate(photo.center.x, photo.center.y)
                    rotate(draft.rotation, Offset.Zero)
                    scale(bitmapScale, bitmapScale, Offset.Zero)
                }) {
                    drawImage(image, topLeft = bitmapTopLeft, colorFilter = shade)
                }
            }
            clipRect(crop.left, crop.top, crop.right, crop.bottom, ClipOp.Difference) { drawPhoto(CropShade) }
            clipRect(crop.left, crop.top, crop.right, crop.bottom) { drawPhoto(null) }
            drawRect(Color.White, crop.topLeft, crop.size, style = Stroke(1.dp.toPx()))
            for (i in 1..2) {
                val x = crop.left + crop.width * i / 3f
                val y = crop.top + crop.height * i / 3f
                val guide = Color.White.copy(alpha = .55f)
                drawLine(guide, Offset(x, crop.top), Offset(x, crop.bottom), 1.dp.toPx())
                drawLine(guide, Offset(crop.left, y), Offset(crop.right, y), 1.dp.toPx())
            }
            val length = min(18.dp.toPx(), min(crop.width, crop.height) / 3f)
            for ((x, sx) in listOf(crop.left to 1f, crop.right to -1f)) {
                for ((y, sy) in listOf(crop.top to 1f, crop.bottom to -1f)) {
                    drawLine(Color.White, Offset(x, y), Offset(x + sx * length, y), 3.dp.toPx())
                    drawLine(Color.White, Offset(x, y), Offset(x, y + sy * length), 3.dp.toPx())
                }
            }
        }
    }
}

/** Preview-only mapping from normalized, upright source coordinates into the fitted photo frame. */
private data class CropPreviewTransform(val scale: Float, val offset: Offset) {
    fun map(crop: CropRect) = CropRect(
        crop.left * scale + offset.x, crop.top * scale + offset.y,
        crop.right * scale + offset.x, crop.bottom * scale + offset.y
    )

    fun unmap(point: Offset): Offset = (point - offset) / scale

    fun keepingFrame(previous: CropRect, next: CropRect, newScale: Float): CropPreviewTransform {
        val center = Offset(previous.centerX, previous.centerY) * scale + offset
        return CropPreviewTransform(newScale, center - Offset(next.centerX, next.centerY) * newScale)
    }

    fun interpolate(target: CropPreviewTransform, progress: Float) = CropPreviewTransform(
        scale + (target.scale - scale) * progress, lerp(offset, target.offset, progress)
    )
}

private data class CropPreviewLayout(val viewport: Size, val baseSize: Size) {
    private val origin = Offset((viewport.width - baseSize.width) / 2f, (viewport.height - baseSize.height) / 2f)

    fun framePoint(point: Offset) = Offset(
        (point.x - origin.x) / baseSize.width, (point.y - origin.y) / baseSize.height
    )

    fun screenRect(crop: CropRect) = Rect(
        origin.x + crop.left * baseSize.width, origin.y + crop.top * baseSize.height,
        origin.x + crop.right * baseSize.width, origin.y + crop.bottom * baseSize.height
    )

    fun centered(crop: CropRect): CropPreviewTransform {
        // Leave a strip of the dimmed photo visible around the crop wherever there is source content.
        val scale = CropPreviewInsetFraction * min(viewport.width / (baseSize.width * crop.width),
            viewport.height / (baseSize.height * crop.height))
        return CropPreviewTransform(scale, Offset(.5f - crop.centerX * scale, .5f - crop.centerY * scale))
    }

    fun visibleSource(transform: CropPreviewTransform, selected: CropRect): CropRect {
        val start = transform.unmap(framePoint(Offset.Zero))
        val end = transform.unmap(framePoint(Offset(viewport.width, viewport.height)))
        return CropRect(
            min(start.x, selected.left).coerceAtLeast(0f),
            min(start.y, selected.top).coerceAtLeast(0f),
            max(end.x, selected.right).coerceAtMost(1f),
            max(end.y, selected.bottom).coerceAtMost(1f)
        )
    }
}

private fun cropHandle(at: Offset, crop: Rect, touchRadius: Float): Int {
    val radius = min(touchRadius, min(crop.width, crop.height) * .28f)
    val corners = listOf(crop.topLeft, crop.topRight, crop.bottomRight, crop.bottomLeft)
    val closest = corners.indices.minByOrNull { (at - corners[it]).getDistance() }
    return closest?.takeIf { (at - corners[it]).getDistance() <= radius } ?: when {
        at.y in crop.top..crop.bottom && abs(at.x - crop.left) <= radius -> 4
        at.x in crop.left..crop.right && abs(at.y - crop.top) <= radius -> 5
        at.y in crop.top..crop.bottom && abs(at.x - crop.right) <= radius -> 6
        at.x in crop.left..crop.right && abs(at.y - crop.bottom) <= radius -> 7
        else -> -1
    }
}

private fun nearestAngle(angle: Float): Float = ((angle + 180f) % 360f + 360f) % 360f - 180f

@Composable
private fun CropRatioCard(name: String, ratio: Float, active: Boolean, onClick: () -> Unit) {
    val shape = RoundedCornerShape(14.dp)
    val tint = if (active) StudioColors.Accent else StudioColors.Ink
    Column(Modifier.size(52.dp).studioPressable(selected = active, onClick = onClick).clip(shape)
        .background(StudioColors.Tint)
        .semantics {
            selected = active; contentDescription = "$name 裁切比例"
        }.padding(5.dp), horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.SpaceBetween) {
        Box(Modifier.size(26.dp), contentAlignment = Alignment.Center) {
            Canvas(Modifier.fillMaxSize()) {
                val r = if (ratio > 0f) ratio else 1.5f
                val w = if (r >= 1f) size.width * .8f else size.height * .8f * r
                val h = w / r
                val at = Offset((size.width - w) / 2f, (size.height - h) / 2f)
                if (ratio < 0f) drawRect(tint.copy(alpha = .5f), at + Offset(4.dp.toPx(), -4.dp.toPx()),
                    Size(w, h), style = Stroke(1.5.dp.toPx()))
                drawRect(tint, at, Size(w, h), style = Stroke(1.7.dp.toPx(),
                    pathEffect = if (ratio == 0f) PathEffect.dashPathEffect(floatArrayOf(5.dp.toPx(), 3.dp.toPx())) else null))
            }
            if (active) StudioIcon(StudioSymbol.Check, Modifier.size(10.dp), tint = tint)
        }
        Text(name, fontSize = 11.sp, color = tint)
    }
}
