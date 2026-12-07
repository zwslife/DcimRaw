package com.dcimgallery.raw.ui

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.dcimgallery.raw.core.coil.galleryPhotoRevision
import com.dcimgallery.raw.core.coil.galleryThumbnail
import com.dcimgallery.raw.data.db.PhotoEntity
import com.dcimgallery.raw.data.scan.AlbumCard
import com.dcimgallery.raw.data.scan.AlbumFilter
import com.dcimgallery.raw.data.scan.AlbumKind
import com.dcimgallery.raw.data.scan.GalleryAlbums
import com.dcimgallery.raw.ui.theme.LocalDarkAppearance

internal val GalleryHomeTabSpace
    @Composable get() = HomeTabHeight + 24.dp
private val HomeTabWidth = 90.dp
private val HomeTabHeight
    @Composable get() = with(LocalDensity.current) { maxOf(50.dp, 14.sp.toDp() + 35.dp) }
private val HomeTabGap = 4.dp

@Composable
internal fun GalleryHomeTabs(albums: Boolean, onSelect: (Boolean) -> Unit, modifier: Modifier = Modifier) {
    val dark = LocalDarkAppearance.current
    val ink = galleryControlInk(dark)
    val accent = MaterialTheme.colorScheme.primary
    val onAccent = MaterialTheme.colorScheme.onPrimary
    val position by animateFloatAsState(if (albums) 1f else 0f,
        tween(255, easing = FastOutSlowInEasing), label = "照片和相册切换")
    FloatingToolbar(modifier.navigationBarsPadding().padding(bottom = 8.dp).selectableGroup(),
        fill = galleryControlFill(dark), horizontalInset = 0.dp, verticalInset = 0.dp) {
        Box(Modifier.padding(4.dp)) {
            Box(Modifier.offset { IntOffset(((HomeTabWidth + HomeTabGap) * position).roundToPx(), 0) }
                .size(HomeTabWidth, HomeTabHeight).galleryGlass(accent.copy(alpha = .94f), insetHighlight = true))
            Row(horizontalArrangement = Arrangement.spacedBy(HomeTabGap)) {
                GalleryHomeTab("照片", StudioSymbol.Images, !albums, lerp(ink, onAccent, 1f - position)) { onSelect(false) }
                GalleryHomeTab("相册", StudioSymbol.FolderOpen, albums, lerp(ink, onAccent, position)) { onSelect(true) }
            }
        }
    }
}

@Composable
private fun GalleryHomeTab(label: String, symbol: StudioSymbol, selected: Boolean, foreground: Color, onClick: () -> Unit) {
    Column(
        Modifier.size(HomeTabWidth, HomeTabHeight).clip(CircleShape)
            .studioPressable(selected = selected, onClick = onClick),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(3.dp, Alignment.CenterVertically),
    ) {
        StudioIcon(symbol, Modifier.size(20.dp), tint = foreground)
        Text(label, color = foreground, fontSize = 12.sp, lineHeight = 14.sp, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
internal fun AlbumsScreen(albums: GalleryAlbums, gridState: LazyGridState, onOpen: (AlbumFilter) -> Unit, onRecent: () -> Unit,
    source: @Composable () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val safe = WindowInsets.safeDrawing.asPaddingValues()
    val dark = LocalDarkAppearance.current
    GallerySystemBars(dark, bright = dark, brightNavigation = dark)
    Column(Modifier.fillMaxSize().background(scheme.background)
        .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal))) {
        Row(Modifier.fillMaxWidth().height(GalleryHeaderHeight).padding(horizontal = 16.dp),
            horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Text("相册", fontSize = 34.sp, fontWeight = FontWeight.Bold, color = scheme.onBackground)
            source()
        }
        LazyVerticalGrid(
            columns = GridCells.Adaptive(100.dp),
            state = gridState,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp,
                bottom = safe.calculateBottomPadding() + GalleryHomeTabSpace),
            modifier = Modifier.fillMaxSize().galleryGlassSource(LocalGalleryGlassBackdrop.current).background(scheme.background),
        ) {
            item(key = "common-title", span = { GridItemSpan(maxLineSpan) }) { AlbumSectionTitle("常用") }
            items(albums.common, key = { "common:${it.filter.title}" }) { AlbumTile(it, onOpen) }
            item(key = "folders-title", span = { GridItemSpan(maxLineSpan) }) { AlbumSectionTitle("更多", spaced = true) }
            if (albums.folders.isEmpty()) item(key = "no-folders", span = { GridItemSpan(maxLineSpan) }) {
                Text("暂无目录相册", color = scheme.onSurfaceVariant, fontSize = 14.sp, modifier = Modifier.padding(bottom = 4.dp))
            }
            items(albums.folders, key = { "folder:${(it.filter as AlbumFilter.Folder).path}" }) { AlbumTile(it, onOpen) }
            item(key = "other-title", span = { GridItemSpan(maxLineSpan) }) { AlbumSectionTitle("其他", spaced = true) }
            item(key = "recent", span = { GridItemSpan(maxLineSpan) }) {
                Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(scheme.surfaceVariant)
                    .studioPressable(onClick = onRecent).heightIn(min = 52.dp).padding(horizontal = 14.dp),
                    horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text("最近删除", color = scheme.onSurface, fontSize = 16.sp, fontWeight = FontWeight.Medium)
                    StudioIcon(StudioSymbol.ChevronRight, Modifier.size(17.dp), tint = scheme.onSurfaceVariant)
                }
            }
        }
    }
}

@Composable
private fun AlbumSectionTitle(title: String, spaced: Boolean = false) {
    Text(title, Modifier.padding(top = if (spaced) 8.dp else 0.dp),
        color = MaterialTheme.colorScheme.onBackground, fontSize = 21.sp, fontWeight = FontWeight.Bold)
}

@Composable
private fun AlbumTile(album: AlbumCard, onOpen: (AlbumFilter) -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val filter = album.filter
    val placeholder = when ((filter as? AlbumFilter.Common)?.kind) {
        AlbumKind.FAVORITES -> StudioSymbol.Heart
        AlbumKind.VIDEOS -> StudioSymbol.Play
        AlbumKind.SCREENSHOTS -> StudioSymbol.Frame
        else -> StudioSymbol.Images
    }
    Column(Modifier.fillMaxWidth().studioPressable { onOpen(filter) }, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Box(Modifier.fillMaxWidth().aspectRatio(1f).clip(RoundedCornerShape(12.dp))
            .background(scheme.surfaceVariant), contentAlignment = Alignment.Center) {
            val cover = album.cover
            if (cover != null) AlbumThumbnail(cover, Modifier.fillMaxSize(), 384)
            else StudioIcon(placeholder, Modifier.size(26.dp), tint = scheme.onSurfaceVariant)
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(filter.title, Modifier.weight(1f, fill = false).alignByBaseline(), fontSize = 15.sp,
                fontWeight = FontWeight.SemiBold, color = scheme.onBackground, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (filter is AlbumFilter.Common) Text(album.count.toString(), Modifier.alignByBaseline(),
                fontSize = 12.sp, color = scheme.onSurfaceVariant, maxLines = 1)
        }
    }
}

@Composable
private fun AlbumThumbnail(photo: PhotoEntity, modifier: Modifier, edge: Int) {
    val context = LocalContext.current
    val revision = galleryPhotoRevision(photo.uri)
    val request = remember(context, photo, revision, edge) {
        photo.galleryThumbnail(edge, revision).copy(square = true).request(context)
    }
    AsyncImage(request, contentDescription = null, modifier = modifier, contentScale = ContentScale.Crop)
}
