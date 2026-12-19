package com.dcimgallery.raw.ui

import android.graphics.drawable.BitmapDrawable
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.structuralEqualityPolicy
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.painter.BitmapPainter
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.platform.ViewConfiguration
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.invisibleToUser
import androidx.compose.ui.semantics.onLongClick as semanticsLongClick
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import coil.compose.AsyncImagePainter
import coil.imageLoader
import com.dcimgallery.raw.RecentlyDeletedState
import com.dcimgallery.raw.core.coil.GalleryThumbnailBounds
import com.dcimgallery.raw.core.coil.galleryPhotoRevision
import com.dcimgallery.raw.core.coil.galleryThumbnail
import com.dcimgallery.raw.core.coil.hasRawName
import com.dcimgallery.raw.core.coil.preferQuick
import com.dcimgallery.raw.core.coil.quickThumbnail
import com.dcimgallery.raw.core.raw.PhotoFileType
import com.dcimgallery.raw.core.raw.PhotoFormatProbe
import com.dcimgallery.raw.core.media.videoTime
import com.dcimgallery.raw.data.db.PhotoEntity
import com.dcimgallery.raw.data.db.isVideo
import com.dcimgallery.raw.ui.theme.LocalDarkAppearance

private val GallerySummaryHeight = 64.dp

/** Four-column gallery with stable URI selection and shared delete confirmation. */
@OptIn(ExperimentalComposeUiApi::class, ExperimentalFoundationApi::class)
@Composable
internal fun GridScreen(
    photos: List<PhotoEntity>, gridState: LazyGridState, interactive: Boolean, thumbnailEdge: Int,
    scanning: Boolean,
    onChangeDir: () -> Unit, onOpen: (String) -> Unit,
    localSource: Boolean, directoryGranted: Boolean, directoryError: String?,
    onRetryDirectory: () -> Unit, onForgetDirectory: () -> Unit,
    onLocal: () -> Unit, onDirectory: () -> Unit,
    onMediaAccess: (() -> Unit)?,
    onVideoAccess: (() -> Unit)?,
    selecting: Boolean, selectedUris: Set<String>, deleting: Boolean, originalMedia: Boolean,
    deletionPrompt: Boolean,
    favoriteUris: Set<String>,
    onBeginSelection: (String?) -> Unit, onToggleSelection: (String) -> Unit,
    onDragSelection: (Set<String>) -> Unit,
    onSelectAll: () -> Unit, onCancelSelection: () -> Unit, onDeleteSelected: () -> Unit,
    onCollageSelected: () -> Unit = {},
    mediaManagementGranted: Boolean, onManageMedia: (() -> Unit)?,
    albumTitle: String? = null, albumSubtitle: String? = null, onBackToAlbums: (() -> Unit)? = null,
    loadingAlbum: Boolean = false,
    homeTabs: Boolean = true,
    albumMotion: AlbumTransition? = null,
    recentlyDeleted: RecentlyDeletedState? = null,
    onRetryRecentlyDeleted: () -> Unit = {},
    onPurgeAll: () -> Unit = {},
    onRestoreAll: () -> Unit = {},
) {
    val context = LocalContext.current
    val openPrivacy = LocalOpenPrivacyPolicy.current
    val usb by produceState(emptySet<String>(), photos, localSource, recentlyDeleted != null) {
        value = if (localSource || recentlyDeleted != null) emptySet() else StorageOrigin.usbPhotos(context, photos)
    }
    val dragSelection = remember(photos) { GalleryDragSelectionState(photos) }
    SideEffect { dragSelection.acknowledge(selectedUris) }
    val cancelSelection = {
        dragSelection.cancel()
        onCancelSelection()
    }
    BackHandler(interactive && selecting) { if (!deleting) cancelSelection() }
    val covered = if (interactive) Modifier else Modifier.clearAndSetSemantics { invisibleToUser() }
    val dark = LocalDarkAppearance.current
    val detail = albumTitle != null
    val surface = when {
        detail -> AlbumPaper
        dark -> Color(0xFF1B1C20)
        else -> Color(0xFFF8F8FA)
    }
    val tileBackground = if (dark) Color(0xFF37383E) else Color(0xFFEDEDF0)
    val capsule = galleryControlFill(dark)
    val icons = galleryControlInk(dark)
    val safeTop = WindowInsets.safeDrawing.asPaddingValues().calculateTopPadding()
    val safeBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val showTrashActions = recentlyDeleted != null && photos.isNotEmpty()
    val showSelectionActions = selecting && recentlyDeleted == null
    val tabSpace = when {
        showSelectionActions -> 72.dp
        homeTabs -> GalleryHomeTabSpace
        showTrashActions -> 68.dp
        else -> 0.dp
    }
    val density = LocalDensity.current
    val titleFont = when {
        selecting -> 18.sp
        detail -> 22.sp
        else -> 34.sp
    }
    val titleLine = titleFont * 1.2f
    var titleHeight by remember(selecting, density) { mutableIntStateOf(with(density) { titleLine.roundToPx() }) }
    val headerHeight = if (detail) 72.dp else GalleryHeaderHeight
    val showSummary = !detail || (!localSource && directoryError != null && recentlyDeleted == null)
    val topPadding = safeTop + headerHeight + if (showSummary) GallerySummaryHeight else 0.dp
    val headerBottom = with(density) { topPadding.roundToPx() }
    val titleTop = with(density) { safeTop.roundToPx() + (headerHeight.roundToPx() - titleHeight) / 2 }
    val maskHeight = (topPadding + 12.dp) / 2
    val chrome = rememberGalleryChrome(gridState, titleTop, photos.isNotEmpty(), dark, interactive)
    val overlap by remember(gridState, headerBottom, density) {
        derivedStateOf {
            ((headerBottom - (gridState.galleryFirstRowTop() ?: headerBottom)) /
                with(density) { 84.dp.toPx() }).coerceIn(0f, 1f)
        }
    }
    val capture = if (!detail) {
        rememberGalleryCaptureSummary(photos, gridState, headerBottom, originalMedia, localSource).value
    } else null
    val defaultViewConfig = LocalViewConfiguration.current
    val directoryProblem = directoryError.takeIf { !localSource && recentlyDeleted == null && !selecting }
    val galleryViewConfig = remember(defaultViewConfig) {
        object : ViewConfiguration by defaultViewConfig {
            override val longPressTimeoutMillis = 450L
        }
    }
    var previousSource by remember { mutableStateOf(localSource) }
    var fastScrolling by remember { mutableStateOf(false) }
    LaunchedEffect(localSource) {
        if (previousSource != localSource) {
            previousSource = localSource
            gridState.requestScrollToItem(0)
        }
    }
    Box(Modifier.fillMaxSize().then(if (albumMotion == null) Modifier else Modifier.graphicsLayer {
        alpha = albumMotion.gridAlpha()
    }).background(surface).then(covered)) {
        if (photos.isEmpty()) {
            Column(Modifier.align(Alignment.Center).padding(horizontal = 16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                StudioIcon(StudioSymbol.Images, Modifier.size(44.dp), tint = StudioColors.Muted)
                if (recentlyDeleted?.failed == true) StudioPillButton("重新加载", onRetryRecentlyDeleted, Modifier.padding(top = 12.dp))
                else Text(when {
                    directoryProblem != null -> directoryProblem
                    loadingAlbum || recentlyDeleted?.loading == true -> "正在加载…"
                    recentlyDeleted != null -> "没有最近删除的照片或视频"
                    scanning -> "正在查找照片和视频…"
                    albumTitle != null -> "相册为空"
                    else -> "当前来源没有照片或视频"
                }, Modifier.padding(top = 16.dp), color = StudioColors.Muted)
                if (directoryProblem != null) Row(
                    Modifier.padding(top = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    StudioPillButton("重试", onRetryDirectory, enabled = !scanning)
                    StudioPillButton("重新授权", onChangeDir)
                }
            }
        } else {
            if (interactive) PrefetchGalleryThumbnails(photos, thumbnailEdge, ahead = 28, behind = 8) {
                val visible = gridState.layoutInfo.visibleItemsInfo
                val first = visible.minOfOrNull { it.index } ?: return@PrefetchGalleryThumbnails IntRange.EMPTY
                first..visible.maxOf { it.index }
            }
            val selectionGestures = if (interactive && recentlyDeleted == null) {
                Modifier.galleryDragSelection(gridState, dragSelection, selecting, deleting, selectedUris,
                    onBeginSelection, onDragSelection)
            } else Modifier
            CompositionLocalProvider(LocalViewConfiguration provides galleryViewConfig) {
                val selectedPhotoOrder = remember(selectedUris, photos) {
                    val photoMap = photos.associateBy { it.uri }
                    buildMap {
                        var order = 1
                        for (uri in selectedUris) {
                            val item = photoMap[uri] ?: continue
                            if (!item.isVideo) {
                                put(uri, order)
                                order++
                            }
                        }
                    }
                }
                LazyVerticalGrid(
                    columns = GridCells.Fixed(GalleryColumnCount),
                    state = gridState,
                    userScrollEnabled = interactive && !deleting && !fastScrolling,
                    modifier = Modifier.fillMaxSize().galleryGlassSource(LocalGalleryGlassBackdrop.current)
                        .background(surface).then(selectionGestures),
                    contentPadding = PaddingValues(top = topPadding, bottom = safeBottom + tabSpace),
                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    items(count = photos.size, key = { photos[it].uri }) { index ->
                        val photo = photos[index]
                        val chosen by remember(dragSelection, index, photo.uri, selectedUris) {
                            derivedStateOf(structuralEqualityPolicy()) {
                                dragSelection.isSelected(index, photo.uri, selectedUris)
                            }
                        }
                        val orderNumber = if (chosen && !dragSelection.dragging && selectedPhotoOrder.size <= 9) {
                            selectedPhotoOrder[photo.uri]
                        } else null
                        GridCell(
                            photo, thumbnailEdge, !interactive || fastScrolling || gridState.isScrollInProgress,
                            photo.uri in usb, photo.uri in favoriteUris, selecting, chosen, orderNumber,
                            interactive && !deleting, tileBackground, headerBottom,
                            modifier = Modifier.albumTileMotion(albumMotion, photo.uri, index),
                            coverIndex = index.takeIf { detail && recentlyDeleted == null && it < GalleryColumnCount },
                            onClick = { if (selecting) onToggleSelection(photo.uri) else onOpen(photo.uri) },
                            onLongClick = if (selecting || recentlyDeleted != null) null else ({ onBeginSelection(photo.uri) }),
                        )
                    }
                }
            }
        }
        if (interactive) GallerySystemBars(dark, chrome.bright, brightNavigation = dark || (!homeTabs && !deletionPrompt))
        // Keep the grid chrome in the scene while the viewer fades back to it.
        Box(Modifier.matchParentSize()) {
            Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth()
                .height(safeBottom / 2).galleryScrim(safeBottom / 2, top = false))
            Column(
                Modifier.align(Alignment.TopCenter).fillMaxWidth().galleryScrim(maskHeight, top = true) {
                    chrome.maskAlpha(gridState.galleryFirstRowTop() ?: headerBottom, titleTop, with(density) { maskHeight.toPx() })
                }.windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal))
            ) {
                val shadow = chrome.shadow(overlap, surface, density.density)
                val selectedCount = dragSelection.count(selectedUris)
                val actionsEnabled = interactive && !deleting && !dragSelection.dragging
                Row(
                    Modifier.fillMaxWidth().height(headerHeight).padding(horizontal = if (detail) 19.dp else 16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    if (!selecting && onBackToAlbums != null) {
                        GalleryCircleButton(StudioSymbol.ArrowLeft, "返回", onBackToAlbums, capsule, icons,
                            enabled = interactive && !deleting)
                    }
                    if (!selecting && detail && !albumSubtitle.isNullOrBlank()) {
                        Column(Modifier.weight(1f).onSizeChanged { titleHeight = it.height }.graphicsLayer { alpha = chrome.alpha }) {
                            Text(
                                albumTitle.orEmpty(),
                                color = chrome.ink, fontSize = 20.sp, fontWeight = FontWeight.Bold,
                                maxLines = 1, overflow = TextOverflow.Ellipsis,
                                style = TextStyle(lineHeight = 25.sp, shadow = shadow, platformStyle = PlatformTextStyle(includeFontPadding = false)),
                            )
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                StudioIcon(StudioSymbol.AlbumLocation, Modifier.size(12.dp), tint = Color(0xFFE5A900))
                                Text(
                                    albumSubtitle,
                                    color = if (chrome.bright) chrome.ink else AlbumMuted,
                                    fontSize = 12.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                                    style = TextStyle(lineHeight = 16.sp, shadow = shadow, platformStyle = PlatformTextStyle(includeFontPadding = false)),
                                )
                            }
                        }
                    } else {
                        Text(
                            if (selecting) "已选择 $selectedCount 张" else albumTitle ?: "照片",
                            Modifier.weight(1f).onSizeChanged { titleHeight = it.height }.graphicsLayer { alpha = chrome.alpha },
                            color = chrome.ink, fontSize = titleFont, fontWeight = FontWeight.Bold,
                            letterSpacing = if (selecting) 0.sp else (-.5).sp,
                            maxLines = 1, overflow = TextOverflow.Ellipsis,
                            style = TextStyle(lineHeight = titleLine, shadow = shadow, platformStyle = PlatformTextStyle(includeFontPadding = false)),
                        )
                    }
                    if (detail && !selecting && recentlyDeleted == null && !loadingAlbum) {
                        Text("${photos.size} 项", Modifier.graphicsLayer { alpha = chrome.alpha },
                            color = if (chrome.bright) chrome.ink else AlbumMuted, fontSize = 14.sp,
                            style = TextStyle(shadow = shadow))
                    }
                    if (selecting) {
                        Box(
                            Modifier.height(44.dp).clickable(enabled = actionsEnabled, onClick = onSelectAll)
                                .padding(horizontal = 6.dp).graphicsLayer { alpha = chrome.alpha },
                            contentAlignment = Alignment.Center,
                        ) {
                            Text("全选", color = chrome.ink, fontSize = 14.sp, style = TextStyle(shadow = shadow))
                        }
                    }
                    if (recentlyDeleted == null) FloatingToolbar(Modifier.width(if (selecting || albumTitle != null) 44.dp else GalleryTopCapsuleWidth),
                        fill = capsule, horizontalInset = 1.dp,
                        verticalInset = GalleryTopControlInset) {
                        if (selecting) {
                            FloatingToolbarAction(StudioSymbol.X, "取消多选", cancelSelection,
                                enabled = interactive && !deleting, tint = icons, iconSize = GalleryTopGlyphSize)
                        } else {
                            if (albumTitle == null) GallerySourceMenu(localSource, directoryGranted, onLocal, onDirectory,
                                onChangeDir, onRetryDirectory, onForgetDirectory,
                                onMediaAccess, openPrivacy, mediaManagementGranted, onManageMedia, dark, icons, interactive)
                            FloatingToolbarAction(StudioSymbol.SquareCheck, "选择照片", { onBeginSelection(null) },
                                enabled = interactive && photos.isNotEmpty(), tint = icons, iconSize = GalleryTopGlyphSize)
                        }
                    }
                }
                if (directoryProblem != null && photos.isNotEmpty()) Row(
                    Modifier.fillMaxWidth().height(GallerySummaryHeight).padding(horizontal = 16.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(directoryProblem, Modifier.weight(1f), color = chrome.ink, fontSize = 13.sp)
                    StudioPillButton("重试", onRetryDirectory, enabled = interactive && !scanning)
                    StudioPillButton("重新授权", onChangeDir, enabled = interactive)
                } else if (capture != null) Row(
                    Modifier.fillMaxWidth().height(GallerySummaryHeight)
                        .padding(start = 16.dp, end = 16.dp, top = 3.dp, bottom = 13.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Text(capture.date, Modifier.graphicsLayer { alpha = chrome.alpha },
                            color = chrome.ink, fontSize = 16.sp, fontWeight = FontWeight(650),
                            maxLines = 1, overflow = TextOverflow.Ellipsis,
                            style = TextStyle(lineHeight = 20.sp, shadow = shadow, platformStyle = PlatformTextStyle(includeFontPadding = false)))
                        Text(capture.place, Modifier.graphicsLayer { alpha = .88f * chrome.alpha },
                            color = chrome.ink, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                            style = TextStyle(lineHeight = 16.9.sp, shadow = shadow, platformStyle = PlatformTextStyle(includeFontPadding = false)))
                    }
                    if (localSource && !selecting && onVideoAccess != null) {
                        StudioPillButton("视频权限", onVideoAccess, enabled = interactive)
                    }
                }
            }
        }
        // Keep the fast scroller mounted in the scene while the viewer fades back so it never flashes in.
        if (!selecting && !deleting && recentlyDeleted == null) {
            GalleryFastScroller(photos, gridState, dark,
                top = topPadding + 3.dp, bottom = maxOf(37.dp, safeBottom + tabSpace + 14.dp),
                enabled = interactive,
                onDraggingChanged = { fastScrolling = it })
        }
        if (interactive && showSelectionActions) {
            val selectedCount = dragSelection.count(selectedUris)
            val validPhotoCount = remember(photos, selectedUris) {
                photos.count { it.uri in selectedUris && !it.isVideo }
            }
            val actionsEnabled = !deleting && !dragSelection.dragging
            val collageReady = validPhotoCount in 2..9
            FloatingToolbar(
                Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = 8.dp),
                fill = capsule, horizontalInset = 4.dp, verticalInset = 4.dp,
            ) {
                Row(
                    Modifier.padding(horizontal = 2.dp, vertical = 2.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    val collageBg = if (collageReady) StudioColors.Accent else Color.Transparent
                    val collageInk = if (collageReady) StudioColors.OnAccent else icons.copy(alpha = 0.45f)
                    Row(
                        Modifier
                            .height(40.dp)
                            .clip(CircleShape)
                            .background(collageBg)
                            .studioPressable(enabled = actionsEnabled, onClick = onCollageSelected)
                            .padding(horizontal = 16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        StudioIcon(StudioSymbol.Collage, Modifier.size(16.dp), tint = collageInk)
                        Text(
                            if (validPhotoCount > 0) "拼图 ($validPhotoCount)" else "拼图",
                            color = collageInk,
                            fontSize = 13.5.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                        )
                    }
                    val deleteEnabled = actionsEnabled && selectedCount > 0
                    val deleteInk = if (deleteEnabled) StudioColors.Danger else icons.copy(alpha = 0.35f)
                    Row(
                        Modifier
                            .height(40.dp)
                            .clip(CircleShape)
                            .studioPressable(enabled = deleteEnabled, onClick = onDeleteSelected)
                            .padding(horizontal = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                    ) {
                        StudioIcon(StudioSymbol.Trash2, Modifier.size(16.dp), tint = deleteInk)
                        Text("删除", color = deleteInk, fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                    }
                }
            }
        }
        if (interactive && showTrashActions) {
            val enabled = !deleting && !recentlyDeleted.loading && !recentlyDeleted.failed
            Row(Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                StudioPillButton("全部删除", onPurgeAll, icon = StudioSymbol.Trash2, enabled = enabled, destructive = true)
                StudioPillButton("全部恢复", onRestoreAll, icon = StudioSymbol.RotateCcw, enabled = enabled)
            }
        }
    }
}

@Composable
internal fun GallerySourceMenu(local: Boolean, directoryGranted: Boolean, onLocal: () -> Unit,
    onDirectory: () -> Unit, onChangeDir: () -> Unit, onRetryDirectory: () -> Unit, onForgetDirectory: () -> Unit,
    onMediaAccess: (() -> Unit)?, onPrivacy: () -> Unit,
    mediaManagementGranted: Boolean, onManageMedia: (() -> Unit)?, dark: Boolean, icons: Color, enabled: Boolean, showLabel: Boolean = false) {
    var open by remember { mutableStateOf(false) }
    val menu = if (dark) Color(0xFF25262A) else Color.White
    val current = if (dark) Color(0xFF37383E) else Color(0xFFEDEDF0)
    val ink = if (dark) Color(0xFFF3F3F6) else Color(0xFF191A1D)
    Box {
        if (showLabel) AlbumSourceButton(local, enabled) { open = true }
        else FloatingToolbarAction(StudioSymbol.FolderOpen,
            if (local) "照片来源，当前自动" else "照片来源，当前授权目录", { open = true },
            enabled = enabled, tint = icons, iconSize = GalleryTopGlyphSize)
        DropdownMenu(
            open, { open = false }, modifier = Modifier.width(150.dp),
            offset = DpOffset(39.dp, 6.dp), containerColor = menu, shape = RoundedCornerShape(15.dp),
        ) {
            GallerySourceChoice("自动", StudioSymbol.Images, ink, if (local) current else Color.Transparent) {
                open = false
                onLocal()
            }
            if (local && onMediaAccess != null) GallerySourceChoice("管理相册授权", StudioSymbol.FolderOpen, ink) {
                open = false
                onMediaAccess()
            }
            if (directoryGranted) GallerySourceChoice("授权目录", StudioSymbol.FolderOpen, ink, if (local) Color.Transparent else current) {
                open = false
                onDirectory()
            }
            GallerySourceChoice(if (directoryGranted) "更换授权目录" else "添加目录", StudioSymbol.Plus, ink) {
                open = false
                onChangeDir()
            }
            if (directoryGranted && !local) GallerySourceChoice("重试读取目录", StudioSymbol.RefreshCw, ink) {
                open = false
                onRetryDirectory()
            }
            if (directoryGranted) GallerySourceChoice("取消目录授权", StudioSymbol.X, ink) {
                open = false
                onForgetDirectory()
            }
            HorizontalDivider(Modifier.padding(horizontal = 8.dp), color = current)
            if (onManageMedia != null) {
                GallerySourceChoice(if (mediaManagementGranted) "系统删除已授权" else "系统删除授权", StudioSymbol.Trash2, ink) {
                    open = false
                    onManageMedia()
                }
            }
            GallerySourceChoice("隐私政策", StudioSymbol.Info, ink) {
                open = false
                onPrivacy()
            }
        }
    }
}

@Composable
private fun GallerySourceChoice(label: String, symbol: StudioSymbol, ink: Color, fill: Color = Color.Transparent, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 4.dp).height(44.dp).clip(RoundedCornerShape(10.dp))
            .background(fill).clickable(onClick = onClick).padding(horizontal = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        StudioIcon(symbol, Modifier.size(17.dp), tint = ink)
        Text(label, color = ink, fontSize = 14.sp, maxLines = 1)
    }
}

@Composable
private fun GridCell(
    photo: PhotoEntity, edge: Int, scrolling: Boolean, usb: Boolean, favorite: Boolean,
    selecting: Boolean, chosen: Boolean, selectionOrder: Int?, enabled: Boolean,
    tileBackground: Color, headerBottom: Int, modifier: Modifier, coverIndex: Int?,
    onClick: () -> Unit, onLongClick: (() -> Unit)?,
) {
    val context = LocalContext.current
    val revision = galleryPhotoRevision(photo.uri)
    val full = remember(photo, edge, revision) { photo.galleryThumbnail(edge, revision) }
    val quick = remember(full) { full.quickThumbnail() }
    // The first four photos own the cover handoff. Neither finishing the transition nor
    // starting a drag should replace their in-flight request with a 128 px thumbnail.
    val placeholder = remember(context, full, coverIndex) {
        coverIndex?.let { full.copy(edge = coverEdge(it), square = true) }
            ?.takeIf { context.imageLoader.memoryCache?.get(it.memoryKey) != null } ?: quick
    }
    val allowQuick = scrolling && coverIndex == null
    val request = remember(context, full, placeholder, allowQuick) {
        val model = if (allowQuick) full.preferQuick(context.imageLoader.memoryCache) else full
        model.request(context, placeholder)
    }
    var formatFromThumbnail by remember(photo) {
        mutableStateOf(PhotoFormatProbe.cached(photo.uri, photo.sizeBytes, photo.lastModified))
    }
    val fileType by produceState(PhotoFileType.UNKNOWN, photo) {
        if (!photo.isVideo && photo.hasRawName()) value = PhotoFormatProbe.read(context, photo.uri, photo.sizeBytes, photo.lastModified)
    }
    Box(modifier.aspectRatio(1f).background(tileBackground)
        .clickable(interactionSource = null, indication = null, enabled = enabled, onClick = onClick)
        .semantics {
            if (selecting) {
                selected = chosen
            } else if (enabled && onLongClick != null) {
                semanticsLongClick("进入多选") {
                    onLongClick()
                    true
                }
            }
        }) {
        AsyncImage(model = request, contentDescription = photo.displayName,
            contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize().graphicsLayer { alpha = if (chosen && selecting) .76f else 1f },
            transform = { state ->
                val bitmap = when (state) {
                    is AsyncImagePainter.State.Success -> (state.result.drawable as? BitmapDrawable)?.bitmap
                    is AsyncImagePainter.State.Loading -> context.imageLoader.memoryCache?.get(placeholder.memoryKey)?.bitmap
                    else -> null
                }
                val crop = bitmap?.let(GalleryThumbnailBounds::get)
                if (bitmap != null && crop != null) {
                    val painter = BitmapPainter(bitmap.asImageBitmap(), IntOffset(crop.left, crop.top),
                        IntSize(crop.width, crop.height))
                    when (state) {
                        is AsyncImagePainter.State.Success -> state.copy(painter = painter)
                        is AsyncImagePainter.State.Loading -> state.copy(painter = painter)
                        else -> state
                    }
                } else state
            },
            onState = { state ->
                if (state is AsyncImagePainter.State.Success) {
                    formatFromThumbnail = PhotoFormatProbe.cached(photo.uri, photo.sizeBytes, photo.lastModified)
                }
            })
        if (photo.isVideo) {
            Row(Modifier.align(Alignment.BottomStart).padding(4.dp).clip(RoundedCornerShape(4.dp))
                .background(Color(0xB3000000)).padding(horizontal = 4.dp, vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                StudioIcon(StudioSymbol.Play, Modifier.size(12.dp), label = "视频", tint = Color.White)
                photo.videoDurationMs?.let { Text(videoTime(it), color = Color.White, fontSize = 10.sp,
                    lineHeight = 12.sp, maxLines = 1) }
            }
        } else if (fileType == PhotoFileType.CR3 || formatFromThumbnail == PhotoFileType.CR3) {
            var tagBelowHeader by remember { mutableStateOf(false) }
            Text("RAW", Modifier.align(Alignment.BottomStart).padding(4.dp)
                .onGloballyPositioned { tagBelowHeader = it.positionInRoot().y >= headerBottom }
                .graphicsLayer { alpha = if (tagBelowHeader) 1f else 0f }
                .clip(RoundedCornerShape(3.dp)).background(Color(0xC0151515)).padding(horizontal = 4.dp, vertical = 1.dp),
                fontSize = 10.sp, fontWeight = FontWeight(550), letterSpacing = .25.sp, color = Color.White,
                style = TextStyle(lineHeight = 15.sp, platformStyle = PlatformTextStyle(includeFontPadding = false)))
        }
        if (usb || favorite) Row(Modifier.align(Alignment.BottomEnd).padding(4.dp),
            horizontalArrangement = Arrangement.spacedBy(3.dp), verticalAlignment = Alignment.CenterVertically) {
            if (usb) Box(Modifier.size(20.dp).background(StudioColors.Surface.copy(alpha = .9f), RoundedCornerShape(4.dp)),
                contentAlignment = Alignment.Center) {
                StudioIcon(StudioSymbol.HardDrive, Modifier.size(13.dp), label = "OTG 存储")
            }
            if (favorite) Box(Modifier.size(18.dp).background(Color.Black.copy(alpha = .55f), CircleShape),
                contentAlignment = Alignment.Center) {
                StudioIcon(StudioSymbol.HeartFilled, Modifier.size(12.dp), label = "已收藏", tint = GalleryFavoriteRed)
            }
        }
        if (selecting) {
            Box(
                Modifier.align(Alignment.TopEnd).padding(6.dp).size(20.dp).shadow(1.dp, CircleShape)
                    .background(if (chosen) StudioColors.Accent else Color.Black.copy(alpha = .32f), CircleShape)
                    .border(1.5.dp, if (chosen) StudioColors.Accent else Color.White, CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                if (chosen) {
                    if (selectionOrder != null) {
                        Text(
                            selectionOrder.toString(),
                            color = StudioColors.OnAccent,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            style = TextStyle(lineHeight = 12.sp, platformStyle = PlatformTextStyle(includeFontPadding = false)),
                        )
                    } else {
                        Icon(painterResource(StudioSymbol.Check.toolbarResource), null, Modifier.size(13.dp), tint = StudioColors.OnAccent)
                    }
                }
            }
        }
    }
}
