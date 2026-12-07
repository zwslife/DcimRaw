package com.dcimgallery.raw.ui

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.util.LruCache
import androidx.compose.foundation.Image
import androidx.compose.foundation.Canvas as ComposeCanvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Slider
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.unit.LayoutDirection
import com.dcimgallery.raw.GalleryApp
import com.dcimgallery.raw.core.geometry.PhotoGeometry
import com.dcimgallery.raw.core.geometry.PhotoGeometryRenderer
import com.dcimgallery.raw.core.tone.CubeLuts
import com.dcimgallery.raw.core.tone.FilterCatalog
import com.dcimgallery.raw.core.tone.FilterCollection
import com.dcimgallery.raw.core.tone.FilterSelection
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

@Composable
internal fun FilterPanel(filter: FilterSelection?, collection: FilterCollection,
    onCollection: (FilterCollection) -> Unit,
    source: Bitmap?, geometry: PhotoGeometry, onSelect: (String?) -> Unit,
    onStrength: (String, Int) -> Unit, onGesture: (Boolean) -> Unit, onPick: (EditTool) -> Unit,
    menuActions: EditorMenuActions) {
    val luts = (LocalContext.current.applicationContext as GalleryApp).cubeLuts
    val selected = FilterCatalog[filter?.id]
    var group by rememberSaveable(collection) { mutableStateOf<String?>(null) }
    val groups = remember(collection) { FilterCatalog.groups(collection) }
    val choices = remember(collection, group) { FilterCatalog.choices(collection, group) }
    var previews by remember(source, geometry) { mutableStateOf<FilterPreviews?>(null) }
    LaunchedEffect(source, geometry, luts) {
        if (source != null) previews = FilterPreviews(buildFilterSample(source, geometry), luts)
    }

    PorcelainPanel(Modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            EditorToolPicker(FilterToolEntry, onPick, menuActions = menuActions)
            Spacer(Modifier.weight(1f))
            if (selected != null) Text(selected.name, color = StudioColors.Muted, fontSize = 12.sp, lineHeight = 17.sp)
        }
        Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState())) {
            FilterTabs(FilterCollection.entries, collection, FilterCollection::label, onCollection)
            if (groups.size > 1) key(collection) {
                FilterTabs(listOf(null) + groups, group, { it ?: "全部分类" }, { group = it })
            }
            key(collection, group) {
                LazyRow(Modifier.fillMaxWidth().heightIn(min = 78.dp).selectableGroup(),
                    contentPadding = PaddingValues(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    item(key = "none") {
                        FilterCard("无滤镜", selected == null, null, StudioSymbol.CircleOff) { onSelect(null) }
                    }
                    items(choices, key = { it.id }) { item ->
                        val loader = previews
                        var bitmap by remember(loader, item.id) { mutableStateOf<Bitmap?>(loader?.cached(item.id)) }
                        LaunchedEffect(loader, item.id) {
                            if (bitmap == null) bitmap = loader?.load(item.id)
                        }
                        FilterCard(item.name, filter?.id == item.id, bitmap, StudioSymbol.Filter) {
                            onSelect(item.id)
                        }
                    }
                }
            }
        }
        FilterStrength(filter?.takeIf { selected != null }, onStrength, onGesture)
    }
}

@Composable
private fun <T> FilterTabs(items: List<T>, selected: T, label: (T) -> String, onSelect: (T) -> Unit) {
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())
        .padding(horizontal = 16.dp).selectableGroup(),
        horizontalArrangement = Arrangement.spacedBy(5.dp), verticalAlignment = Alignment.CenterVertically) {
        items.forEach { item ->
            val active = item == selected
            Box(Modifier.heightIn(min = 36.dp).clip(CircleShape)
                .selectable(active, role = Role.Tab, onClick = { onSelect(item) })
                .padding(horizontal = 2.dp), contentAlignment = Alignment.Center) {
                Text(label(item), Modifier.clip(CircleShape)
                    .background(if (active) StudioColors.Accent.copy(alpha = .12f) else StudioColors.Surface)
                    .padding(horizontal = 9.dp, vertical = 4.dp),
                    color = if (active) StudioColors.Accent else StudioColors.Muted,
                    fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal, fontSize = 12.sp,
                    lineHeight = 16.sp, maxLines = 1)
            }
        }
    }
}

@Composable
private fun FilterCard(name: String, selected: Boolean, bitmap: Bitmap?, placeholder: StudioSymbol,
    onClick: () -> Unit) {
    val shape = RoundedCornerShape(12.dp)
    Column(Modifier.widthIn(min = 65.dp, max = 96.dp).clip(shape)
        .selectable(selected, role = Role.RadioButton, onClick = onClick),
        horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.size(59.dp)
            .border(2.dp, if (selected) StudioColors.Accent else StudioColors.Surface, shape)
            .padding(4.dp), contentAlignment = Alignment.Center) {
            Box(Modifier.fillMaxSize().clip(RoundedCornerShape(8.dp)).background(StudioColors.Tint),
                contentAlignment = Alignment.Center) {
                if (bitmap != null) Image(bitmap.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                else StudioIcon(placeholder, Modifier.size(20.dp), tint = StudioColors.Muted)
            }
            if (selected) Box(Modifier.align(Alignment.BottomEnd).size(15.dp)
                .background(StudioColors.Accent, CircleShape), contentAlignment = Alignment.Center) {
                StudioIcon(StudioSymbol.Check, Modifier.size(10.dp), tint = StudioColors.OnAccent)
            }
        }
        Text(name, Modifier.padding(start = 2.dp, top = 2.dp, end = 2.dp), maxLines = 1, overflow = TextOverflow.Ellipsis,
            fontSize = 11.sp, lineHeight = 16.sp, color = if (selected) StudioColors.Accent else StudioColors.Muted,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal)
    }
}

@Composable
@OptIn(ExperimentalMaterial3Api::class)
private fun FilterStrength(filter: FilterSelection?, onStrength: (String, Int) -> Unit, onGesture: (Boolean) -> Unit) {
    var changing by remember(filter?.id) { mutableStateOf(false) }
    val currentGesture by rememberUpdatedState(onGesture)
    DisposableEffect(filter?.id) { onDispose { if (changing) currentGesture(false) } }
    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(9.dp)) {
        val enabled = filter != null
        val labelColor = if (enabled) StudioColors.Ink else StudioColors.Muted
        Text("强度", color = labelColor, fontSize = 13.sp, lineHeight = 18.sp)
        Slider(value = filter?.strength?.toFloat() ?: 0f, enabled = enabled, valueRange = 0f..100f,
            onValueChange = { value ->
                if (filter != null) {
                    if (!changing) {
                        changing = true
                        currentGesture(true)
                    }
                    onStrength(filter.id, value.roundToInt())
                }
            }, onValueChangeFinished = {
                if (changing) {
                    changing = false
                    currentGesture(false)
                }
            }, modifier = Modifier.weight(1f).semantics { contentDescription = "强度" },
            thumb = {
                Box(Modifier.size(17.dp).shadow(1.dp, CircleShape)
                    .background(if (enabled) Color.White else StudioColors.Track, CircleShape)
                    .border(1.dp, StudioColors.Line, CircleShape))
            }, track = { state -> FilterStrengthTrack(state.value, enabled) },
        )
        Box(Modifier.widthIn(min = 25.dp), contentAlignment = Alignment.CenterEnd) {
            Text(filter?.strength?.toString() ?: "—", fontFamily = FontFamily.Monospace,
                color = if (enabled) StudioColors.Accent else StudioColors.Muted, fontSize = 13.sp, lineHeight = 18.sp)
        }
    }
}

@Composable
private fun FilterStrengthTrack(value: Float, enabled: Boolean) {
    val track = StudioColors.Track.copy(alpha = if (enabled) 1f else .55f)
    val accent = StudioColors.Accent
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    ComposeCanvas(Modifier.fillMaxWidth().height(3.dp)) {
        val left = Offset(0f, center.y)
        val right = Offset(size.width, center.y)
        val width = 3.dp.toPx()
        drawLine(track, left, right, width, StrokeCap.Round)
        if (enabled && value > 0f) {
            val fraction = value / 100f
            val progress = if (rtl) 1f - fraction else fraction
            drawLine(accent, if (rtl) right else left, Offset(size.width * progress, center.y), width,
                StrokeCap.Round)
        }
    }
}

internal class FilterPreviews(private val sample: Bitmap, private val luts: CubeLuts) {
    private val previews = LruCache<String, Bitmap>(32)
    private val renders = Semaphore(2)

    fun cached(id: String): Bitmap? = previews.get(id)

    suspend fun load(id: String): Bitmap? = renders.withPermit {
        cached(id) ?: withContext(Dispatchers.IO) {
            val preview = sample.copy(Bitmap.Config.ARGB_8888, true) ?: return@withContext null
            if (luts.apply(preview, FilterSelection(id, 100))) {
                previews.put(id, preview)
                preview
            } else {
                preview.recycle()
                null
            }
        }
    }
}

internal suspend fun buildFilterSample(source: Bitmap, geometry: PhotoGeometry): Bitmap =
    withContext(Dispatchers.Default) {
        val framed = PhotoGeometryRenderer.render(source, geometry)
        try {
            val sample = Bitmap.createBitmap(128, 128, Bitmap.Config.ARGB_8888)
            val size = minOf(framed.width, framed.height)
            val x = (framed.width - size) / 2
            val y = (framed.height - size) / 2
            Canvas(sample).drawBitmap(framed, Rect(x, y, x + size, y + size),
                Rect(0, 0, sample.width, sample.height), Paint(Paint.FILTER_BITMAP_FLAG))
            sample
        } finally {
            if (framed !== source) framed.recycle()
        }
    }
