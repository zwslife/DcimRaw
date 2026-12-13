package com.dcimgallery.raw.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.dcimgallery.raw.AlbumDraft
import com.dcimgallery.raw.data.db.PhotoEntity
import com.dcimgallery.raw.data.db.isVideo
import com.dcimgallery.raw.data.scan.GalleryAlbums
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
internal fun CreateAlbumScreen(
    draft: AlbumDraft, photos: List<PhotoEntity>, favorites: Set<String>, albums: GalleryAlbums,
    onCancel: () -> Unit, onSave: () -> Unit,
) {
    var confirm by rememberSaveable { mutableStateOf(false) }
    fun cancel() {
        if (draft.saving) return
        if (draft.name.isBlank() && draft.uris.isEmpty()) onCancel() else confirm = true
    }
    fun back() {
        if (draft.saving) return
        when {
            confirm -> confirm = false
            draft.picking -> {
                draft.error = null
                draft.picking = false
            }
            else -> cancel()
        }
    }
    BackHandler(enabled = draft.picking && !confirm) { back() }
    val common = rememberLazyGridState()
    val starred = rememberLazyGridState()
    if (draft.picking) {
        AlbumPicker(draft, photos, favorites, if (draft.favoritesOnly) starred else common, ::back, ::cancel, onSave)
    }
    if (!draft.picking || confirm) {
        val hasDraft = draft.name.isNotBlank() || draft.uris.isNotEmpty()
        GallerySheet(
            title = if (confirm) "放弃创建相册？" else "新建相册",
            onDismiss = onCancel,
            closeLabel = if (confirm) "继续创建" else "取消创建",
            interceptDismiss = if (confirm || hasDraft || draft.saving) ::back else null,
        ) { close ->
            if (confirm) {
                Text("已填的名称和选片记录将丢失。", Modifier.padding(bottom = 16.dp), color = AlbumMuted)
                GallerySheetButton("放弃创建", style = SheetAction.Destructive) { close(onCancel) }
                Spacer(Modifier.height(16.dp))
                GallerySheetButton("继续创建") { confirm = false }
            } else {
                AlbumName(draft, albums)
            }
        }
    }
}

@Composable
private fun AlbumName(draft: AlbumDraft, albums: GalleryAlbums) {
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    val name = draft.name.trim()
    val error = when {
        name.isEmpty() && draft.name.isNotEmpty() -> "请输入相册名称"
        (albums.common + albums.folders).any { it.filter.title.equals(name, ignoreCase = true) } -> "已有同名相册，请换个名称"
        else -> draft.error
    }
    val enabled = name.isNotEmpty() && error == null
    fun next() {
        if (enabled) {
            draft.name = name
            draft.picking = true
        }
    }
    val shape = RoundedCornerShape(16.dp)
    Row(Modifier.fillMaxWidth().background(AlbumSurface, shape).border(1.5.dp, Color(0xFFF2C335), shape)
        .padding(15.dp), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        StudioIcon(StudioSymbol.AlbumBook, Modifier.size(22.dp), tint = AlbumInk)
        BasicTextField(draft.name, {
            if (it.length <= 24) {
                draft.name = it
                draft.error = null
            }
        }, Modifier.weight(1f).focusRequester(focus).semantics { contentDescription = "相册名称" },
            singleLine = true, textStyle = TextStyle(color = AlbumInk, fontSize = 17.sp, lineHeight = 24.sp),
            cursorBrush = SolidColor(AlbumInk), keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
            keyboardActions = KeyboardActions(onNext = { next() }),
            decorationBox = { field ->
                if (draft.name.isEmpty()) Text("输入相册名称", color = AlbumMuted, fontSize = 17.sp)
                field()
            })
        Text("${draft.name.length}/24", fontSize = 12.sp, color = AlbumMuted)
    }
    Text(error ?: "创建后可在「相册 → 常用」中查看",
        Modifier.padding(start = 4.dp, top = 9.dp, bottom = 20.dp), fontSize = 13.sp,
        color = if (error == null) AlbumMuted else MaterialTheme.colorScheme.error)
    GallerySheetButton("下一步，选择照片", enabled, onClick = ::next)
}

private class PickerPhotos(
    val all: List<PhotoEntity>,
    val favorites: List<PhotoEntity>,
    val byUri: Map<String, PhotoEntity>,
)

@Composable
private fun AlbumPicker(
    draft: AlbumDraft, photos: List<PhotoEntity>, favorites: Set<String>,
    state: LazyGridState, back: () -> Unit, cancel: () -> Unit, save: () -> Unit,
) {
    val choices by produceState<PickerPhotos?>(null, photos, favorites) {
        value = withContext(Dispatchers.Default) {
            val all = photos.filterNot { it.isVideo }
            PickerPhotos(all, all.filter { it.uri in favorites }, all.associateBy { it.uri })
        }
    }
    val starred = draft.favoritesOnly
    val uris = draft.uris.toList()
    val orders = remember(uris) { uris.withIndex().associate { (index, uri) -> uri to index + 1 } }
    fun toggle(uri: String) {
        if (draft.saving) return
        draft.error = null
        if (!draft.uris.remove(uri)) draft.uris.add(uri)
    }
    Column(Modifier.fillMaxSize().background(AlbumPaper)
        .clickable(remember { MutableInteractionSource() }, null) {}.safeDrawingPadding()) {
        Row(Modifier.padding(start = 19.dp, end = 19.dp, top = 12.dp, bottom = 12.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            AlbumCircle(StudioSymbol.ArrowLeft, "返回修改名称", back)
            Column(Modifier.weight(1f)) {
                Text("选择照片", fontSize = 21.sp, fontWeight = FontWeight.Bold, color = AlbumInk)
                Text(draft.name, fontSize = 13.sp, color = AlbumMuted, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Text("取消", Modifier.studioPressable(onClick = cancel).padding(vertical = 12.dp), fontSize = 15.sp, color = AlbumInk)
        }
        Row(Modifier.padding(horizontal = 19.dp).padding(bottom = 11.dp), horizontalArrangement = Arrangement.spacedBy(9.dp)) {
            AlbumChip("全部照片", !starred) { draft.favoritesOnly = false }
            AlbumChip("收藏", starred) { draft.favoritesOnly = true }
        }
        val visiblePhotos = if (starred) choices?.favorites else choices?.all
        if (visiblePhotos.isNullOrEmpty()) {
            Box(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
                Text(when {
                    visiblePhotos == null -> "正在读取照片…"
                    starred -> "暂无收藏照片"
                    else -> "当前来源暂无照片"
                }, color = AlbumMuted)
            }
        } else key(starred) {
            LazyVerticalGrid(GridCells.Fixed(3), Modifier.fillMaxWidth().weight(1f), state,
                contentPadding = PaddingValues(start = 5.dp, end = 5.dp, bottom = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                items(visiblePhotos, key = { it.uri }) { photo ->
                    val order = orders[photo.uri]
                    val shape = RoundedCornerShape(8.dp)
                    Box(Modifier.aspectRatio(1f).clip(shape).background(if (order == null) AlbumSurface else AlbumGold)
                        .semantics { contentDescription = photo.displayName }
                        .studioPressable(!draft.saving, order != null) { toggle(photo.uri) }) {
                        AlbumThumbnail(photo, Modifier.padding(if (order == null) 0.dp else 4.dp)
                            .fillMaxSize().clip(shape), 384)
                        Box(Modifier.align(Alignment.TopEnd).padding(7.dp).size(24.dp)
                            .background(if (order != null) AlbumGold else Color.Black.copy(alpha = .16f), CircleShape)
                            .border(1.7.dp, if (order != null) AlbumGold else Color.White, CircleShape),
                            contentAlignment = Alignment.Center) {
                            if (order != null) Text(order.toString(), color = AlbumAccentInk, maxLines = 1,
                                fontWeight = FontWeight.Bold, fontSize = if (order < 100) 13.sp else 9.sp)
                        }
                    }
                }
            }
        }
        Column(Modifier.fillMaxWidth().shadow(10.dp).background(AlbumSurface).padding(horizontal = 17.dp, vertical = 12.dp)) {
            if (uris.isNotEmpty()) {
                val strip = rememberLazyListState()
                LaunchedEffect(uris.last()) { strip.scrollToItem(uris.lastIndex) }
                LazyRow(Modifier.fillMaxWidth().padding(bottom = 12.dp), strip, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                    itemsIndexed(uris, key = { _, uri -> uri }) { index, uri ->
                        Box(Modifier.size(56.dp).studioPressable(!draft.saving) { toggle(uri) }) {
                            Box(Modifier.align(Alignment.BottomStart).size(52.dp).clip(RoundedCornerShape(7.dp))) {
                                choices?.byUri?.get(uri)?.let { AlbumThumbnail(it, Modifier.fillMaxSize(), 160) }
                                if (index == 0) Text("封面", Modifier.align(Alignment.BottomCenter).fillMaxWidth().background(AlbumGold),
                                    color = AlbumAccentInk, fontSize = 10.sp, lineHeight = 14.sp, fontWeight = FontWeight.Bold,
                                    textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                            }
                            StudioIcon(StudioSymbol.X, Modifier.align(Alignment.TopEnd).size(17.dp)
                                .background(Color(0xDD252525), CircleShape).border(1.dp, Color.White, CircleShape).padding(2.dp),
                                "移除第 ${index + 1} 张", Color.White)
                        }
                    }
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("已选 ${uris.size} 张", fontSize = 15.sp, fontWeight = FontWeight.Bold, color = AlbumInk)
                    Text(draft.error ?: "首张照片将作为封面", fontSize = 12.sp,
                        color = if (draft.error == null) AlbumMuted else MaterialTheme.colorScheme.error)
                }
                val enabled = uris.isNotEmpty() && !draft.saving
                Box(Modifier.heightIn(min = 46.dp).alpha(if (enabled) 1f else .48f).background(AlbumAccent, CircleShape)
                    .studioPressable(enabled, onClick = save).padding(horizontal = 23.dp), contentAlignment = Alignment.Center) {
                    Text(if (draft.saving) "创建中…" else "创建相册", color = AlbumAccentInk, fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
                }
            }
        }
    }
}
