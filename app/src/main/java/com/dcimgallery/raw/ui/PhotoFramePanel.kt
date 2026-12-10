package com.dcimgallery.raw.ui

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.dcimgallery.raw.core.frame.DefaultPhotoFrameWidthScale
import com.dcimgallery.raw.core.frame.MaxPhotoFrameWidthScale
import com.dcimgallery.raw.core.frame.MinPhotoFrameWidthScale
import com.dcimgallery.raw.core.frame.PhotoFrameAssets
import com.dcimgallery.raw.core.frame.PhotoFrameCaptionMode
import com.dcimgallery.raw.core.frame.PhotoFrameCatalog
import com.dcimgallery.raw.core.frame.PhotoFrameCategory
import com.dcimgallery.raw.core.frame.PhotoFrameExif
import com.dcimgallery.raw.core.frame.PhotoFrameRenderer
import com.dcimgallery.raw.core.frame.PhotoFrameSelection
import com.dcimgallery.raw.core.frame.PhotoFrameSpec
import com.dcimgallery.raw.ui.theme.EditorDarkroomPalette
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Async cached thumbnail builder for single-photo frame cards in the editor strip. */
internal class PhotoFramePreviewCache(
    private val sample: Bitmap,
    private val exif: PhotoFrameExif,
    private val assets: PhotoFrameAssets,
) {
    private val cache = ConcurrentHashMap<String, Bitmap>()

    fun cached(frameId: String): Bitmap? = cache[frameId]?.takeIf { !it.isRecycled }

    suspend fun load(spec: PhotoFrameSpec): Bitmap? {
        cached(spec.id)?.let { return it }
        return withContext(Dispatchers.Default) {
            runCatching {
                val defaultCaption = spec.captionModes.firstOrNull() ?: PhotoFrameCaptionMode.HIDDEN
                PhotoFrameRenderer.renderBitmap(
                    source = sample,
                    selection = PhotoFrameSelection(spec.id, DefaultPhotoFrameWidthScale, defaultCaption),
                    exif = exif,
                    assets = assets,
                    maxOutputEdge = 180,
                )
            }.getOrNull()?.also { bmp ->
                cache[spec.id] = bmp
            }
        }
    }
}

@Composable
internal fun PhotoFrameDeck(
    category: PhotoFrameCategory,
    selectedFrame: PhotoFrameSelection?,
    previewCache: PhotoFramePreviewCache?,
    onSelectFrame: (PhotoFrameSelection?) -> Unit,
    onGesture: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    val haptic = LocalHapticFeedback.current
    val activeSpec = remember(selectedFrame?.id) { PhotoFrameCatalog[selectedFrame?.id] }
    val choices = remember(category) { PhotoFrameCatalog.byCategory(category) }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(top = 6.dp, bottom = 6.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        // Fine-tune strip (Border width slider + dynamic EXIF/caption mode pill)
        if (selectedFrame != null && activeSpec != null) {
            val widthPercent = (selectedFrame.widthScale * 100f).roundToInt()
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    "宽度",
                    color = StudioColors.Muted,
                    fontSize = 11.5.sp,
                )
                Slider(
                    value = selectedFrame.widthScale,
                    onValueChange = { raw ->
                        onGesture(true)
                        val snapped = if (abs(raw - DefaultPhotoFrameWidthScale) <= 0.03f) {
                            if (abs(selectedFrame.widthScale - DefaultPhotoFrameWidthScale) > 0.005f) {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            }
                            DefaultPhotoFrameWidthScale
                        } else {
                            (raw * 50f).roundToInt() / 50f
                        }
                        onSelectFrame(selectedFrame.copy(widthScale = snapped))
                    },
                    onValueChangeFinished = { onGesture(false) },
                    valueRange = MinPhotoFrameWidthScale..MaxPhotoFrameWidthScale,
                    modifier = Modifier.weight(1f).height(26.dp),
                    colors = SliderDefaults.colors(
                        thumbColor = EditorDarkroomPalette.Accent,
                        activeTrackColor = EditorDarkroomPalette.Accent,
                        inactiveTrackColor = Color.White.copy(alpha = 0.16f),
                    ),
                )
                Text(
                    "${widthPercent}%",
                    color = EditorDarkroomPalette.Accent,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Medium,
                    modifier = Modifier.width(34.dp),
                )

                if (activeSpec.captionModes.isNotEmpty()) {
                    val mode = activeSpec.normalizeCaption(selectedFrame.captionMode)
                    val label = captionModeLabel(mode, activeSpec)
                    val isHidden = mode == PhotoFrameCaptionMode.HIDDEN
                    Box(
                        Modifier
                            .height(26.dp)
                            .studioPressable {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                onSelectFrame(selectedFrame.copy(captionMode = activeSpec.nextCaption(mode)))
                            }
                            .clip(RoundedCornerShape(999.dp))
                            .background(if (isHidden) Color.White.copy(alpha = 0.05f) else EditorDarkroomPalette.AccentDim)
                            .border(
                                1.dp,
                                if (isHidden) EditorDarkroomPalette.Hairline else EditorDarkroomPalette.Accent.copy(alpha = 0.55f),
                                RoundedCornerShape(999.dp),
                            )
                            .padding(horizontal = 10.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            label,
                            color = if (isHidden) StudioColors.Muted else EditorDarkroomPalette.Accent,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Medium,
                            maxLines = 1,
                        )
                    }
                }
            }
        }

        // Horizontal live mini-preview frame strip
        LazyRow(
            Modifier
                .fillMaxWidth()
                .heightIn(min = 82.dp)
                .selectableGroup(),
            contentPadding = PaddingValues(horizontal = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            item(key = "none") {
                FrameOptionCard(
                    name = "无相框",
                    selected = selectedFrame == null,
                    bitmap = null,
                    showExifBadge = false,
                ) {
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    onSelectFrame(null)
                }
            }
            items(choices, key = { it.id }) { spec ->
                var thumb by remember(previewCache, spec.id) { mutableStateOf(previewCache?.cached(spec.id)) }
                LaunchedEffect(previewCache, spec.id) {
                    if (thumb == null && previewCache != null) {
                        thumb = previewCache.load(spec)
                    }
                }
                val isSelected = selectedFrame?.id == spec.id
                FrameOptionCard(
                    name = spec.name,
                    selected = isSelected,
                    bitmap = thumb,
                    showExifBadge = spec.showExifBadge,
                ) {
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    val preservedWidth = selectedFrame?.widthScale ?: DefaultPhotoFrameWidthScale
                    val preservedCaption = spec.normalizeCaption(
                        selectedFrame?.captionMode ?: spec.captionModes.firstOrNull() ?: PhotoFrameCaptionMode.HIDDEN,
                    )
                    onSelectFrame(PhotoFrameSelection(spec.id, preservedWidth, preservedCaption))
                }
            }
        }
    }
}

@Composable
internal fun PhotoFrameCategoryBar(
    selected: PhotoFrameCategory,
    onSelect: (PhotoFrameCategory) -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = 12.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        PhotoFrameCategory.entries.forEach { cat ->
            val active = selected == cat
            Box(
                Modifier
                    .height(32.dp)
                    .studioPressable(selected = active) { onSelect(cat) }
                    .clip(RoundedCornerShape(999.dp))
                    .background(if (active) EditorDarkroomPalette.AccentDim else Color.White.copy(alpha = 0.05f))
                    .border(
                        1.dp,
                        if (active) EditorDarkroomPalette.Accent.copy(alpha = 0.65f) else EditorDarkroomPalette.Hairline,
                        RoundedCornerShape(999.dp),
                    )
                    .padding(horizontal = 13.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    cat.label,
                    color = if (active) EditorDarkroomPalette.Accent else StudioColors.Muted,
                    fontSize = 12.sp,
                    fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
                    maxLines = 1,
                )
            }
        }
    }
}

@Composable
private fun FrameOptionCard(
    name: String,
    selected: Boolean,
    bitmap: Bitmap?,
    showExifBadge: Boolean,
    onClick: () -> Unit,
) {
    Column(
        Modifier
            .width(64.dp)
            .studioPressable(selected = selected, onClick = onClick),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Box(
            Modifier
                .size(64.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(EditorDarkroomPalette.Card)
                .border(
                    width = if (selected) 1.5.dp else 1.dp,
                    color = if (selected) EditorDarkroomPalette.Accent else EditorDarkroomPalette.Hairline,
                    shape = RoundedCornerShape(10.dp),
                ),
            contentAlignment = Alignment.Center,
        ) {
            if (bitmap != null && !bitmap.isRecycled) {
                Image(
                    bitmap = bitmap.asImageBitmap(),
                    contentDescription = name,
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.fillMaxSize().padding(4.dp),
                )
            } else {
                StudioIcon(
                    symbol = if (name == "无相框") StudioSymbol.CircleOff else StudioSymbol.Frame,
                    modifier = Modifier.size(22.dp).alpha(0.7f),
                    label = name,
                    tint = if (selected) EditorDarkroomPalette.Accent else StudioColors.Muted,
                )
            }
            if (showExifBadge) {
                Box(
                    Modifier
                        .align(Alignment.TopEnd)
                        .padding(3.dp)
                        .clip(RoundedCornerShape(4.dp))
                        .background(Color(0xD209090B))
                        .border(0.5.dp, EditorDarkroomPalette.Accent.copy(alpha = 0.5f), RoundedCornerShape(4.dp))
                        .padding(horizontal = 3.dp, vertical = 1.dp),
                ) {
                    Text(
                        "EXIF",
                        color = EditorDarkroomPalette.Accent,
                        fontSize = 7.5.sp,
                        fontWeight = FontWeight.Bold,
                        lineHeight = 9.sp,
                    )
                }
            }
        }
        Text(
            name,
            color = if (selected) EditorDarkroomPalette.Accent else StudioColors.Muted,
            fontSize = 10.5.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

private fun captionModeLabel(mode: PhotoFrameCaptionMode, spec: PhotoFrameSpec): String = when (mode) {
    PhotoFrameCaptionMode.FULL -> "信息: 完整参数"
    PhotoFrameCaptionMode.MINIMAL ->
        if (spec.category == PhotoFrameCategory.EXIF || spec.category == PhotoFrameCategory.GALLERY) "信息: 极简"
        else "印记: 显示"
    PhotoFrameCaptionMode.HIDDEN -> "信息: 隐藏"
}
