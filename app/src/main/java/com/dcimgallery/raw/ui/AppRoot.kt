package com.dcimgallery.raw.ui

import android.Manifest
import android.app.Activity
import android.content.ClipData
import android.content.Intent
import android.content.Context
import android.provider.MediaStore
import android.provider.Settings
import android.net.Uri
import android.os.Build
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.activity.result.IntentSenderRequest
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.dcimgallery.raw.GalleryApp
import com.dcimgallery.raw.MainViewModel
import com.dcimgallery.raw.ui.collage.CollageEditorScreen
import com.dcimgallery.raw.core.coil.GalleryThumbnail
import com.dcimgallery.raw.core.exif.ExifInfo
import com.dcimgallery.raw.core.exif.ExifReader
import com.dcimgallery.raw.core.exif.PhotoPlaceIndex
import com.dcimgallery.raw.core.frame.PhotoFrameExif
import com.dcimgallery.raw.core.tone.hasEffect
import com.dcimgallery.raw.core.raw.PhotoFormatProbe
import com.dcimgallery.raw.core.raw.PhotoFileType
import com.dcimgallery.raw.core.media.requiredMediaPermissions
import com.dcimgallery.raw.core.media.videoReadPermissions
import androidx.core.content.ContextCompat
import android.content.pm.PackageManager
import com.dcimgallery.raw.data.db.PhotoEntity
import com.dcimgallery.raw.data.db.isVideo
import com.dcimgallery.raw.data.scan.TrashedPhoto
import com.dcimgallery.raw.data.scan.AlbumFilter
import com.dcimgallery.raw.data.scan.formatTimelineDetailTitle
import com.dcimgallery.raw.ui.theme.LocalDarkAppearance
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

@Composable
fun AppRoot(viewModel: MainViewModel = viewModel()) {
    val context = LocalContext.current
    var pendingDelete by remember { mutableStateOf<List<PhotoEntity>?>(null) }
    var pendingPurge by remember { mutableStateOf<List<TrashedPhoto>?>(null) }
    var showSaveOptions by rememberSaveable { mutableStateOf(false) }
    var legacySaveCopy by rememberSaveable { mutableStateOf(false) }
    var deleteAwaitingPermission by remember { mutableStateOf<List<PhotoEntity>?>(null) }
    var rejectPendingDeletion by remember { mutableStateOf<(() -> Unit)?>(null) }
    var animatePendingDeletion by remember { mutableStateOf<(suspend (String?, Boolean) -> Unit)?>(null) }
    val deletionPreferences = remember(context) { context.getSharedPreferences("photo-deletion", Context.MODE_PRIVATE) }
    var showMediaManagement by remember { mutableStateOf(false) }
    var deleteAfterManagement by remember { mutableStateOf<List<PhotoEntity>?>(null) }
    fun canManageMedia() = Build.VERSION.SDK_INT >= 31 && runCatching { MediaStore.canManageMedia(context) }.getOrDefault(false)
    var mediaManagementGranted by remember { mutableStateOf(canManageMedia()) }
    val mediaManagementLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        mediaManagementGranted = canManageMedia()
        val requested = deleteAfterManagement
        deleteAfterManagement = null
        // Returning from settings is not proof of a grant. MediaStore still enforces consent.
        if (requested != null) viewModel.deletePhotos(requested)
    }
    fun openMediaManagement() {
        if (Build.VERSION.SDK_INT < 31) return
        deletionPreferences.edit().putBoolean("management-explained", true).apply()
        showMediaManagement = false
        try {
            mediaManagementLauncher.launch(Intent(Settings.ACTION_REQUEST_MANAGE_MEDIA, Uri.parse("package:${context.packageName}")))
        } catch (_: Exception) {
            Toast.makeText(context, "此设备不支持此授权入口，仍可逐次确认删除", Toast.LENGTH_SHORT).show()
            val requested = deleteAfterManagement
            deleteAfterManagement = null
            if (requested != null) viewModel.deletePhotos(requested)
        }
    }
    val deletePermissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        val requested = deleteAwaitingPermission; deleteAwaitingPermission = null
        val onRejected = rejectPendingDeletion; rejectPendingDeletion = null
        val onQuickRemoval = animatePendingDeletion; animatePendingDeletion = null
        if (granted && requested != null) viewModel.deletePhotos(requested, onRejected,
            onQuickRemoval?.let { animate -> { target, _ -> animate(target, true) } })
        else {
            onRejected?.invoke()
            Toast.makeText(context, "未获得照片删除权限，照片未删除", Toast.LENGTH_SHORT).show()
        }
    }
    val deleteAuthorizationLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) {
        viewModel.onDeleteAuthorizationResult(it.resultCode == Activity.RESULT_OK)
    }
    var restoreAwaitingPermission by remember { mutableStateOf<List<TrashedPhoto>?>(null) }
    val restorePermissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        val items = restoreAwaitingPermission.orEmpty()
        restoreAwaitingPermission = null
        viewModel.restorePhotos(if (granted) items else items.filter { it.photo.source != "local" })
        if (!granted) Toast.makeText(context, "未获得存储写入权限，本机媒体未恢复", Toast.LENGTH_SHORT).show()
    }
    fun restoreItems(items: List<TrashedPhoto>) {
        if (Build.VERSION.SDK_INT <= 28 && items.any { it.photo.source == "local" } &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.WRITE_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED) {
            restoreAwaitingPermission = items
            restorePermissionLauncher.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE)
        } else viewModel.restorePhotos(items)
    }
    val editWriteLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) {
        viewModel.onEditWriteResult(it.resultCode == Activity.RESULT_OK)
    }
    val editAuthorization by viewModel.editWriteAuthorization.collectAsState()
    LaunchedEffect(editAuthorization?.id) {
        editAuthorization?.takeIf { !it.launched }?.let { request ->
            viewModel.markEditWriteLaunched(request.id)
            try { editWriteLauncher.launch(IntentSenderRequest.Builder(request.sender).build()) }
            catch (_: Exception) { viewModel.onEditWriteResult(false) }
        }
    }
    val legacyEditWriteLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) viewModel.finishEditing(true, saveCopy = legacySaveCopy)
        else Toast.makeText(context, "未获得存储写入权限，编辑尚未保存", Toast.LENGTH_SHORT).show()
    }
    fun saveEditorPhoto(saveCopy: Boolean) {
        showSaveOptions = false
        if (Build.VERSION.SDK_INT <= 28 &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.WRITE_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED) {
            legacySaveCopy = saveCopy
            legacyEditWriteLauncher.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE)
        } else viewModel.finishEditing(true, saveCopy = saveCopy)
    }
    val authorization by viewModel.deleteAuthorization.collectAsState()
    LaunchedEffect(authorization?.id) {
        authorization?.takeIf { !it.launched }?.let { request ->
            viewModel.markDeleteAuthorizationLaunched(request.id)
            try { deleteAuthorizationLauncher.launch(IntentSenderRequest.Builder(request.sender).build()) }
            catch (_: Exception) { viewModel.onDeleteAuthorizationResult(false) }
        }
    }
    fun confirmDeletion(
        requested: List<PhotoEntity>,
        showManagementHint: Boolean = true,
        onRejected: (() -> Unit)? = null,
        onQuickRemoval: (suspend (String?, Boolean) -> Unit)? = null,
    ) {
        if (Build.VERSION.SDK_INT <= 28 && requested.any { it.source == "local" } &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.WRITE_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED) {
            deleteAwaitingPermission = requested
            rejectPendingDeletion = onRejected
            animatePendingDeletion = onQuickRemoval
            deletePermissionLauncher.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE)
        } else if (showManagementHint && Build.VERSION.SDK_INT >= 31 && requested.any { it.source == "local" } &&
            !canManageMedia() && !deletionPreferences.getBoolean("management-explained", false)) {
            deleteAfterManagement = requested
            showMediaManagement = true
        } else viewModel.deletePhotos(requested, onRejected, onQuickRemoval)
    }
    var pendingExport by remember { mutableStateOf<Pair<PhotoEntity, Boolean>?>(null) }
    var pendingCollageExport by remember { mutableStateOf<(() -> Unit)?>(null) }
    val exportPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted ->
        val request = pendingExport
        pendingExport = null
        val collageAction = pendingCollageExport
        pendingCollageExport = null
        if (granted && request != null) {
            if (request.second) viewModel.exportEmbeddedJpeg(request.first) else viewModel.export(request.first)
        } else if (granted && collageAction != null) {
            collageAction()
        } else if (!granted) {
            Toast.makeText(context, "未获得存储写入权限，无法导出到相册", Toast.LENGTH_SHORT).show()
        }
    }
    fun requestExport(photo: PhotoEntity, embedded: Boolean) {
        if (Build.VERSION.SDK_INT <= Build.VERSION_CODES.P &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.WRITE_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED) {
            pendingExport = photo to embedded
            exportPermissionLauncher.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE)
        } else if (embedded) viewModel.exportEmbeddedJpeg(photo) else viewModel.export(photo)
    }
    fun requestCollageExportPermission(onGranted: () -> Unit) {
        if (Build.VERSION.SDK_INT <= Build.VERSION_CODES.P &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.WRITE_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED) {
            pendingCollageExport = onGranted
            exportPermissionLauncher.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE)
        } else onGranted()
    }
    val lifecycleOwner = LocalLifecycleOwner.current
    fun canReadMediaLocation() = Build.VERSION.SDK_INT < Build.VERSION_CODES.Q ||
        ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_MEDIA_LOCATION) == PackageManager.PERMISSION_GRANTED
    var mediaLocationGranted by remember { mutableStateOf(canReadMediaLocation()) }
    val mediaLocationLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        mediaLocationGranted = canReadMediaLocation()
    }
    LaunchedEffect(mediaLocationGranted) { viewModel.checkMediaPermission() }
    DisposableEffect(lifecycleOwner, viewModel) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP) viewModel.persistEdits()
            if (event == Lifecycle.Event.ON_RESUME) {
                viewModel.onForeground()
                mediaManagementGranted = canManageMedia()
                mediaLocationGranted = canReadMediaLocation()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    val treeUri by viewModel.treeUri.collectAsState()
    val gallery by viewModel.galleryContent.collectAsState()
    val photos = gallery.photos
    val gallerySource by viewModel.gallerySource.collectAsState()
    val album = gallery.album
    val openAlbum = gallery.selection.takeIf { album != null }
    val favoriteUris by viewModel.favoriteUris.collectAsState()
    val editHistory by viewModel.editHistory.collectAsState()
    val scanning by viewModel.scanning.collectAsState()
    val directoryError by viewModel.directoryError.collectAsState()
    val selected by viewModel.selectedIndex.collectAsState()
    val deletionLanding by viewModel.previewDeletionLanding.collectAsState()
    val decodedMap by viewModel.decodedMap.collectAsState()
    val exporting by viewModel.exporting.collectAsState()
    val mediaAccess by viewModel.localMediaPermissions.collectAsState()
    val hasMediaPermission = mediaAccess.any
    val toneParams by viewModel.toneParams.collectAsState()
    val tonePreview by viewModel.tonePreview.collectAsState()
    val toneFull by viewModel.toneFull.collectAsState()
    val masks by viewModel.masks.collectAsState()
    val filters by viewModel.filters.collectAsState()
    val frames by viewModel.frames.collectAsState()
    val loadedEditUris by viewModel.loadedEditUris.collectAsState()
    val filterPreviewSource by viewModel.filterPreviewSource.collectAsState()
    val geometry by viewModel.geometry.collectAsState()
    val editingUri by viewModel.editingUri.collectAsState()
    val editBusy by viewModel.editBusy.collectAsState()
    val editCopyReason by viewModel.editCopyReason.collectAsState()
    val canPasteEdits by viewModel.canPasteEdits.collectAsState()
    val toast by viewModel.toast.collectAsState()
    val selecting by viewModel.selecting.collectAsState()
    val selectedUris by viewModel.selectedUris.collectAsState()
    val deleting by viewModel.deleting.collectAsState()

    // 网格滚动状态提升到此处保活：进出大图页不丢失浏览位置
    val rootGridState = rememberLazyGridState()
    val timelineListState = rememberLazyListState()
    val albumBrowser = rememberAlbumBrowser()
    LaunchedEffect(album) {
        if (albumBrowser.motion?.filter != album) albumBrowser.motion = null
    }
    val albumGridState by rememberUpdatedState(key(openAlbum) { rememberLazyGridState() })
    val recentGridState = rememberLazyGridState()
    var homeTab by rememberSaveable { mutableStateOf(GalleryHomeDestination.Photos) }
    var directTimelinePreview by rememberSaveable { mutableStateOf(false) }
    var showTimelineYearSheet by remember { mutableStateOf(false) }
    var showsRecentlyDeleted by rememberSaveable { mutableStateOf(false) }
    var recentPreviewUri by rememberSaveable { mutableStateOf<String?>(null) }
    val recentlyDeleted by viewModel.recentlyDeleted.collectAsState()
    val recentPhotos by remember { derivedStateOf { recentlyDeleted.items.map { it.photo } } }
    val previewPhotos by remember { derivedStateOf { if (showsRecentlyDeleted) recentPhotos else gallery.photos } }
    val previewIndex by remember {
        derivedStateOf { if (showsRecentlyDeleted) recentPhotos.indexOfFirst { it.uri == recentPreviewUri } else selected }
    }
    val viewing by remember { derivedStateOf { previewIndex >= 0 && previewPhotos.isNotEmpty() } }
    fun returnFromDetail() {
        if (deleting) return
        directTimelinePreview = false
        recentPreviewUri = null
        showsRecentlyDeleted = false
        viewModel.setRecentlyDeletedVisible(false)
        // A remembered toolbar callback may outlive the previous album selection.
        val current = viewModel.galleryContent.value
        val target = current.album
        if (target is AlbumFilter.TimelineDay) {
            homeTab = GalleryHomeDestination.Timeline
            viewModel.selectAlbum(null)
            return
        }
        homeTab = GalleryHomeDestination.Albums
        if (target != null && current.photos.isNotEmpty()) {
            val active = albumBrowser.motion
            if (active != null && active.filter == target) active.closing = true
            else albumBrowser.motion = AlbumTransition(target, returning = true)
        } else viewModel.selectAlbum(null)
    }
    DisposableEffect(viewModel) {
        viewModel.setRecentlyDeletedVisible(showsRecentlyDeleted)
        onDispose { viewModel.setRecentlyDeletedVisible(false) }
    }
    BackHandler((homeTab != GalleryHomeDestination.Photos || album != null || showsRecentlyDeleted) && !viewing && !selecting) {
        if (!deleting) {
            if (showsRecentlyDeleted || album != null) returnFromDetail()
            else homeTab = GalleryHomeDestination.Photos
        }
    }
    val viewerState = rememberSaveableStateHolder()
    LaunchedEffect(recentPreviewUri, previewIndex, recentlyDeleted.loading) {
        if (showsRecentlyDeleted && previewIndex < 0 && !recentlyDeleted.loading) recentPreviewUri = null
        if (recentPreviewUri == null) viewerState.removeState("recent-preview")
    }
    val density = LocalDensity.current
    val galleryHeaderBottom = WindowInsets.safeDrawing.getTop(density) + with(density) { GalleryHeaderHeight.roundToPx() }
    var openingPhoto by remember { mutableStateOf<PhotoOpenOrigin?>(null) }
    var editingOrigin by remember { mutableStateOf<PhotoEditOrigin?>(null) }
    var presentedEditor by remember { mutableStateOf<String?>(null) }
    var collagePhotos by remember { mutableStateOf<List<PhotoEntity>?>(null) }
    val collageExporter = remember(viewModel) { viewModel.createCollageExporter() }
    val galleryApp = remember(context) { context.applicationContext as GalleryApp }
    val editorReturn = remember { Animatable(0f) }
    LaunchedEffect(editingUri, editBusy) {
        if (editingUri == null && !editBusy) editingOrigin = null
    }
    LaunchedEffect(selected) {
        if (selected < 0) {
            openingPhoto = null
            viewerState.removeState("preview")
            if (directTimelinePreview) {
                directTimelinePreview = false
                viewModel.selectAlbum(null)
            }
        }
    }

    val treeLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocumentTree(),
    ) { uri ->
        uri?.let(viewModel::onTreeGranted)
    }

    val mediaPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions(),
    ) {
        viewModel.onMediaPermissionResult()
    }
    var videoPermissionRequested by rememberSaveable { mutableStateOf(false) }
    fun requestVideoAccess() {
        val permissions = videoReadPermissions()
        if (!mediaAccess.selected && videoPermissionRequested &&
            (context as? Activity)?.shouldShowRequestPermissionRationale(permissions.first()) == false) {
            context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${context.packageName}")))
        } else {
            videoPermissionRequested = true
            mediaPermissionLauncher.launch(permissions)
        }
    }

    LaunchedEffect(editingUri) {
        if (editingUri == null) showSaveOptions = false
    }

    // 一次性提示（导出结果等）
    LaunchedEffect(toast) {
        toast?.let {
            Toast.makeText(context, it, Toast.LENGTH_SHORT).show()
            viewModel.toastShown()
        }
    }

    val draft = viewModel.albumDraft
    val created = viewModel.createdAlbum
    var creationMessage by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(creationMessage, album, showsRecentlyDeleted, homeTab, draft) {
        if (creationMessage != null) {
            if (album == null && !showsRecentlyDeleted && homeTab == GalleryHomeDestination.Albums && draft == null) kotlinx.coroutines.delay(2400)
            creationMessage = null
        }
    }
    LaunchedEffect(created) {
        if (created != null) {
            albumBrowser.query = null
            albumBrowser.pager.requestScrollToPage(0)
            albumBrowser.common.requestScrollToItem(0)
            homeTab = GalleryHomeDestination.Albums
        }
    }
    val hasAnySource = treeUri != null || hasMediaPermission
    val localSource = gallerySource?.let { it == "local" } ?: hasMediaPermission
    val chooseLocal = {
        if (hasMediaPermission) viewModel.selectGallerySource("local")
        else mediaPermissionLauncher.launch(requiredMediaPermissions())
    }
    val chooseDirectory = { viewModel.selectGallerySource("external") }
    val pickDirectory = { treeLauncher.launch(null) }
    val manageMediaAccess = if (mediaAccess.allPhotos && mediaAccess.allVideos) null
        else ({ mediaPermissionLauncher.launch(requiredMediaPermissions()) })
    val manageDeletion = if (Build.VERSION.SDK_INT >= 31) ({ showMediaManagement = true }) else null
    val editorUri = editingUri ?: presentedEditor
    val editingPhoto = photos.firstOrNull { it.uri == editorUri }
    val editingDecoded = editorUri?.let { decodedMap[it] }
    val hasEditor = editingPhoto != null && editingDecoded != null
    val returningFromEditor = editingUri == null && hasEditor && selected >= 0 && hasAnySource
    SideEffect { if (editingUri != null && hasEditor) presentedEditor = editingUri }
    LaunchedEffect(editingUri, returningFromEditor) {
        if (returningFromEditor) {
            editorReturn.animateTo(1f, tween(285, easing = FastOutSlowInEasing))
            presentedEditor = null
        } else {
            editorReturn.snapTo(0f)
            if (editingUri == null) presentedEditor = null
        }
    }

    val deletionPrompt = !pendingDelete.isNullOrEmpty() || !pendingPurge.isNullOrEmpty() || showMediaManagement
    Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Box(Modifier.fillMaxSize().behindPhotoSheet(deletionPrompt)) {
            val showGallery = collagePhotos == null && (!hasEditor || editingOrigin != null || returningFromEditor)
            if (showGallery && !hasAnySource) PermissionScreen(
                onGrantLocal = { mediaPermissionLauncher.launch(requiredMediaPermissions()) },
                onPickDirectory = { treeLauncher.launch(null) },
            )
            else if (showGallery) BoxWithConstraints(Modifier.fillMaxSize()) {
                val content = gallery
                val album = content.album
                val motion = albumBrowser.motion?.takeIf { it.filter == album && !showsRecentlyDeleted }
                val gridState = when {
                    showsRecentlyDeleted -> recentGridState
                    album != null -> albumGridState
                    else -> rootGridState
                }
                val galleryPositioning = remember(gridState) { Mutex() }
                val thumbnailEdge = with(density) {
                    GalleryThumbnail.bucket(((maxWidth - 6.dp) / GalleryColumnCount).roundToPx())
                }
                val timelineThumbnailEdge = with(density) {
                    GalleryThumbnail.bucket(((maxWidth - 68.dp) / 2f).roundToPx())
                }
                // Keep the gallery glass backdrop alive while viewing/returning so tab bar & top toolbar
                // keep instant frosted glass on the first frame of returning to the grid.
                val backdrop = rememberGalleryGlassBackdrop(!hasEditor && collagePhotos == null)
                // Keep grid state and scroll anchors, but skip drawing the glass
                // controls and thumbnails when covered by the opaque ticket deck.
                var coveredByTickets by remember { mutableStateOf(false) }
                GalleryGlassBox(Modifier.fillMaxSize().drawWithContent {
                    if (!coveredByTickets) drawContent()
                }, backdrop) {
                    AnimatedContent(homeTab, Modifier.fillMaxSize(), transitionSpec = {
                        val direction = targetState.ordinal.compareTo(initialState.ordinal).let { if (it == 0) 1 else it }
                        (slideInHorizontally(tween(280)) { direction * it / 4 } + fadeIn(tween(240)))
                            .togetherWith(slideOutHorizontally(tween(260)) { -direction * it / 4 } + fadeOut(tween(180)))
                    }, label = "主页面切换") { pageTab ->
                        val showingTimelineDetail = pageTab == GalleryHomeDestination.Timeline &&
                            album is AlbumFilter.TimelineDay && !directTimelinePreview && !showsRecentlyDeleted
                        val showingAlbumList = pageTab == GalleryHomeDestination.Albums && !showsRecentlyDeleted && !viewing
                        val showingTimelineList = pageTab == GalleryHomeDestination.Timeline &&
                            !showingTimelineDetail && !showsRecentlyDeleted
                        val showingGrid = pageTab == GalleryHomeDestination.Photos ||
                            showingTimelineDetail ||
                            (pageTab == GalleryHomeDestination.Albums && (!showingAlbumList || album != null)) ||
                            showsRecentlyDeleted
                        if (showingAlbumList && (album == null || motion != null)) {
                            val albums by viewModel.albums.collectAsState()
                            val dark = LocalDarkAppearance.current
                            val openPrivacy = LocalOpenPrivacyPolicy.current
                            LaunchedEffect(created, albums) {
                                if (created != null && (albums.common.firstOrNull()?.filter as? AlbumFilter.Saved)?.id == created) {
                                    albumBrowser.pager.scrollToPage(0)
                                    albumBrowser.common.scrollToItem(0)
                                    creationMessage = "已创建相册，已添加 ${albums.common.first().count} 张照片"
                                    viewModel.albumShown()
                                }
                            }
                            AlbumsScreen(albums, albumBrowser,
                                { card ->
                                    if (!deleting && albumBrowser.motion == null) {
                                        homeTab = GalleryHomeDestination.Albums
                                        directTimelinePreview = false
                                        viewModel.selectAlbum(card.filter)
                                        if (card.covers.isNotEmpty() && viewModel.galleryContent.value.album == card.filter) {
                                            albumBrowser.motion = AlbumTransition(card.filter)
                                        }
                                    }
                                }, {
                                    recentGridState.requestScrollToItem(0)
                                    viewModel.setRecentlyDeletedVisible(true)
                                    showsRecentlyDeleted = true
                                },
                                locationPermissionMissing = localSource && !mediaLocationGranted,
                                onRequestLocation = { mediaLocationLauncher.launch(Manifest.permission.ACCESS_MEDIA_LOCATION) },
                            ) {
                                GallerySourceMenu(localSource, treeUri != null, chooseLocal, chooseDirectory,
                                    pickDirectory, viewModel::rescan, viewModel::forgetDirectory,
                                    manageMediaAccess, openPrivacy, mediaManagementGranted,
                                    manageDeletion, dark, galleryControlInk(dark), enabled = !deleting, showLabel = true)
                            }
                        }
                        if (showingTimelineList) {
                            val timelineState by viewModel.timeline.collectAsState()
                            val dark = LocalDarkAppearance.current
                            val openPrivacy = LocalOpenPrivacyPolicy.current
                            TimelineScreen(
                                state = timelineState,
                                listState = timelineListState,
                                interactive = !viewing && pageTab == homeTab && draft == null && !deleting && !showTimelineYearSheet,
                                thumbnailEdge = timelineThumbnailEdge,
                                scanning = scanning,
                                localSource = localSource,
                                directoryError = directoryError,
                                favoriteUris = favoriteUris,
                                locationPermissionMissing = localSource && !mediaLocationGranted,
                                onRequestLocation = { mediaLocationLauncher.launch(Manifest.permission.ACCESS_MEDIA_LOCATION) },
                                onOpenYearSheet = { showTimelineYearSheet = true },
                                onSelectCity = viewModel::setTimelineCity,
                                onResetFilters = viewModel::resetTimelineFilters,
                                onRetryDirectory = viewModel::rescan,
                                onChangeDir = pickDirectory,
                                onOpenDay = { day ->
                                    if (!deleting) {
                                        directTimelinePreview = false
                                        val filter = AlbumFilter.TimelineDay(
                                            date = day.date,
                                            cityFilter = timelineState.filter.city,
                                            title = formatTimelineDetailTitle(day.date),
                                            subtitle = day.locationSummary.ifBlank { null },
                                        )
                                        viewModel.selectAlbum(filter)
                                    }
                                },
                                onOpenPhoto = { day, photo ->
                                    if (!deleting) {
                                        val filter = AlbumFilter.TimelineDay(
                                            date = day.date,
                                            cityFilter = timelineState.filter.city,
                                            title = formatTimelineDetailTitle(day.date),
                                            subtitle = day.locationSummary.ifBlank { null },
                                        )
                                        directTimelinePreview = true
                                        viewModel.openTimelinePhoto(filter, day.photos, photo.uri)
                                    }
                                },
                            ) {
                                GallerySourceMenu(localSource, treeUri != null, chooseLocal, chooseDirectory,
                                    pickDirectory, viewModel::rescan, viewModel::forgetDirectory,
                                    manageMediaAccess, openPrivacy, mediaManagementGranted,
                                    manageDeletion, dark, galleryControlInk(dark), enabled = !deleting, showLabel = true)
                            }
                        }
                        if (showingGrid) key(content.selection.takeIf { album != null }, showsRecentlyDeleted) {
                            GridScreen(
                                photos = previewPhotos, interactive = !viewing && pageTab == homeTab && draft == null,
                                thumbnailEdge = thumbnailEdge,
                                gridState = gridState,
                                scanning = scanning,
                                onChangeDir = pickDirectory,
                                onOpen = { uri ->
                                    openingPhoto = gridState.photoTileBounds(uri)?.let { PhotoOpenOrigin(uri, it) }
                                    if (showsRecentlyDeleted) recentPreviewUri = uri else viewModel.openPhoto(uri)
                                },
                                localSource = localSource,
                                directoryGranted = treeUri != null, directoryError = directoryError,
                                onRetryDirectory = viewModel::rescan, onForgetDirectory = viewModel::forgetDirectory,
                                onLocal = chooseLocal,
                                onDirectory = chooseDirectory,
                                onMediaAccess = manageMediaAccess,
                                onVideoAccess = if (mediaAccess.allVideos) null else ::requestVideoAccess,
                                selecting = selecting && !showsRecentlyDeleted, selectedUris = selectedUris, deleting = deleting,
                                deletionPrompt = deletionPrompt,
                                favoriteUris = favoriteUris,
                                originalMedia = mediaLocationGranted,
                                onBeginSelection = viewModel::enterSelection, onToggleSelection = viewModel::toggleSelection,
                                onDragSelection = viewModel::setSelectedPhotos,
                                onSelectAll = viewModel::selectAllPhotos, onCancelSelection = viewModel::cancelSelection,
                                onDeleteSelected = { pendingDelete = content.photos.filter { it.uri in selectedUris } },
                                onCollageSelected = {
                                    val byUri = content.photos.associateBy { it.uri }
                                    val ordered = selectedUris.mapNotNull { byUri[it] }
                                    val validPhotos = ordered.filterNot { it.isVideo }
                                    val skippedVideos = ordered.size - validPhotos.size
                                    when {
                                        validPhotos.size < 2 -> Toast.makeText(context, "请至少选择 2 张照片进行拼图", Toast.LENGTH_SHORT).show()
                                        validPhotos.size > 9 -> Toast.makeText(context, "最多支持 9 张照片拼图", Toast.LENGTH_SHORT).show()
                                        else -> {
                                            if (skippedVideos > 0) {
                                                Toast.makeText(context, "已自动跳过 $skippedVideos 个视频", Toast.LENGTH_SHORT).show()
                                            }
                                            viewModel.cancelSelection()
                                            collagePhotos = validPhotos
                                        }
                                    }
                                },
                                mediaManagementGranted = mediaManagementGranted,
                                onManageMedia = manageDeletion,
                                albumMotion = motion,
                                albumTitle = if (showsRecentlyDeleted) "最近删除" else album?.title,
                                albumSubtitle = if (showsRecentlyDeleted) null else (album as? AlbumFilter.TimelineDay)?.subtitle,
                                loadingAlbum = content.loadingAlbum && !showsRecentlyDeleted,
                                onBackToAlbums = if (album != null || showsRecentlyDeleted) ({ returnFromDetail() }) else null,
                                homeTabs = album == null && !showsRecentlyDeleted,
                                recentlyDeleted = recentlyDeleted.takeIf { showsRecentlyDeleted },
                                onRetryRecentlyDeleted = viewModel::refreshRecentlyDeleted,
                                onPurgeAll = { pendingPurge = recentlyDeleted.items },
                                onRestoreAll = { restoreItems(recentlyDeleted.items) },
                            )
                        }
                    }
                    // Keep bottom home tabs resident behind the photo viewer so returning to the grid never flashes.
                    val hideTabsForDetail = (album != null && !directTimelinePreview && motion == null) || showsRecentlyDeleted
                    if (!selecting && !hideTabsForDetail && !hasEditor && !(homeTab == GalleryHomeDestination.Albums && albumBrowser.query != null)) {
                        GalleryHomeTabs(
                            selected = homeTab,
                            onSelect = { homeTab = it },
                            enabled = !viewing && draft == null && !deleting,
                            onCreate = viewModel::beginAlbum,
                            modifier = Modifier.align(Alignment.BottomCenter).graphicsLayer { alpha = motion?.listAlpha() ?: 1f },
                        )
                    }
                    if (motion != null) {
                        AlbumTransitionLayer(motion, gridState, content.loadingAlbum) { closing ->
                            if (closing && viewModel.galleryContent.value.album == motion.filter) {
                                viewModel.selectAlbum(null)
                            }
                            if (albumBrowser.motion === motion) albumBrowser.motion = null
                        }
                    }
                }
                if (homeTab == GalleryHomeDestination.Albums && album == null && !showsRecentlyDeleted && draft == null && albumBrowser.query == null) {
                    creationMessage?.let { AlbumCreatedMessage(it, Modifier.align(Alignment.BottomCenter)) }
                }
                if (draft != null) {
                    val albums by viewModel.albums.collectAsState()
                    CreateAlbumScreen(draft, photos, favoriteUris, albums, viewModel::cancelAlbum, viewModel::saveAlbum)
                }
                if (showTimelineYearSheet && homeTab == GalleryHomeDestination.Timeline && !viewing && draft == null) {
                    val timelineState by viewModel.timeline.collectAsState()
                    TimelineYearSheet(
                        state = timelineState,
                        onDismiss = { showTimelineYearSheet = false },
                        onPickYear = { year ->
                            viewModel.setTimelineYear(year)
                            timelineListState.requestScrollToItem(0)
                        },
                    )
                }
                if (viewing) viewerState.SaveableStateProvider(if (showsRecentlyDeleted) "recent-preview" else "preview") {
                    PhotoPagerScreen(
                        photos = previewPhotos,
                        thumbnailEdge = thumbnailEdge,
                        initialIndex = previewIndex,
                        deletionLanding = deletionLanding.takeUnless { showsRecentlyDeleted },
                        decodedMap = decodedMap,
                        exporting = exporting,
                        deleting = deleting,
                        deletionPrompt = deletionPrompt,
                        editBusy = editBusy,
                        editorReturning = returningFromEditor,
                        editorReturnProgress = { editorReturn.value },
                        favoriteUris = favoriteUris,
                        onToggleFavorite = { viewModel.updateFavorite(it) },
                        onBeginEditing = { uri, origin ->
                            viewModel.beginEditing(uri)?.also { editingOrigin = origin }
                        },
                        toneParams = if (showsRecentlyDeleted) emptyMap() else toneParams,
                        tonePreview = tonePreview.takeUnless { showsRecentlyDeleted },
                        toneFull = toneFull.takeUnless { showsRecentlyDeleted },
                        masks = if (showsRecentlyDeleted) emptyMap() else masks,
                        filters = if (showsRecentlyDeleted) emptyMap() else filters,
                        frames = if (showsRecentlyDeleted) emptyMap() else frames,
                        loadedEditUris = if (showsRecentlyDeleted) emptySet() else loadedEditUris,
                        geometry = if (showsRecentlyDeleted) emptyMap() else geometry,
                        canPasteEdits = canPasteEdits,
                        onCopyEdits = viewModel::copyEdits,
                        onPasteEdits = viewModel::pasteEdits,
                        onResetEdits = viewModel::resetEdits,
                        loadExif = { photo ->
                            withContext(Dispatchers.IO) {
                                if (photo.isVideo) {
                                    val date = photo.takenAt.takeIf { it > 0 }?.let {
                                        VideoCaptureDate.format(Instant.ofEpochMilli(it).atZone(ZoneId.systemDefault()))
                                    }
                                    return@withContext PhotoCaptureInfo(ExifInfo(dateTimeText = date), null)
                                }
                                val uri = Uri.parse(photo.uri)
                                val local = photo.source == "local"
                                val type = PhotoFormatProbe.read(context, photo.uri, photo.sizeBytes, photo.lastModified)
                                val exif = ExifReader.read(context, uri, type == PhotoFileType.CR3,
                                    originalMedia = local && canReadMediaLocation()) ?: ExifInfo()
                                val date = exif.dateTimeText ?: if (local) ExifReader.readMediaCaptureDate(context, uri) else null
                                PhotoCaptureInfo(exif.copy(dateTimeText = date),
                                    exif.coordinates?.let { PhotoPlaceIndex.label(context, it) })
                            }
                        },
                        canReadMediaLocation = mediaLocationGranted,
                        onRequestMediaLocation = {
                            if (canReadMediaLocation()) {
                                mediaLocationGranted = true
                            } else {
                                mediaLocationLauncher.launch(Manifest.permission.ACCESS_MEDIA_LOCATION)
                            }
                        },
                        onEnsureDecoded = viewModel::ensureDecoded,
                        loadTicketOriginal = viewModel::ticketOriginal,
                        onExport = { requestExport(it, false) },
                        onExportEmbedded = { requestExport(it, true) },
                        onShare = { photo ->
                            viewModel.prepareSharedPhoto(photo)?.let { uri ->
                                val send = Intent(Intent.ACTION_SEND).apply {
                                    type = photo.videoMimeType ?: "image/jpeg"
                                    putExtra(Intent.EXTRA_STREAM, uri)
                                    clipData = ClipData.newRawUri(photo.displayName, uri)
                                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                }
                                runCatching { context.startActivity(Intent.createChooser(send, if (photo.isVideo) "分享视频" else "分享照片")) }
                                    .onFailure { Toast.makeText(context, "无法打开系统分享", Toast.LENGTH_SHORT).show() }
                            }
                        },
                        onDelete = { photo ->
                            if (showsRecentlyDeleted) pendingPurge = recentlyDeleted.items.filter { it.photo.uri == photo.uri }
                            else pendingDelete = listOf(photo)
                        },
                        onQuickSortCover = { coveredByTickets = it },
                        onApplyQuickSort = { favorites, deletions ->
                            if (favorites.isNotEmpty()) viewModel.addFavorites(favorites)
                            // Quick-sort decisions are reversible until exit. Submit the final batch
                            // once, keeping required Android permissions and trash authorization.
                            if (deletions.isNotEmpty()) confirmDeletion(deletions, showManagementHint = false)
                        },
                        onEnsureToneEngine = viewModel::ensureToneEngine,
                        onTonePanelDone = { if (editingUri == null) viewModel.renderToneFullDisplay(it) },
                        onPageChanged = { uri ->
                            if (showsRecentlyDeleted) recentPreviewUri = uri else viewModel.onPagerPageChanged(uri)
                        },
                        onPageSettled = { uri -> if (!showsRecentlyDeleted) viewModel.onPagerPageSettled(uri) },
                        openingPhoto = openingPhoto,
                        onOpened = { openingPhoto = null },
                        galleryBounds = { uri ->
                            if (directTimelinePreview) null
                            else galleryPositioning.withLock {
                                val index = previewPhotos.indexOfFirst { it.uri == uri }
                                if (index >= 0) gridState.returnPhotoBounds(uri, index, galleryHeaderBottom) else null
                            }
                        },
                        onClose = {
                            if (showsRecentlyDeleted) recentPreviewUri = null else viewModel.closePager()
                        },
                        onRestore = if (showsRecentlyDeleted) ({ photo ->
                            restoreItems(recentlyDeleted.items.filter { it.photo.uri == photo.uri })
                        }) else null,
                    )
                }
            }
            collagePhotos?.let { selectedForCollage ->
                CollageEditorScreen(
                    initialPhotos = selectedForCollage,
                    availablePhotos = gallery.photos,
                    editsProvider = { photo -> viewModel.loadPhotoEditsForCollage(photo.uri) },
                    frameRepository = galleryApp.collageFrames,
                    exporter = collageExporter,
                    onRequestExportPermission = ::requestCollageExportPermission,
                    onSavedToGallery = { viewModel.rescan() },
                    onClose = { collagePhotos = null },
                )
            }
            val editingFrameExif by produceState<PhotoFrameExif?>(null, editingPhoto?.uri) {
                val target = editingPhoto
                value = if (target != null && !target.isVideo) {
                    withContext(Dispatchers.IO) {
                        PhotoFrameExif.readForPhoto(
                            context = context,
                            uriString = target.uri,
                            takenAt = target.takenAt,
                            sizeBytes = target.sizeBytes,
                            lastModified = target.lastModified,
                        )
                    }
                } else null
            }
            if (editingPhoto != null && editingDecoded != null) {
                val editorHasColorEdits = (toneParams[editingPhoto.uri]?.isNeutral == false) ||
                    masks[editingPhoto.uri].orEmpty().any { it.enabled && !it.tone.isNeutral } ||
                    filters[editingPhoto.uri].hasEffect
                val editorFrameBitmap = if (editorHasColorEdits) {
                    toneFull?.takeIf { it.first == editorUri }?.second
                        ?: tonePreview?.takeIf { it.first == editorUri }?.second ?: editingDecoded
                } else {
                    editingDecoded
                }
                PhotoEditorScreen(
                photo = editingPhoto, decoded = editingDecoded,
                frame = editorFrameBitmap,
                tone = toneParams[editingPhoto.uri] ?: com.dcimgallery.raw.core.tone.ToneParams(),
                layers = masks[editingPhoto.uri].orEmpty(),
                geometry = geometry[editingPhoto.uri] ?: com.dcimgallery.raw.core.geometry.PhotoGeometry(),
                filter = filters[editingPhoto.uri],
                photoFrame = frames[editingPhoto.uri],
                photoExif = editingFrameExif,
                filterSource = filterPreviewSource?.takeIf { it.first == editorUri }?.second,
                busy = editBusy,
                onTone = { viewModel.setTone(editingPhoto.uri, it) },
                onMasks = { viewModel.setMasks(editingPhoto.uri, it) },
                onGeometry = { viewModel.setGeometry(editingPhoto.uri, it) },
                onSelectFilter = { viewModel.selectFilter(editingPhoto.uri, it) },
                onFilterStrength = { id, strength -> viewModel.setFilterStrength(editingPhoto.uri, id, strength) },
                onPhotoFrame = { viewModel.setPhotoFrame(editingPhoto.uri, it) },
                onFinish = { save ->
                    if (save && viewModel.needsEditorSaveChoice()) showSaveOptions = true
                    else viewModel.finishEditing(save)
                },
                onEnsureEngine = { viewModel.ensureToneEngine(editingPhoto) },
                origin = editingOrigin?.takeIf { it.uri == editingPhoto.uri },
                onOpened = { editingOrigin = null },
                returning = returningFromEditor,
                returnProgress = { editorReturn.value },
                canUndo = editHistory.first, canRedo = editHistory.second,
                onHistory = viewModel::stepEditHistory, onGesture = viewModel::editingGesture,
                canPaste = canPasteEdits, onCopy = { viewModel.copyEdits(editingPhoto.uri) },
                onPaste = { viewModel.pasteEdits(editingPhoto.uri) },
                onReset = viewModel::resetEditorEdits,
                modifier = Modifier.behindPhotoSheet(editCopyReason != null || showSaveOptions),
            )
            }
        }
        if (showSaveOptions && editingUri != null) {
            com.dcimgallery.raw.ui.theme.EditorDarkroomTheme {
                PhotoActionSheet("保存编辑", onDismiss = { showSaveOptions = false }) { colors, close ->
                    Text("覆盖会写回原文件。格式不支持覆盖时，将另存为 JPEG。", color = colors.muted)
                    Row(Modifier.padding(top = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        PhotoSheetButton("覆盖原图", colors.ink, colors.neutral) { close { saveEditorPhoto(false) } }
                        PhotoSheetButton("另存 JPEG", StudioColors.OnAccent, StudioColors.Accent) { close { saveEditorPhoto(true) } }
                    }
                }
            }
        }
        editCopyReason?.let { reason ->
            com.dcimgallery.raw.ui.theme.EditorDarkroomTheme {
                PhotoActionSheet("无法覆盖原图", onDismiss = viewModel::dismissEditCopyChoice) { colors, close ->
                    Text(reason, color = colors.muted)
                    Row(Modifier.padding(top = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        PhotoSheetButton("继续编辑", colors.ink, colors.neutral) { close(viewModel::dismissEditCopyChoice) }
                        PhotoSheetButton("另存 JPEG", StudioColors.OnAccent, StudioColors.Accent) {
                            close(viewModel::confirmEditCopy)
                        }
                    }
                }
            }
        }
        pendingDelete?.takeIf { it.isNotEmpty() }?.let { requested ->
            DeleteConfirmationDialog(requested,
                onConfirm = { pendingDelete = null; confirmDeletion(requested) }, onDismiss = { pendingDelete = null })
        }
        pendingPurge?.takeIf { it.isNotEmpty() }?.let { requested ->
            DeleteConfirmationDialog(requested.map { it.photo },
                onConfirm = { pendingPurge = null; viewModel.purgePhotos(requested) },
                onDismiss = { pendingPurge = null }, permanent = true)
        }
        if (showMediaManagement) MediaManagementDialog(
            onAuthorize = { openMediaManagement() },
            onSkip = {
                deletionPreferences.edit().putBoolean("management-explained", true).apply()
                showMediaManagement = false
                val requested = deleteAfterManagement
                deleteAfterManagement = null
                if (requested != null) viewModel.deletePhotos(requested)
            },
            onDismiss = { showMediaManagement = false; deleteAfterManagement = null },
        )
    }
}

private val VideoCaptureDate = DateTimeFormatter.ofPattern("uuuu年M月d日 HH:mm", Locale.CHINA)
