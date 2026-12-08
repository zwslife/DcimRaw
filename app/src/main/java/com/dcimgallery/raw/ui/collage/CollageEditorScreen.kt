package com.dcimgallery.raw.ui.collage

import android.graphics.Bitmap
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.dcimgallery.raw.GalleryApp
import com.dcimgallery.raw.core.coil.galleryPhotoRevision
import com.dcimgallery.raw.core.coil.galleryThumbnail
import com.dcimgallery.raw.core.collage.*
import com.dcimgallery.raw.core.tone.PhotoEdits
import com.dcimgallery.raw.data.db.PhotoEntity
import com.dcimgallery.raw.data.db.isVideo
import com.dcimgallery.raw.ui.GallerySystemBars
import com.dcimgallery.raw.ui.PhotoActionSheet
import com.dcimgallery.raw.ui.PhotoSheetButton
import com.dcimgallery.raw.ui.StudioColors
import com.dcimgallery.raw.ui.StudioIcon
import com.dcimgallery.raw.ui.StudioSymbol
import com.dcimgallery.raw.ui.theme.EditorDarkroomPalette
import com.dcimgallery.raw.ui.theme.EditorDarkroomTheme
import kotlin.math.min
import kotlinx.coroutines.launch

private enum class CollageDockTab(val label: String, val symbol: StudioSymbol) {
    LAYOUT("布局", StudioSymbol.Collage),
    FRAME("相框", StudioSymbol.Frame),
    RATIO("比例", StudioSymbol.RectangleHorizontal),
    ADJUST("调节", StudioSymbol.Settings),
}

private data class QuickSolidSwatch(val label: String, val colorInt: Int?)

private val QuickSwatches = listOf(
    QuickSolidSwatch("相框原底", null),
    QuickSolidSwatch("纯白", 0xFFFFFFFF.toInt()),
    QuickSolidSwatch("暗房黑", 0xFF0E0F12.toInt()),
    QuickSolidSwatch("暖纸", 0xFFF6F2EA.toInt()),
    QuickSolidSwatch("深灰", 0xFF282A30.toInt()),
    QuickSolidSwatch("浅灰", 0xFFE5E6EB.toInt()),
)

@Composable
internal fun CollageEditorScreen(
    initialPhotos: List<PhotoEntity>,
    availablePhotos: List<PhotoEntity>,
    editsProvider: suspend (PhotoEntity) -> PhotoEdits?,
    frameRepository: FramePackRepository,
    exporter: CollageExporter,
    onRequestExportPermission: (onGranted: () -> Unit) -> Unit,
    onSavedToGallery: () -> Unit,
    onClose: () -> Unit,
) {
    EditorDarkroomTheme {
        GallerySystemBars(dark = true, bright = true)
        val context = LocalContext.current
        val scope = rememberCoroutineScope()
        val haptic = LocalHapticFeedback.current

        val packs by frameRepository.packs.collectAsState()
        val remoteState by frameRepository.remoteState.collectAsState()
        LaunchedEffect(frameRepository) {
            if (packs.isEmpty()) frameRepository.reload()
        }

        val allFrames = remember(packs) { packs.flatMap { it.frames } }
        val fallbackFrame = remember {
            CollageFrameSpec(
                id = "pure-white",
                packId = "builtin-default",
                name = "纯白",
                category = FrameCategory.MINIMAL,
            )
        }

        var photos by remember(initialPhotos) { mutableStateOf(initialPhotos) }
        val photoCount = photos.size.coerceIn(2, 9)
        val templates = remember(photoCount) { CollageLayouts.forCount(photoCount) }
        var template by remember(photoCount) { mutableStateOf(CollageLayouts.defaultForCount(photoCount)) }
        var aspectRatio by remember { mutableStateOf(CollageAspectRatio.RATIO_3_4) }
        var activeTab by remember { mutableStateOf(CollageDockTab.FRAME) }
        var selectedCategory by remember { mutableStateOf(FrameCategory.ALL) }
        var activeFrameId by remember { mutableStateOf("builtin-default:magazine-cover") }
        val activeFrame = remember(allFrames, activeFrameId) {
            allFrames.firstOrNull { it.qualifiedId == activeFrameId }
                ?: allFrames.firstOrNull()
                ?: fallbackFrame
        }

        var outerPaddingRatio by remember { mutableFloatStateOf(activeFrame.defaults.outerPaddingRatio) }
        var cellGapRatio by remember { mutableFloatStateOf(activeFrame.defaults.cellGapRatio) }
        var cornerRadiusRatio by remember { mutableFloatStateOf(activeFrame.defaults.cellCornerRadiusRatio) }
        var solidColorOverride by remember { mutableStateOf<Int?>(null) }

        var transforms by remember(initialPhotos) { mutableStateOf(List(initialPhotos.size) { CellTransform() }) }
        var selectedCell by remember { mutableIntStateOf(-1) }
        var hasDirtyChanges by remember { mutableStateOf(false) }

        var showPackManager by remember { mutableStateOf(false) }
        var importingPack by remember { mutableStateOf(false) }
        var replacingCellIndex by remember { mutableIntStateOf(-1) }
        var showDiscardDialog by remember { mutableStateOf(false) }
        var exporting by remember { mutableStateOf(false) }

        // Keep synced defaults on initial built-in manifest load
        var defaultsInitialized by remember { mutableStateOf(false) }
        LaunchedEffect(activeFrame.qualifiedId, allFrames.size) {
            if (!defaultsInitialized && allFrames.isNotEmpty()) {
                defaultsInitialized = true
                outerPaddingRatio = activeFrame.defaults.outerPaddingRatio
                cellGapRatio = activeFrame.defaults.cellGapRatio
                cornerRadiusRatio = activeFrame.defaults.cellCornerRadiusRatio
            }
        }

        // Preview bitmap cache per URI
        val previewBitmaps = remember { mutableStateMapOf<String, Bitmap>() }
        val editsCache = remember { mutableStateMapOf<String, PhotoEdits>() }

        DisposableEffect(Unit) {
            onDispose {
                previewBitmaps.values.forEach { if (!it.isRecycled) it.recycle() }
                previewBitmaps.clear()
            }
        }

        LaunchedEffect(photos) {
            for (photo in photos) {
                if (previewBitmaps[photo.uri]?.isRecycled == false) continue
                launch {
                    val edits = editsProvider(photo)
                    if (edits != null) editsCache[photo.uri] = edits
                    val bmp = exporter.loadPreviewBitmap(photo, edits, maxEdge = 1080)
                    if (bmp != null) previewBitmaps[photo.uri] = bmp
                }
            }
        }

        val currentBitmaps = photos.map { previewBitmaps[it.uri]?.takeIf { b -> !b.isRecycled } }
        val previewAspects = photos.mapIndexed { idx, _ ->
            val bmp = currentBitmaps.getOrNull(idx)
            val quarter = transforms.getOrNull(idx)?.normalizedQuarter ?: 0
            if (bmp != null && bmp.width > 0 && bmp.height > 0) {
                val base = bmp.width.toFloat() / bmp.height.toFloat()
                if (quarter % 2 == 1) 1f / base else base
            } else 1f
        }

        val zipPickerLauncher = rememberLauncherForActivityResult(
            ActivityResultContracts.OpenDocument(),
        ) { uri ->
            if (uri == null) return@rememberLauncherForActivityResult
            scope.launch {
                importingPack = true
                try {
                    val result = frameRepository.importLocalZip(uri)
                    result.fold(
                        onSuccess = { pack ->
                            Toast.makeText(context, "已导入相框包「${pack.packName}」（${pack.frames.size} 款）", Toast.LENGTH_SHORT).show()
                            pack.frames.firstOrNull()?.let { first ->
                                activeFrameId = first.qualifiedId
                                outerPaddingRatio = first.defaults.outerPaddingRatio
                                cellGapRatio = first.defaults.cellGapRatio
                                cornerRadiusRatio = first.defaults.cellCornerRadiusRatio
                                solidColorOverride = null
                                selectedCategory = FrameCategory.ALL
                                hasDirtyChanges = true
                            }
                        },
                        onFailure = { err ->
                            Toast.makeText(context, "导入失败：${err.message ?: "格式不支持"}", Toast.LENGTH_LONG).show()
                        },
                    )
                } finally {
                    importingPack = false
                }
            }
        }

        fun selectFrame(spec: CollageFrameSpec) {
            activeFrameId = spec.qualifiedId
            outerPaddingRatio = spec.defaults.outerPaddingRatio
            cellGapRatio = spec.defaults.cellGapRatio
            cornerRadiusRatio = spec.defaults.cellCornerRadiusRatio
            solidColorOverride = null
            hasDirtyChanges = true
        }

        fun triggerExport() {
            if (exporting) return
            onRequestExportPermission {
                scope.launch {
                    exporting = true
                    try {
                        val editsMap = photos.associate { p ->
                            p.uri to (editsCache[p.uri] ?: editsProvider(p) ?: PhotoEdits())
                        }
                        val result = exporter.exportToGallery(
                            photos = photos,
                            editsByUri = editsMap,
                            template = template,
                            aspectRatio = aspectRatio,
                            frame = activeFrame,
                            solidColorOverride = solidColorOverride,
                            outerPaddingRatio = outerPaddingRatio,
                            cellGapRatio = cellGapRatio,
                            cornerRadiusRatio = cornerRadiusRatio,
                            transforms = transforms,
                            previewAspects = previewAspects,
                        )
                        result.fold(
                            onSuccess = {
                                Toast.makeText(context, "拼图已保存到系统相册（Pictures/CR3相册）", Toast.LENGTH_SHORT).show()
                                hasDirtyChanges = false
                                onSavedToGallery()
                                onClose()
                            },
                            onFailure = { err ->
                                Toast.makeText(context, "拼图导出失败：${err.message ?: "未知错误"}", Toast.LENGTH_LONG).show()
                            },
                        )
                    } finally {
                        exporting = false
                    }
                }
            }
        }

        val requestClose = {
            if (!exporting) {
                if (hasDirtyChanges) showDiscardDialog = true else onClose()
            }
        }
        BackHandler(enabled = !showPackManager && replacingCellIndex < 0 && !showDiscardDialog) {
            requestClose()
        }

        // Drag-to-swap state
        var draggingFromIndex by remember { mutableIntStateOf(-1) }
        var dragTargetIndex by remember { mutableIntStateOf(-1) }
        var dragPointer by remember { mutableStateOf(Offset.Zero) }

        Box(Modifier.fillMaxSize().background(EditorDarkroomPalette.Canvas)) {
            Column(
                Modifier
                    .fillMaxSize()
                    .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal)),
            ) {
                // Layer 1: Top bar
                Row(
                    Modifier
                        .fillMaxWidth()
                        .height(52.dp)
                        .padding(horizontal = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Box(
                        Modifier
                            .size(36.dp)
                            .clip(CircleShape)
                            .background(Color(0x14FFFFFF))
                            .clickable(enabled = !exporting, onClick = requestClose),
                        contentAlignment = Alignment.Center,
                    ) {
                        StudioIcon(StudioSymbol.X, Modifier.size(16.dp), tint = EditorDarkroomPalette.Ink)
                    }
                    Row(
                        Modifier
                            .clip(CircleShape)
                            .background(Color(0x12FFFFFF))
                            .padding(horizontal = 12.dp, vertical = 6.dp),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text("拼图", color = EditorDarkroomPalette.Ink, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                        Text(
                            "${photos.size} 张 · ${activeFrame.name}",
                            color = EditorDarkroomPalette.Accent,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    Box(
                        Modifier
                            .height(34.dp)
                            .clip(CircleShape)
                            .background(if (exporting) EditorDarkroomPalette.CardElevated else EditorDarkroomPalette.Accent)
                            .clickable(enabled = !exporting, onClick = ::triggerExport)
                            .padding(horizontal = 16.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        if (exporting) {
                            CircularProgressIndicator(
                                Modifier.size(16.dp),
                                strokeWidth = 2.dp,
                                color = EditorDarkroomPalette.Accent,
                            )
                        } else {
                            Text("保存", color = EditorDarkroomPalette.OnAccent, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                }

                // Layer 2: Central Live Collage Canvas
                BoxWithConstraints(
                    Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .clickable(interactionSource = null, indication = null) { selectedCell = -1 }
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    val density = LocalDensity.current
                    val stageW = with(density) { maxWidth.toPx() }.coerceAtLeast(64f)
                    val stageH = with(density) { maxHeight.toPx() }.coerceAtLeast(64f)

                    val (targetW, targetH) = remember(
                        template, aspectRatio, previewAspects, activeFrame, outerPaddingRatio, cellGapRatio, stageW, stageH,
                    ) {
                        val (rawW, rawH) = CollageLayouts.computeCanvasSize(
                            template = template,
                            aspectRatio = aspectRatio,
                            photoAspects = previewAspects,
                            frame = activeFrame,
                            outerPaddingRatio = outerPaddingRatio,
                            cellGapRatio = cellGapRatio,
                            gridLongEdge = 1200,
                            stitchCrossAxis = 900,
                            stitchMaxMainAxis = 6400,
                        )
                        val ratio = rawW.toFloat() / rawH.toFloat().coerceAtLeast(1f)
                        when (template.mode) {
                            CollageLayoutMode.GRID -> {
                                val fitScale = min(stageW / rawW, stageH / rawH)
                                (rawW * fitScale) to (rawH * fitScale)
                            }
                            CollageLayoutMode.STITCH_VERTICAL -> {
                                val w = (stageW * 0.86f).coerceAtLeast(120f)
                                val h = (w / ratio).coerceAtMost(stageH * 3.8f)
                                w to h
                            }
                            CollageLayoutMode.STITCH_HORIZONTAL -> {
                                val h = (stageH * 0.86f).coerceAtLeast(120f)
                                val w = (h * ratio).coerceAtMost(stageW * 3.8f)
                                w to h
                            }
                        }
                    }

                    val computed = remember(
                        targetW, targetH, template, previewAspects, activeFrame, outerPaddingRatio, cellGapRatio, cornerRadiusRatio,
                    ) {
                        CollageLayouts.computeLayout(
                            canvasWidth = targetW,
                            canvasHeight = targetH,
                            template = template,
                            photoAspects = previewAspects,
                            frame = activeFrame,
                            outerPaddingRatio = outerPaddingRatio,
                            cellGapRatio = cellGapRatio,
                            cornerRadiusRatio = cornerRadiusRatio,
                        )
                    }

                    val scrollModifier = when (template.mode) {
                        CollageLayoutMode.STITCH_VERTICAL -> Modifier.verticalScroll(rememberScrollState())
                        CollageLayoutMode.STITCH_HORIZONTAL -> Modifier.horizontalScroll(rememberScrollState())
                        CollageLayoutMode.GRID -> Modifier
                    }

                    val latestComputed by rememberUpdatedState(computed)
                    val latestSelected by rememberUpdatedState(selectedCell)
                    val latestTransforms by rememberUpdatedState(transforms)

                    Box(
                        Modifier
                            .fillMaxSize()
                            .then(scrollModifier),
                        contentAlignment = Alignment.Center,
                    ) {
                        val canvasWdp = with(density) { targetW.toDp() }
                        val canvasHdp = with(density) { targetH.toDp() }

                        Box(
                            Modifier
                                .size(canvasWdp, canvasHdp)
                                .clipToBounds()
                                .pointerInput(photos.size, template.id) {
                                    detectTapGestures { offset ->
                                        val hit = latestComputed.cellRects.indexOfFirst { r ->
                                            offset.x in r.left..r.right && offset.y in r.top..r.bottom
                                        }
                                        selectedCell = if (hit == latestSelected) -1 else hit
                                    }
                                }
                                .pointerInput(photos.size, template.id) {
                                    detectTransformGestures { centroid, pan, zoom, _ ->
                                        if (draggingFromIndex >= 0) return@detectTransformGestures
                                        val idx = latestSelected.takeIf { it >= 0 }
                                            ?: latestComputed.cellRects.indexOfFirst { r ->
                                                centroid.x in r.left..r.right && centroid.y in r.top..r.bottom
                                            }
                                        if (idx !in latestComputed.cellRects.indices) return@detectTransformGestures
                                        if (selectedCell != idx) selectedCell = idx
                                        val cell = latestComputed.cellRects[idx]
                                        val cur = latestTransforms.getOrNull(idx) ?: CellTransform()
                                        val nextScale = (cur.scale * zoom).coerceIn(1f, 4f)
                                        val nextOffsetX = (cur.offsetX + pan.x / cell.width.coerceAtLeast(1f)).coerceIn(-2f, 2f)
                                        val nextOffsetY = (cur.offsetY + pan.y / cell.height.coerceAtLeast(1f)).coerceIn(-2f, 2f)
                                        transforms = latestTransforms.toMutableList().also {
                                            it[idx] = cur.copy(scale = nextScale, offsetX = nextOffsetX, offsetY = nextOffsetY)
                                        }
                                        hasDirtyChanges = true
                                    }
                                }
                                .pointerInput(photos.size, template.id) {
                                    detectDragGesturesAfterLongPress(
                                        onDragStart = { start ->
                                            val hit = latestComputed.cellRects.indexOfFirst { r ->
                                                start.x in r.left..r.right && start.y in r.top..r.bottom
                                            }
                                            if (hit >= 0) {
                                                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                                draggingFromIndex = hit
                                                dragTargetIndex = hit
                                                dragPointer = start
                                                selectedCell = hit
                                            }
                                        },
                                        onDrag = { change, dragAmount ->
                                            if (draggingFromIndex < 0) return@detectDragGesturesAfterLongPress
                                            change.consume()
                                            dragPointer += dragAmount
                                            val hit = latestComputed.cellRects.indexOfFirst { r ->
                                                dragPointer.x in r.left..r.right && dragPointer.y in r.top..r.bottom
                                            }
                                            if (hit >= 0) dragTargetIndex = hit
                                        },
                                        onDragEnd = {
                                            val from = draggingFromIndex
                                            val to = dragTargetIndex
                                            if (from >= 0 && to >= 0 && from != to && from < photos.size && to < photos.size) {
                                                photos = photos.toMutableList().also {
                                                    val tmp = it[from]
                                                    it[from] = it[to]
                                                    it[to] = tmp
                                                }
                                                transforms = transforms.toMutableList().also {
                                                    it[from] = CellTransform()
                                                    it[to] = CellTransform()
                                                }
                                                selectedCell = to
                                                hasDirtyChanges = true
                                            }
                                            draggingFromIndex = -1
                                            dragTargetIndex = -1
                                        },
                                        onDragCancel = {
                                            draggingFromIndex = -1
                                            dragTargetIndex = -1
                                        },
                                    )
                                },
                        ) {
                            Canvas(Modifier.fillMaxSize()) {
                                drawIntoCanvas { canvas ->
                                    CollageCanvasDrawer.drawComplete(
                                        canvas = canvas.nativeCanvas,
                                        layout = computed,
                                        frame = activeFrame,
                                        solidColorOverride = solidColorOverride,
                                        bitmaps = currentBitmaps,
                                        transforms = transforms,
                                        assetLoader = frameRepository::loadAssetBitmap,
                                    )
                                }
                                // Selected cell golden outline
                                if (selectedCell in computed.cellRects.indices && draggingFromIndex < 0) {
                                    val r = computed.cellRects[selectedCell]
                                    drawRoundRect(
                                        color = EditorDarkroomPalette.Accent,
                                        topLeft = Offset(r.left, r.top),
                                        size = Size(r.width, r.height),
                                        cornerRadius = CornerRadius(computed.cellCornerRadiusPx),
                                        style = Stroke(width = 2.5.dp.toPx()),
                                    )
                                }
                                // Swap target dashed outline while long-press dragging
                                if (draggingFromIndex in computed.cellRects.indices) {
                                    val fromR = computed.cellRects[draggingFromIndex]
                                    drawRoundRect(
                                        color = Color(0x66000000),
                                        topLeft = Offset(fromR.left, fromR.top),
                                        size = Size(fromR.width, fromR.height),
                                        cornerRadius = CornerRadius(computed.cellCornerRadiusPx),
                                    )
                                    if (dragTargetIndex in computed.cellRects.indices && dragTargetIndex != draggingFromIndex) {
                                        val toR = computed.cellRects[dragTargetIndex]
                                        drawRoundRect(
                                            color = EditorDarkroomPalette.Accent,
                                            topLeft = Offset(toR.left, toR.top),
                                            size = Size(toR.width, toR.height),
                                            cornerRadius = CornerRadius(computed.cellCornerRadiusPx),
                                            style = Stroke(
                                                width = 3.dp.toPx(),
                                                pathEffect = PathEffect.dashPathEffect(floatArrayOf(14f, 10f)),
                                            ),
                                        )
                                    }
                                }
                            }
                        }
                    }

                    // Floating single-cell quick action pill
                    if (selectedCell in photos.indices && draggingFromIndex < 0) {
                        Row(
                            Modifier
                                .align(Alignment.BottomCenter)
                                .padding(bottom = 4.dp)
                                .clip(CircleShape)
                                .background(EditorDarkroomPalette.FloatDeck)
                                .border(1.dp, EditorDarkroomPalette.HairlineStrong, CircleShape)
                                .padding(horizontal = 10.dp, vertical = 6.dp),
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                "图 ${selectedCell + 1}",
                                color = EditorDarkroomPalette.Accent,
                                fontSize = 11.5.sp,
                                fontWeight = FontWeight.Bold,
                            )
                            CellQuickAction("旋转", StudioSymbol.RotateCw) {
                                val cur = transforms[selectedCell]
                                transforms = transforms.toMutableList().also {
                                    it[selectedCell] = cur.copy(rotationQuarter = cur.rotationQuarter + 1)
                                }
                                hasDirtyChanges = true
                            }
                            CellQuickAction("镜像", StudioSymbol.FlipHorizontal) {
                                val cur = transforms[selectedCell]
                                transforms = transforms.toMutableList().also {
                                    it[selectedCell] = cur.copy(flipH = !cur.flipH)
                                }
                                hasDirtyChanges = true
                            }
                            CellQuickAction("替换", StudioSymbol.Images) {
                                replacingCellIndex = selectedCell
                            }
                            CellQuickAction("复位", StudioSymbol.RotateCcw) {
                                transforms = transforms.toMutableList().also {
                                    it[selectedCell] = CellTransform()
                                }
                                hasDirtyChanges = true
                            }
                        }
                    } else if (draggingFromIndex >= 0) {
                        Box(
                            Modifier
                                .align(Alignment.BottomCenter)
                                .padding(bottom = 4.dp)
                                .clip(CircleShape)
                                .background(EditorDarkroomPalette.Accent)
                                .padding(horizontal = 12.dp, vertical = 5.dp),
                        ) {
                            Text(
                                "拖到另一格松手即可互换位置",
                                color = EditorDarkroomPalette.OnAccent,
                                fontSize = 11.5.sp,
                                fontWeight = FontWeight.SemiBold,
                            )
                        }
                    }
                }

                // Layer 3: Contextual Deck (Category filter for Frame / Sliders for Adjust)
                if (activeTab == CollageDockTab.FRAME) {
                    val presentCategories = remember(allFrames) {
                        buildList {
                            add(FrameCategory.ALL)
                            FrameCategory.entries.filter { it != FrameCategory.ALL }.forEach { cat ->
                                if (allFrames.any { it.category == cat }) add(cat)
                            }
                        }
                    }
                    LazyRow(
                        Modifier
                            .fillMaxWidth()
                            .background(EditorDarkroomPalette.Panel)
                            .border(0.5.dp, EditorDarkroomPalette.Hairline)
                            .padding(vertical = 8.dp),
                        contentPadding = PaddingValues(horizontal = 12.dp),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        items(presentCategories, key = { it.id }) { cat ->
                            val selected = selectedCategory == cat
                            Box(
                                Modifier
                                    .clip(CircleShape)
                                    .background(if (selected) EditorDarkroomPalette.AccentDim else Color(0x0DFFFFFF))
                                    .clickable { selectedCategory = cat }
                                    .padding(horizontal = 11.dp, vertical = 5.dp),
                            ) {
                                Text(
                                    cat.label,
                                    color = if (selected) EditorDarkroomPalette.Accent else EditorDarkroomPalette.Muted,
                                    fontSize = 11.5.sp,
                                    fontWeight = FontWeight.SemiBold,
                                )
                            }
                        }
                        item(key = "manage-packs") {
                            Box(
                                Modifier
                                    .clip(CircleShape)
                                    .border(1.dp, EditorDarkroomPalette.Accent.copy(alpha = 0.5f), CircleShape)
                                    .clickable { showPackManager = true }
                                    .padding(horizontal = 11.dp, vertical = 5.dp),
                            ) {
                                Text(
                                    "+ 相框包",
                                    color = EditorDarkroomPalette.Accent,
                                    fontSize = 11.5.sp,
                                    fontWeight = FontWeight.SemiBold,
                                )
                            }
                        }
                    }
                } else if (activeTab == CollageDockTab.ADJUST) {
                    Column(
                        Modifier
                            .fillMaxWidth()
                            .background(EditorDarkroomPalette.FloatDeck)
                            .border(0.5.dp, EditorDarkroomPalette.Hairline)
                            .padding(horizontal = 14.dp, vertical = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        AdjustSliderRow("外边距", outerPaddingRatio, 0f..0.12f) {
                            outerPaddingRatio = it
                            hasDirtyChanges = true
                        }
                        AdjustSliderRow("内间距", cellGapRatio, 0f..0.06f) {
                            cellGapRatio = it
                            hasDirtyChanges = true
                        }
                        AdjustSliderRow("圆角", cornerRadiusRatio, 0f..0.06f) {
                            cornerRadiusRatio = it
                            hasDirtyChanges = true
                        }
                    }
                }

                // Layer 4: Upper Option Strip
                Box(
                    Modifier
                        .fillMaxWidth()
                        .height(88.dp)
                        .background(EditorDarkroomPalette.Panel),
                    contentAlignment = Alignment.CenterStart,
                ) {
                    when (activeTab) {
                        CollageDockTab.LAYOUT -> {
                            LazyRow(
                                contentPadding = PaddingValues(horizontal = 12.dp),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                items(templates, key = { it.id }) { item ->
                                    LayoutTemplateCard(
                                        template = item,
                                        selected = item.id == template.id,
                                        onClick = {
                                            template = item
                                            selectedCell = -1
                                            hasDirtyChanges = true
                                        },
                                    )
                                }
                            }
                        }
                        CollageDockTab.FRAME -> {
                            val visibleFrames = remember(allFrames, selectedCategory) {
                                if (selectedCategory == FrameCategory.ALL) allFrames
                                else allFrames.filter { it.category == selectedCategory }
                            }
                            LazyRow(
                                contentPadding = PaddingValues(horizontal = 12.dp),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                items(visibleFrames, key = { it.qualifiedId }) { spec ->
                                    FrameOptionCard(
                                        spec = spec,
                                        selected = spec.qualifiedId == activeFrame.qualifiedId && solidColorOverride == null,
                                        assetLoader = frameRepository::loadAssetBitmap,
                                        onClick = { selectFrame(spec) },
                                    )
                                }
                                item(key = "add-more-pack") {
                                    Column(
                                        Modifier
                                            .size(62.dp, 70.dp)
                                            .clip(RoundedCornerShape(10.dp))
                                            .background(EditorDarkroomPalette.Card)
                                            .border(1.dp, EditorDarkroomPalette.Accent.copy(alpha = 0.45f), RoundedCornerShape(10.dp))
                                            .clickable { showPackManager = true },
                                        horizontalAlignment = Alignment.CenterHorizontally,
                                        verticalArrangement = Arrangement.Center,
                                    ) {
                                        StudioIcon(StudioSymbol.Plus, Modifier.size(18.dp), tint = EditorDarkroomPalette.Accent)
                                        Spacer(Modifier.height(4.dp))
                                        Text("更多包", color = EditorDarkroomPalette.Accent, fontSize = 10.sp, fontWeight = FontWeight.Medium)
                                    }
                                }
                            }
                        }
                        CollageDockTab.RATIO -> {
                            if (template.isStitch) {
                                Text(
                                    "长图拼接模式自动保留每张原图比例，无需固定画布比例",
                                    color = EditorDarkroomPalette.Muted,
                                    fontSize = 12.sp,
                                    modifier = Modifier.padding(horizontal = 16.dp),
                                )
                            } else {
                                LazyRow(
                                    contentPadding = PaddingValues(horizontal = 12.dp),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    items(CollageAspectRatio.entries, key = { it.id }) { ratio ->
                                        val selected = ratio == aspectRatio
                                        Box(
                                            Modifier
                                                .height(40.dp)
                                                .clip(RoundedCornerShape(10.dp))
                                                .background(if (selected) EditorDarkroomPalette.AccentDim else EditorDarkroomPalette.Card)
                                                .border(
                                                    1.2.dp,
                                                    if (selected) EditorDarkroomPalette.Accent else EditorDarkroomPalette.Hairline,
                                                    RoundedCornerShape(10.dp),
                                                )
                                                .clickable {
                                                    aspectRatio = ratio
                                                    hasDirtyChanges = true
                                                }
                                                .padding(horizontal = 14.dp),
                                            contentAlignment = Alignment.Center,
                                        ) {
                                            Text(
                                                ratio.label,
                                                color = if (selected) EditorDarkroomPalette.Accent else EditorDarkroomPalette.Ink,
                                                fontSize = 12.5.sp,
                                                fontWeight = FontWeight.SemiBold,
                                            )
                                        }
                                    }
                                }
                            }
                        }
                        CollageDockTab.ADJUST -> {
                            LazyRow(
                                contentPadding = PaddingValues(horizontal = 12.dp),
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                items(QuickSwatches, key = { it.label }) { swatch ->
                                    val selected = solidColorOverride == swatch.colorInt
                                    Column(
                                        Modifier.clickable {
                                            solidColorOverride = swatch.colorInt
                                            hasDirtyChanges = true
                                        },
                                        horizontalAlignment = Alignment.CenterHorizontally,
                                        verticalArrangement = Arrangement.spacedBy(5.dp),
                                    ) {
                                        Box(
                                            Modifier
                                                .size(34.dp)
                                                .clip(CircleShape)
                                                .background(
                                                    swatch.colorInt?.let(::Color) ?: EditorDarkroomPalette.CardElevated,
                                                )
                                                .border(
                                                    if (selected) 2.dp else 1.dp,
                                                    if (selected) EditorDarkroomPalette.Accent else EditorDarkroomPalette.HairlineStrong,
                                                    CircleShape,
                                                ),
                                            contentAlignment = Alignment.Center,
                                        ) {
                                            if (swatch.colorInt == null) {
                                                StudioIcon(StudioSymbol.Frame, Modifier.size(14.dp), tint = EditorDarkroomPalette.Ink)
                                            }
                                        }
                                        Text(
                                            swatch.label,
                                            color = if (selected) EditorDarkroomPalette.Accent else EditorDarkroomPalette.Muted,
                                            fontSize = 10.sp,
                                        )
                                    }
                                }
                                item(key = "reset-defaults") {
                                    Box(
                                        Modifier
                                            .height(34.dp)
                                            .clip(RoundedCornerShape(8.dp))
                                            .background(EditorDarkroomPalette.CardElevated)
                                            .clickable {
                                                outerPaddingRatio = activeFrame.defaults.outerPaddingRatio
                                                cellGapRatio = activeFrame.defaults.cellGapRatio
                                                cornerRadiusRatio = activeFrame.defaults.cellCornerRadiusRatio
                                                solidColorOverride = null
                                            }
                                            .padding(horizontal = 12.dp),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        Text("重置默认", color = EditorDarkroomPalette.Ink, fontSize = 11.5.sp)
                                    }
                                }
                            }
                        }
                    }
                }

                // Layer 5: Bottom 4-Tab Dock
                Row(
                    Modifier
                        .fillMaxWidth()
                        .background(EditorDarkroomPalette.Dock)
                        .navigationBarsPadding()
                        .height(56.dp)
                        .border(0.5.dp, EditorDarkroomPalette.Hairline),
                ) {
                    CollageDockTab.entries.forEach { tab ->
                        val active = activeTab == tab
                        Column(
                            Modifier
                                .weight(1f)
                                .fillMaxHeight()
                                .clickable { activeTab = tab },
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(3.dp, Alignment.CenterVertically),
                        ) {
                            StudioIcon(
                                tab.symbol,
                                Modifier.size(19.dp),
                                tint = if (active) EditorDarkroomPalette.Accent else EditorDarkroomPalette.Muted,
                            )
                            Text(
                                tab.label,
                                color = if (active) EditorDarkroomPalette.Accent else EditorDarkroomPalette.Muted,
                                fontSize = 11.sp,
                                fontWeight = if (active) FontWeight.SemiBold else FontWeight.Medium,
                            )
                        }
                    }
                }
            }

            // Overlays: Pack Manager / Single-Photo Picker / Discard Confirmation
            if (showPackManager) {
                FramePackManagerSheet(
                    packs = packs,
                    remoteState = remoteState,
                    importing = importingPack,
                    onImportLocalZip = {
                        zipPickerLauncher.launch(arrayOf("application/zip", "application/x-zip-compressed", "application/octet-stream"))
                    },
                    onRefreshRemote = { scope.launch { frameRepository.refreshRemoteCatalog() } },
                    onUninstallPack = { packId ->
                        scope.launch {
                            val removed = frameRepository.uninstallExternalPack(packId)
                            if (removed) {
                                Toast.makeText(context, "已卸载相框包", Toast.LENGTH_SHORT).show()
                                if (activeFrame.packId == packId) {
                                    allFrames.firstOrNull { it.packId != packId }?.let(::selectFrame)
                                }
                            }
                        }
                    },
                    onDismiss = { showPackManager = false },
                )
            }

            if (replacingCellIndex in photos.indices) {
                val targetIndex = replacingCellIndex
                val candidatePhotos = remember(availablePhotos) { availablePhotos.filterNot { it.isVideo } }
                PhotoActionSheet("替换图 ${targetIndex + 1}", onDismiss = { replacingCellIndex = -1 }) { _, close ->
                    Box(Modifier.fillMaxWidth().height(320.dp)) {
                        LazyVerticalGrid(
                            columns = GridCells.Fixed(4),
                            horizontalArrangement = Arrangement.spacedBy(3.dp),
                            verticalArrangement = Arrangement.spacedBy(3.dp),
                            modifier = Modifier.fillMaxSize(),
                        ) {
                            items(candidatePhotos, key = { it.uri }) { candidate ->
                                val revision = galleryPhotoRevision(candidate.uri)
                                val req = remember(candidate, revision) {
                                    candidate.galleryThumbnail(256, revision).copy(square = true).request(context)
                                }
                                AsyncImage(
                                    model = req,
                                    contentDescription = candidate.displayName,
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier
                                        .aspectRatio(1f)
                                        .clip(RoundedCornerShape(4.dp))
                                        .clickable {
                                            close {
                                                photos = photos.toMutableList().also { it[targetIndex] = candidate }
                                                transforms = transforms.toMutableList().also { it[targetIndex] = CellTransform() }
                                                hasDirtyChanges = true
                                                replacingCellIndex = -1
                                            }
                                        },
                                )
                            }
                        }
                    }
                }
            }

            if (showDiscardDialog) {
                PhotoActionSheet("放弃当前拼图？", onDismiss = { showDiscardDialog = false }) { colors, close ->
                    Text("尚未保存到相册，退出后当前拼图排版将不会保留。", color = colors.muted, fontSize = 13.5.sp)
                    Row(Modifier.padding(top = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        PhotoSheetButton("继续编辑", colors.ink, colors.neutral) { close { showDiscardDialog = false } }
                        PhotoSheetButton("放弃退出", colors.danger, colors.dangerFill) {
                            close {
                                showDiscardDialog = false
                                onClose()
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun CellQuickAction(label: String, symbol: StudioSymbol, onClick: () -> Unit) {
    Row(
        Modifier.clickable(onClick = onClick),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        StudioIcon(symbol, Modifier.size(13.dp), tint = EditorDarkroomPalette.Ink)
        Text(label, color = EditorDarkroomPalette.Ink, fontSize = 11.5.sp)
    }
}

@Composable
private fun AdjustSliderRow(
    label: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    onChange: (Float) -> Unit,
) {
    Row(
        Modifier.fillMaxWidth().height(30.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(label, color = EditorDarkroomPalette.Muted, fontSize = 11.5.sp, modifier = Modifier.width(40.dp))
        Slider(
            value = value,
            onValueChange = onChange,
            valueRange = range,
            modifier = Modifier.weight(1f),
            colors = SliderDefaults.colors(
                thumbColor = EditorDarkroomPalette.Accent,
                activeTrackColor = EditorDarkroomPalette.Accent,
                inactiveTrackColor = EditorDarkroomPalette.Track,
            ),
        )
        Text(
            "${((value - range.start) / (range.endInclusive - range.start) * 100f).toInt()}",
            color = EditorDarkroomPalette.Accent,
            fontSize = 11.sp,
            modifier = Modifier.width(26.dp),
        )
    }
}

@Composable
private fun LayoutTemplateCard(
    template: CollageLayoutTemplate,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val accent = if (selected) EditorDarkroomPalette.Accent else EditorDarkroomPalette.Muted
    Column(
        Modifier
            .size(62.dp, 70.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(if (selected) EditorDarkroomPalette.AccentDim else EditorDarkroomPalette.Card)
            .border(
                1.2.dp,
                if (selected) EditorDarkroomPalette.Accent else EditorDarkroomPalette.Hairline,
                RoundedCornerShape(10.dp),
            )
            .clickable(onClick = onClick)
            .padding(6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.SpaceBetween,
    ) {
        Canvas(Modifier.size(30.dp, 36.dp)) {
            val gap = 1.6.dp.toPx()
            template.slots.forEach { slot ->
                val l = slot.left * size.width + if (slot.left > 0.001f) gap * 0.5f else 0f
                val t = slot.top * size.height + if (slot.top > 0.001f) gap * 0.5f else 0f
                val r = slot.right * size.width - if (slot.right < 0.999f) gap * 0.5f else 0f
                val b = slot.bottom * size.height - if (slot.bottom < 0.999f) gap * 0.5f else 0f
                drawRoundRect(
                    color = accent.copy(alpha = if (selected) 0.72f else 0.48f),
                    topLeft = Offset(l, t),
                    size = Size((r - l).coerceAtLeast(1f), (b - t).coerceAtLeast(1f)),
                    cornerRadius = CornerRadius(1.5.dp.toPx()),
                )
            }
        }
        Text(
            template.name,
            color = if (selected) EditorDarkroomPalette.Accent else EditorDarkroomPalette.Ink,
            fontSize = 9.5.sp,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun FrameOptionCard(
    spec: CollageFrameSpec,
    selected: Boolean,
    assetLoader: (packId: String, relativePath: String?) -> Bitmap?,
    onClick: () -> Unit,
) {
    Column(
        Modifier
            .size(62.dp, 70.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(if (selected) EditorDarkroomPalette.AccentDim else EditorDarkroomPalette.Card)
            .border(
                1.2.dp,
                if (selected) EditorDarkroomPalette.Accent else EditorDarkroomPalette.Hairline,
                RoundedCornerShape(10.dp),
            )
            .clickable(onClick = onClick)
            .padding(5.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.SpaceBetween,
    ) {
        // Render a genuine mini preview of the frame using the shared drawer!
        Canvas(
            Modifier
                .size(34.dp, 40.dp)
                .clip(RoundedCornerShape(4.dp))
                .border(0.5.dp, EditorDarkroomPalette.HairlineStrong, RoundedCornerShape(4.dp)),
        ) {
            val miniTemplate = CollageLayouts.defaultForCount(4)
            val miniLayout = CollageLayouts.computeLayout(
                canvasWidth = size.width,
                canvasHeight = size.height,
                template = miniTemplate,
                photoAspects = listOf(1f, 1f, 1f, 1f),
                frame = spec,
                outerPaddingRatio = spec.defaults.outerPaddingRatio,
                cellGapRatio = spec.defaults.cellGapRatio,
                cornerRadiusRatio = spec.defaults.cellCornerRadiusRatio,
            )
            drawIntoCanvas { canvas ->
                CollageCanvasDrawer.drawBackdropAndOuterFrame(
                    canvas = canvas.nativeCanvas,
                    layout = miniLayout,
                    frame = spec,
                    solidColorOverride = null,
                    assetLoader = assetLoader,
                )
                miniLayout.cellRects.forEach { r ->
                    val rectF = android.graphics.RectF(r.left, r.top, r.right, r.bottom)
                    val p = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
                        color = 0x557A7F8A
                    }
                    canvas.nativeCanvas.drawRoundRect(rectF, miniLayout.cellCornerRadiusPx, miniLayout.cellCornerRadiusPx, p)
                }
                CollageCanvasDrawer.drawForegroundBandsAndOrnaments(
                    canvas = canvas.nativeCanvas,
                    layout = miniLayout,
                    frame = spec,
                    assetLoader = assetLoader,
                )
            }
        }
        Text(
            spec.name,
            color = if (selected) EditorDarkroomPalette.Accent else EditorDarkroomPalette.Ink,
            fontSize = 9.5.sp,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}
