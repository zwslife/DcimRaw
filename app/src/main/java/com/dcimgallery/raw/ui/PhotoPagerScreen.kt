package com.dcimgallery.raw.ui

import android.graphics.Bitmap
import android.graphics.drawable.BitmapDrawable
import android.content.Context
import android.net.Uri
import android.util.LruCache
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MenuDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.BiasAlignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.changedToUp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.IntSize
import coil.compose.AsyncImage
import coil.imageLoader
import coil.request.ImageRequest
import com.dcimgallery.raw.core.coil.Cr3Image
import com.dcimgallery.raw.PreviewDeletionLanding
import com.dcimgallery.raw.core.coil.galleryPhotoRevision
import com.dcimgallery.raw.core.coil.galleryThumbnail
import com.dcimgallery.raw.core.coil.preferQuick
import com.dcimgallery.raw.core.coil.videoPoster
import com.dcimgallery.raw.core.exif.ExifInfo
import com.dcimgallery.raw.core.frame.PhotoFrameExif
import com.dcimgallery.raw.core.frame.PhotoFrameSelection
import com.dcimgallery.raw.core.frame.hasEffect as hasFrameEffect
import com.dcimgallery.raw.core.tone.ToneParams
import com.dcimgallery.raw.core.tone.MaskLayer
import com.dcimgallery.raw.core.tone.FilterSelection
import com.dcimgallery.raw.core.tone.hasEffect
import com.dcimgallery.raw.core.raw.PhotoFileType
import com.dcimgallery.raw.core.raw.PhotoFormatProbe
import com.dcimgallery.raw.data.db.PhotoEntity
import com.dcimgallery.raw.core.geometry.PhotoGeometry
import com.dcimgallery.raw.core.geometry.PhotoGeometryRenderer
import com.dcimgallery.raw.core.media.nextPreviewAfterDeletion
import com.dcimgallery.raw.core.media.videoTime
import com.dcimgallery.raw.data.db.isVideo
import com.dcimgallery.raw.ui.theme.LocalDarkAppearance
import java.time.LocalDate
import java.util.Locale
import kotlin.math.floor
import kotlin.math.roundToInt
import kotlin.math.sqrt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

internal data class PhotoCaptureInfo(val exif: ExifInfo, val place: String?)

private data class FilmstripFrame(val anchorUri: String?, val uri: String, val bitmap: Bitmap)
private data class ViewerPhotoFrame(val bitmap: Bitmap, val geometry: PhotoGeometry = PhotoGeometry())
private data class QuickSlideTransition(val removedUri: String, val targetUri: String, val fromEnd: Boolean)
private val PhotoTransition = CubicBezierEasing(.22f, .8f, .24f, 1f)
private val QuickSlideEasing = CubicBezierEasing(.20f, 1f, .32f, 1f)
private val QuickPageSpacing = 4.dp
private const val QuickDismissStiffness = 780f
private val PreviewFooterGlyphSize = 18.dp
private val PreviewFooterTouchSize = 52.dp // 48 dp visible fill.

/**
 * 全屏照片查看（仿微信沉浸式交互）。
 *
 * 手势分发原则：单指未缩放不消费事件（横滑还给 Pager，纵滑走关闭）；
 * 双指捏合或已缩放时才接管全部手势。单击切换顶/底栏渐隐渐出。
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun PhotoPagerScreen(
    photos: List<PhotoEntity>,
    thumbnailEdge: Int,
    initialIndex: Int,
    deletionLanding: PreviewDeletionLanding?,
    decodedMap: Map<String, Bitmap>,
    exporting: Boolean,
    deleting: Boolean,
    editBusy: Boolean,
    editorReturning: Boolean,
    editorReturnProgress: () -> Float,
    favoriteUris: Set<String>,
    onToggleFavorite: (String) -> Unit,
    onBeginEditing: (String, PhotoEditOrigin?) -> Job?,
    toneParams: Map<String, ToneParams>,
    tonePreview: Pair<String, Bitmap>?,
    toneFull: Pair<String, Bitmap>?,
    masks: Map<String, List<MaskLayer>>,
    filters: Map<String, FilterSelection?>,
    frames: Map<String, PhotoFrameSelection?>,
    loadedEditUris: Set<String>,
    geometry: Map<String, PhotoGeometry>,
    canPasteEdits: Boolean,
    onCopyEdits: (String) -> Unit,
    onPasteEdits: (String) -> Unit,
    onResetEdits: (String) -> Unit,
    loadExif: suspend (PhotoEntity) -> PhotoCaptureInfo,
    canReadMediaLocation: Boolean,
    onRequestMediaLocation: () -> Unit,
    onEnsureDecoded: (PhotoEntity) -> Unit,
    onExport: (PhotoEntity) -> Unit,
    onExportEmbedded: (PhotoEntity) -> Unit,
    onShare: suspend (PhotoEntity) -> Unit,
    onDelete: (PhotoEntity) -> Unit,
    onStageQuickDelete: (PhotoEntity, String?) -> Unit,
    onCommitQuickDelete: (PhotoEntity) -> Unit,
    onEnsureToneEngine: (PhotoEntity) -> Unit,
    onTonePanelDone: (PhotoEntity) -> Unit,
    onPageChanged: (String?) -> Unit,
    onPageSettled: (String) -> Unit,
    openingPhoto: PhotoOpenOrigin?,
    onOpened: () -> Unit,
    galleryBounds: suspend (String) -> Rect?,
    onClose: () -> Unit,
    onRestore: ((PhotoEntity) -> Unit)? = null,
) {
    val readyLanding = remember(deletionLanding, photos) {
        deletionLanding?.takeIf { target -> photos.none { it.uri == target.removedUri } }
    }
    var appliedLanding by remember { mutableStateOf<PreviewDeletionLanding?>(null) }
    // A verified deletion arrives before Room publishes the shorter list. Keep the current pager in that gap.
    val landing = readyLanding ?: appliedLanding
    SideEffect { if (readyLanding != null) appliedLanding = readyLanding }
    val landingPage = remember(landing, photos) {
        landing?.let { target -> photos.indexOfFirst { it.uri == target.targetUri } } ?: -1
    }
    var animatedRemoval by rememberSaveable { mutableStateOf<String?>(null) }
    val landingProgress = remember(landing) {
        Animatable(if (landing != null && landingPage >= 0 && animatedRemoval != landing.removedUri) 0f else 1f)
    }
    val landingMoving by remember(landingProgress) { derivedStateOf { landingProgress.value < 1f } }
    val pagerState = key(landing) {
        rememberPagerState(
            initialPage = (landingPage.takeIf { it >= 0 } ?: initialIndex).coerceIn(0, photos.lastIndex.coerceAtLeast(0)),
            pageCount = { photos.size },
        )
    }
    val scope = rememberCoroutineScope()
    val gestureState = remember { PagerGestureState() }
    val configuration = LocalConfiguration.current
    LaunchedEffect(configuration.screenWidthDp, configuration.screenHeightDp) {
        gestureState.reset()
    }
    var showMore by remember { mutableStateOf(false) }
    var showExport by rememberSaveable { mutableStateOf(false) }
    var exportEmbedded by rememberSaveable { mutableStateOf(false) }
    var showInfo by rememberSaveable { mutableStateOf(false) }
    var uiVisible by rememberSaveable { mutableStateOf(true) }
    var quickDeleteMode by rememberSaveable { mutableStateOf(false) }
    var quickDrag by remember { mutableFloatStateOf(0f) }
    var quickMotion by remember { mutableStateOf<Job?>(null) }
    var quickRemoval by remember { mutableStateOf<Pair<String, PhotoBoundsMotion>?>(null) }
    var quickSlide by remember { mutableStateOf<QuickSlideTransition?>(null) }
    val quickSlideProgress = remember { Animatable(1f) }
    val quickRemoving = quickRemoval != null || quickSlide != null
    var browseForward by remember { mutableStateOf(true) }
    var lastSettledUri by remember { mutableStateOf<String?>(null) }
    val quickAmount by animateFloatAsState(if (quickDeleteMode) 1f else 0f, tween(200, easing = PhotoTransition),
        label = "快删预览缩放")
    val context = LocalContext.current
    val window = LocalWindowInfo.current
    suspend fun awaitConsentDismissal() {
        withTimeoutOrNull(450) { snapshotFlow { window.isWindowFocused }.first { it } }
        // The platform can deliver its result before the consent window has finished fading out.
        delay(200)
    }
    val dark = LocalDarkAppearance.current
    val colors = remember(dark) { PhotoSheetColors(dark) }
    val canvas = if (dark) Color(0xFF1B1C20) else Color(0xFFF8F8FA)
    val capsule = galleryControlFill(dark)
    val icons = galleryControlInk(dark)
    val safeTop = WindowInsets.safeDrawing.asPaddingValues().calculateTopPadding()
    val safeBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val viewerPreferences = remember(context) { context.getSharedPreferences("photo-viewer", Context.MODE_PRIVATE) }
    var showHistogram by rememberSaveable { mutableStateOf(viewerPreferences.getBoolean("histogram-visible", false)) }
    fun toggleHistogram() {
        showHistogram = !showHistogram
        viewerPreferences.edit().putBoolean("histogram-visible", showHistogram).apply()
    }
    var toolbarHeight by remember { mutableIntStateOf(0) }
    val fallbackBitmaps = remember { mutableStateMapOf<String, Bitmap>() }
    DisposableEffect(Unit) {
        onDispose { fallbackBitmaps.clear() }
    }
    val arrivalBitmap = remember(landing) { landing?.targetUri?.let(fallbackBitmaps::get) }
    val openProgress = remember { Animatable(0f) }
    var openingMotion by remember { mutableStateOf<PhotoBoundsMotion?>(null) }
    val returnProgress = remember { Animatable(0f) }
    var returning by remember { mutableStateOf(false) }
    var returnMotion by remember { mutableStateOf<PhotoBoundsMotion?>(null) }
    var pendingEdit by remember { mutableStateOf<Job?>(null) }
    val positionGallery by rememberUpdatedState(galleryBounds)

    var scrubIndex by remember(photos) { mutableStateOf<Int?>(null) }
    var scrubPosition by remember(photos) { mutableStateOf<Double?>(null) }
    var pendingStripPage by remember(photos) { mutableStateOf<Int?>(null) }
    val firstMovingPage by remember(photos) { derivedStateOf { scrubPosition?.let { floor(it).toInt() } } }
    val showingFilmstripPreview = firstMovingPage != null || scrubIndex != null || pendingStripPage != null
    val layoutDirection = LocalLayoutDirection.current
    val stripDirection = if (layoutDirection == LayoutDirection.Rtl) -1f else 1f
    val pageKey by remember(pagerState) { derivedStateOf {
        pagerState.layoutInfo.visiblePagesInfo.firstOrNull { it.index == pagerState.currentPage }?.key as? String
    } }
    val indexedPage = photos.getOrNull(pagerState.currentPage)
    // Keep the active player attached while a MediaStore update reconciles the pager by key.
    val pagePhoto = if (pageKey == null || indexedPage?.uri == pageKey) indexedPage
        else photos.firstOrNull { it.uri == pageKey } ?: indexedPage
    val current = (scrubIndex ?: pendingStripPage)?.let(photos::getOrNull) ?: pagePhoto
    val videoPlayback = remember(context, pagePhoto?.uri) {
        pagePhoto?.takeIf { it.isVideo }?.let { GalleryVideoPlayback(context, Uri.parse(it.uri)) }
    }
    val videoDragging by remember { derivedStateOf { gestureState.dragY > 0 } }
    val origin = openingPhoto?.takeIf { it.uri == pagePhoto?.uri }
    val opening = origin != null
    val videoVisible = videoPlayback != null && !showingFilmstripPreview && !opening && !returning && !quickDeleteMode && !landingMoving
    val backdrop = rememberGalleryGlassBackdrop(!quickDeleteMode && videoPlayback?.requested != true)
    val pauseVideo = !videoVisible || videoDragging || pagerState.isScrollInProgress || showInfo || showMore || deleting
    LaunchedEffect(videoPlayback, pauseVideo) {
        if (pauseVideo) videoPlayback?.pause()
    }
    val canPrepareReturn = !opening && !returning && !showingFilmstripPreview && !pagerState.isScrollInProgress
    LaunchedEffect(pagePhoto?.uri, canPrepareReturn) {
        if (canPrepareReturn) pagePhoto?.let { positionGallery(it.uri) }
    }
    fun hasColorEdits(uri: String) = toneParams[uri]?.isNeutral == false ||
        masks[uri].orEmpty().any { it.enabled && !it.tone.isNeutral } || filters[uri].hasEffect
    val quickPhoto = current?.takeIf { showingFilmstripPreview && it.uri != pagePhoto?.uri }
    val pageNeedsEditedFallback = pagePhoto != null && !pagePhoto.isVideo && (
        opening ||
        pagePhoto.uri !in loadedEditUris ||
        (hasColorEdits(pagePhoto.uri) && toneFull?.first != pagePhoto.uri && tonePreview?.first != pagePhoto.uri)
    )
    val previewPhoto = quickPhoto ?: pagePhoto?.takeIf { pageNeedsEditedFallback || decodedMap[it.uri] == null }
    val previewRevision = galleryPhotoRevision(previewPhoto?.uri.orEmpty())
    val stripFrame by produceState<FilmstripFrame?>(null, previewPhoto, pagePhoto?.uri, previewRevision, thumbnailEdge) {
        if (previewPhoto != null) {
            val loader = context.imageLoader
            val model = previewPhoto.galleryThumbnail(thumbnailEdge, previewRevision).preferQuick(loader.memoryCache)
            val bitmap = loader.memoryCache?.get(model.memoryKey)?.bitmap ?:
                (loader.execute(model.request(context)).drawable as? BitmapDrawable)?.bitmap
            if (bitmap != null) value = FilmstripFrame(pagePhoto?.uri, previewPhoto.uri, bitmap)
        }
    }
    LaunchedEffect(pagerState.currentPage) { pendingStripPage = null }
    val currentGeometry = geometry[current?.uri] ?: PhotoGeometry()
    val captureCache = remember(canReadMediaLocation) { LruCache<PhotoEntity, PhotoCaptureInfo>(24) }
    val loadCaptureInfo by rememberUpdatedState(loadExif)
    val locationAccess by rememberUpdatedState(canReadMediaLocation)
    var captureResult by remember { mutableStateOf<Pair<PhotoEntity, PhotoCaptureInfo>?>(null) }
    LaunchedEffect(current, captureCache, showingFilmstripPreview, showInfo) {
        val photo = current ?: return@LaunchedEffect
        val cached = captureCache[photo]
        if (cached != null) {
            captureResult = photo to cached
            return@LaunchedEffect
        }
        if (!showInfo) delay(if (showingFilmstripPreview) 140 else 100)
        val info = loadCaptureInfo(photo)
        captureCache.put(photo, info)
        captureResult = photo to info
    }
    fun currentCaptureInfo() = captureResult?.takeIf { it.first == current }?.second
    val currentFileType by androidx.compose.runtime.key(pagePhoto?.uri, pagePhoto?.sizeBytes, pagePhoto?.lastModified) {
        produceState(PhotoFileType.UNKNOWN) {
            value = pagePhoto?.takeUnless { it.isVideo }?.let {
                PhotoFormatProbe.read(context, it.uri, it.sizeBytes, it.lastModified)
            } ?: PhotoFileType.UNKNOWN
        }
    }
    LaunchedEffect(currentFileType) {
        if (currentFileType != PhotoFileType.CR3) exportEmbedded = false
    }
    val canEdit = onRestore == null && pagePhoto?.isVideo == false

    LaunchedEffect(Unit) { gestureState.attach(scope) }
    val settledCallback by rememberUpdatedState(onPageSettled)
    val latestPhotos by rememberUpdatedState(photos)
    val latestQuickRemoving by rememberUpdatedState(quickRemoving)
    LaunchedEffect(pagerState) {
        snapshotFlow {
            val idx = pagerState.currentPage
            pagerState.layoutInfo.visiblePagesInfo.firstOrNull { it.index == idx }?.key as? String
        }.filterNotNull().collect { uri ->
            val prev = lastSettledUri
            if (prev != null && prev != uri && !latestQuickRemoving) {
                val list = latestPhotos
                val prevIdx = list.indexOfFirst { it.uri == prev }
                val curIdx = list.indexOfFirst { it.uri == uri }
                if (prevIdx >= 0 && curIdx >= 0 && curIdx != prevIdx) {
                    browseForward = curIdx > prevIdx
                }
            }
            lastSettledUri = uri
        }
    }
    LaunchedEffect(pagerState) {
        snapshotFlow {
            val settled = pagerState.settledPage
            pagerState.layoutInfo.visiblePagesInfo.firstOrNull { it.index == settled }?.key as? String
        }.filterNotNull().collect { settledCallback(it) }
    }
    LaunchedEffect(pagePhoto?.uri) {
        gestureState.reset()
        if (quickRemoval == null) {
            quickMotion?.cancel()
            quickDrag = 0f
        }
        pagePhoto?.let { onPageChanged(it.uri) }
    }
    LaunchedEffect(pagePhoto?.uri, opening, quickDeleteMode, quickRemoving) {
        if (!opening && !quickRemoving) {
            if (quickDeleteMode) delay(160)
            pagePhoto?.let(onEnsureDecoded)
        }
    }
    // 调色会话：打开面板或已有调色参数且解码就绪时建立
    val curDecodedReady = !showingFilmstripPreview && current != null && decodedMap.containsKey(current.uri)
    val hasCurrentEdits = current?.let { hasColorEdits(it.uri) } == true
    // Use the same edited frame as the photo, excluding the colored mask overlay.
    val histogramSource = current?.takeIf { !it.isVideo && showHistogram && !showingFilmstripPreview }?.let { photo ->
        val decoded = decodedMap[photo.uri]
        (if (hasCurrentEdits) toneFull?.takeIf { it.first == photo.uri }?.second
            ?: tonePreview?.takeIf { it.first == photo.uri }?.second ?: decoded else decoded)
            ?: fallbackBitmaps[photo.uri]
    }
    val histogramGeometry = currentGeometry.takeIf { histogramSource != null }
    val histogramBitmap by produceState<Bitmap?>(null, histogramSource, histogramGeometry) {
        val source = histogramSource
        val shape = histogramGeometry
        value = when {
            source == null || shape == null -> null
            shape.isIdentity -> source
            else -> withContext(Dispatchers.Default) {
                val scale = minOf(1f, 512f / maxOf(source.width, source.height))
                val small = Bitmap.createScaledBitmap(source, maxOf(1, (source.width * scale).toInt()),
                    maxOf(1, (source.height * scale).toInt()), true)
                PhotoGeometryRenderer.render(small, shape).also {
                    if (small !== source && small !== it) small.recycle()
                }
            }
        }
    }
    LaunchedEffect(current?.uri, curDecodedReady, hasCurrentEdits, showingFilmstripPreview) {
        if (!showingFilmstripPreview && hasCurrentEdits) current?.let(onEnsureToneEngine)
    }
    val currentPreview = tonePreview?.takeIf { !showingFilmstripPreview && it.first == current?.uri }?.second
    LaunchedEffect(current?.uri, currentPreview) {
        if (currentPreview != null) current?.let(onTonePanelDone)
    }

    fun photoFrame(photo: PhotoEntity): Bitmap? {
        if (!photo.isVideo) {
            val editsLoaded = photo.uri in loadedEditUris
            val colorEdited = hasColorEdits(photo.uri)
            if (!editsLoaded && stripFrame?.uri == photo.uri) {
                // Keep the already-edited cached thumbnail until PhotoEditStore finishes loading.
                return null
            }
            if (colorEdited) {
                val edited = toneFull?.takeIf { it.first == photo.uri }?.second
                    ?: tonePreview?.takeIf { it.first == photo.uri }?.second
                if (edited != null) return edited
                // Never flash the raw unedited decoded bitmap while tone/filter is rendering.
                if (stripFrame?.uri == photo.uri) return null
            }
        }
        val decoded = decodedMap[photo.uri]
        return decoded ?: fallbackBitmaps[photo.uri] ?: arrivalBitmap?.takeIf { photo.uri == landing?.targetUri }
    }

    fun viewerFrame(photo: PhotoEntity): ViewerPhotoFrame? {
        photoFrame(photo)?.let { return ViewerPhotoFrame(it, geometry[photo.uri] ?: PhotoGeometry()) }
        return stripFrame?.takeIf { it.uri == photo.uri }?.let { ViewerPhotoFrame(it.bitmap) }
    }

    val landingHasFrame by rememberUpdatedState(pagePhoto?.let(::photoFrame) != null)
    LaunchedEffect(landing, landingPage) {
        if (landing == null || !landingMoving) return@LaunchedEffect
        if (landingPage >= 0) {
            withTimeoutOrNull(180) {
                snapshotFlow { pageKey == landing.targetUri && landingHasFrame }.first { it }
            }
            landingProgress.animateTo(1f, tween(235, easing = PhotoTransition))
        } else landingProgress.snapTo(1f)
        animatedRemoval = landing.removedUri
    }

    val timelineExpansion = remember(videoPlayback) { mutableFloatStateOf(0f) }
    val videoDuration = videoPlayback?.duration ?: 0
    val videoPoster = if (videoPlayback != null) pagePhoto?.let(::photoFrame) else null
    val videoTimeline = remember(videoPlayback, videoDuration, videoPoster, pagePhoto, videoVisible) {
        if (videoVisible && pagePhoto != null && videoDuration > 0) {
            VideoTimeline(Uri.parse(pagePhoto.uri), videoPlayback, videoDuration, videoPoster, timelineExpansion)
        } else null
    }
    LaunchedEffect(timelineExpansion, videoTimeline != null) {
        if (videoTimeline == null) {
            timelineExpansion.floatValue = 0f
            return@LaunchedEffect
        }
        val motionScale = coroutineContext[MotionDurationScale]?.scaleFactor ?: 1f
        if (motionScale == 0f) {
            timelineExpansion.floatValue = 1f
            return@LaunchedEffect
        }
        val duration = (360_000_000L * motionScale).toLong().coerceAtLeast(1L)
        var lastFrame = withFrameNanos { it }
        var elapsed = 0L
        while (elapsed < duration) {
            val frameTime = withFrameNanos { it }
            // Starting the decoder can delay a frame. Preserve the visible reveal in that case.
            elapsed += (frameTime - lastFrame).coerceIn(0L, 33_333_333L)
            lastFrame = frameTime
            timelineExpansion.floatValue = FastOutSlowInEasing.transform((elapsed.toFloat() / duration).coerceAtMost(1f))
        }
    }

    fun beginEditing() {
        if (returning || pagerState.isScrollInProgress || pendingEdit?.isActive == true) return
        val photo = pagePhoto?.takeUnless { it.isVideo } ?: return
        val shape = geometry[photo.uri] ?: PhotoGeometry()
        val viewport = gestureState.viewSize
        val origin = photoFrame(photo)?.takeIf { viewport.width > 0 && viewport.height > 0 }?.let { bitmap ->
            val bounds = photoFitBounds(bitmap, shape, viewport)
            val scale = gestureState.scale
            val offset = gestureState.offset
            PhotoEditOrigin(photo.uri, bitmap, shape, Rect(
                bounds.left * scale + offset.x, bounds.top * scale + offset.y,
                bounds.right * scale + offset.x, bounds.bottom * scale + offset.y,
            ))
        }
        pendingEdit = onBeginEditing(photo.uri, origin)
    }

    val openingFrame by rememberUpdatedState(pagePhoto?.takeIf { opening }?.let(::viewerFrame))
    LaunchedEffect(origin) {
        if (origin == null) return@LaunchedEffect
        openProgress.snapTo(0f)
        // Give even an uncached RAW a chance to supply a small, aspect-correct frame.
        openingMotion = withTimeoutOrNull(280) {
            snapshotFlow {
                val frame = openingFrame ?: return@snapshotFlow null
                val viewport = gestureState.viewSize
                if (viewport.width <= 0 || viewport.height <= 0) return@snapshotFlow null
                PhotoBoundsMotion(frame.bitmap, frame.geometry, origin.bounds,
                    photoFitBounds(frame.bitmap, frame.geometry, viewport))
            }.filterNotNull().first()
        }
        openProgress.animateTo(1f, tween(if (openingMotion == null) 150 else 285, easing = PhotoTransition))
        openingMotion = null
        onOpened()
    }

    fun openingAlpha() = if (opening) openProgress.value else 1f

    fun dragScale() = 1f - (.53f * gestureState.dragY / gestureState.viewSize.height.coerceAtLeast(1))
        .coerceIn(0f, .24f)

    fun returnToGallery() {
        if (!returning && !opening && !deleting && !landingMoving) {
            pendingEdit?.cancel()
            val photo = current
            val videoFrame = videoPlayback?.takeIf { photo?.uri == pagePhoto?.uri }?.let {
                videoTimeline?.takeIf { _ -> it.showingScrubPicture }?.nearestScrubPicture() ?: it.snapshot()
            }
            val frame = videoFrame?.let { ViewerPhotoFrame(it) } ?: photo?.let(::viewerFrame)
            val bitmap = frame?.bitmap
            val viewport = gestureState.viewSize
            val shape = frame?.geometry ?: PhotoGeometry()
            val start = bitmap?.let {
                val bounds = photoFitBounds(it, shape, viewport)
                val shrink = dragScale()
                val scale = gestureState.scale * shrink
                val x = (1f - shrink) * viewport.width / 2 + gestureState.offset.x * shrink
                val y = (1f - shrink) * viewport.height / 2 + gestureState.offset.y * shrink + gestureState.dragY
                Rect(bounds.left * scale + x, bounds.top * scale + y,
                    bounds.right * scale + x, bounds.bottom * scale + y)
            }
            returning = true
            scope.launch {
                val target = photo?.let { positionGallery(it.uri) }
                // Give a newly positioned grid a frame to draw before revealing it.
                if (target != null) withFrameNanos { }
                if (bitmap != null && start != null && target != null && start.width > 0 && start.height > 0) {
                    returnMotion = PhotoBoundsMotion(bitmap, shape, start, target)
                }
                returnProgress.animateTo(1f, tween(if (returnMotion == null) 160 else 285, easing = PhotoTransition))
                onClose()
            }
        }
    }

    val closeDistance = with(LocalDensity.current) { 58.dp.toPx() }
    val finishDrag by rememberUpdatedState {
        if (!returning && gestureState.onGestureEnd(closeDistance)) returnToGallery()
    }
    fun leaveQuickDelete() {
        quickMotion?.cancel()
        quickDrag = 0f
        quickRemoval = null
        quickSlide = null
        quickDeleteMode = false
        uiVisible = true
    }
    fun settleQuickDrag() {
        if (quickRemoval != null) return
        quickMotion?.cancel()
        if (quickDrag != 0f) quickMotion = scope.launch {
            animate(quickDrag, 0f, animationSpec = tween(160, easing = PhotoTransition)) { value, _ ->
                quickDrag = value
            }
        }
    }
    val pinchForQuickMode by rememberUpdatedState { scale: Float, startedZoomed: Boolean ->
        when {
            quickDeleteMode && scale > 1.13f && !deleting && !landingMoving && !quickRemoving -> {
                leaveQuickDelete()
                true
            }
            onRestore == null && !quickDeleteMode && scale < .86f && !startedZoomed && pagePhoto != null &&
                !opening && !returning && !showingFilmstripPreview && !deleting && !landingMoving &&
                !exporting && !editBusy && !showInfo && !showExport && !showMore && !pagerState.isScrollInProgress -> {
                gestureState.reset()
                quickDeleteMode = true
                true
            }
            else -> false
        }
    }
    BackHandler(!showInfo && !showExport && !editorReturning) {
        if (!deleting && !landingMoving && !quickRemoving) {
            if (quickDeleteMode) leaveQuickDelete() else returnToGallery()
        }
    }
    val quickActionDistance = with(LocalDensity.current) { 74.dp.toPx() }
    val quickFlickDistance = with(LocalDensity.current) { 26.dp.toPx() }
    val quickFlickVelocity = with(LocalDensity.current) { 680.dp.toPx() }

    val captionOverPhoto = current?.let { photo ->
        val viewport = gestureState.viewSize
        val frame = viewerFrame(photo)
        if (frame == null || viewport.width == 0 || viewport.height == 0) false
        else photoFitBounds(frame.bitmap, frame.geometry, viewport).top <
            with(LocalDensity.current) { (safeTop + 33.dp).toPx() }
    } ?: false
    val captionInk = if (captionOverPhoto) Color.White else colors.ink
    val captionMuted = if (captionOverPhoto) Color.White.copy(alpha = .88f) else colors.muted
    val menuItemColors = MenuDefaults.itemColors(
        disabledTextColor = MaterialTheme.colorScheme.onSurface,
        disabledLeadingIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    GallerySystemBars(dark, dark || captionOverPhoto)

    Box(Modifier.fillMaxSize()) {
        Box(Modifier.fillMaxSize().behindPhotoSheet(showInfo || showExport)) {
            Box(Modifier.fillMaxSize().graphicsLayer {
                alpha = openingAlpha() * (1f - returnProgress.value)
            }.background(canvas))

            BoxWithConstraints(Modifier.fillMaxSize().graphicsLayer {
                alpha = if (openingMotion != null || returnMotion != null) 0f else openingAlpha() * (1f - returnProgress.value)
            }.galleryGlassSource(backdrop)) {
                val viewportWidth = with(LocalDensity.current) { maxWidth.toPx() }
                key(pagerState) {
                    HorizontalPager(
                        state = pagerState,
                        contentPadding = PaddingValues(horizontal = maxWidth * (.14f * quickAmount)),
                        pageSpacing = QuickPageSpacing * quickAmount,
                        modifier = Modifier.fillMaxSize().clipToBounds()
                            .pointerInput(gestureState.isZoomed, showInfo, opening, returning, showingFilmstripPreview,
                                quickDeleteMode, deleting, landingMoving) {
                                if (!gestureState.isZoomed && !showInfo && !opening && !returning &&
                                    !showingFilmstripPreview && !quickDeleteMode && !deleting && !landingMoving) {
                                    detectVerticalDragGestures(
                                        onDragEnd = { finishDrag() },
                                        onDragCancel = gestureState::cancelCloseDrag,
                                    ) { _, amount ->
                                        if (!pagerState.isScrollInProgress) gestureState.onCloseDrag(amount)
                                    }
                                }
                            },
                        key = { photos.getOrNull(it)?.uri ?: it },
                        beyondViewportPageCount = 2,
                        userScrollEnabled = !showingFilmstripPreview && !opening && !returning &&
                            !editBusy && !deleting && !landingMoving && !quickRemoving,
                    ) { page ->
                        val photo = photos.getOrNull(page) ?: return@HorizontalPager
                        val isCurrent = photo.uri == pagePhoto?.uri
                        val isCr3 = photo.displayName.endsWith(".cr3", ignoreCase = true) ||
                            (isCurrent && currentFileType == PhotoFileType.CR3)
                        val revision = galleryPhotoRevision(photo.uri)
                        val previewRequest = remember(photo, isCr3, context, thumbnailEdge, revision) {
                            val seed = photo.galleryThumbnail(thumbnailEdge, revision).preferQuick(context.imageLoader.memoryCache)
                            if (photo.isVideo) photo.videoPoster().request(context, placeholder = seed)
                            else ImageRequest.Builder(context)
                                .data(if (isCr3) Cr3Image(Uri.parse(photo.uri), photo.sizeBytes, photo.lastModified) else Uri.parse(photo.uri))
                                .allowHardware(false)
                                .placeholderMemoryCacheKey(seed.cacheKey)
                                .build()
                        }
                        var previewAttempt by remember(previewRequest) { mutableIntStateOf(0) }
                        var previewError by remember(previewRequest, previewAttempt) { mutableStateOf<String?>(null) }
                        val playback = videoPlayback?.takeIf { isCurrent && videoVisible }
                        val activeQuickSlide = quickSlide?.takeIf { photos.none { p -> p.uri == it.removedUri } }
                        val activeQuickSlidePage = remember(activeQuickSlide, photos) {
                            activeQuickSlide?.let { s -> photos.indexOfFirst { it.uri == s.targetUri } } ?: -1
                        }
                        val effectiveTargetPage = if (activeQuickSlide != null) activeQuickSlidePage else landingPage
                        val effectiveFromEnd = activeQuickSlide?.fromEnd ?: landing?.fromEnd
                        val effectiveProgress = if (activeQuickSlide != null) quickSlideProgress else landingProgress
                        // Incoming pages travel together. Pages across the removed item's gap stay in place.
                        val entryDirection = when {
                            effectiveTargetPage < 0 || effectiveFromEnd == null -> 0f
                            effectiveFromEnd && page >= effectiveTargetPage -> 1f
                            !effectiveFromEnd && page <= effectiveTargetPage -> -1f
                            else -> 0f
                        }
                        val previewAlignment = remember(pagerState, page, effectiveProgress, entryDirection) {
                            Alignment { size, space, direction ->
                                val distance = pagerState.currentPage + pagerState.currentPageOffsetFraction - page -
                                    (1f - effectiveProgress.value) * entryDirection
                                BiasAlignment(distance.coerceIn(-1f, 1f) * quickAmount, 0f)
                                    .align(size, space, direction)
                            }
                        }
                        val modePinch by rememberUpdatedState { scale: Float, wasZoomed: Boolean ->
                            isCurrent && pinchForQuickMode(scale, wasZoomed)
                        }
                        val transformEnabled by rememberUpdatedState(!quickDeleteMode && !deleting && !landingMoving)
                        val quickGestures = quickDeleteMode && !deleting && !editBusy && !landingMoving && !quickRemoving
                        val quickDeleteEnabled = quickGestures && isCurrent
                        val hitsQuickPhoto by rememberUpdatedState { point: Offset ->
                            val frame = viewerFrame(photo)
                            val viewport = gestureState.viewSize
                            if (frame == null || pagerState.isScrollInProgress || viewport.width <= 0 || viewport.height <= 0) false
                            else {
                                val bounds = photoFitBounds(frame.bitmap, frame.geometry, viewport)
                                val position = previewAlignment.align(IntSize(bounds.width.roundToInt(), bounds.height.roundToInt()),
                                    viewport, layoutDirection)
                                val scale = 1f - .1f * quickAmount
                                val anchor = Offset(viewport.width / 2f, viewport.height / 2f)
                                val drag = if (isCurrent) quickDrag else 0f
                                val originalPoint = anchor + (point - anchor - Offset(0f, drag)) / scale
                                Rect(Offset(position.x.toFloat(), position.y.toFloat()), Size(bounds.width, bounds.height))
                                    .contains(originalPoint)
                            }
                        }
                        val deleteBySwipe by rememberUpdatedState { velocity: Float ->
                            val frame = viewerFrame(photo)
                            val viewport = gestureState.viewSize
                            if (!quickDeleteEnabled || pagerState.isScrollInProgress || frame == null ||
                                viewport.width <= 0 || viewport.height <= 0) false
                            else {
                                val bounds = photoFitBounds(frame.bitmap, frame.geometry, viewport)
                                val center = bounds.center + Offset((viewportWidth - viewport.width) / 2f, 0f)
                                val scale = 1f - .1f * quickAmount
                                val halfSize = Offset(bounds.width, bounds.height) * (scale / 2f)
                                val from = Rect(center - halfSize, center + halfSize)
                                val removal = photo.uri to PhotoBoundsMotion(frame.bitmap, frame.geometry, from, from)
                                val currentUris = photos.map { it.uri }
                                val nextUri = nextPreviewAfterDeletion(currentUris, photo.uri, setOf(photo.uri), forward = browseForward)
                                val nextIndexBefore = nextUri?.let { u -> currentUris.indexOf(u) } ?: -1
                                val fromEnd = nextIndexBefore > page
                                val nextIndexAfter = when {
                                    nextUri == null -> -1
                                    fromEnd -> (nextIndexBefore - 1).coerceAtLeast(0)
                                    else -> nextIndexBefore.coerceAtLeast(0)
                                }
                                val startDrag = quickDrag
                                val endDrag = -from.bottom - 48f
                                val initialVelocity = velocity.coerceIn(
                                    (endDrag - startDrag) * sqrt(QuickDismissStiffness),
                                    -600f,
                                )
                                quickMotion?.cancel()
                                quickRemoval = removal
                                if (nextUri != null) {
                                    lastSettledUri = nextUri
                                    quickSlide = QuickSlideTransition(photo.uri, nextUri, fromEnd)
                                    quickMotion = scope.launch {
                                        quickSlideProgress.snapTo(0f)
                                        onStageQuickDelete(photo, nextUri)
                                        if (nextIndexAfter >= 0) {
                                            pagerState.requestScrollToPage(nextIndexAfter)
                                        }
                                        val flyOut = launch {
                                            animate(
                                                startDrag,
                                                endDrag,
                                                initialVelocity,
                                                spring(dampingRatio = 1f, stiffness = QuickDismissStiffness, visibilityThreshold = .5f),
                                            ) { value, _ -> quickDrag = value }
                                        }
                                        val slideIn = launch {
                                            quickSlideProgress.animateTo(1f, tween(230, easing = QuickSlideEasing))
                                        }
                                        flyOut.join()
                                        slideIn.join()
                                        quickRemoval = null
                                        quickSlide = null
                                        quickDrag = 0f
                                        // Complete the full animation FIRST, then execute silent async deletion.
                                        onCommitQuickDelete(photo)
                                    }
                                } else {
                                    quickMotion = scope.launch {
                                        animate(
                                            startDrag,
                                            endDrag,
                                            initialVelocity,
                                            spring(dampingRatio = 1f, stiffness = QuickDismissStiffness, visibilityThreshold = .5f),
                                        ) { value, _ -> quickDrag = value }
                                        quickRemoval = null
                                        quickDrag = 0f
                                        onStageQuickDelete(photo, null)
                                        onCommitQuickDelete(photo)
                                    }
                                }
                                true
                            }
                        }
                        val quickDragLimit by rememberUpdatedState {
                            val frame = viewerFrame(photo)
                            val viewport = gestureState.viewSize
                            if (frame == null || viewport.width <= 0 || viewport.height <= 0) Float.NEGATIVE_INFINITY
                            else {
                                val bounds = photoFitBounds(frame.bitmap, frame.geometry, viewport)
                                val height = bounds.height * (1f - .1f * quickAmount)
                                -bounds.center.y - height / 2f + minOf(quickActionDistance, height / 3f)
                            }
                        }
                        val favoriteBySwipe by rememberUpdatedState {
                            if (quickDeleteEnabled && !pagerState.isScrollInProgress) onToggleFavorite(photo.uri)
                        }
                        val tapQuickPhoto by rememberUpdatedState { point: Offset ->
                            if (quickGestures && hitsQuickPhoto(point)) {
                                if (!isCurrent) pagerState.requestScrollToPage(page)
                                leaveQuickDelete()
                            }
                        }
                        val tapPreview by rememberUpdatedState {
                            if (showInfo) {
                                showInfo = false
                            } else if (!quickDeleteMode && !deleting && playback?.playing != true) {
                                uiVisible = !uiVisible
                            }
                        }
                        Box(
                            Modifier
                                .fillMaxSize()
                                .onSizeChanged { if (isCurrent) gestureState.viewSize = it }
                                .clipToBounds()
                                // 图片与蒙版在同一个 graphicsLayer 内缩放；由父层在 Initial pass
                                // 统一识别双指手势，单指交给蒙版绘制或未缩放时的 Pager。
                                .editorImageGestures(gestureState, false, { transformEnabled }) { scale, wasZoomed ->
                                    modePinch(scale, wasZoomed)
                                }
                                .pointerInput(photo.uri, quickDeleteEnabled, quickActionDistance) {
                                    if (quickDeleteEnabled) {
                                        var startedOnPhoto = false
                                        var downward: Boolean? = null
                                        var dragStart = 0f
                                        var dragLimit = Float.NEGATIVE_INFINITY
                                        var dragDistance = 0f
                                        val velocity = VelocityTracker()
                                        detectVerticalDragGestures(
                                            onDragStart = { point ->
                                                velocity.resetTracking()
                                                downward = null
                                                dragStart = quickDrag
                                                dragLimit = Float.NEGATIVE_INFINITY
                                                dragDistance = 0f
                                                startedOnPhoto = hitsQuickPhoto(point)
                                                if (startedOnPhoto) quickMotion?.cancel()
                                            },
                                            onDragEnd = {
                                                val vy = velocity.calculateVelocity().y
                                                if (startedOnPhoto && dragDistance >= quickActionDistance) favoriteBySwipe()
                                                val triggeredDelete = startedOnPhoto &&
                                                    (dragDistance <= -quickActionDistance ||
                                                        (vy <= -quickFlickVelocity && dragDistance <= -quickFlickDistance))
                                                if (!triggeredDelete || !deleteBySwipe(vy)) settleQuickDrag()
                                            },
                                            onDragCancel = { settleQuickDrag() },
                                        ) { change, amount ->
                                            if (startedOnPhoto) {
                                                velocity.addPosition(change.uptimeMillis, change.position)
                                                // Keep a downward gesture from turning into a delete if it crosses back over its start.
                                                if (downward == null && amount != 0f) downward = amount > 0f
                                                val distance = dragDistance + amount
                                                dragDistance = if (downward == true) distance.coerceAtLeast(0f) else distance.coerceAtMost(0f)
                                                quickDrag = (dragStart + dragDistance).coerceAtLeast(dragLimit)
                                            }
                                        }
                                    }
                                }
                                .pointerInput(photo.uri, photo.isVideo, quickDeleteMode, quickGestures, deleting, landingMoving) {
                                    if (quickGestures) {
                                        awaitEachGesture {
                                            val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                                            // Paging and dragging get the first chance to consume movement. Reject swipes on peeking pages too.
                                            while (true) {
                                                val event = awaitPointerEvent(PointerEventPass.Final)
                                                val change = event.changes.singleOrNull() ?: break
                                                if (change.id != down.id || change.isConsumed ||
                                                    (change.position - down.position).getDistance() > viewConfiguration.touchSlop) break
                                                if (!change.pressed) {
                                                    if (change.changedToUp()) tapQuickPhoto(change.position)
                                                    break
                                                }
                                            }
                                        }
                                    } else if (!quickDeleteMode && !deleting && !landingMoving) {
                                        if (photo.isVideo) detectTapGestures(onTap = { tapPreview() })
                                        else detectTapGestures(
                                            onTap = { tapPreview() }, onDoubleTap = { gestureState.onDoubleTap(it) },
                                        )
                                    }
                                }
                                .graphicsLayer {
                                    transformOrigin = TransformOrigin(0f, 0f)
                                    val shrink = if (isCurrent) dragScale() else 1f
                                    val fit = shrink * (1f - .1f * quickAmount)
                                    val entryOffset = (size.width + QuickPageSpacing.toPx() * quickAmount) *
                                        (1f - effectiveProgress.value) * entryDirection * stripDirection
                                    translationX = (1f - fit) * size.width / 2 + entryOffset
                                    translationY = (1f - fit) * size.height / 2
                                    var photoScale = fit
                                    if (isCurrent) {
                                        translationX += gestureState.offset.x * shrink
                                        translationY += gestureState.offset.y * shrink + gestureState.dragY
                                        if (quickRemoval == null) translationY += quickDrag
                                        photoScale *= gestureState.scale
                                    }
                                    alpha = when {
                                        quickRemoval?.first == photo.uri -> 0f
                                        editorReturning -> ((editorReturnProgress() - .72f) / .22f).coerceIn(0f, 1f)
                                        else -> 1f
                                    }
                                    scaleX = photoScale
                                    scaleY = photoScale
                                },
                        ) {
                            val source = photoFrame(photo)
                            if (playback != null) {
                                val ratio = source?.let { it.width.toFloat() / it.height }
                                GalleryVideoSurface(playback, ratio, Modifier.fillMaxSize())
                            }
                            if (playback?.frameAvailable != true && source != null) {
                                val activePhotoFrame = frames[photo.uri]
                                val pagerFrameExif by produceState<PhotoFrameExif?>(
                                    initialValue = captureResult?.takeIf { it.first.uri == photo.uri }?.second?.exif
                                        ?.let { PhotoFrameExif.from(it, photo.takenAt) },
                                    photo.uri,
                                    activePhotoFrame.hasFrameEffect,
                                    captureResult,
                                ) {
                                    if (!activePhotoFrame.hasFrameEffect) {
                                        value = null
                                        return@produceState
                                    }
                                    val cached = captureResult?.takeIf { it.first.uri == photo.uri }?.second?.exif
                                    value = if (cached != null) {
                                        PhotoFrameExif.from(cached, photo.takenAt)
                                    } else {
                                        withContext(Dispatchers.IO) {
                                            PhotoFrameExif.readForPhoto(
                                                context = context,
                                                uriString = photo.uri,
                                                takenAt = photo.takenAt,
                                                sizeBytes = photo.sizeBytes,
                                                lastModified = photo.lastModified,
                                            )
                                        }
                                    }
                                }
                                PhotoFramedViewport(
                                    bitmap = source,
                                    geometry = geometry[photo.uri] ?: PhotoGeometry(),
                                    frame = activePhotoFrame,
                                    exif = pagerFrameExif,
                                    description = photo.displayName,
                                    modifier = Modifier.fillMaxSize(),
                                    alignment = previewAlignment,
                                )
                            } else if (playback?.frameAvailable != true) {
                                Box(Modifier.fillMaxSize()) {
                                    stripFrame?.takeIf { it.uri == photo.uri }?.let { frame ->
                                        PhotoGeometryViewport(frame.bitmap, PhotoGeometry(),
                                            null, Modifier.fillMaxSize(), alignment = previewAlignment)
                                    }
                                    val allowRawAsyncFallback = photo.isVideo ||
                                        (!opening && photo.uri in loadedEditUris && !hasColorEdits(photo.uri))
                                    if (allowRawAsyncFallback) key(previewAttempt) {
                                        AsyncImage(
                                            model = previewRequest,
                                            onSuccess = { state ->
                                                previewError = null
                                                (state.result.drawable as? BitmapDrawable)?.bitmap?.let { bmp ->
                                                    fallbackBitmaps[photo.uri] = bmp
                                                    if (fallbackBitmaps.size > 24) {
                                                        val keep = photos.subList(
                                                            (pagerState.currentPage - 6).coerceAtLeast(0),
                                                            (pagerState.currentPage + 7).coerceAtMost(photos.size),
                                                        ).mapTo(HashSet()) { it.uri }
                                                        val stale = fallbackBitmaps.keys.firstOrNull { it !in keep }
                                                        if (stale != null) fallbackBitmaps.remove(stale)
                                                    }
                                                }
                                            },
                                            onError = { state ->
                                                previewError = when (state.result.throwable) {
                                                    is SecurityException -> "照片访问权限已失效，请检查照片来源授权。"
                                                    is java.io.FileNotFoundException -> "找不到原文件，请确认文件或授权目录仍可访问。"
                                                    else -> "照片可能已损坏或暂时无法读取。"
                                                }
                                            },
                                            contentDescription = photo.displayName,
                                            contentScale = ContentScale.Fit,
                                            alignment = previewAlignment,
                                            modifier = Modifier.fillMaxSize(),
                                        )
                                    }
                                    if (isCurrent && !photo.isVideo && previewError != null && stripFrame?.uri != photo.uri &&
                                        !opening && !returning && !pagerState.isScrollInProgress) {
                                        Column(Modifier.align(Alignment.Center).padding(horizontal = 24.dp),
                                            horizontalAlignment = Alignment.CenterHorizontally,
                                            verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                            Text("无法预览照片", color = colors.ink, fontWeight = FontWeight.SemiBold)
                                            Text(previewError.orEmpty(), color = colors.muted, fontSize = 14.sp,
                                                textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                                            StudioPillButton("重试", {
                                                previewAttempt++
                                                onEnsureDecoded(photo)
                                            }, icon = StudioSymbol.RefreshCw)
                                        }
                                    }
                                }
                            }
                            if (playback != null && !videoDragging) {
                                videoTimeline?.let { VideoTimelineScrubPicture(it) }
                                VideoPlayButton(playback, onToggle = {
                                    uiVisible = true
                                    playback.toggle()
                                }, capsule, icons, Modifier.align(Alignment.Center))
                                if (playback.failed) Text("无法播放此视频", Modifier.align(Alignment.Center)
                                    .padding(top = 96.dp).background(capsule, RoundedCornerShape(12.dp))
                                    .padding(horizontal = 10.dp, vertical = 4.dp), color = icons, fontSize = 12.sp)
                            }
                        }
                    }
                }

                quickRemoval?.let { (_, motion) ->
                    val progress = ((-quickDrag) / motion.from.bottom.coerceAtLeast(1f)).coerceIn(0f, 1f)
                    val fade = 1f - ((progress - .55f) / .45f).coerceIn(0f, 1f)
                    Box(Modifier.matchParentSize().graphicsLayer {
                        translationY = quickDrag
                        alpha = fade
                    }) {
                        AnimatedPhotoBounds(motion) { 0f }
                    }
                }

                if (showingFilmstripPreview && current != null) {
                    val frame = stripFrame?.takeIf { quickPhoto != null &&
                        (it.uri == quickPhoto.uri || it.anchorUri == pagePhoto?.uri) }
                    // The pager stays on the full-size photo until the scrub lands.
                    Box(Modifier.fillMaxSize().pointerInput(Unit) { detectTapGestures { } }) {
                        if (frame != null) {
                            PhotoGeometryViewport(frame.bitmap, PhotoGeometry(),
                                current.displayName, Modifier.fillMaxSize().background(canvas))
                        }
                        firstMovingPage?.let { first ->
                            for (index in first..minOf(first + 1, photos.lastIndex)) {
                                val photo = photos[index]
                                key(photo.uri) {
                                    val ready = viewerFrame(photo)
                                    val bitmap = rememberScrubBitmap(photo, ready?.bitmap, thumbnailEdge)
                                    if (bitmap != null) PhotoGeometryViewport(bitmap, ready?.geometry ?: PhotoGeometry(),
                                        null, Modifier.fillMaxSize().graphicsLayer {
                                            translationX = ((index - (scrubPosition ?: index.toDouble())) * size.width).toFloat() *
                                                stripDirection
                                        }.background(canvas))
                                }
                            }
                        }
                    }
                }

            }

            // Draw opening/return photo transition at the same z-layer as HorizontalPager
            // (behind top bar and bottom filmstrip) so the photo never occludes and then un-occludes the filmstrip.
            openingMotion?.let { AnimatedPhotoBounds(it) { openProgress.value } }
            returnMotion?.let {
                AnimatedPhotoBounds(it, opacity = { ((1f - returnProgress.value) * 5f).coerceAtMost(1f) }) {
                    returnProgress.value
                }
            }

            Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(safeBottom / 2)
                .galleryScrim(safeBottom / 2, top = false) { openingAlpha() * (1f - returnProgress.value) })

            GalleryGlassBox(Modifier.fillMaxSize().graphicsLayer { alpha = openingAlpha() * (1f - returnProgress.value) }, backdrop) {
                // 顶栏：圆形返回 + 标题 + 圆形信息（单击图片渐隐渐出）
                AnimatedVisibility(
                    visible = uiVisible && !quickDeleteMode,
                    enter = fadeIn(tween(160)),
                    exit = fadeOut(tween(160)),
                    modifier = Modifier.align(Alignment.TopCenter),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .onSizeChanged { toolbarHeight = it.height }
                            .galleryScrim(safeTop + 54.dp, top = true) { if (captionOverPhoto) 1f else 0f }
                            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal))
                            .padding(horizontal = 16.dp, vertical = 9.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        GalleryCircleButton(StudioSymbol.ArrowLeft, "返回", ::returnToGallery, capsule, icons)
                        Column(Modifier.weight(1f)) {
                            // Keep the visible caption until the new photo has a complete result.
                            val caption = captureResult
                            val dateTime = caption?.second?.exif?.dateTimeText
                            val date = dateTime?.substringBefore(' ')?.removePrefix("${LocalDate.now().year}年")
                            val time = dateTime?.substringAfter(' ', "")?.takeIf { it.isNotEmpty() }
                            val place = caption?.second?.place?.takeIf { locationAccess || caption.first.source != "local" }
                            val subtitle = listOfNotNull(time, place).joinToString(" ")
                            if (date != null) Text(
                                text = date,
                                fontSize = 18.sp, lineHeight = 21.sp,
                                fontWeight = FontWeight.Bold,
                                color = captionInk,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            if (subtitle.isNotEmpty()) Text(
                                text = subtitle,
                                fontSize = 12.sp, lineHeight = 16.sp,
                                color = captionMuted,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        val toolbarWidth = when {
                            onRestore != null -> 44.dp
                            canEdit -> GalleryTopCapsuleWidth + 40.dp
                            else -> 84.dp
                        }
                        FloatingToolbar(Modifier.width(toolbarWidth), fill = capsule, horizontalInset = 1.dp,
                            verticalInset = GalleryTopControlInset) {
                            val favorite = current?.uri in favoriteUris
                            if (onRestore == null) FloatingToolbarAction(
                                if (favorite) StudioSymbol.HeartFilled else StudioSymbol.Heart,
                                if (favorite) "取消收藏" else "收藏",
                                { current?.let { onToggleFavorite(it.uri) } },
                                enabled = current != null && !showingFilmstripPreview && !editBusy && !deleting && !landingMoving,
                                tint = icons, iconSize = GalleryTopGlyphSize,
                            )
                            FloatingToolbarAction(StudioSymbol.Info, "信息", { showInfo = true },
                                enabled = current != null && !showingFilmstripPreview && !editBusy,
                                tint = icons, iconSize = GalleryTopGlyphSize)
                            if (canEdit) Box {
                                FloatingToolbarAction(StudioSymbol.EllipsisVertical, "更多", { showMore = true },
                                    enabled = !showingFilmstripPreview && !editBusy, tint = icons, iconSize = GalleryTopGlyphSize)
                                DropdownMenu(showMore, { showMore = false }, containerColor = colors.surface,
                                    shape = RoundedCornerShape(15.dp)) {
                                    DropdownMenuItem(
                                        text = { Text(if (showHistogram) "隐藏直方图" else "直方图") },
                                        leadingIcon = { StudioIcon(StudioSymbol.ChartNoAxesColumn, Modifier.size(17.dp)) },
                                        onClick = { showMore = false; toggleHistogram() },
                                    )
                                    DropdownMenuItem(text = { Text("导出照片") }, leadingIcon = { StudioIcon(StudioSymbol.ExportTray, Modifier.size(17.dp)) },
                                        enabled = !showingFilmstripPreview && !exporting && !deleting && !editBusy,
                                        colors = menuItemColors,
                                        onClick = { showMore = false; showExport = true })
                                    if (current?.source == "local" && !locationAccess) {
                                        DropdownMenuItem(text = { Text("显示拍摄地点") },
                                            onClick = { showMore = false; onRequestMediaLocation() })
                                    }
                                    DropdownMenuItem(text = { Text("复制调色参数") }, leadingIcon = { StudioIcon(StudioSymbol.Copy) },
                                        onClick = { current?.let { onCopyEdits(it.uri) }; showMore = false })
                                    DropdownMenuItem(text = { Text("粘贴调色参数") }, leadingIcon = { StudioIcon(StudioSymbol.Paste) },
                                        enabled = canPasteEdits,
                                        colors = menuItemColors,
                                        onClick = { current?.let { onPasteEdits(it.uri) }; showMore = false })
                                    DropdownMenuItem(text = { Text("复位全部调色") }, leadingIcon = { StudioIcon(StudioSymbol.RotateCcw) },
                                        onClick = { current?.let { onResetEdits(it.uri) }; showMore = false })
                                }
                            }
                        }
                    }
                }

                // Geometry shares the photo's non-destructive editing and export flow.
                AnimatedVisibility(
                    visible = uiVisible && current != null && !quickDeleteMode,
                    enter = fadeIn(tween(160)),
                    exit = fadeOut(tween(160)),
                    modifier = Modifier.align(Alignment.BottomCenter),
                ) {
                    Column(Modifier.fillMaxWidth()
                        .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom))
                        .padding(bottom = 4.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(20.dp)) {
                        AnimatedVisibility(visible = videoTimeline != null, enter = fadeIn(tween(240)),
                            exit = fadeOut(tween(120))) {
                            videoTimeline?.let { VideoTimelineReadout(it, icons) }
                        }
                        if (photos.size > 1 || pagePhoto?.isVideo == true) {
                            val centerAspectHint = remember(pagePhoto?.uri, openingMotion, stripFrame, decodedMap[pagePhoto?.uri], geometry[pagePhoto?.uri]) {
                                val target = pagePhoto ?: return@remember null
                                val motion = openingMotion
                                val hintedRatio = when {
                                    motion != null && motion.bitmap.width > 0 && motion.bitmap.height > 0 -> {
                                        val (w, h) = motion.geometry.outputSize(motion.bitmap.width, motion.bitmap.height)
                                        w.toFloat() / h.coerceAtLeast(1)
                                    }
                                    stripFrame?.uri == target.uri && stripFrame!!.bitmap.width > 0 && stripFrame!!.bitmap.height > 0 -> {
                                        stripFrame!!.bitmap.width.toFloat() / stripFrame!!.bitmap.height
                                    }
                                    else -> decodedMap[target.uri]?.takeIf { it.width > 0 && it.height > 0 }?.let { bmp ->
                                        val (w, h) = (geometry[target.uri] ?: PhotoGeometry()).outputSize(bmp.width, bmp.height)
                                        w.toFloat() / h.coerceAtLeast(1)
                                    }
                                }
                                hintedRatio?.let { target.uri to it }
                            }
                            PhotoFilmstrip(photos, pagerState, pendingStripPage, decodedMap, thumbnailEdge,
                                enabled = photos.size > 1 && !editBusy && !returning && !deleting && !quickDeleteMode && !landingMoving,
                                timeline = videoTimeline,
                                centerAspectHint = centerAspectHint,
                                onTravel = { scrubPosition = it },
                                onScrub = { scrubIndex = it }) { index ->
                                if (index in photos.indices &&
                                    (index != pagerState.currentPage || pendingStripPage != null)) {
                                    pendingStripPage = index
                                    pagerState.requestScrollToPage(index)
                                }
                                scrubPosition = null
                                scrubIndex = null
                            }
                        }
                        Box(Modifier.fillMaxWidth()
                            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal))
                            .padding(horizontal = 16.dp)) {
                            if (onRestore == null) GalleryCircleButton(StudioSymbol.Share2, if (pagePhoto?.isVideo == true) "分享视频" else "分享照片",
                                { current?.let { photo -> scope.launch { onShare(photo) } } }, capsule, icons,
                                modifier = Modifier.align(Alignment.CenterStart),
                                enabled = !showingFilmstripPreview && !deleting && !exporting && !editBusy,
                                touchSize = PreviewFooterTouchSize, iconSize = PreviewFooterGlyphSize)
                            val enabled = !showingFilmstripPreview && !deleting && !exporting && !editBusy && !landingMoving &&
                                !pagerState.isScrollInProgress
                            val centered = Modifier.align(Alignment.Center)
                            if (onRestore != null) {
                                Row(centered, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                    StudioPillButton("彻底删除", { current?.let(onDelete) }, icon = StudioSymbol.Trash2,
                                        enabled = enabled, destructive = true)
                                    StudioPillButton("恢复", { current?.let(onRestore) }, icon = StudioSymbol.RotateCcw,
                                        enabled = enabled)
                                }
                            } else if (canEdit) {
                                FloatingToolbar(centered.width(96.dp), fill = capsule, horizontalInset = 0.dp, verticalInset = 2.dp) {
                                    FloatingToolbarAction(StudioSymbol.SquarePencil, "编辑", ::beginEditing,
                                        Modifier.width(48.dp), enabled = enabled,
                                        tint = icons, iconSize = PreviewFooterGlyphSize, touchHeight = PreviewFooterTouchSize)
                                    FloatingToolbarAction(StudioSymbol.Trash2, "删除",
                                        { current?.let(onDelete) }, Modifier.width(48.dp), enabled = enabled,
                                        tint = icons, iconSize = PreviewFooterGlyphSize, touchHeight = PreviewFooterTouchSize)
                                }
                            } else {
                                GalleryCircleButton(StudioSymbol.Trash2, "删除视频", { current?.let(onDelete) }, capsule, icons,
                                    centered, enabled = enabled, touchSize = PreviewFooterTouchSize, iconSize = PreviewFooterGlyphSize)
                            }
                        }
                    }
                }
            }

            if (quickDeleteMode) {
                Row(
                    Modifier.align(Alignment.TopCenter).fillMaxWidth()
                        .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal))
                        .padding(horizontal = 16.dp, vertical = 9.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Row(Modifier.galleryGlass(capsule, backdrop)
                        .padding(horizontal = 14.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text("快删模式", color = icons, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                        AnimatedVisibility(current?.uri in favoriteUris, enter = fadeIn(), exit = fadeOut()) {
                            StudioIcon(StudioSymbol.HeartFilled, Modifier.padding(start = 6.dp).size(14.dp),
                                label = "已收藏", tint = GalleryFavoriteRed)
                        }
                    }
                    StudioPillButton("完成", ::leaveQuickDelete, enabled = !deleting && !landingMoving && !quickRemoving)
                }
                Text(
                    when {
                        current?.uri in favoriteUris -> "上滑删除 · 下滑取消收藏"
                        else -> "上滑删除 · 下滑收藏"
                    },
                    Modifier.align(Alignment.BottomCenter).windowInsetsPadding(WindowInsets.navigationBars)
                        .padding(bottom = 20.dp).galleryGlass(capsule, backdrop)
                        .padding(horizontal = 14.dp, vertical = 9.dp),
                    color = colors.ink, fontSize = 13.sp,
                )
            }

            if (opening || returning) Box(Modifier.fillMaxSize().pointerInput(Unit) { detectTapGestures { } })

            // Fixed in screen coordinates, so zooming/panning the image does not move the chart.
            if (canEdit && showHistogram && uiVisible && !quickDeleteMode && !showingFilmstripPreview &&
                !opening && !returning && toolbarHeight > 0) {
                val topInset = with(LocalDensity.current) { toolbarHeight.toDp() }
                HistogramOverlay(
                    photoKey = current?.uri, bitmap = histogramBitmap,
                    modifier = Modifier.align(Alignment.TopEnd)
                        .padding(top = topInset)
                        .padding(horizontal = 16.dp, vertical = 6.dp),
                )
            }
        }

        if (showInfo && current != null) {
            PhotoActionSheet(if (current.isVideo) "视频信息" else "照片信息", onDismiss = { showInfo = false }) { sheetColors, close ->
                val capture = currentCaptureInfo()
                val exif = capture?.exif
                if (current.isVideo) {
                    ExifRow("拍摄时间", exif?.dateTimeText, sheetColors)
                    ExifRow("格式", current.displayName.substringAfterLast('.', "").uppercase(Locale.ROOT), sheetColors)
                    val duration = current.videoDurationMs ?: videoPlayback?.duration?.toLong()?.takeIf { it > 0 }
                    ExifRow("时长", duration?.let(::videoTime), sheetColors)
                    val size = videoPlayback?.dimensions
                    ExifRow("分辨率", size?.takeIf { it.width > 0 && it.height > 0 }?.let { "${it.width} × ${it.height}" }, sheetColors)
                } else if (exif == null) {
                    Text("读取中…", color = sheetColors.muted, fontSize = 14.sp)
                } else {
                    ExifRow("拍摄时间", exif.dateTimeText, sheetColors)
                    ExifRow("拍摄地点", capture.place?.takeIf { current.source != "local" || locationAccess }, sheetColors)
                    val format = when (currentFileType) {
                        PhotoFileType.JPEG -> "JPEG"
                        PhotoFileType.CR3 -> "CR3"
                        PhotoFileType.UNKNOWN -> current.displayName.substringAfterLast('.', "").uppercase(Locale.ROOT)
                    }
                    ExifRow("格式", format, sheetColors)
                    ExifRow("相机", exif.camera, sheetColors)
                    ExifRow("镜头", exif.lens, sheetColors)
                    ExifRow("光圈", exif.aperture, sheetColors)
                    ExifRow("快门", exif.exposure, sheetColors)
                    ExifRow("感光度", exif.iso, sheetColors)
                    ExifRow("焦距", exif.focal, sheetColors)
                    ExifRow("闪光灯", exif.flash, sheetColors)
                    ExifRow("白平衡", exif.whiteBalance, sheetColors)
                    ExifRow("分辨率", if (exif.imageWidth > 0 && exif.imageHeight > 0)
                        "${exif.imageWidth} × ${exif.imageHeight}" else null, sheetColors)
                }
                Spacer(Modifier.height(14.dp))
                Row(Modifier.fillMaxWidth()) {
                    PhotoSheetButton("关闭", sheetColors.ink, sheetColors.neutral) { close { showInfo = false } }
                }
            }
        }

        if (showExport && current != null && !current.isVideo) {
            PhotoActionSheet("导出照片", onDismiss = { showExport = false }) { sheetColors, close ->
                Text(current.displayName, style = MaterialTheme.typography.bodySmall, color = sheetColors.muted,
                    maxLines = 2, overflow = TextOverflow.Ellipsis)
                Spacer(Modifier.height(12.dp))
                StudioChoice("编辑后 JPEG", { exportEmbedded = false }, Modifier.fillMaxWidth(),
                    symbol = StudioSymbol.Palette, selected = !exportEmbedded)
                if (currentFileType == PhotoFileType.CR3) {
                    StudioChoice("相机内嵌 JPEG", { exportEmbedded = true }, Modifier.fillMaxWidth(),
                        symbol = StudioSymbol.Images, selected = exportEmbedded)
                }
                val size = decodedMap[current.uri]?.let { currentGeometry.outputSize(it.width, it.height) }
                val dimensions = if (exportEmbedded) "机内预览尺寸"
                    else size?.let { (w, h) -> "${w} × ${h}" } ?: "原始尺寸"
                ExifRow("输出", "JPEG · $dimensions", sheetColors)
                if (exportEmbedded) Text("不应用编辑", style = MaterialTheme.typography.bodySmall,
                    color = StudioColors.Muted)
                Spacer(Modifier.height(12.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    PhotoSheetButton("关闭", sheetColors.ink, sheetColors.neutral) { close { showExport = false } }
                    PhotoSheetButton("保存到相册", StudioColors.OnAccent, StudioColors.Accent, enabled = !exporting) {
                        close {
                            showExport = false
                            if (exportEmbedded && currentFileType == PhotoFileType.CR3) onExportEmbedded(current) else onExport(current)
                        }
                    }
                }
            }
        }


    }
}

@Composable
private fun rememberScrubBitmap(photo: PhotoEntity, ready: Bitmap?, edge: Int): Bitmap? {
    val context = LocalContext.current
    val revision = galleryPhotoRevision(photo.uri)
    val loader = context.imageLoader
    val model = remember(photo, edge, revision) {
        photo.galleryThumbnail(edge, revision).preferQuick(loader.memoryCache)
    }
    var small by remember(model, loader) { mutableStateOf(loader.memoryCache?.get(model.memoryKey)?.bitmap) }
    LaunchedEffect(model, ready != null) {
        if (ready == null && small == null) {
            small = (loader.execute(model.request(context)).drawable as? BitmapDrawable)?.bitmap
        }
    }
    return ready ?: small
}

@Composable
private fun ExifRow(label: String, value: String?, colors: PhotoSheetColors) {
    if (value.isNullOrBlank()) return
    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(label, color = colors.muted, fontSize = 14.sp)
        Text(value, Modifier.weight(1f), color = colors.ink, fontSize = 14.sp,
            textAlign = TextAlign.End)
    }
}
