package com.dcimgallery.raw.ui

import android.graphics.Bitmap
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import com.dcimgallery.raw.GalleryApp
import com.dcimgallery.raw.core.frame.PhotoFrameExif
import com.dcimgallery.raw.core.frame.PhotoFrameSelection
import com.dcimgallery.raw.core.geometry.PhotoGeometry
import com.dcimgallery.raw.core.tone.*
import com.dcimgallery.raw.data.db.PhotoEntity
import com.dcimgallery.raw.ui.theme.EditorDarkroomPalette
import com.dcimgallery.raw.ui.theme.EditorDarkroomTheme
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.util.Locale
import java.util.UUID
import kotlin.math.abs
import kotlin.math.roundToInt

private const val EditorViewerFadeNanos = 100_000_000L
private const val EditorMotionDelayNanos = 72_000_000L
private val PixCakeEase = CubicBezierEasing(0.16f, 1f, 0.3f, 1f)

private enum class DeckStructureKey {
    NONE,
    MASK_RANGE,
    CROP,
    FILTER_DRILL,
    TONE_LIGHT,
    TONE_COLOR,
    TONE_HSL,
    TONE_CURVE,
    TONE_GRADING,
    EFFECT,
    PORTRAIT,
    FRAME,
}

private enum class UpperStructureKey {
    HIDDEN,
    MASK_RANGE,
    FILTER_DRILL,
    TONE_LIGHT,
    TONE_COLOR,
    TONE_HSL,
    TONE_GRADING,
    ROOT_FILTER,
    ROOT_TONE,
    ROOT_CROP,
    ROOT_EFFECT,
    ROOT_PORTRAIT,
    ROOT_FRAME,
}

/** Unified 6-layer PixCake-inspired Darkroom Editor with PixCake Gold (#FFE050), full 204-LUT catalog, and 3->2 vertical drill-down. */
@Composable
internal fun PhotoEditorScreen(
    photo: PhotoEntity,
    decoded: Bitmap,
    frame: Bitmap,
    tone: ToneParams,
    layers: List<MaskLayer>,
    geometry: PhotoGeometry,
    filter: FilterSelection?,
    photoFrame: PhotoFrameSelection?,
    photoExif: PhotoFrameExif?,
    filterSource: Bitmap?,
    busy: Boolean,
    onTone: (ToneParams) -> Unit,
    onMasks: (List<MaskLayer>) -> Unit,
    onGeometry: (PhotoGeometry) -> Unit,
    onSelectFilter: (String?) -> Unit,
    onFilterStrength: (String, Int) -> Unit,
    onPhotoFrame: (PhotoFrameSelection?) -> Unit,
    onFinish: (Boolean) -> Unit,
    onEnsureEngine: () -> Unit,
    origin: PhotoEditOrigin?,
    onOpened: () -> Unit,
    returning: Boolean,
    returnProgress: () -> Float,
    canUndo: Boolean,
    canRedo: Boolean,
    onHistory: (Boolean) -> Unit,
    onGesture: (Boolean) -> Unit,
    canPaste: Boolean,
    onCopy: () -> Unit,
    onPaste: () -> Unit,
    onReset: () -> Unit,
    modifier: Modifier = Modifier,
) {
    EditorDarkroomTheme {
        val context = LocalContext.current
        val luts = remember(context) { (context.applicationContext as GalleryApp).cubeLuts }
        val frameAssets = remember(context) { (context.applicationContext as GalleryApp).photoFrameAssets }
        val haptic = LocalHapticFeedback.current
        val scope = rememberCoroutineScope()
        val gesture = remember { PagerGestureState() }

        // ---- Navigation & Editing State ----
        var nav by remember(photo.uri) { mutableStateOf(EditorNavState()) }
        var scopeMaskId by rememberSaveable(photo.uri) { mutableStateOf<String?>(null) }
        var showScopePopup by remember(photo.uri) { mutableStateOf(false) }
        var showOverflowMenu by remember(photo.uri) { mutableStateOf(false) }
        var showHistogram by rememberSaveable(photo.uri) { mutableStateOf(false) }
        var comparing by remember(photo.uri) { mutableStateOf(false) }
        var cleanFullscreen by remember(photo.uri) { mutableStateOf(false) }
        var showSliderHint by rememberSaveable { mutableStateOf(true) }
        var inlineNotice by remember(photo.uri) { mutableStateOf<String?>(null) }
        var noticeJob by remember(photo.uri) { mutableStateOf<Job?>(null) }

        fun showNotice(message: String) {
            noticeJob?.cancel()
            inlineNotice = message
            noticeJob = scope.launch {
                delay(1_800)
                inlineNotice = null
            }
        }

        // Bundled 3D LUT filter group & live thumbnail preview cache
        var filterGroup by rememberSaveable(photo.uri, nav.filterCollection) { mutableStateOf<String?>(null) }
        var filterPreviews by remember(photo.uri, filterSource, geometry) { mutableStateOf<FilterPreviews?>(null) }
        var framePreviews by remember(photo.uri, frame, geometry, photoExif) { mutableStateOf<PhotoFramePreviewCache?>(null) }
        val previewBaseBitmap = filterSource ?: decoded
        LaunchedEffect(previewBaseBitmap, geometry, luts) {
            filterPreviews = FilterPreviews(buildFilterSample(previewBaseBitmap, geometry), luts)
        }
        LaunchedEffect(frame, geometry, photoExif, frameAssets) {
            val sample = buildFilterSample(frame, geometry)
            framePreviews = PhotoFramePreviewCache(sample, photoExif ?: PhotoFrameExif(), frameAssets)
        }

        // Sub-selections inside L3 / Effect / Grading / HSL
        var lightControlId by rememberSaveable(photo.uri) { mutableStateOf("曝光") }
        var colorControlId by rememberSaveable(photo.uri) { mutableStateOf("色温") }
        var bwMixIndex by rememberSaveable(photo.uri) { mutableIntStateOf(0) }
        var hslColorIndex by rememberSaveable(photo.uri) { mutableIntStateOf(0) }
        var gradingZoneIndex by rememberSaveable(photo.uri) { mutableIntStateOf(1) }
        var gradingSubDim by rememberSaveable(photo.uri) { mutableIntStateOf(0) }
        var effectControlId by rememberSaveable(photo.uri) { mutableStateOf("纹理") }
        var expandedEffectId by remember(photo.uri) { mutableStateOf<String?>(null) }

        // Mask Range state
        var maskTool by rememberSaveable(photo.uri) { mutableStateOf(MaskTool.BRUSH) }
        var maskSubtract by rememberSaveable(photo.uri) { mutableStateOf(false) }
        var maskRadius by rememberSaveable(photo.uri) { mutableFloatStateOf(0.06f) }
        var maskFeather by rememberSaveable(photo.uri) { mutableFloatStateOf(0.45f) }
        var maskOpacity by rememberSaveable(photo.uri) { mutableFloatStateOf(1f) }
        var maskComponentIndex by remember(photo.uri) { mutableIntStateOf(0) }
        var maskRangeParam by remember(photo.uri) { mutableStateOf(MaskRangeParam.SIZE) }
        var detectingFace by remember(photo.uri) { mutableStateOf(false) }
        val maskFlashAlpha = remember(photo.uri) { Animatable(0f) }
        var flashMaskId by remember(photo.uri) { mutableStateOf<String?>(null) }

        // Pinch/Pan Auto-Hide Chrome state
        var transformActive by remember(photo.uri) { mutableStateOf(false) }
        var chromeSuppressed by remember(photo.uri) { mutableStateOf(false) }
        var chromeRestoreJob by remember(photo.uri) { mutableStateOf<Job?>(null) }
        fun onCanvasTransform(active: Boolean) {
            transformActive = active
            if (active) {
                chromeRestoreJob?.cancel()
                chromeSuppressed = true
                showScopePopup = false
            } else {
                chromeRestoreJob?.cancel()
                chromeRestoreJob = scope.launch {
                    delay(320)
                    if (!transformActive) chromeSuppressed = false
                }
            }
        }

        val cropController = rememberCropWorkspaceController(
            photoKey = photo.uri,
            sourceWidth = decoded.width,
            sourceHeight = decoded.height,
            geometry = geometry,
        )

        val scopeMask = layers.firstOrNull { it.id == scopeMaskId }
        LaunchedEffect(layers, scopeMaskId) {
            if (scopeMaskId != null && layers.none { it.id == scopeMaskId }) {
                scopeMaskId = null
            }
        }
        LaunchedEffect(scopeMask != null) {
            nav = nav.coerceForMaskScope(scopeMask != null)
        }

        val activeTone = scopeMask?.tone ?: tone
        val scopeKey = "${photo.uri}:${scopeMask?.id ?: "global"}"
        fun updateActiveTone(next: ToneParams) {
            val targetMask = layers.firstOrNull { it.id == scopeMaskId }
            if (targetMask != null) {
                onMasks(layers.map { if (it.id == targetMask.id) it.copy(tone = next) else it })
            } else {
                onTone(next)
            }
        }

        fun currentSnapshot() = EditorSnapshot(tone, layers, geometry, filter, photoFrame)

        fun restoreSnapshot(snapshot: EditorSnapshot) {
            onGesture(true)
            onTone(snapshot.tone)
            onMasks(snapshot.layers)
            onGeometry(snapshot.geometry)
            val prevFilter = snapshot.filter
            if (prevFilter == null) {
                onSelectFilter(null)
            } else {
                onSelectFilter(prevFilter.id)
                onFilterStrength(prevFilter.id, prevFilter.strength)
            }
            onPhotoFrame(snapshot.frame)
            onGesture(false)
        }

        fun syncMaskControlsFromLayer(layer: MaskLayer?) {
            val part = layer?.components?.firstOrNull()
            maskComponentIndex = if (part == null) -1 else 0
            if (part != null) {
                maskTool = part.tool
                maskRadius = part.radius
                maskFeather = part.feather
                maskOpacity = part.opacity
                maskRangeParam = if (part.tool == MaskTool.BRUSH) MaskRangeParam.SIZE else MaskRangeParam.FEATHER
            }
        }

        fun enterMaskRangeFor(layerId: String, createdMaskId: String? = null, snapshot: EditorSnapshot = currentSnapshot()) {
            val target = layers.firstOrNull { it.id == layerId }
            scopeMaskId = layerId
            maskSubtract = false
            syncMaskControlsFromLayer(target)
            nav = nav.enterMaskRange(snapshot, createdMaskId)
        }

        fun createMaskAndEdit(tool: MaskTool) {
            val snap = currentSnapshot()
            val points = when (tool) {
                MaskTool.BRUSH -> emptyList()
                MaskTool.LINEAR -> listOf(MaskPoint(.5f, .25f), MaskPoint(.5f, .75f))
                MaskTool.RADIAL -> listOf(MaskPoint(.5f, .5f), MaskPoint(.72f, .8f))
            }
            val labelPrefix = when (tool) {
                MaskTool.BRUSH -> "画笔"
                MaskTool.LINEAR -> "线性渐变"
                MaskTool.RADIAL -> "径向渐变"
            }
            val layer = MaskLayer(
                name = "$labelPrefix ${layers.size + 1}",
                components = listOf(MaskComponent(tool, points, radius = maskRadius, feather = maskFeather, opacity = maskOpacity)),
            )
            onMasks(layers + layer)
            scopeMaskId = layer.id
            maskTool = tool
            maskSubtract = false
            maskComponentIndex = 0
            maskRangeParam = if (tool == MaskTool.BRUSH) MaskRangeParam.SIZE else MaskRangeParam.FEATHER
            nav = nav.enterMaskRange(snap, createdMaskId = layer.id)
        }

        fun detectFaceMask(enterRangeAfter: Boolean = false) {
            if (detectingFace) return
            detectingFace = true
            val beforeSnapshot = currentSnapshot()
            val beforeLayers = layers
            scope.launch {
                try {
                    val result = withContext(Dispatchers.Default) {
                        findFaceLightMasks(frame, geometry, beforeLayers)
                    }
                    when {
                        result.detected == 0 -> showNotice("未识别到清晰人脸")
                        result.layers.isEmpty() -> {
                            val existingFace = layers.firstOrNull { it.id.startsWith("face-light:") }
                            if (existingFace != null) {
                                scopeMaskId = existingFace.id
                                showNotice("已定位到现有人脸蒙版")
                                if (enterRangeAfter) enterMaskRangeFor(existingFace.id, snapshot = beforeSnapshot)
                            } else {
                                showNotice("面部光线已足够均匀")
                            }
                        }
                        else -> {
                            val updated = layers + result.layers
                            onMasks(updated)
                            val firstFace = result.layers.first()
                            scopeMaskId = firstFace.id
                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                            showNotice("已识别 ${result.layers.size} 张人脸并提亮")
                            if (enterRangeAfter) {
                                enterMaskRangeFor(firstFace.id, createdMaskId = firstFace.id, snapshot = beforeSnapshot)
                            }
                        }
                    }
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    showNotice("人脸识别暂不可用")
                } finally {
                    detectingFace = false
                }
            }
        }

        fun handleConfirmDrill() {
            val active = nav.activeDrill ?: return
            if (active.mode == EditorDrillMode.MASK_RANGE) {
                val confirmedId = scopeMaskId
                lightControlId = "曝光"
                nav = nav.confirmMaskRangeToLight(currentSnapshot())
                if (confirmedId != null) {
                    flashMaskId = confirmedId
                    scope.launch {
                        maskFlashAlpha.snapTo(1f)
                        maskFlashAlpha.animateTo(0f, tween(650, easing = FastOutSlowInEasing))
                        if (flashMaskId == confirmedId) flashMaskId = null
                    }
                }
                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
            } else {
                nav = nav.confirmDrill()
            }
        }

        fun handleCancelDrill() {
            val (nextNav, popped) = nav.cancelDrill()
            if (popped != null) {
                restoreSnapshot(popped.snapshot)
                if (popped.createdMaskId != null && scopeMaskId == popped.createdMaskId) {
                    scopeMaskId = null
                }
                nav = nextNav
                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
            }
        }

        // ---- Opening / Closing Hero Photo Motion ----
        val isCropActive = !nav.isDrilled && nav.rootTab == EditorRootTab.CROP
        val entering = origin != null
        var viewerFade by remember { mutableFloatStateOf(0f) }
        var openingProgress by remember { mutableFloatStateOf(0f) }
        var motion by remember(origin) {
            mutableStateOf(origin?.let { PhotoBoundsMotion(it.bitmap, it.geometry, it.bounds, it.bounds) })
        }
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
            if (isCropActive) {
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
            val total = maxOf(EditorViewerFadeNanos, EditorMotionDelayNanos + motionDuration)
            val start = withFrameNanos { it }
            while (true) {
                val elapsed = withFrameNanos { it } - start
                viewerFade = FastOutSlowInEasing.transform((elapsed.toFloat() / EditorViewerFadeNanos).coerceIn(0f, 1f))
                openingProgress = FastOutSlowInEasing.transform(
                    ((elapsed - EditorMotionDelayNanos).toFloat() / motionDuration).coerceIn(0f, 1f)
                )
                if (elapsed >= total) break
            }
            onOpened()
        }

        val openingChrome = if (entering) openingProgress else 1f
        val editorChromeAlpha = {
            if (returning) (1f - returnProgress() * 1.4f).coerceIn(0f, 1f) else openingChrome
        }
        val fullscreenChromeAlpha by animateFloatAsState(
            targetValue = if (cleanFullscreen) 0f else 1f,
            animationSpec = tween(220, easing = PixCakeEase),
            label = "fullscreenChrome",
        )
        val deckVisibilityAlpha by animateFloatAsState(
            targetValue = if (chromeSuppressed || cleanFullscreen) 0f else 1f,
            animationSpec = tween(220, easing = PixCakeEase),
            label = "deckVisibility",
        )

        BackHandler(enabled = !busy && !entering && !returning) {
            when {
                showScopePopup -> showScopePopup = false
                showOverflowMenu -> showOverflowMenu = false
                expandedEffectId != null -> expandedEffectId = null
                nav.isDrilled -> handleCancelDrill()
                cleanFullscreen -> cleanFullscreen = false
                else -> finish(false)
            }
        }

        // ---- Compute Structure Keys (Zero animation on HSL dimension / Curve channel switch!) ----
        val deckKey = when {
            nav.isMaskRangeMode -> DeckStructureKey.MASK_RANGE
            isCropActive -> DeckStructureKey.CROP
            nav.drillMode == EditorDrillMode.FILTER -> DeckStructureKey.FILTER_DRILL
            nav.drillMode == EditorDrillMode.HSL -> DeckStructureKey.TONE_HSL
            nav.drillMode == EditorDrillMode.CURVE -> DeckStructureKey.TONE_CURVE
            nav.drillMode == EditorDrillMode.TONE -> when (nav.toneSubTab) {
                ToneSubTab.LIGHT -> DeckStructureKey.TONE_LIGHT
                ToneSubTab.COLOR -> DeckStructureKey.TONE_COLOR
                ToneSubTab.GRADING -> DeckStructureKey.TONE_GRADING
                ToneSubTab.HSL -> DeckStructureKey.TONE_HSL
                ToneSubTab.CURVE -> DeckStructureKey.TONE_CURVE
            }
            nav.rootTab == EditorRootTab.EFFECT -> DeckStructureKey.EFFECT
            nav.rootTab == EditorRootTab.PORTRAIT -> DeckStructureKey.PORTRAIT
            nav.rootTab == EditorRootTab.FRAME -> DeckStructureKey.FRAME
            else -> DeckStructureKey.NONE
        }

        val upperKey = when {
            nav.isMaskRangeMode -> UpperStructureKey.MASK_RANGE
            nav.drillMode == EditorDrillMode.CURVE -> UpperStructureKey.HIDDEN
            nav.drillMode == EditorDrillMode.FILTER -> UpperStructureKey.FILTER_DRILL
            nav.drillMode == EditorDrillMode.HSL -> UpperStructureKey.TONE_HSL
            nav.drillMode == EditorDrillMode.TONE -> when (nav.toneSubTab) {
                ToneSubTab.LIGHT -> UpperStructureKey.TONE_LIGHT
                ToneSubTab.COLOR -> UpperStructureKey.TONE_COLOR
                ToneSubTab.GRADING -> UpperStructureKey.TONE_GRADING
                ToneSubTab.HSL -> UpperStructureKey.TONE_HSL
                ToneSubTab.CURVE -> UpperStructureKey.HIDDEN
            }
            nav.rootTab == EditorRootTab.FILTER -> UpperStructureKey.ROOT_FILTER
            nav.rootTab == EditorRootTab.TONE -> UpperStructureKey.ROOT_TONE
            nav.rootTab == EditorRootTab.CROP -> UpperStructureKey.ROOT_CROP
            nav.rootTab == EditorRootTab.EFFECT -> UpperStructureKey.ROOT_EFFECT
            nav.rootTab == EditorRootTab.FRAME -> UpperStructureKey.ROOT_FRAME
            else -> UpperStructureKey.ROOT_PORTRAIT
        }

        val selectedBundledFilter = FilterCatalog[filter?.id]

        Box(modifier.fillMaxSize().onSizeChanged { editorSize = it }) {
            Box(
                Modifier
                    .fillMaxSize()
                    .graphicsLayer { alpha = if (entering) viewerFade else if (returning) 1f - returnProgress() else 1f }
                    .background(EditorDarkroomPalette.Canvas)
            )

            Column(Modifier.fillMaxSize()) {
                // ======== Layer 1: Minimal Darkroom Top Toolbar ========
                Row(
                    Modifier
                        .fillMaxWidth()
                        .statusBarsPadding()
                        .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal))
                        .padding(horizontal = 10.dp, vertical = 4.dp)
                        .height(46.dp)
                        .graphicsLayer {
                            val a = editorChromeAlpha() * fullscreenChromeAlpha
                            alpha = a
                            translationY = (1f - fullscreenChromeAlpha) * -12.dp.toPx()
                        },
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    TopIconCircle(StudioSymbol.X, "取消编辑", enabled = !busy && !cleanFullscreen) { finish(false) }

                    Spacer(Modifier.weight(1f))

                    Row(horizontalArrangement = Arrangement.spacedBy(2.dp), verticalAlignment = Alignment.CenterVertically) {
                        TopIconCircle(StudioSymbol.Undo2, "撤回", enabled = canUndo && !busy && !cleanFullscreen) { onHistory(false) }
                        TopIconCircle(StudioSymbol.Redo2, "重做", enabled = canRedo && !busy && !cleanFullscreen) { onHistory(true) }
                    }

                    Spacer(Modifier.weight(1f))

                    Box {
                        TopIconCircle(StudioSymbol.Ellipsis, "更多编辑操作", enabled = !busy && !cleanFullscreen) { showOverflowMenu = true }
                        DropdownMenu(
                            expanded = showOverflowMenu,
                            onDismissRequest = { showOverflowMenu = false },
                            containerColor = EditorDarkroomPalette.Panel,
                            shape = RoundedCornerShape(16.dp),
                        ) {
                            StudioChoice("复制调色参数", { showOverflowMenu = false; onCopy() },
                                Modifier.width(196.dp), symbol = StudioSymbol.Copy)
                            if (canPaste) {
                                StudioChoice("粘贴调色参数", { showOverflowMenu = false; onPaste() },
                                    Modifier.width(196.dp), symbol = StudioSymbol.Paste)
                            }
                            StudioChoice("复位本次全部调整", {
                                showOverflowMenu = false
                                scopeMaskId = null
                                nav = nav.selectRootTab(nav.rootTab)
                                onReset()
                            }, Modifier.width(196.dp), symbol = StudioSymbol.RotateCcw)
                        }
                    }

                    Spacer(Modifier.width(4.dp))

                    Box(
                        Modifier
                            .height(32.dp)
                            .studioPressable(enabled = !busy && !cleanFullscreen) { finish(true) }
                            .clip(RoundedCornerShape(999.dp))
                            .background(EditorDarkroomPalette.Accent)
                            .padding(horizontal = 15.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            "完成",
                            color = EditorDarkroomPalette.OnAccent,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                        )
                    }
                }

                // ======== Layer 2 + Layer 3 + Layer 4: Full-Bleed Canvas & Floating Overlays ========
                Box(Modifier.fillMaxWidth().weight(1f)) {
                    if (!isCropActive) {
                        Box(
                            Modifier
                                .fillMaxSize()
                                .padding(horizontal = 8.dp, vertical = 4.dp)
                                .then(measurePreview)
                                .clipToBounds()
                                .onSizeChanged { gesture.viewSize = it }
                                .editorImageGestures(
                                    gestureState = gesture,
                                    maskMode = nav.isMaskRangeMode,
                                    transformEnabled = { !entering && !returning && !busy },
                                    onTransformActive = ::onCanvasTransform,
                                    onSingleTap = {
                                        if (showScopePopup) showScopePopup = false
                                        else if (!nav.isMaskRangeMode) cleanFullscreen = !cleanFullscreen
                                    },
                                )
                        ) {
                            Box(
                                Modifier
                                    .fillMaxSize()
                                    .graphicsLayer {
                                        alpha = if (entering || returning) 0f else 1f
                                        scaleX = gesture.scale
                                        scaleY = gesture.scale
                                        translationX = gesture.offset.x
                                        translationY = gesture.offset.y
                                        transformOrigin = TransformOrigin(0f, 0f)
                                    }
                            ) {
                                val displayedPhotoFrame = if (comparing || nav.isMaskRangeMode) null else photoFrame
                                PhotoFramedViewport(
                                    bitmap = displayedFrame,
                                    geometry = displayedGeometry,
                                    frame = displayedPhotoFrame,
                                    exif = photoExif,
                                    description = photo.displayName,
                                    modifier = Modifier.fillMaxSize(),
                                ) {
                                    val overlayLayer = when {
                                        nav.isMaskRangeMode -> scopeMask
                                        flashMaskId != null -> layers.firstOrNull { it.id == flashMaskId }
                                        else -> null
                                    }
                                    if (overlayLayer != null) {
                                        val overlayAlpha = if (nav.isMaskRangeMode) 1f else maskFlashAlpha.value
                                        MaskOverlay(
                                            layer = overlayLayer,
                                            componentIndex = maskComponentIndex,
                                            tool = maskTool,
                                            subtract = maskSubtract,
                                            radius = maskRadius,
                                            feather = maskFeather,
                                            opacity = maskOpacity,
                                            showOverlay = true,
                                            imageWidth = displayedFrame.width,
                                            imageHeight = displayedFrame.height,
                                            editable = nav.isMaskRangeMode,
                                            overlayAlpha = overlayAlpha,
                                            onCommit = { target, part ->
                                                val updated = layers.map { layer ->
                                                    if (layer.id != overlayLayer.id) layer
                                                    else {
                                                        val nextComponents = if (part.tool == MaskTool.BRUSH) {
                                                            val hasOnlyPlaceholder = layer.components.size == 1 &&
                                                                layer.components[0].tool == MaskTool.BRUSH &&
                                                                layer.components[0].points.isEmpty()
                                                            if (hasOnlyPlaceholder) listOf(part)
                                                            else layer.components + part
                                                        } else if (target in layer.components.indices) {
                                                            layer.components.toMutableList().also { it[target] = part }
                                                        } else {
                                                            listOf(part)
                                                        }
                                                        layer.copy(components = nextComponents)
                                                    }
                                                }
                                                maskComponentIndex = if (part.tool == MaskTool.BRUSH) {
                                                    updated.firstOrNull { it.id == overlayLayer.id }?.components?.lastIndex ?: 0
                                                } else 0
                                                onMasks(updated)
                                            },
                                            modifier = Modifier.fillMaxSize(),
                                        )
                                    }
                                }
                            }
                        }
                    }

                    // Live Histogram top-left overlay
                    if (showHistogram && !isCropActive && !cleanFullscreen) {
                        HistogramOverlay(
                            photoKey = photo.uri,
                            bitmap = displayedFrame,
                            modifier = Modifier
                                .align(Alignment.TopStart)
                                .padding(start = 12.dp, top = 8.dp)
                                .alpha(editorChromeAlpha() * deckVisibilityAlpha),
                        )
                    }

                    // Comparing badge / Inline Toast at top center
                    val topBanner = when {
                        comparing -> "原图对比"
                        inlineNotice != null -> inlineNotice
                        else -> null
                    }
                    androidx.compose.animation.AnimatedVisibility(
                        visible = topBanner != null,
                        enter = fadeIn(tween(150)),
                        exit = fadeOut(tween(180)),
                        modifier = Modifier.align(Alignment.TopCenter).zIndex(1f).padding(top = 10.dp),
                    ) {
                        Text(
                            topBanner.orEmpty(),
                            color = if (comparing) EditorDarkroomPalette.OnAccent else StudioColors.Ink,
                            fontSize = 11.5.sp,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier
                                .clip(RoundedCornerShape(999.dp))
                                .background(if (comparing) EditorDarkroomPalette.Accent else Color(0xD9191B21))
                                .border(1.dp, EditorDarkroomPalette.HairlineStrong, RoundedCornerShape(999.dp))
                                .padding(horizontal = 12.dp, vertical = 5.dp),
                        )
                    }

                    // Only crop shares layout space with the tools. Other tabs keep their full-bleed canvas.
                    EditorToolStack(
                        isCropActive = isCropActive,
                        modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth(),
                        toolsAlpha = { editorChromeAlpha() * deckVisibilityAlpha },
                        cropPreview = { available ->
                            CropCanvasLayer(
                                controller = cropController,
                                bitmap = displayedFrame,
                                geometry = displayedGeometry,
                                onChange = onGeometry,
                                modifier = available
                                    .padding(horizontal = 12.dp, vertical = 6.dp)
                                    .then(measurePreview)
                                    .graphicsLayer { alpha = if (entering || returning) 0f else 1f },
                            )
                        },
                    ) {
                        AnimatedVisibility(
                            visible = showScopePopup && !isCropActive && !nav.isMaskRangeMode && !chromeSuppressed && !cleanFullscreen,
                            enter = slideInVertically(tween(240, easing = PixCakeEase)) { it / 3 } + fadeIn(tween(200)),
                            exit = slideOutVertically(tween(180)) { it / 3 } + fadeOut(tween(160)),
                            modifier = Modifier.padding(start = 12.dp, bottom = 6.dp),
                        ) {
                            MaskScopePopup(
                                layers = layers,
                                scopeMaskId = scopeMaskId,
                                detectingFace = detectingFace,
                                onSelectGlobal = { scopeMaskId = null },
                                onSelectMask = { id ->
                                    scopeMaskId = id
                                    showNotice("当前调色仅作用于「${layers.firstOrNull { it.id == id }?.name ?: "蒙版"}」")
                                },
                                onEditMaskRange = { id -> enterMaskRangeFor(id) },
                                onToggleMaskEnabled = { id ->
                                    onMasks(layers.map { if (it.id == id) it.copy(enabled = !it.enabled) else it })
                                },
                                onDuplicateMask = { id ->
                                    val src = layers.firstOrNull { it.id == id } ?: return@MaskScopePopup
                                    val copy = src.copy(id = UUID.randomUUID().toString(), name = "${src.name} 副本")
                                    onMasks(layers + copy)
                                    scopeMaskId = copy.id
                                },
                                onRenameMask = { id, newName ->
                                    onMasks(layers.map { if (it.id == id) it.copy(name = newName) else it })
                                },
                                onDeleteMask = { id ->
                                    val remaining = layers.filterNot { it.id == id }
                                    onMasks(remaining)
                                    if (scopeMaskId == id) scopeMaskId = null
                                },
                                onCreateMask = { tool -> createMaskAndEdit(tool) },
                                onCreateFaceMask = { detectFaceMask(enterRangeAfter = false) },
                                onDismiss = { showScopePopup = false },
                            )
                        }

                        if (deckKey == DeckStructureKey.EFFECT && expandedEffectId != null) {
                            val subs = effectSubControls(expandedEffectId!!)
                            EditorSubSliderBubble(
                                visible = !chromeSuppressed && !cleanFullscreen,
                                title = expandedEffectId!!,
                                controls = subs,
                                params = activeTone,
                                scopeKey = scopeKey,
                                onChange = ::updateActiveTone,
                                onGesture = onGesture,
                                onClose = { expandedEffectId = null },
                            )
                        }

                        // --- Layer 3: Canvas Contextual Floating Bar ---
                        if (!isCropActive && !nav.isMaskRangeMode) {
                            Row(
                                Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    val masked = scopeMask != null
                                    Row(
                                        Modifier
                                            .height(34.dp)
                                            .studioPressable(enabled = !chromeSuppressed && !cleanFullscreen) {
                                                showScopePopup = !showScopePopup
                                            }
                                            .clip(RoundedCornerShape(999.dp))
                                            .background(if (masked) Color(0xDE221E0C) else Color(0xCC16181E))
                                            .border(
                                                1.dp,
                                                if (masked) EditorDarkroomPalette.Accent.copy(alpha = 0.72f)
                                                else EditorDarkroomPalette.HairlineStrong,
                                                RoundedCornerShape(999.dp),
                                            )
                                            .padding(horizontal = 11.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                                    ) {
                                        if (masked) {
                                            Box(Modifier.size(7.dp).clip(CircleShape).background(EditorDarkroomPalette.Accent))
                                        } else {
                                            StudioIcon(StudioSymbol.Layers2, Modifier.size(14.dp), tint = StudioColors.Ink)
                                        }
                                        Text(
                                            scopeMask?.name ?: "全图",
                                            color = if (masked) StudioColors.Accent else StudioColors.Ink,
                                            fontSize = 12.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.widthIn(max = 96.dp),
                                        )
                                        if (!masked && layers.isNotEmpty()) {
                                            Text(
                                                "${layers.size}",
                                                color = EditorDarkroomPalette.OnAccent,
                                                fontSize = 10.sp,
                                                fontWeight = FontWeight.Bold,
                                                modifier = Modifier
                                                    .clip(CircleShape)
                                                    .background(EditorDarkroomPalette.Accent)
                                                    .padding(horizontal = 5.dp, vertical = 0.5.dp),
                                            )
                                        }
                                        Text("▾", color = if (masked) StudioColors.Accent else StudioColors.Muted, fontSize = 11.sp)
                                    }

                                    if (scopeMask != null) {
                                        Box(
                                            Modifier
                                                .height(34.dp)
                                                .studioPressable { enterMaskRangeFor(scopeMask.id) }
                                                .clip(RoundedCornerShape(999.dp))
                                                .background(Color(0xCC16181E))
                                                .border(1.dp, EditorDarkroomPalette.HairlineStrong, RoundedCornerShape(999.dp))
                                                .padding(horizontal = 10.dp),
                                            contentAlignment = Alignment.Center,
                                        ) {
                                            Text("范围", color = StudioColors.Ink, fontSize = 11.5.sp, fontWeight = FontWeight.Medium)
                                        }
                                        Box(
                                            Modifier
                                                .size(34.dp)
                                                .studioPressable {
                                                    onMasks(layers.map {
                                                        if (it.id == scopeMask.id) it.copy(enabled = !it.enabled) else it
                                                    })
                                                }
                                                .clip(CircleShape)
                                                .background(if (scopeMask.enabled) Color(0xCC16181E) else Color(0xAA2A181B))
                                                .border(
                                                    1.dp,
                                                    if (scopeMask.enabled) EditorDarkroomPalette.HairlineStrong
                                                    else StudioColors.Danger.copy(alpha = 0.55f),
                                                    CircleShape,
                                                ),
                                            contentAlignment = Alignment.Center,
                                        ) {
                                            StudioIcon(
                                                if (scopeMask.enabled) StudioSymbol.Sun else StudioSymbol.CircleOff,
                                                Modifier.size(15.dp),
                                                label = if (scopeMask.enabled) "蒙版已启用" else "蒙版已隐藏",
                                                tint = if (scopeMask.enabled) StudioColors.Accent else StudioColors.Danger,
                                            )
                                        }
                                    }
                                }

                                Spacer(Modifier.weight(1f))

                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                                ) {
                                    Box(
                                        Modifier
                                            .size(36.dp)
                                            .studioPressable(selected = showHistogram) { showHistogram = !showHistogram }
                                            .clip(CircleShape)
                                            .background(if (showHistogram) EditorDarkroomPalette.AccentDim else Color(0xCC16181E))
                                            .border(
                                                1.dp,
                                                if (showHistogram) EditorDarkroomPalette.Accent.copy(alpha = 0.65f)
                                                else EditorDarkroomPalette.HairlineStrong,
                                                CircleShape,
                                            ),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        StudioIcon(
                                            StudioSymbol.ChartNoAxesColumn,
                                            Modifier.size(16.dp),
                                            label = if (showHistogram) "隐藏直方图" else "显示直方图",
                                            tint = if (showHistogram) StudioColors.Accent else StudioColors.Ink,
                                        )
                                    }
                                    CompareButton(photoKey = photo.uri, comparing = comparing, onCompare = { comparing = it })
                                }
                            }
                        }

                        // --- Layer 4: Floating Translucent Deck ---
                        AnimatedContent(
                            targetState = deckKey,
                            transitionSpec = {
                                verticalTransitionSpec(
                                    kind = nav.lastTransition,
                                    enterMs = 450,
                                    exitMs = 260,
                                    offsetFraction = 0.42f,
                                )
                            },
                            label = "floatingDeck",
                        ) { currentDeck ->
                            if (currentDeck != DeckStructureKey.NONE) {
                                Column(
                                    Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 12.dp, vertical = 4.dp)
                                        .clip(RoundedCornerShape(18.dp))
                                        .background(EditorDarkroomPalette.FloatDeck)
                                        .border(1.dp, EditorDarkroomPalette.Hairline, RoundedCornerShape(18.dp))
                                        .padding(horizontal = 12.dp, vertical = 8.dp),
                                    verticalArrangement = Arrangement.spacedBy(4.dp),
                                ) {
                                    if (scopeMask != null && !nav.isMaskRangeMode &&
                                        currentDeck != DeckStructureKey.CROP &&
                                        currentDeck != DeckStructureKey.FILTER_DRILL &&
                                        currentDeck != DeckStructureKey.PORTRAIT) {
                                        Row(
                                            Modifier.fillMaxWidth().padding(bottom = 2.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                        ) {
                                            Box(Modifier.size(6.dp).clip(CircleShape).background(EditorDarkroomPalette.Accent))
                                            Spacer(Modifier.width(6.dp))
                                            Text(
                                                "仅作用于「${scopeMask.name}」",
                                                color = StudioColors.Accent,
                                                fontSize = 11.sp,
                                                fontWeight = FontWeight.Medium,
                                            )
                                            Spacer(Modifier.weight(1f))
                                            Text(
                                                "切回全图",
                                                color = StudioColors.Muted,
                                                fontSize = 10.5.sp,
                                                modifier = Modifier
                                                    .clickable { scopeMaskId = null }
                                                    .padding(horizontal = 4.dp, vertical = 1.dp),
                                            )
                                        }
                                    }

                                    when (currentDeck) {
                                        DeckStructureKey.MASK_RANGE -> {
                                            val currentPart = scopeMask?.components?.getOrNull(maskComponentIndex)
                                                ?: scopeMask?.components?.firstOrNull()
                                            fun updateMaskPart(transform: (MaskComponent) -> MaskComponent) {
                                                val target = scopeMask ?: return
                                                if (target.components.isEmpty()) return
                                                val idx = maskComponentIndex.coerceIn(0, target.components.lastIndex)
                                                val updatedList = target.components.mapIndexed { i, c ->
                                                    if (maskTool == MaskTool.BRUSH || i == idx) transform(c) else c
                                                }
                                                onMasks(layers.map { if (it.id == target.id) it.copy(components = updatedList) else it })
                                            }
                                            MaskRangeFloatingDeck(
                                                tool = maskTool,
                                                subtract = maskSubtract,
                                                activeParam = maskRangeParam,
                                                radius = maskRadius,
                                                feather = maskFeather,
                                                opacity = maskOpacity,
                                                rotation = currentPart?.rotation ?: 0f,
                                                onRadius = { v ->
                                                    maskRadius = v
                                                    val target = scopeMask
                                                    if (target != null && target.components.size == 1 &&
                                                        target.components[0].tool == MaskTool.BRUSH &&
                                                        target.components[0].points.isEmpty()) {
                                                        updateMaskPart { it.copy(radius = v) }
                                                    }
                                                },
                                                onFeather = { v ->
                                                    maskFeather = v
                                                    updateMaskPart { it.copy(feather = v) }
                                                },
                                                onOpacity = { v ->
                                                    maskOpacity = v
                                                    updateMaskPart { it.copy(opacity = v) }
                                                },
                                                onRotation = { v -> updateMaskPart { it.copy(rotation = v) } },
                                                onGesture = onGesture,
                                            )
                                        }

                                        DeckStructureKey.CROP -> {
                                            CropFloatingRulerDeck(
                                                controller = cropController,
                                                geometry = geometry,
                                                onChange = onGeometry,
                                                onGesture = onGesture,
                                            )
                                        }

                                        DeckStructureKey.FILTER_DRILL -> {
                                            val active = selectedBundledFilter
                                            val activeSelection = filter?.takeIf { active != null }
                                            if (active != null && activeSelection != null) {
                                                FloatingParameterSlider(
                                                    label = active.name,
                                                    display = "${activeSelection.strength}",
                                                    value = activeSelection.strength.toFloat(),
                                                    range = 0f..100f,
                                                    default = DefaultFilterStrength.toFloat(),
                                                    controlKey = "${photo.uri}:lut:${activeSelection.id}",
                                                    onChange = { v ->
                                                        onFilterStrength(activeSelection.id, v.roundToInt().coerceIn(0, 100))
                                                    },
                                                    onGesture = onGesture,
                                                    showHint = showSliderHint,
                                                    onDismissHint = { showSliderHint = false },
                                                )
                                            } else {
                                                Text(
                                                    "点选下方滤镜卡片预览实时 3D LUT 效果",
                                                    color = StudioColors.Muted,
                                                    fontSize = 11.5.sp,
                                                    modifier = Modifier.padding(vertical = 6.dp),
                                                )
                                            }
                                        }

                                        DeckStructureKey.TONE_LIGHT -> {
                                            val controls = toneControls(0, 0, 0, false)
                                            val def = controls.firstOrNull { it.id == lightControlId } ?: controls.first()
                                            val v = def.get(activeTone)
                                            FloatingParameterSlider(
                                                label = def.label,
                                                display = def.format(v),
                                                value = v,
                                                range = def.range,
                                                default = def.default,
                                                controlKey = "$scopeKey:light:${def.id}",
                                                onChange = { updateActiveTone(def.set(activeTone, it)) },
                                                onGesture = onGesture,
                                                showHint = showSliderHint,
                                                onDismissHint = { showSliderHint = false },
                                            )
                                        }

                                        DeckStructureKey.TONE_COLOR -> {
                                            if (colorControlId == "黑白") {
                                                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                                    Row(
                                                        Modifier.fillMaxWidth(),
                                                        verticalAlignment = Alignment.CenterVertically,
                                                        horizontalArrangement = Arrangement.SpaceBetween,
                                                    ) {
                                                        Text(
                                                            if (activeTone.blackWhite) "黑白已开启 · 调节各色明度" else "黑白模式已关闭",
                                                            color = if (activeTone.blackWhite) StudioColors.Accent else StudioColors.Muted,
                                                            fontSize = 11.5.sp,
                                                        )
                                                        Text(
                                                            if (activeTone.blackWhite) "关闭黑白" else "开启黑白",
                                                            color = if (activeTone.blackWhite) EditorDarkroomPalette.OnAccent else StudioColors.Accent,
                                                            fontSize = 11.sp,
                                                            fontWeight = FontWeight.SemiBold,
                                                            modifier = Modifier
                                                                .clip(RoundedCornerShape(999.dp))
                                                                .background(if (activeTone.blackWhite) EditorDarkroomPalette.Accent else EditorDarkroomPalette.AccentDim)
                                                                .clickable { updateActiveTone(activeTone.copy(blackWhite = !activeTone.blackWhite)) }
                                                                .padding(horizontal = 10.dp, vertical = 4.dp),
                                                        )
                                                    }
                                                    if (activeTone.blackWhite) {
                                                        EditorColorTabs(
                                                            selected = bwMixIndex,
                                                            onSelect = { bwMixIndex = it },
                                                            editedFlags = List(ToneParams.HSL_COUNT) {
                                                                abs(activeTone.bwMix.getOrElse(it) { 0f }) > 0.0005f
                                                            },
                                                        )
                                                        val def = bwMixControl(bwMixIndex)
                                                        val v = def.get(activeTone)
                                                        FloatingParameterSlider(
                                                            label = def.label,
                                                            display = def.format(v),
                                                            value = v,
                                                            range = def.range,
                                                            default = def.default,
                                                            controlKey = "$scopeKey:bw:$bwMixIndex",
                                                            onChange = { updateActiveTone(def.set(activeTone, it)) },
                                                            onGesture = onGesture,
                                                        )
                                                    }
                                                }
                                            } else {
                                                val controls = toneControls(1, 0, 0, activeTone.blackWhite)
                                                val def = controls.firstOrNull { it.id == colorControlId } ?: controls.first()
                                                val v = def.get(activeTone)
                                                FloatingParameterSlider(
                                                    label = def.label,
                                                    display = def.format(v),
                                                    value = v,
                                                    range = def.range,
                                                    default = def.default,
                                                    controlKey = "$scopeKey:color:${def.id}",
                                                    onChange = { updateActiveTone(def.set(activeTone, it)) },
                                                    onGesture = onGesture,
                                                    trackGradient = sliderGradientFor(def.id),
                                                    showHint = showSliderHint,
                                                    onDismissHint = { showSliderHint = false },
                                                )
                                            }
                                        }

                                        DeckStructureKey.TONE_HSL -> {
                                            val def = hslDimensionControl(hslColorIndex, nav.hslDimension)
                                            val v = def.get(activeTone)
                                            FloatingParameterSlider(
                                                label = def.label,
                                                display = def.format(v),
                                                value = v,
                                                range = def.range,
                                                default = def.default,
                                                controlKey = "$scopeKey:hsl:$hslColorIndex:${nav.hslDimension.name}",
                                                onChange = { updateActiveTone(def.set(activeTone, it)) },
                                                onGesture = onGesture,
                                                trackGradient = sliderGradientFor(def.id, hslColorIndex),
                                                showHint = showSliderHint,
                                                onDismissHint = { showSliderHint = false },
                                            )
                                        }

                                        DeckStructureKey.TONE_CURVE -> {
                                            Box(Modifier.fillMaxWidth().height(228.dp)) {
                                                CurveEditor(
                                                    params = activeTone,
                                                    onChange = ::updateActiveTone,
                                                    scopeKey = scopeKey,
                                                    channel = nav.curveChannel.index,
                                                    onGesture = onGesture,
                                                )
                                            }
                                        }

                                        DeckStructureKey.TONE_GRADING -> {
                                            when (gradingZoneIndex) {
                                                4 -> {
                                                    val def = gradingBalanceControl()
                                                    val v = def.get(activeTone)
                                                    FloatingParameterSlider(
                                                        label = def.label,
                                                        display = def.format(v),
                                                        value = v,
                                                        range = def.range,
                                                        default = def.default,
                                                        controlKey = "$scopeKey:grade:balance",
                                                        onChange = { updateActiveTone(def.set(activeTone, it)) },
                                                        onGesture = onGesture,
                                                    )
                                                }
                                                5 -> {
                                                    val def = gradingBlendingControl()
                                                    val v = def.get(activeTone)
                                                    FloatingParameterSlider(
                                                        label = def.label,
                                                        display = def.format(v),
                                                        value = v,
                                                        range = def.range,
                                                        default = def.default,
                                                        controlKey = "$scopeKey:grade:blending",
                                                        onChange = { updateActiveTone(def.set(activeTone, it)) },
                                                        onGesture = onGesture,
                                                    )
                                                }
                                                else -> {
                                                    val zoneControls = gradingZoneControls(gradingZoneIndex)
                                                    val dim = gradingSubDim.coerceIn(0, 2)
                                                    val def = zoneControls[dim]
                                                    val v = def.get(activeTone)
                                                    val zoneHue = activeTone.grading.getOrElse(gradingZoneIndex) { ColorGrade() }.hue
                                                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                                        Row(
                                                            Modifier.fillMaxWidth(),
                                                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                                                            verticalAlignment = Alignment.CenterVertically,
                                                        ) {
                                                            listOf("色相", "饱和度", "明度").forEachIndexed { idx, name ->
                                                                val active = idx == dim
                                                                Text(
                                                                    name,
                                                                    color = if (active) EditorDarkroomPalette.OnAccent else StudioColors.Muted,
                                                                    fontSize = 11.sp,
                                                                    fontWeight = if (active) FontWeight.Bold else FontWeight.Normal,
                                                                    modifier = Modifier
                                                                        .clip(RoundedCornerShape(999.dp))
                                                                        .background(if (active) EditorDarkroomPalette.Accent else Color.White.copy(alpha = 0.06f))
                                                                        .clickable { gradingSubDim = idx }
                                                                        .padding(horizontal = 10.dp, vertical = 3.dp),
                                                                )
                                                            }
                                                        }
                                                        FloatingParameterSlider(
                                                            label = def.label,
                                                            display = def.format(v),
                                                            value = v,
                                                            range = def.range,
                                                            default = def.default,
                                                            controlKey = "$scopeKey:grade:$gradingZoneIndex:$dim",
                                                            onChange = { updateActiveTone(def.set(activeTone, it)) },
                                                            onGesture = onGesture,
                                                            trackGradient = sliderGradientFor(def.id, gradeHue = zoneHue),
                                                        )
                                                    }
                                                }
                                            }
                                        }

                                        DeckStructureKey.EFFECT -> {
                                            val controls = effectPrimaryControls()
                                            val def = controls.firstOrNull { it.id == effectControlId } ?: controls.first()
                                            val v = def.get(activeTone)
                                            val hasSub = effectSubControls(def.id).isNotEmpty()
                                            FloatingParameterSlider(
                                                label = def.label,
                                                display = def.format(v),
                                                value = v,
                                                range = def.range,
                                                default = def.default,
                                                controlKey = "$scopeKey:effect:${def.id}",
                                                onChange = { updateActiveTone(def.set(activeTone, it)) },
                                                onGesture = onGesture,
                                                expandable = hasSub,
                                                expanded = expandedEffectId == def.id,
                                                onToggleExpand = {
                                                    expandedEffectId = if (expandedEffectId == def.id) null else def.id
                                                },
                                                showHint = showSliderHint,
                                                onDismissHint = { showSliderHint = false },
                                            )
                                        }

                                        DeckStructureKey.PORTRAIT -> {
                                            val faceMask = layers.firstOrNull { it.id == scopeMaskId && it.id.startsWith("face-light:") }
                                                ?: layers.firstOrNull { it.id.startsWith("face-light:") }
                                            if (faceMask != null) {
                                                val ev = faceMask.tone.exposure
                                                FloatingParameterSlider(
                                                    label = faceMask.name,
                                                    display = String.format(Locale.US, if (ev >= 0f) "+%.2f" else "%.2f", ev),
                                                    value = ev,
                                                    range = -2f..2f,
                                                    default = 0f,
                                                    controlKey = "${photo.uri}:portrait:${faceMask.id}",
                                                    onChange = { nextEv ->
                                                        onMasks(layers.map {
                                                            if (it.id == faceMask.id) it.copy(tone = it.tone.copy(exposure = nextEv)) else it
                                                        })
                                                    },
                                                    onGesture = onGesture,
                                                )
                                            } else {
                                                Text(
                                                    "点击下方「一键面部提亮」自动识别人物面部并生成柔和补光蒙版",
                                                    color = StudioColors.Muted,
                                                    fontSize = 11.5.sp,
                                                    modifier = Modifier.padding(vertical = 6.dp),
                                                )
                                            }
                                        }

                                        DeckStructureKey.FRAME -> {
                                            PhotoFrameDeck(
                                                category = nav.frameCategory,
                                                selectedFrame = photoFrame,
                                                previewCache = framePreviews,
                                                onSelectFrame = onPhotoFrame,
                                                onGesture = onGesture,
                                            )
                                        }

                                        DeckStructureKey.NONE -> Unit
                                    }
                                }
                            }
                        }
                    }
                }

                // ======== Bottom Panel: Layer 5 (Dynamic Upper Strip) + Layer 6 (5-Tab Root or [×] Sub [✓]) ========
                Column(
                    Modifier
                        .fillMaxWidth()
                        .background(EditorDarkroomPalette.Panel)
                        .graphicsLayer { alpha = editorChromeAlpha() * fullscreenChromeAlpha }
                        .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal)),
                ) {
                    Box(Modifier.fillMaxWidth().height(0.8.dp).background(EditorDarkroomPalette.Hairline))

                    // --- Layer 5: Dynamic Upper Strip (L2 or L3; hidden in Curve!) ---
                    AnimatedContent(
                        targetState = upperKey,
                        transitionSpec = {
                            verticalTransitionSpec(
                                kind = nav.lastTransition,
                                enterMs = 430,
                                exitMs = 260,
                                offsetFraction = 0.65f,
                            )
                        },
                        label = "upperStrip",
                    ) { strip ->
                        when (strip) {
                            UpperStructureKey.HIDDEN -> {
                                Spacer(Modifier.fillMaxWidth().height(0.dp))
                            }

                            UpperStructureKey.MASK_RANGE -> {
                                MaskRangeToolsStrip(
                                    tool = maskTool,
                                    subtract = maskSubtract,
                                    inverted = scopeMask?.inverted == true,
                                    activeParam = maskRangeParam,
                                    onSubtract = { maskSubtract = it },
                                    onSelectParam = { maskRangeParam = it },
                                    onToggleInvert = {
                                        val target = scopeMask ?: return@MaskRangeToolsStrip
                                        onMasks(layers.map { if (it.id == target.id) it.copy(inverted = !it.inverted) else it })
                                    },
                                )
                            }

                            UpperStructureKey.FILTER_DRILL -> {
                                val collection = nav.filterCollection
                                val groups = remember(collection) { FilterCatalog.groups(collection) }
                                val choices = remember(collection, filterGroup) { FilterCatalog.choices(collection, filterGroup) }
                                Column(
                                    Modifier.fillMaxWidth().padding(top = 6.dp, bottom = 6.dp),
                                    verticalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    if (groups.size > 1) {
                                        Row(
                                            Modifier
                                                .fillMaxWidth()
                                                .horizontalScroll(rememberScrollState())
                                                .padding(horizontal = 12.dp),
                                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                        ) {
                                            FilterSubGroupPill("全部分类", filterGroup == null) { filterGroup = null }
                                            groups.forEach { g ->
                                                FilterSubGroupPill(g, filterGroup == g) { filterGroup = g }
                                            }
                                        }
                                    }
                                    key(collection, filterGroup) {
                                        LazyRow(
                                            Modifier.fillMaxWidth().heightIn(min = 76.dp).selectableGroup(),
                                            contentPadding = PaddingValues(horizontal = 12.dp),
                                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        ) {
                                            item(key = "none") {
                                                DarkroomFilterCard(
                                                    name = "无滤镜",
                                                    selected = selectedBundledFilter == null,
                                                    bitmap = null,
                                                    placeholder = StudioSymbol.CircleOff,
                                                ) { onSelectFilter(null) }
                                            }
                                            items(choices, key = { it.id }) { item ->
                                                val loader = filterPreviews
                                                var thumb by remember(loader, item.id) { mutableStateOf<Bitmap?>(loader?.cached(item.id)) }
                                                LaunchedEffect(loader, item.id) {
                                                    if (thumb == null) thumb = loader?.load(item.id)
                                                }
                                                DarkroomFilterCard(
                                                    name = item.name,
                                                    selected = filter?.id == item.id,
                                                    bitmap = thumb,
                                                    placeholder = StudioSymbol.Filter,
                                                ) { onSelectFilter(item.id) }
                                            }
                                        }
                                    }
                                }
                            }

                            UpperStructureKey.TONE_LIGHT -> {
                                val controls = toneControls(0, 0, 0, false)
                                val icons = listOf(
                                    StudioSymbol.Sun, StudioSymbol.Contrast, StudioSymbol.SunMedium,
                                    StudioSymbol.Eclipse, StudioSymbol.Circle, StudioSymbol.Moon,
                                )
                                Row(
                                    Modifier
                                        .fillMaxWidth()
                                        .horizontalScroll(rememberScrollState())
                                        .padding(horizontal = 10.dp, vertical = 6.dp),
                                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                                ) {
                                    controls.forEachIndexed { idx, def ->
                                        val edited = isControlEdited(def.get(activeTone), def.default)
                                        SubToolItem(
                                            symbol = icons.getOrElse(idx) { StudioSymbol.Sun },
                                            label = def.label,
                                            selected = lightControlId == def.id,
                                            edited = edited,
                                        ) { lightControlId = def.id }
                                    }
                                }
                            }

                            UpperStructureKey.TONE_COLOR -> {
                                val controls = toneControls(1, 0, 0, activeTone.blackWhite)
                                val icons = listOf(
                                    StudioSymbol.Thermometer, StudioSymbol.Pipette,
                                    StudioSymbol.Droplets, StudioSymbol.Flower2,
                                )
                                Row(
                                    Modifier
                                        .fillMaxWidth()
                                        .horizontalScroll(rememberScrollState())
                                        .padding(horizontal = 10.dp, vertical = 6.dp),
                                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                                ) {
                                    controls.forEachIndexed { idx, def ->
                                        val edited = isControlEdited(def.get(activeTone), def.default)
                                        SubToolItem(
                                            symbol = icons.getOrElse(idx) { StudioSymbol.Palette },
                                            label = def.label,
                                            selected = colorControlId == def.id,
                                            edited = edited,
                                        ) { colorControlId = def.id }
                                    }
                                    SubToolItem(
                                        symbol = StudioSymbol.Contrast,
                                        label = "黑白",
                                        selected = colorControlId == "黑白",
                                        edited = activeTone.blackWhite || activeTone.bwMix.any { abs(it) > 0.0005f },
                                    ) {
                                        if (colorControlId == "黑白") {
                                            updateActiveTone(activeTone.copy(blackWhite = !activeTone.blackWhite))
                                        } else {
                                            colorControlId = "黑白"
                                            if (!activeTone.blackWhite) updateActiveTone(activeTone.copy(blackWhite = true))
                                        }
                                    }
                                }
                            }

                            UpperStructureKey.TONE_HSL -> {
                                EditorColorTabs(
                                    selected = hslColorIndex,
                                    onSelect = { hslColorIndex = it },
                                    editedFlags = List(ToneParams.HSL_COUNT) { hasHslColorEdits(activeTone, it) },
                                    modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp),
                                )
                            }

                            UpperStructureKey.TONE_GRADING -> {
                                val items = listOf(
                                    Triple("阴影", StudioSymbol.Moon, hasGradingZoneEdits(activeTone, 0)),
                                    Triple("中间调", StudioSymbol.Contrast, hasGradingZoneEdits(activeTone, 1)),
                                    Triple("高光", StudioSymbol.Sun, hasGradingZoneEdits(activeTone, 2)),
                                    Triple("全局", StudioSymbol.Aperture, hasGradingZoneEdits(activeTone, 3)),
                                    Triple("平衡", StudioSymbol.Scale, abs(activeTone.gradingBalance) > 0.0005f),
                                    Triple("混合", StudioSymbol.Blend, abs(activeTone.gradingBlending - 0.5f) > 0.0005f),
                                )
                                Row(
                                    Modifier
                                        .fillMaxWidth()
                                        .horizontalScroll(rememberScrollState())
                                        .padding(horizontal = 10.dp, vertical = 6.dp),
                                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                                ) {
                                    items.forEachIndexed { idx, (label, sym, edited) ->
                                        SubToolItem(
                                            symbol = sym,
                                            label = label,
                                            selected = gradingZoneIndex == idx,
                                            edited = edited,
                                        ) { gradingZoneIndex = idx }
                                    }
                                }
                            }

                            UpperStructureKey.ROOT_FILTER -> {
                                // Effect-grouped FilterCollections as Level-2 tabs -> click drills down into sub-groups + 196 LUT cards!
                                Row(
                                    Modifier
                                        .fillMaxWidth()
                                        .horizontalScroll(rememberScrollState())
                                        .padding(horizontal = 12.dp, vertical = 8.dp),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    FilterCollection.entries.forEach { col ->
                                        val count = FilterCatalog.choices(col, null).size
                                        val hasActiveInCol = filter.hasEffect && when (col) {
                                            FilterCollection.ALL -> true
                                            FilterCollection.HOT -> FilterCatalog.isFeatured(filter?.id)
                                            else -> selectedBundledFilter?.collection == col
                                        }
                                        Level2CategoryCard(
                                            symbol = filterCollectionSymbol(col),
                                            label = col.label,
                                            badge = "$count",
                                            edited = hasActiveInCol,
                                        ) {
                                            nav = nav.openFilterCollection(col, currentSnapshot())
                                        }
                                    }
                                }
                            }

                            UpperStructureKey.ROOT_TONE -> {
                                Row(
                                    Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 8.dp, vertical = 6.dp),
                                    horizontalArrangement = Arrangement.SpaceEvenly,
                                ) {
                                    ToneSubTab.entries.forEach { sub ->
                                        val enabled = scopeMask == null || sub.maskSupported
                                        SubToolItem(
                                            symbol = toneSubSymbol(sub),
                                            label = sub.label,
                                            selected = false,
                                            edited = hasToneSubTabEdits(sub, activeTone),
                                            enabled = enabled,
                                            modifier = Modifier.weight(1f),
                                        ) {
                                            nav = nav.openToneSubTab(sub, currentSnapshot(), scopeMask != null)
                                        }
                                    }
                                }
                            }

                            UpperStructureKey.ROOT_CROP -> {
                                CropBottomToolsStrip(
                                    controller = cropController,
                                    geometry = geometry,
                                    onChange = onGeometry,
                                )
                            }

                            UpperStructureKey.ROOT_EFFECT -> {
                                val controls = effectPrimaryControls()
                                val icons = listOf(
                                    StudioSymbol.Grip, StudioSymbol.Sparkles, StudioSymbol.SunDim,
                                    StudioSymbol.Aperture, StudioSymbol.CircleDot, StudioSymbol.Focus,
                                )
                                Row(
                                    Modifier
                                        .fillMaxWidth()
                                        .horizontalScroll(rememberScrollState())
                                        .padding(horizontal = 10.dp, vertical = 6.dp),
                                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                                ) {
                                    controls.forEachIndexed { idx, def ->
                                        val edited = isControlEdited(def.get(activeTone), def.default)
                                        SubToolItem(
                                            symbol = icons.getOrElse(idx) { StudioSymbol.Sparkles },
                                            label = def.label,
                                            selected = effectControlId == def.id,
                                            edited = edited,
                                        ) {
                                            if (effectControlId != def.id) {
                                                effectControlId = def.id
                                                expandedEffectId = null
                                            }
                                        }
                                    }
                                }
                            }

                            UpperStructureKey.ROOT_FRAME -> {
                                PhotoFrameCategoryBar(
                                    selected = nav.frameCategory,
                                    onSelect = { nav = nav.selectFrameCategory(it) },
                                )
                            }

                            UpperStructureKey.ROOT_PORTRAIT -> {
                                val faceMasks = layers.filter { it.id.startsWith("face-light:") }
                                Row(
                                    Modifier
                                        .fillMaxWidth()
                                        .horizontalScroll(rememberScrollState())
                                        .padding(horizontal = 12.dp, vertical = 8.dp),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Row(
                                        Modifier
                                            .height(44.dp)
                                            .studioPressable(enabled = !detectingFace) { detectFaceMask(enterRangeAfter = false) }
                                            .clip(RoundedCornerShape(14.dp))
                                            .background(EditorDarkroomPalette.AccentDim)
                                            .border(1.dp, EditorDarkroomPalette.Accent.copy(alpha = 0.65f), RoundedCornerShape(14.dp))
                                            .padding(horizontal = 14.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    ) {
                                        StudioIcon(StudioSymbol.Sun, Modifier.size(16.dp), tint = StudioColors.Accent)
                                        Text(
                                            if (detectingFace) "正在识别人脸…" else "一键面部提亮",
                                            color = StudioColors.Accent,
                                            fontSize = 12.5.sp,
                                            fontWeight = FontWeight.SemiBold,
                                        )
                                    }
                                    faceMasks.forEach { fm ->
                                        val active = fm.id == scopeMaskId
                                        Row(
                                            Modifier
                                                .height(44.dp)
                                                .studioPressable(selected = active) { scopeMaskId = fm.id }
                                                .clip(RoundedCornerShape(14.dp))
                                                .background(if (active) EditorDarkroomPalette.CardElevated else EditorDarkroomPalette.Card)
                                                .border(
                                                    1.dp,
                                                    if (active) EditorDarkroomPalette.Accent.copy(alpha = 0.6f) else EditorDarkroomPalette.Hairline,
                                                    RoundedCornerShape(14.dp),
                                                )
                                                .padding(horizontal = 12.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                                        ) {
                                            Text(fm.name, color = if (active) StudioColors.Accent else StudioColors.Ink, fontSize = 12.sp)
                                            Text(
                                                "范围",
                                                color = StudioColors.Muted,
                                                fontSize = 11.sp,
                                                modifier = Modifier
                                                    .clip(RoundedCornerShape(8.dp))
                                                    .background(Color.White.copy(alpha = 0.08f))
                                                    .clickable { enterMaskRangeFor(fm.id) }
                                                    .padding(horizontal = 6.dp, vertical = 2.dp),
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }

                    Box(Modifier.fillMaxWidth().height(0.8.dp).background(EditorDarkroomPalette.Hairline))

                    // --- Layer 6: Dynamic Bottom Bar (Root 5 Tabs OR [×] | Sub Tabs | [✓]) ---
                    Box(Modifier.fillMaxWidth().height(56.dp).background(EditorDarkroomPalette.Dock)) {
                        AnimatedContent(
                            targetState = nav.drillMode,
                            transitionSpec = {
                                verticalTransitionSpec(
                                    kind = nav.lastTransition,
                                    enterMs = 420,
                                    exitMs = 260,
                                    offsetFraction = 0.75f,
                                    invertForBottomDock = true,
                                )
                            },
                            label = "bottomDock",
                        ) { drillMode ->
                            if (drillMode == null) {
                                Row(
                                    Modifier.fillMaxSize().padding(horizontal = 4.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    EditorRootTab.entries.forEach { tab ->
                                        val active = nav.rootTab == tab
                                        val edited = hasRootTabEdits(tab, activeTone, layers, geometry, filter, photoFrame)
                                        Column(
                                            Modifier
                                                .weight(1f)
                                                .fillMaxHeight()
                                                .studioPressable(selected = active) {
                                                    expandedEffectId = null
                                                    showScopePopup = false
                                                    nav = nav.selectRootTab(tab)
                                                },
                                            horizontalAlignment = Alignment.CenterHorizontally,
                                            verticalArrangement = Arrangement.Center,
                                        ) {
                                            StudioIcon(
                                                rootTabSymbol(tab),
                                                Modifier.size(19.dp),
                                                label = tab.label,
                                                tint = if (active) StudioColors.Accent else StudioColors.Muted,
                                            )
                                            Spacer(Modifier.height(2.dp))
                                            Text(
                                                tab.label,
                                                color = if (active) StudioColors.Accent else StudioColors.Muted,
                                                fontSize = 10.5.sp,
                                                fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
                                                maxLines = 1,
                                            )
                                            Spacer(Modifier.height(2.dp))
                                            EditorEditedDot(edited)
                                        }
                                    }
                                }
                            } else {
                                Row(
                                    Modifier.fillMaxSize().padding(horizontal = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    DockCornerButton(
                                        symbol = StudioSymbol.X,
                                        label = "取消并还原",
                                        accent = false,
                                        onClick = ::handleCancelDrill,
                                    )

                                    Box(Modifier.weight(1f).fillMaxHeight(), contentAlignment = Alignment.Center) {
                                        when (drillMode) {
                                            EditorDrillMode.FILTER -> {
                                                Row(
                                                    Modifier
                                                        .fillMaxWidth()
                                                        .horizontalScroll(rememberScrollState()),
                                                    verticalAlignment = Alignment.CenterVertically,
                                                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                                                ) {
                                                    FilterCollection.entries.forEach { col ->
                                                        val active = nav.filterCollection == col
                                                        val hasActiveInCol = filter.hasEffect && when (col) {
                                                            FilterCollection.ALL -> true
                                                            FilterCollection.HOT -> FilterCatalog.isFeatured(filter?.id)
                                                            else -> selectedBundledFilter?.collection == col
                                                        }
                                                        BottomSubTextTab(
                                                            label = col.label,
                                                            selected = active,
                                                            edited = hasActiveInCol,
                                                            modifier = Modifier.widthIn(min = 56.dp).padding(horizontal = 6.dp),
                                                        ) {
                                                            nav = nav.openFilterCollection(col, currentSnapshot())
                                                        }
                                                    }
                                                }
                                            }

                                            EditorDrillMode.TONE -> {
                                                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                                    ToneSubTab.entries.forEach { sub ->
                                                        val active = nav.toneSubTab == sub
                                                        val enabled = scopeMask == null || sub.maskSupported
                                                        BottomSubTextTab(
                                                            label = sub.label,
                                                            selected = active,
                                                            edited = hasToneSubTabEdits(sub, activeTone),
                                                            enabled = enabled,
                                                            modifier = Modifier.weight(1f),
                                                        ) {
                                                            nav = nav.openToneSubTab(sub, currentSnapshot(), scopeMask != null)
                                                        }
                                                    }
                                                }
                                            }

                                            EditorDrillMode.HSL -> {
                                                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                                    HslDimension.entries.forEach { dim ->
                                                        val active = nav.hslDimension == dim
                                                        BottomSubTextTab(
                                                            label = dim.label,
                                                            selected = active,
                                                            edited = hasHslDimensionEdits(activeTone, hslColorIndex, dim),
                                                            modifier = Modifier.weight(1f),
                                                        ) {
                                                            nav = nav.selectHslDimension(dim)
                                                        }
                                                    }
                                                }
                                            }

                                            EditorDrillMode.CURVE -> {
                                                EditorColorTabs(
                                                    selected = nav.curveChannel.index,
                                                    onSelect = { idx ->
                                                        val ch = CurveChannelTab.entries.getOrElse(idx) { CurveChannelTab.RGB }
                                                        nav = nav.selectCurveChannel(ch)
                                                    },
                                                    curves = true,
                                                    editedFlags = List(4) { hasCurveChannelEdits(activeTone, it) },
                                                    modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp),
                                                )
                                            }

                                            EditorDrillMode.MASK_RANGE -> {
                                                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                                    val switchMaskTool: (MaskTool) -> Unit = { chosen ->
                                                        maskTool = chosen
                                                        maskSubtract = false
                                                        maskRangeParam = if (chosen == MaskTool.BRUSH) MaskRangeParam.SIZE else MaskRangeParam.FEATHER
                                                        val target = scopeMask
                                                        if (target != null) {
                                                            val points = when (chosen) {
                                                                MaskTool.BRUSH -> emptyList()
                                                                MaskTool.LINEAR -> listOf(MaskPoint(.5f, .25f), MaskPoint(.5f, .75f))
                                                                MaskTool.RADIAL -> listOf(MaskPoint(.5f, .5f), MaskPoint(.72f, .8f))
                                                            }
                                                            val replaced = target.copy(
                                                                components = listOf(
                                                                    MaskComponent(chosen, points, radius = maskRadius, feather = maskFeather, opacity = maskOpacity)
                                                                )
                                                            )
                                                            maskComponentIndex = 0
                                                            onMasks(layers.map { if (it.id == target.id) replaced else it })
                                                        }
                                                    }
                                                    BottomSubTextTab("画笔", maskTool == MaskTool.BRUSH, false, Modifier.weight(1f)) {
                                                        switchMaskTool(MaskTool.BRUSH)
                                                    }
                                                    BottomSubTextTab("线性", maskTool == MaskTool.LINEAR, false, Modifier.weight(1f)) {
                                                        switchMaskTool(MaskTool.LINEAR)
                                                    }
                                                    BottomSubTextTab("径向", maskTool == MaskTool.RADIAL, false, Modifier.weight(1f)) {
                                                        switchMaskTool(MaskTool.RADIAL)
                                                    }
                                                    BottomSubTextTab("人脸", scopeMask?.id?.startsWith("face-light:") == true, false, Modifier.weight(1f)) {
                                                        detectFaceMask(enterRangeAfter = false)
                                                    }
                                                }
                                            }
                                        }
                                    }

                                    DockCornerButton(
                                        symbol = StudioSymbol.Check,
                                        label = "确认并返回",
                                        accent = true,
                                        onClick = ::handleConfirmDrill,
                                    )
                                }
                            }
                        }
                    }
                }
            }

            motion?.takeIf { entering }?.let { active ->
                AnimatedPhotoBounds(active, progress = { openingProgress })
            }
            returnMotion?.let { active ->
                AnimatedPhotoBounds(active, progress = returnProgress)
            }
        }
    }
}

@Composable
private fun EditorToolStack(
    isCropActive: Boolean,
    modifier: Modifier,
    toolsAlpha: () -> Float,
    cropPreview: @Composable (Modifier) -> Unit,
    tools: @Composable ColumnScope.() -> Unit,
) {
    val deck = Modifier.graphicsLayer { alpha = toolsAlpha() }
    BoxWithConstraints(modifier.windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal))) {
        // Measure the ruler first. On short, wide screens keep the full height for crop handles.
        if (isCropActive && maxHeight < 280.dp && maxWidth >= 520.dp) {
            val rulerWidth = (maxWidth * .42f).coerceIn(260.dp, 360.dp)
            Row(Modifier.fillMaxSize(), verticalAlignment = Alignment.CenterVertically) {
                cropPreview(Modifier.weight(1f))
                Column(Modifier.width(rulerWidth).then(deck), content = tools)
            }
        } else {
            Column(Modifier.fillMaxWidth()) {
                if (isCropActive) cropPreview(Modifier.weight(1f))
                Column(Modifier.fillMaxWidth().then(deck), content = tools)
            }
        }
    }
}

private fun verticalTransitionSpec(
    kind: EditorTransitionKind,
    enterMs: Int,
    exitMs: Int,
    offsetFraction: Float,
    invertForBottomDock: Boolean = false,
): ContentTransform {
    if (kind == EditorTransitionKind.NONE) {
        return fadeIn(tween(0)) togetherWith fadeOut(tween(0))
    }
    val enterFromBelow = when (kind) {
        EditorTransitionKind.DRILL_IN -> !invertForBottomDock
        EditorTransitionKind.DRILL_OUT -> invertForBottomDock
        EditorTransitionKind.ROOT_SWITCH, EditorTransitionKind.SUB_SWITCH -> true
        EditorTransitionKind.NONE -> true
    }
    val enterDuration = when (kind) {
        EditorTransitionKind.DRILL_IN, EditorTransitionKind.DRILL_OUT -> enterMs
        EditorTransitionKind.ROOT_SWITCH, EditorTransitionKind.SUB_SWITCH -> 340
        EditorTransitionKind.NONE -> 0
    }
    val exitDuration = when (kind) {
        EditorTransitionKind.DRILL_IN, EditorTransitionKind.DRILL_OUT -> exitMs
        EditorTransitionKind.ROOT_SWITCH, EditorTransitionKind.SUB_SWITCH -> 200
        EditorTransitionKind.NONE -> 0
    }
    val enterSlide = slideInVertically(tween(enterDuration, easing = PixCakeEase)) { h ->
        val dist = (h * offsetFraction).roundToInt().coerceAtLeast(24)
        if (enterFromBelow) dist else -dist
    } + fadeIn(tween(enterDuration, easing = PixCakeEase))
    val exitSlide = slideOutVertically(tween(exitDuration, easing = PixCakeEase)) { h ->
        val dist = (h * (offsetFraction * 0.65f)).roundToInt().coerceAtLeast(18)
        if (enterFromBelow) -dist else dist
    } + fadeOut(tween(exitDuration))
    return enterSlide togetherWith exitSlide
}

private fun rootTabSymbol(tab: EditorRootTab): StudioSymbol = when (tab) {
    EditorRootTab.FILTER -> StudioSymbol.Filter
    EditorRootTab.TONE -> StudioSymbol.Sun
    EditorRootTab.CROP -> StudioSymbol.Crop
    EditorRootTab.EFFECT -> StudioSymbol.Sparkles
    EditorRootTab.PORTRAIT -> StudioSymbol.Focus
    EditorRootTab.FRAME -> StudioSymbol.Frame
}

private fun filterCollectionSymbol(collection: FilterCollection): StudioSymbol = when (collection) {
    FilterCollection.ALL -> StudioSymbol.Filter
    FilterCollection.HOT -> StudioSymbol.Sparkles
    FilterCollection.PORTRAIT -> StudioSymbol.Focus
    FilterCollection.CAMERA -> StudioSymbol.Aperture
    FilterCollection.FILM -> StudioSymbol.Images
    FilterCollection.CINEMA -> StudioSymbol.Play
    FilterCollection.LANDSCAPE -> StudioSymbol.Sun
    FilterCollection.MOOD -> StudioSymbol.Palette
    FilterCollection.GUOFENG -> StudioSymbol.Flower2
    FilterCollection.BW -> StudioSymbol.Contrast
}

private fun toneSubSymbol(sub: ToneSubTab): StudioSymbol = when (sub) {
    ToneSubTab.LIGHT -> StudioSymbol.Sun
    ToneSubTab.COLOR -> StudioSymbol.Palette
    ToneSubTab.HSL -> StudioSymbol.CircleDot
    ToneSubTab.CURVE -> StudioSymbol.Curve
    ToneSubTab.GRADING -> StudioSymbol.Aperture
}

@Composable
private fun TopIconCircle(
    symbol: StudioSymbol,
    label: String,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    Box(
        Modifier
            .size(40.dp)
            .studioPressable(enabled = enabled, onClick = onClick)
            .clip(CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        StudioIcon(
            symbol,
            Modifier.size(19.dp),
            label = label,
            tint = if (enabled) StudioColors.Ink else StudioColors.Muted.copy(alpha = 0.32f),
        )
    }
}

@Composable
private fun DockCornerButton(
    symbol: StudioSymbol,
    label: String,
    accent: Boolean,
    onClick: () -> Unit,
) {
    Box(
        Modifier
            .size(44.dp)
            .studioPressable(onClick = onClick)
            .clip(CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier
                .size(34.dp)
                .clip(CircleShape)
                .background(if (accent) EditorDarkroomPalette.AccentDim else Color.White.copy(alpha = 0.07f))
                .border(
                    1.dp,
                    if (accent) EditorDarkroomPalette.Accent.copy(alpha = 0.65f) else EditorDarkroomPalette.Hairline,
                    CircleShape,
                ),
            contentAlignment = Alignment.Center,
        ) {
            StudioIcon(
                symbol,
                Modifier.size(17.dp),
                label = label,
                tint = if (accent) StudioColors.Accent else StudioColors.Ink,
            )
        }
    }
}

@Composable
private fun BottomSubTextTab(
    label: String,
    selected: Boolean,
    edited: Boolean,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    Column(
        modifier
            .fillMaxHeight()
            .studioPressable(enabled = enabled, selected = selected, onClick = onClick),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Text(
            label,
            color = when {
                !enabled -> StudioColors.Muted.copy(alpha = 0.3f)
                selected -> StudioColors.Accent
                else -> StudioColors.Muted
            },
            fontSize = 12.sp,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
            maxLines = 1,
        )
        Spacer(Modifier.height(3.dp))
        EditorEditedDot(edited && enabled)
    }
}

@Composable
private fun SubToolItem(
    symbol: StudioSymbol,
    label: String,
    selected: Boolean,
    edited: Boolean,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    val tint = when {
        !enabled -> StudioColors.Muted.copy(alpha = 0.3f)
        selected -> StudioColors.Accent
        else -> StudioColors.Ink.copy(alpha = 0.85f)
    }
    Column(
        modifier
            .widthIn(min = 56.dp)
            .height(54.dp)
            .studioPressable(enabled = enabled, selected = selected, onClick = onClick)
            .clip(RoundedCornerShape(12.dp))
            .background(if (selected) EditorDarkroomPalette.AccentDim else Color.Transparent)
            .padding(horizontal = 8.dp, vertical = 5.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        StudioIcon(symbol, Modifier.size(18.dp), label = label, tint = tint)
        Spacer(Modifier.height(3.dp))
        Text(
            label,
            color = tint,
            fontSize = 10.5.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            maxLines = 1,
        )
        Spacer(Modifier.height(2.dp))
        EditorEditedDot(edited && enabled)
    }
}

@Composable
private fun Level2CategoryCard(
    symbol: StudioSymbol,
    label: String,
    badge: String,
    edited: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    Row(
        modifier
            .height(46.dp)
            .studioPressable(onClick = onClick)
            .clip(RoundedCornerShape(14.dp))
            .background(if (edited) EditorDarkroomPalette.AccentDim else EditorDarkroomPalette.Card)
            .border(
                1.dp,
                if (edited) EditorDarkroomPalette.Accent.copy(alpha = 0.55f) else EditorDarkroomPalette.Hairline,
                RoundedCornerShape(14.dp),
            )
            .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
    ) {
        StudioIcon(symbol, Modifier.size(16.dp), tint = if (edited) StudioColors.Accent else StudioColors.Ink)
        Spacer(Modifier.width(5.dp))
        Text(
            label,
            color = if (edited) StudioColors.Accent else StudioColors.Ink,
            fontSize = 12.5.sp,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
        )
        Spacer(Modifier.width(4.dp))
        Text(badge, color = StudioColors.Muted, fontSize = 10.sp)
    }
}

@Composable
private fun FilterSubGroupPill(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    Text(
        label,
        color = if (selected) EditorDarkroomPalette.OnAccent else StudioColors.Muted,
        fontSize = 11.sp,
        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
        maxLines = 1,
        modifier = Modifier
            .clip(RoundedCornerShape(999.dp))
            .background(if (selected) EditorDarkroomPalette.Accent else Color.White.copy(alpha = 0.06f))
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 4.dp),
    )
}

@Composable
private fun DarkroomFilterCard(
    name: String,
    selected: Boolean,
    bitmap: Bitmap?,
    placeholder: StudioSymbol,
    onClick: () -> Unit,
) {
    val shape = RoundedCornerShape(11.dp)
    Column(
        Modifier
            .widthIn(min = 60.dp, max = 82.dp)
            .studioPressable(selected = selected, onClick = onClick)
            .semantics { this.selected = selected; contentDescription = "$name 滤镜" },
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        Box(
            Modifier
                .size(56.dp)
                .clip(shape)
                .border(
                    width = if (selected) 2.dp else 1.dp,
                    color = if (selected) EditorDarkroomPalette.Accent else EditorDarkroomPalette.HairlineStrong,
                    shape = shape,
                )
                .background(EditorDarkroomPalette.Card),
            contentAlignment = Alignment.Center,
        ) {
            if (bitmap != null) {
                Image(bitmap.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            } else {
                StudioIcon(placeholder, Modifier.size(19.dp), tint = StudioColors.Muted)
            }
            if (selected) {
                Box(
                    Modifier
                        .align(Alignment.BottomEnd)
                        .padding(3.dp)
                        .size(15.dp)
                        .clip(CircleShape)
                        .background(EditorDarkroomPalette.Accent),
                    contentAlignment = Alignment.Center,
                ) {
                    StudioIcon(StudioSymbol.Check, Modifier.size(10.dp), tint = EditorDarkroomPalette.OnAccent)
                }
            }
        }
        Text(
            name,
            color = if (selected) StudioColors.Accent else StudioColors.Ink.copy(alpha = 0.85f),
            fontSize = 10.5.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}
