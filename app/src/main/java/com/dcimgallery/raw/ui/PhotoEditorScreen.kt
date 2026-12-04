package com.dcimgallery.raw.ui

import android.graphics.Bitmap
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.dcimgallery.raw.core.geometry.PhotoGeometry
import com.dcimgallery.raw.core.tone.*
import com.dcimgallery.raw.data.db.PhotoEntity
import com.dcimgallery.raw.ui.theme.LocalDarkAppearance
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull

private const val EditorViewerFadeNanos = 100_000_000L
private const val EditorMotionDelayNanos = 72_000_000L

private enum class EditorTool { TONE, MASK, CROP, FILTER, PORTRAIT }

/** A single editing workspace. All tools share one draft, Cancel and Done. */
@Composable
internal fun PhotoEditorScreen(photo: PhotoEntity, decoded: Bitmap, frame: Bitmap,
    tone: ToneParams, layers: List<MaskLayer>, geometry: PhotoGeometry,
    filter: FilterSelection?, filterSource: Bitmap?, busy: Boolean,
    onTone: (ToneParams) -> Unit, onMasks: (List<MaskLayer>) -> Unit,
    onGeometry: (PhotoGeometry) -> Unit, onSelectFilter: (String?) -> Unit,
    onFilterStrength: (String, Int) -> Unit, onFinish: (Boolean) -> Unit,
    onEnsureEngine: () -> Unit,
    origin: PhotoEditOrigin?, onOpened: () -> Unit,
    returning: Boolean, returnProgress: () -> Float,
    canUndo: Boolean, canRedo: Boolean, onHistory: (Boolean) -> Unit,
    onGesture: (Boolean) -> Unit, canPaste: Boolean, onCopy: () -> Unit,
    onPaste: () -> Unit, onReset: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var tool by rememberSaveable(photo.uri) { mutableStateOf(EditorTool.FILTER) }
    var filterCollection by rememberSaveable(photo.uri) { mutableStateOf(FilterCollection.ALL) }
    var section by rememberSaveable(photo.uri) { mutableIntStateOf(0) }
    var comparing by remember(photo.uri, tool) { mutableStateOf(false) }
    val menuActions: EditorMenuActions = { dismiss ->
        StudioChoice("复制调色参数", { dismiss(); onCopy() }, Modifier.fillMaxWidth(), symbol = StudioSymbol.Copy)
        if (canPaste) StudioChoice("粘贴调色参数", { dismiss(); onPaste() },
            Modifier.fillMaxWidth(), symbol = StudioSymbol.Paste)
        StudioChoice("复位本次全部调整", { dismiss(); onReset() },
            Modifier.fillMaxWidth(), symbol = StudioSymbol.RotateCcw)
    }
    fun pick(entry: EditTool) {
        when (entry) {
            MaskToolEntry -> tool = EditorTool.MASK
            CropToolEntry -> tool = EditorTool.CROP
            PortraitToolEntry -> tool = EditorTool.PORTRAIT
            FilterToolEntry -> tool = EditorTool.FILTER
            else -> {
                section = ToneTools.indexOf(entry)
                tool = EditorTool.TONE
            }
        }
    }
    val gesture = remember { PagerGestureState() }
    val scope = rememberCoroutineScope()
    val entering = origin != null
    var viewerFade by remember { mutableFloatStateOf(0f) }
    var openingProgress by remember { mutableFloatStateOf(0f) }
    var motion by remember(origin) { mutableStateOf(origin?.let {
        PhotoBoundsMotion(it.bitmap, it.geometry, it.bounds, it.bounds)
    }) }
    var previewViewport by remember { mutableStateOf<Pair<IntSize, Offset>?>(null) }
    var editorSize by remember { mutableStateOf(IntSize.Zero) }
    var exitPhoto by remember(photo.uri) { mutableStateOf<PhotoEditOrigin?>(null) }
    val measurePreview = Modifier.onGloballyPositioned { coordinates ->
        if (coordinates.size.width > 0 && coordinates.size.height > 0) {
            previewViewport = coordinates.size to coordinates.positionInRoot()
        }
    }
    fun previewBounds(bitmap: Bitmap, shape: PhotoGeometry): Rect? {
        val (size, position) = previewViewport ?: return null
        val fitted = photoFitBounds(bitmap, shape, size)
        if (tool == EditorTool.CROP) {
            val halfSize = Offset(fitted.width, fitted.height) * (CropPreviewInsetFraction / 2f)
            val center = fitted.center + position
            return Rect(center - halfSize, center + halfSize)
        }
        val offset = position + gesture.offset
        return Rect(fitted.topLeft * gesture.scale + offset, fitted.bottomRight * gesture.scale + offset)
    }
    fun finish(save: Boolean) {
        if (busy || entering || returning) return
        val visible = if (comparing) decoded else frame
        exitPhoto = previewBounds(visible, geometry)?.let { PhotoEditOrigin(photo.uri, visible, geometry, it) }
        onFinish(save)
    }
    val frozen = exitPhoto?.takeIf { busy || returning }
    val displayedFrame = frozen?.bitmap ?: if (comparing) decoded else frame
    val displayedGeometry = frozen?.geometry ?: geometry
    val returnMotion = remember(returning, editorSize, exitPhoto) {
        exitPhoto?.takeIf { returning && editorSize.width > 0 && editorSize.height > 0 }?.let {
            PhotoBoundsMotion(it.bitmap, it.geometry, it.bounds, photoFitBounds(it.bitmap, it.geometry, editorSize))
        }
    }
    LaunchedEffect(Unit) { gesture.attach(scope) }
    LaunchedEffect(entering, returning) { if (!entering && !returning) onEnsureEngine() }
    LaunchedEffect(origin) {
        if (origin == null) return@LaunchedEffect
        val target = withTimeoutOrNull(200) { snapshotFlow { previewBounds(frame, geometry) }.filterNotNull().first() }
        motion = target?.let { PhotoBoundsMotion(origin.bitmap, origin.geometry, origin.bounds, it) }
        val motionDuration = if (target != null) 280_000_000L else 150_000_000L
        val duration = EditorMotionDelayNanos + motionDuration
        var elapsed = 0L
        var lastFrame = withFrameNanos { it }
        while (elapsed < duration) {
            val frameTime = withFrameNanos { it }
            // Keep a delayed frame from jumping straight to the editor layout.
            elapsed += (frameTime - lastFrame).coerceIn(0L, 33_333_333L)
            lastFrame = frameTime
            viewerFade = (elapsed.toFloat() / EditorViewerFadeNanos).coerceAtMost(1f)
            val progress = ((elapsed - EditorMotionDelayNanos).toFloat() / motionDuration).coerceIn(0f, 1f)
            openingProgress = FastOutSlowInEasing.transform(progress)
        }
        motion = null
        onOpened()
    }
    fun openingAlpha() = if (entering) openingProgress else 1f
    fun controlsAlpha() = if (returning) (1f - returnProgress() * 2f).coerceAtLeast(0f) else openingAlpha()
    fun previewAlpha() = when {
        returnMotion != null || motion != null -> 0f
        returning -> 1f - returnProgress()
        else -> openingAlpha()
    }
    LaunchedEffect(tool, geometry) { gesture.reset() }
    BackHandler { finish(false) }
    var selectedId by rememberSaveable(photo.uri) { mutableStateOf<String?>(null) }
    LaunchedEffect(layers.map { it.id }) {
        if (layers.none { it.id == selectedId }) selectedId = layers.lastOrNull()?.id
    }
    var maskTool by remember { mutableStateOf(MaskTool.BRUSH) }
    var radius by remember { mutableFloatStateOf(.06f) }
    var feather by remember { mutableFloatStateOf(.7f) }
    var opacity by remember { mutableFloatStateOf(1f) }
    var component by remember { mutableIntStateOf(-1) }
    var adjusting by remember { mutableStateOf(false) }
    var overlay by remember { mutableStateOf(true) }
    val selected = layers.firstOrNull { it.id == selectedId }
    val safePadding = WindowInsets.safeDrawing.asPaddingValues()
    val topInset = safePadding.calculateTopPadding()
    val bottomInset = safePadding.calculateBottomPadding()
    val direction = LocalLayoutDirection.current
    val sideInset = maxOf(safePadding.calculateLeftPadding(direction), safePadding.calculateRightPadding(direction))
    val toolbarHeight = 62.dp
    val dark = LocalDarkAppearance.current
    val capsule = galleryControlFill(dark)
    val ink = galleryControlInk(dark)
    if (!returning) GallerySystemBars(dark, bright = dark, brightNavigation = dark)
    Box(modifier.fillMaxSize()
        .onSizeChanged { editorSize = it }
        .graphicsLayer { alpha = if (entering) viewerFade else 1f }) {
        Box(Modifier.matchParentSize().graphicsLayer {
            if (returning) alpha = (1f - returnProgress() / .78f).coerceAtLeast(0f)
        }.background(StudioColors.Canvas))
        BoxWithConstraints(Modifier.fillMaxSize()
            .padding(top = topInset + toolbarHeight + 6.dp)) {
            val availablePlotWidth = (maxWidth - TonePanelSidePadding * 2).coerceAtLeast(0.dp)
            val usableHeight = (maxHeight - bottomInset).coerceAtLeast(0.dp)
            val reservedPreview = minOf(160.dp, usableHeight * .40f)
            val filterPanelMaxHeight = usableHeight - reservedPreview
            val availablePlotHeight = (usableHeight - reservedPreview - ToneCurvePanelChromeHeight).coerceAtLeast(0.dp)
            val curvePanelHeight = minOf(availablePlotWidth, availablePlotHeight, 260.dp) + ToneCurvePanelChromeHeight
            val targetPanelHeight = when {
                tool == EditorTool.TONE && section == 6 -> curvePanelHeight
                tool == EditorTool.MASK -> minOf(curvePanelHeight, 246.dp)
                tool == EditorTool.CROP -> minOf(curvePanelHeight, 184.dp)
                else -> minOf(curvePanelHeight, 216.dp)
            }.coerceAtMost(usableHeight)
            val panelHeight by animateDpAsState(targetPanelHeight, tween(240), label = "editor panel height")
            if (tool == EditorTool.CROP) CropEditorContent(photo.uri, displayedFrame, displayedGeometry, onGeometry,
                panelHeight = panelHeight + bottomInset, sourceWidth = decoded.width, sourceHeight = decoded.height,
                onPick = ::pick, onGesture = onGesture, menuActions = menuActions,
                viewportModifier = measurePreview.graphicsLayer { alpha = previewAlpha() },
                controlsModifier = Modifier.graphicsLayer {
                    alpha = controlsAlpha()
                    if (returning) translationY = returnProgress() * 24.dp.toPx()
                })
            else Column(Modifier.fillMaxSize()) {
                Box(Modifier.fillMaxWidth().weight(1f).padding(start = 12.dp, end = 12.dp, bottom = 12.dp)
                    .onSizeChanged { gesture.viewSize = it }
                    .then(measurePreview)
                    .clipToBounds()
                    .graphicsLayer { alpha = previewAlpha() }
                    .editorImageGestures(gesture, tool == EditorTool.MASK)
                    .pointerInput(tool) {
                        if (tool != EditorTool.MASK) detectTapGestures(onDoubleTap = { gesture.onDoubleTap(it) })
                    }) {
                    Box(Modifier.fillMaxSize().graphicsLayer {
                        transformOrigin = TransformOrigin(0f, 0f)
                        scaleX = gesture.scale; scaleY = gesture.scale
                        translationX = gesture.offset.x; translationY = gesture.offset.y
                    }) {
                        PhotoGeometryViewport(displayedFrame, displayedGeometry, photo.displayName, Modifier.fillMaxSize()) {
                            if (tool == EditorTool.MASK && !comparing) MaskOverlay(selected, component, maskTool, false,
                                radius, feather, opacity, overlay, decoded.width, decoded.height,
                                editable = !adjusting && !busy, onCommit = { index, part ->
                                    selected?.let { layer ->
                                        val previous = layer.components.firstOrNull()
                                        val parts = if (part.tool == MaskTool.BRUSH && index < 0 &&
                                            previous?.tool == MaskTool.BRUSH && previous.points.isNotEmpty())
                                            listOf(previous.copy(points = previous.points + part.points,
                                                strokeStarts = previous.strokeStarts + previous.points.size))
                                        else listOf(part)
                                        onMasks(layers.map { if (it.id == layer.id) it.copy(components = parts) else it })
                                        component = 0
                                    }
                                }, modifier = Modifier.fillMaxSize())
                        }
                    }
                    if (comparing && tool == EditorTool.FILTER) {
                        Text("原图", Modifier.align(Alignment.TopCenter).padding(top = 10.dp)
                            .background(capsule, RoundedCornerShape(20.dp)).padding(horizontal = 12.dp, vertical = 5.dp),
                            color = ink, fontSize = 12.sp)
                    }
                    CompareButton(photo.uri, comparing, { comparing = it },
                        Modifier.align(Alignment.BottomEnd).graphicsLayer { alpha = openingAlpha() })
                }
                val panelSize = if (tool == EditorTool.FILTER) Modifier.heightIn(
                    min = minOf(if (filterCollection == FilterCollection.ALL) 216.dp else 252.dp, filterPanelMaxHeight) + bottomInset,
                    max = filterPanelMaxHeight + bottomInset,
                ) else Modifier.height(panelHeight + bottomInset)
                Box(Modifier.fillMaxWidth().then(panelSize).graphicsLayer {
                    alpha = controlsAlpha()
                    translationY = (if (returning) returnProgress() else 1f - openingAlpha()) * 24.dp.toPx()
                }, propagateMinConstraints = tool == EditorTool.FILTER) {
                    when (tool) {
                        EditorTool.PORTRAIT -> PortraitLightPanel(frame, geometry, layers, busy, onApply = {
                            selectedId = it.last().id
                            component = -1
                            onMasks(it)
                        }, onPick = ::pick, menuActions = menuActions)
                        EditorTool.MASK -> MaskPanel(layers, selectedId, { selectedId = it; component = -1 }, onMasks,
                            maskTool, { maskTool = it }, radius, { radius = it },
                            feather, { feather = it }, opacity, { opacity = it }, { component = it },
                            { adjusting = it }, onGesture, { overlay = it },
                            thumbnail = frame, onPick = ::pick, menuActions = menuActions)
                        EditorTool.FILTER -> FilterPanel(filter, filterCollection, { filterCollection = it },
                            filterSource, geometry, onSelectFilter, onFilterStrength, onGesture, ::pick, menuActions)
                        else -> TonePanel(photo.uri, section, tone, onTone, onGesture, ::pick, menuActions)
                    }
                }
            }
        }
        Box(Modifier.align(Alignment.TopCenter).fillMaxWidth().graphicsLayer { alpha = controlsAlpha() }
            .edgeScrim(StudioColors.Canvas)
            .padding(top = topInset).height(toolbarHeight).padding(horizontal = 16.dp + sideInset)) {
            GalleryCircleButton(StudioSymbol.X, "撤销本次编辑并退出", { finish(false) },
                capsule, ink, Modifier.align(Alignment.CenterStart), enabled = !busy && !returning)
            FloatingToolbar(Modifier.align(Alignment.Center).width(GalleryTopCapsuleWidth), fill = capsule,
                horizontalInset = 1.dp, verticalInset = GalleryTopControlInset) {
                FloatingToolbarAction(StudioSymbol.Undo2, "撤回上一步", { onHistory(false) },
                    enabled = canUndo && !busy, tint = ink, iconSize = GalleryTopGlyphSize)
                FloatingToolbarAction(StudioSymbol.Redo2, "重做上一步", { onHistory(true) },
                    enabled = canRedo && !busy, tint = ink, iconSize = GalleryTopGlyphSize)
            }
            val filterTool = tool == EditorTool.FILTER
            GalleryCircleButton(StudioSymbol.Check, "完成", { finish(true) },
                if (filterTool) StudioColors.Accent else capsule,
                if (filterTool) StudioColors.OnAccent else ink,
                Modifier.align(Alignment.CenterEnd), enabled = !busy && !returning)
        }

        motion?.let { AnimatedPhotoBounds(it) { openingProgress } }
        returnMotion?.let {
            AnimatedPhotoBounds(it, opacity = { ((1f - returnProgress()) / .16f).coerceIn(0f, 1f) }, progress = returnProgress)
        }
        if (entering || busy || returning) Box(Modifier.fillMaxSize().pointerInput(Unit) { detectTapGestures { } })
    }
}
