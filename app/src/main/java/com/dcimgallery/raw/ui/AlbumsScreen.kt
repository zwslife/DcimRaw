package com.dcimgallery.raw.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.rememberAsyncImagePainter
import coil.compose.AsyncImage
import com.dcimgallery.raw.core.coil.galleryPhotoRevision
import com.dcimgallery.raw.core.coil.galleryThumbnail
import com.dcimgallery.raw.data.db.PhotoEntity
import com.dcimgallery.raw.data.scan.*
import com.dcimgallery.raw.ui.theme.LocalDarkAppearance
import kotlinx.coroutines.launch
import java.text.NumberFormat

internal val AlbumPaper: Color
    @Composable get() = if (LocalDarkAppearance.current) Color(0xFF18181A) else Color(0xFFF6F6F4)
internal val AlbumInk: Color
    @Composable get() = if (LocalDarkAppearance.current) Color.White else Color(0xFF1D1D1B)
internal val AlbumMuted: Color
    @Composable get() = if (LocalDarkAppearance.current) Color(0xFFB1B1AE) else Color(0xFF797973)
internal val AlbumSurface: Color
    @Composable get() = if (LocalDarkAppearance.current) Color(0xFF303032) else Color.White
internal val AlbumGold = Color(0xFFFFDA58)
internal val AlbumAccentInk = Color(0xFF211B0A)
internal val AlbumAccent = Brush.verticalGradient(listOf(Color(0xFFFFE478), Color(0xFFFFCE39)))
internal val GalleryHomeTabSpace = 92.dp

internal enum class GalleryHomeDestination { Photos, Timeline, Albums }

@Composable
internal fun GalleryHomeTabs(
    selected: GalleryHomeDestination,
    onSelect: (GalleryHomeDestination) -> Unit,
    onCreate: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    val position by animateFloatAsState(selected.ordinal.toFloat(), tween(280), label = "主导航切换")
    val background = if (selected == GalleryHomeDestination.Photos) MaterialTheme.colorScheme.background else AlbumPaper
    BoxWithConstraints(
        modifier
            .fillMaxWidth()
            .background(Brush.verticalGradient(listOf(background.copy(alpha = 0f), background)))
            .navigationBarsPadding()
            .padding(start = 18.dp, end = 18.dp, top = 28.dp, bottom = 8.dp),
    ) {
        val compact = maxWidth < 332.dp
        val tabWidth = if (compact) 66.dp else 72.dp
        val addSize = if (compact) 56.dp else 58.dp
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                Modifier
                    .shadow(5.dp, CircleShape, ambientColor = Color(0x44262111), spotColor = Color(0x44262111))
                    .background(AlbumSurface.copy(alpha = .95f))
                    .padding(4.dp)
                    .selectableGroup(),
            ) {
                Box(
                    Modifier
                        .offset { IntOffset((tabWidth * position).roundToPx(), 0) }
                        .size(tabWidth, 48.dp)
                        .background(AlbumAccent, CircleShape),
                )
                Row {
                    HomeTab("照片", StudioSymbol.AlbumPicture, selected == GalleryHomeDestination.Photos, enabled, tabWidth) {
                        onSelect(GalleryHomeDestination.Photos)
                    }
                    HomeTab("时间轴", StudioSymbol.AlbumTimeline, selected == GalleryHomeDestination.Timeline, enabled, tabWidth) {
                        onSelect(GalleryHomeDestination.Timeline)
                    }
                    HomeTab("相册", StudioSymbol.AlbumBook, selected == GalleryHomeDestination.Albums, enabled, tabWidth) {
                        onSelect(GalleryHomeDestination.Albums)
                    }
                }
            }
            Box(
                Modifier
                    .size(addSize)
                    .shadow(5.dp, CircleShape, ambientColor = Color(0x44262111), spotColor = Color(0x44262111))
                    .background(AlbumAccent)
                    .studioPressable(enabled, onClick = onCreate),
                contentAlignment = Alignment.Center,
            ) {
                StudioIcon(StudioSymbol.Plus, Modifier.size(26.dp), "新建相册", AlbumAccentInk)
            }
        }
    }
}

@Composable
private fun HomeTab(
    label: String,
    icon: StudioSymbol,
    selected: Boolean,
    enabled: Boolean,
    width: Dp,
    onClick: () -> Unit,
) {
    val ink = if (selected) AlbumAccentInk else AlbumInk
    Column(
        Modifier.size(width, 48.dp).studioPressable(enabled, selected, onClick),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(2.dp, Alignment.CenterVertically),
    ) {
        StudioIcon(icon, Modifier.size(20.dp), tint = ink)
        Text(label, color = ink, fontSize = 11.sp, lineHeight = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
    }
}

@Composable
internal fun AlbumSourceButton(local: Boolean, enabled: Boolean, onClick: () -> Unit) {
    Row(Modifier.height(44.dp).shadow(1.dp, CircleShape).background(AlbumSurface)
        .studioPressable(enabled, onClick = onClick).padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp)) {
        StudioIcon(StudioSymbol.FolderOpen, Modifier.size(20.dp), "照片来源", AlbumInk)
        Text(if (local) "自动" else "授权目录", color = AlbumInk, fontSize = 14.sp, fontWeight = FontWeight.Medium)
        StudioIcon(StudioSymbol.ChevronRight, Modifier.size(14.dp).rotate(90f), tint = AlbumInk)
    }
}

@Composable
internal fun AlbumCircle(icon: StudioSymbol, label: String, onClick: () -> Unit) {
    Box(Modifier.size(44.dp).shadow(1.dp, CircleShape).background(AlbumSurface).studioPressable(onClick = onClick),
        contentAlignment = Alignment.Center) {
        StudioIcon(icon, Modifier.size(22.dp), label, AlbumInk)
    }
}

@Composable
internal fun AlbumChip(
    title: String, selected: Boolean, icon: StudioSymbol? = null, horizontalPadding: Dp = 15.dp, onClick: () -> Unit,
) {
    val ink = if (selected) AlbumPaper else AlbumInk
    Box(Modifier.heightIn(min = 45.dp).studioPressable(selected = selected, onClick = onClick),
        contentAlignment = Alignment.Center) {
        Row(Modifier.shadow(if (selected) 0.dp else 1.dp, CircleShape)
            .background(if (selected) AlbumInk else AlbumSurface, CircleShape)
            .heightIn(min = 37.dp).padding(horizontal = horizontalPadding),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            if (icon != null) StudioIcon(icon, Modifier.size(18.dp), tint = ink)
            Text(title, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = ink)
        }
    }
}

internal class AlbumBrowser(
    val pager: PagerState, val common: LazyGridState, val folders: LazyGridState, val locations: LazyGridState,
    val results: LazyGridState,
    search: MutableState<String?>,
) {
    var query by search
    var motion by mutableStateOf<AlbumTransition?>(null)
}

@Composable
internal fun rememberAlbumBrowser(): AlbumBrowser {
    val pager = rememberPagerState { 3 }
    val common = rememberLazyGridState()
    val folders = rememberLazyGridState()
    val locations = rememberLazyGridState()
    val results = rememberLazyGridState()
    val search = rememberSaveable { mutableStateOf<String?>(null) }
    return remember { AlbumBrowser(pager, common, folders, locations, results, search) }
}

@Composable
internal fun AlbumsScreen(
    albums: GalleryAlbums, browser: AlbumBrowser, onOpen: (AlbumCard) -> Unit, onRecent: () -> Unit,
    locationPermissionMissing: Boolean, onRequestLocation: () -> Unit,
    source: @Composable () -> Unit,
) {
    val scope = rememberCoroutineScope()
    val dark = LocalDarkAppearance.current
    val motion = browser.motion
    if (motion == null) GallerySystemBars(dark, bright = dark, brightNavigation = dark)
    val query = browser.query
    BackHandler(query != null && motion == null) { browser.query = null }
    Column(Modifier.fillMaxSize().graphicsLayer { alpha = motion?.listAlpha() ?: 1f }.background(AlbumPaper)
        .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal))) {
        Row(Modifier.fillMaxWidth().padding(start = 19.dp, end = 19.dp, top = 12.dp, bottom = 10.dp)
            .heightIn(min = 46.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            if (query == null) {
                Text("相册", Modifier.weight(1f), fontSize = 33.sp, lineHeight = 46.sp,
                    letterSpacing = (-1).sp, fontWeight = FontWeight.Bold, color = AlbumInk)
                AlbumCircle(StudioSymbol.AlbumSearch, "搜索相册") { browser.query = "" }
                source()
            } else {
                val focus = remember { FocusRequester() }
                LaunchedEffect(Unit) { if (query.isEmpty() && motion == null) focus.requestFocus() }
                Row(Modifier.weight(1f).height(44.dp).background(AlbumSurface, CircleShape)
                    .padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                    StudioIcon(StudioSymbol.AlbumSearch, Modifier.size(21.dp), tint = AlbumInk)
                    BasicTextField(query, {
                        browser.query = it
                        browser.results.requestScrollToItem(0)
                    }, Modifier.padding(start = 7.dp).weight(1f).focusRequester(focus),
                        textStyle = TextStyle(color = AlbumInk, fontSize = 16.sp), singleLine = true,
                        decorationBox = { field ->
                            if (query.isEmpty()) Text("搜索相册名称", color = AlbumMuted, fontSize = 16.sp)
                            field()
                        })
                }
                Text("取消", Modifier.studioPressable { browser.query = null }.padding(vertical = 12.dp), color = AlbumInk)
            }
        }
        if (query == null) {
            val pager = browser.pager
            val pageTransition = remember { Animatable(1f) }
            var pageTransitionDir by remember { mutableIntStateOf(0) }
            fun selectAlbumCategory(target: Int) {
                if (pager.currentPage == target) return
                scope.launch {
                    val distance = kotlin.math.abs(target - pager.currentPage)
                    if (distance <= 1) {
                        pager.animateScrollToPage(target)
                    } else {
                        pageTransitionDir = if (target > pager.currentPage) 1 else -1
                        pageTransition.snapTo(0f)
                        pager.scrollToPage(target)
                        pageTransition.animateTo(1f, tween(180))
                        pageTransitionDir = 0
                    }
                }
            }
            BoxWithConstraints(Modifier.fillMaxWidth().padding(horizontal = 19.dp).padding(bottom = 9.dp)) {
                val compact = maxWidth < 338.dp
                val chipPadding = if (compact) 9.dp else 15.dp
                Row(Modifier.fillMaxWidth().selectableGroup(), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(if (compact) 5.dp else 9.dp)) {
                    AlbumChip("常用", pager.currentPage == 0, StudioSymbol.AlbumStack, chipPadding) {
                        selectAlbumCategory(0)
                    }
                    AlbumChip("目录", pager.currentPage == 1, StudioSymbol.FolderOpen, chipPadding) {
                        selectAlbumCategory(1)
                    }
                    AlbumChip("位置", pager.currentPage == 2, StudioSymbol.AlbumLocation, chipPadding) {
                        selectAlbumCategory(2)
                    }
                    Spacer(Modifier.weight(1f))
                    Row(Modifier.sizeIn(minWidth = 44.dp, minHeight = 44.dp).studioPressable(onClick = onRecent),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterHorizontally)) {
                        StudioIcon(StudioSymbol.Trash2, Modifier.size(16.dp),
                            label = if (compact) "最近删除" else null, tint = AlbumMuted)
                        if (!compact) Text("最近删除", color = AlbumMuted, fontSize = 13.sp, maxLines = 1)
                    }
                }
            }
            HorizontalPager(
                pager,
                Modifier.weight(1f).graphicsLayer {
                    val progress = pageTransition.value
                    if (progress < 1f) {
                        alpha = 0.25f + 0.75f * progress
                        translationX = pageTransitionDir * 28.dp.toPx() * (1f - progress)
                    }
                },
            ) { page ->
                when (page) {
                    0 -> AlbumGrid(albums.common, browser.common, motion, onOpen)
                    1 -> AlbumGrid(albums.folders, browser.folders, motion, onOpen, "暂无目录相册")
                    else -> if (locationPermissionMissing) {
                        Box(Modifier.fillMaxSize().padding(horizontal = 24.dp), contentAlignment = Alignment.Center) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                StudioIcon(StudioSymbol.AlbumLocation, Modifier.size(32.dp), tint = AlbumMuted)
                                Text("授权后可按拍摄城市整理照片", color = AlbumMuted)
                                StudioPillButton("允许读取照片位置", onClick = onRequestLocation)
                            }
                        }
                    } else {
                        val empty = if (albums.loadingLocations) "正在整理拍摄位置…" else "暂无带拍摄位置的照片"
                        AlbumGrid(albums.locations, browser.locations, motion, onOpen, empty)
                    }
                }
            }
        } else {
            val matches = remember(query, albums, locationPermissionMissing) {
                val cities = if (locationPermissionMissing) emptyList() else albums.locations
                (albums.common + albums.folders + cities).filter { it.filter.title.contains(query.trim(), ignoreCase = true) }
            }
            AlbumGrid(matches, browser.results, motion, onOpen,
                if (albums.loadingLocations) "正在整理拍摄位置…" else "没有找到相册")
        }
    }
}

@Composable
private fun AlbumGrid(cards: List<AlbumCard>, state: LazyGridState, motion: AlbumTransition?, onOpen: (AlbumCard) -> Unit,
    emptyLabel: String = "") {
    if (cards.isEmpty()) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { Text(emptyLabel, color = AlbumMuted) }
        return
    }
    val numbers = remember { NumberFormat.getIntegerInstance() }
    val safeBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    LazyVerticalGrid(GridCells.Fixed(2), Modifier.fillMaxSize(), state,
        contentPadding = PaddingValues(18.dp, 9.dp, 18.dp, safeBottom + GalleryHomeTabSpace),
        horizontalArrangement = Arrangement.spacedBy(16.dp), verticalArrangement = Arrangement.spacedBy(23.dp)) {
        items(cards, key = { card ->
            when (val filter = card.filter) {
                is AlbumFilter.Common -> "common:${filter.kind}"
                is AlbumFilter.Folder -> "folder:${filter.path}"
                is AlbumFilter.Saved -> "saved:${filter.id}"
                is AlbumFilter.City -> "city:${filter.title}"
                is AlbumFilter.TimelineDay -> "timeline:${filter.date}:${filter.cityFilter.orEmpty()}"
            }
        }) { card ->
            Column(Modifier.fillMaxWidth().studioPressable { onOpen(card) },
                horizontalAlignment = Alignment.CenterHorizontally) {
                AlbumPocket(card, motion?.takeIf { it.filter == card.filter })
                Text(card.filter.title, Modifier.padding(top = 10.dp), color = AlbumInk, fontSize = 16.sp,
                    fontWeight = FontWeight.SemiBold, lineHeight = 22.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text("${numbers.format(card.count)} 项", Modifier.padding(top = 2.dp), color = AlbumMuted,
                    fontSize = 13.sp, lineHeight = 18.sp)
            }
        }
    }
}

@Composable
private fun AlbumPocket(card: AlbumCard, motion: AlbumTransition?) {
    val dark = LocalDarkAppearance.current
    val fill = if (dark) listOf(Color(0xFF333337), Color(0xFF28282C)) else listOf(Color(0xFFEEEFED), Color(0xFFE7E7E4))
    val seam = if (dark) Color(0xFF606064) else Color(0xFFBDBEB9)
    BoxWithConstraints(Modifier.fillMaxWidth().aspectRatio(.865f).shadow(1.5.dp, RoundedCornerShape(23.dp), spotColor = Color(0x66262111))
        .background(Brush.linearGradient(fill)), contentAlignment = Alignment.Center) {
        val width = maxWidth
        val height = maxHeight
        val photos = card.covers
        Spacer(Modifier.fillMaxSize(.92f).drawWithCache {
            val stroke = Stroke(1.1.dp.toPx(), cap = StrokeCap.Round,
                pathEffect = PathEffect.dashPathEffect(floatArrayOf(5.dp.toPx(), 6.dp.toPx())))
            onDrawBehind { drawRoundRect(seam, cornerRadius = CornerRadius(17.dp.toPx()), style = stroke) }
        })
        if (photos.isEmpty()) {
            val icon = when ((card.filter as? AlbumFilter.Common)?.kind) {
                AlbumKind.FAVORITES -> StudioSymbol.Heart
                AlbumKind.VIDEOS -> StudioSymbol.Play
                AlbumKind.SCREENSHOTS -> StudioSymbol.Frame
                else -> StudioSymbol.AlbumPicture
            }
            StudioIcon(icon, Modifier.size(30.dp), tint = AlbumMuted)
        } else {
            val heroHeight = when (photos.size) { 1 -> .79f; 2 -> .67f; else -> .55f }
            PocketPhoto(photos.first(), 0, photos.size, -3f, width * .06f, motion,
                Modifier.align(Alignment.TopStart).offset(width * .11f, height * .1f).size(width * .77f, height * heroHeight))
            val miniWidth = when (photos.size) { 2 -> .48f; 3 -> .46f; else -> .38f }
            for (i in 1 until photos.size) {
                val left = when {
                    i == photos.lastIndex -> .90f - miniWidth
                    i == 1 -> .10f
                    else -> .30f
                }
                PocketPhoto(photos[i], i, photos.size, if (i == 2 && photos.size == 4) -4f else 3.5f,
                    width * .07f, motion, Modifier.align(Alignment.BottomStart)
                        .offset(width * left, -height * .1f).size(width * miniWidth, height * if (photos.size == 2) .44f else .39f))
            }
        }
    }
}

@Composable
private fun PocketPhoto(photo: PhotoEntity, index: Int, count: Int, angle: Float, radius: Dp,
    motion: AlbumTransition?, modifier: Modifier) {
    val painter = rememberAsyncImagePainter(albumRequest(photo, coverEdge(index)))
    val radiusPx = with(LocalDensity.current) { radius.toPx() }
    val anchor = remember(photo, index, count, angle, radiusPx, painter) {
        CoverAnchor(photo.uri, index, count, angle, radiusPx, painter)
    }
    DisposableEffect(motion, anchor) {
        motion?.anchors?.set(index, anchor)
        onDispose { if (motion?.anchors?.get(index) === anchor) motion.anchors.remove(index) }
    }
    val shape = RoundedCornerShape(radius)
    Box(modifier.onGloballyPositioned { anchor.coordinates = it }.graphicsLayer {
        alpha = if (motion?.flights?.any { it.anchor === anchor } == true) 0f else 1f
    }) {
        Image(painter, null, Modifier.fillMaxSize().rotate(angle).shadow(3.dp, shape)
            .then(if (index == 0) Modifier else Modifier.border(2.4.dp, Color.White, shape)),
            alignment = if (index == 0) Alignment.BottomCenter else Alignment.Center, contentScale = ContentScale.Crop)
    }
}

@Composable
private fun albumRequest(photo: PhotoEntity, edge: Int): coil.request.ImageRequest {
    val context = LocalContext.current
    val revision = galleryPhotoRevision(photo.uri)
    return remember(context, photo, revision, edge) {
        photo.galleryThumbnail(edge, revision).copy(square = true).request(context)
    }
}

@Composable
internal fun AlbumThumbnail(photo: PhotoEntity, modifier: Modifier, edge: Int, alignment: Alignment = Alignment.Center) {
    AsyncImage(albumRequest(photo, edge), contentDescription = null, modifier = modifier, alignment = alignment, contentScale = ContentScale.Crop)
}

@Composable
internal fun AlbumCreatedMessage(message: String, modifier: Modifier) {
    Row(modifier.navigationBarsPadding().padding(bottom = 96.dp)
        .background(Color(0xEE222222), CircleShape).padding(horizontal = 18.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        StudioIcon(StudioSymbol.Check, Modifier.size(18.dp), tint = AlbumGold)
        Text(message, color = Color.White, fontSize = 14.sp)
    }
}
