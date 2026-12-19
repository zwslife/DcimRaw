package com.dcimgallery.raw.ui

import android.graphics.drawable.BitmapDrawable
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.painter.BitmapPainter
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import coil.compose.AsyncImagePainter
import coil.imageLoader
import com.dcimgallery.raw.core.coil.GalleryThumbnailBounds
import com.dcimgallery.raw.core.coil.galleryPhotoRevision
import com.dcimgallery.raw.core.coil.galleryThumbnail
import com.dcimgallery.raw.core.coil.preferQuick
import com.dcimgallery.raw.core.coil.quickThumbnail
import com.dcimgallery.raw.core.media.videoTime
import com.dcimgallery.raw.data.db.PhotoEntity
import com.dcimgallery.raw.data.db.isVideo
import com.dcimgallery.raw.data.scan.TimelineDay
import com.dcimgallery.raw.data.scan.UnknownTimelineDate
import com.dcimgallery.raw.data.scan.chineseWeekday
import com.dcimgallery.raw.data.scan.formatTimelineDayLabel
import com.dcimgallery.raw.ui.theme.LocalDarkAppearance
import java.time.LocalDate

private val TimelineGoldDeep = Color(0xFFE5A900)
private val TimelineFavoritePink = Color(0xFFFF6B72)

@Composable
internal fun TimelineDayEntry(
    day: TimelineDay,
    today: LocalDate,
    isLastInMonth: Boolean,
    scrolling: Boolean,
    thumbnailEdge: Int,
    favoriteUris: Set<String>,
    enabled: Boolean,
    onOpenDay: () -> Unit,
    onOpenPhoto: (PhotoEntity) -> Unit,
) {
    val dark = LocalDarkAppearance.current
    val railColor = if (dark) Color(0xFF3E3E44) else Color(0xFFD7D6CF)
    val lineColor = if (dark) Color(0xFF343438) else Color(0xFFE3E2DC)
    val countFill = if (dark) Color(0xFF323236) else Color(0xFFEFEFE9)
    val tileBackground = if (dark) Color(0xFF35353A) else Color(0xFFE5E5E0)
    val isToday = day.date == today
    val unknownDate = day.date == UnknownTimelineDate

    Row(
        Modifier
            .fillMaxWidth()
            .height(IntrinsicSize.Min)
            .padding(start = 14.dp, end = 16.dp, top = 4.dp, bottom = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        // Left vertical rail + date anchor
        Column(
            Modifier
                .width(36.dp)
                .fillMaxHeight()
                .padding(top = 4.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                text = if (unknownDate) "—" else "%02d".format(day.date.dayOfMonth),
                color = AlbumInk,
                fontSize = 17.sp,
                lineHeight = 19.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = (-0.4).sp,
                maxLines = 1,
            )
            Text(
                text = if (unknownDate) "未知" else chineseWeekday(day.date.dayOfWeek),
                color = AlbumMuted,
                fontSize = 10.5.sp,
                lineHeight = 13.sp,
                maxLines = 1,
            )
            Spacer(Modifier.height(7.dp))
            Box(
                Modifier
                    .size(if (day.highlight) 17.dp else 11.dp),
                contentAlignment = Alignment.Center,
            ) {
                if (day.highlight) {
                    Box(
                        Modifier
                            .size(17.dp)
                            .background(AlbumGold.copy(alpha = 0.28f), CircleShape),
                    )
                }
                Box(
                    Modifier
                        .size(if (day.highlight) 11.dp else 9.dp)
                        .background(if (day.highlight) AlbumGold else railColor, CircleShape)
                        .border(2.dp, AlbumPaper, CircleShape),
                )
            }
            Spacer(Modifier.height(4.dp))
            Box(
                Modifier
                    .width(1.5.dp)
                    .weight(1f)
                    .background(
                        if (isLastInMonth) {
                            Brush.verticalGradient(listOf(lineColor, Color.Transparent))
                        } else {
                            Brush.verticalGradient(listOf(lineColor, lineColor))
                        },
                        RoundedCornerShape(2.dp),
                    ),
            )
        }

        // Right journal card
        Column(
            Modifier
                .weight(1f)
                .shadow(
                    elevation = if (dark) 4.dp else 2.dp,
                    shape = RoundedCornerShape(22.dp),
                    ambientColor = Color(0x281D190E),
                    spotColor = Color(0x221D190E),
                )
                .clip(RoundedCornerShape(22.dp))
                .background(AlbumSurface)
                .padding(12.dp),
        ) {
            // Card header: click opens full-day grid
            Row(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .clickable(enabled = enabled, onClick = onOpenDay)
                    .padding(start = 2.dp, end = 2.dp, top = 1.dp, bottom = 10.dp),
                verticalAlignment = Alignment.Top,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Column(Modifier.weight(1f)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Text(
                            text = formatTimelineDayLabel(day.date, today),
                            color = AlbumInk,
                            fontSize = 15.sp,
                            lineHeight = 19.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        if (isToday) {
                            Text(
                                text = "今天",
                                color = AlbumAccentInk,
                                fontSize = 10.5.sp,
                                lineHeight = 13.sp,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier
                                    .background(AlbumGold, CircleShape)
                                    .padding(horizontal = 6.dp, vertical = 1.5.dp),
                            )
                        }
                    }
                    if (day.locationSummary.isNotEmpty()) {
                        Spacer(Modifier.height(4.dp))
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            StudioIcon(StudioSymbol.AlbumLocation, Modifier.size(13.dp), tint = TimelineGoldDeep)
                            Text(
                                text = day.locationSummary,
                                color = AlbumMuted,
                                fontSize = 12.5.sp,
                                lineHeight = 16.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
                Row(
                    Modifier
                        .background(countFill, CircleShape)
                        .padding(start = 10.dp, end = 7.dp, top = 4.dp, bottom = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    Text(
                        text = "${day.photos.size} 项",
                        color = AlbumMuted,
                        fontSize = 12.sp,
                        lineHeight = 15.sp,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                    )
                    StudioIcon(StudioSymbol.ChevronRight, Modifier.size(13.dp), tint = AlbumMuted)
                }
            }

            // Adaptive 1 / 2 / 3 / 4+ photo collage
            TimelineCollage(
                covers = day.covers,
                extraCount = day.extraCount,
                scrolling = scrolling,
                thumbnailEdge = thumbnailEdge,
                favoriteUris = favoriteUris,
                tileBackground = tileBackground,
                enabled = enabled,
                onOpenPhoto = onOpenPhoto,
                onOpenDay = onOpenDay,
            )
        }
    }
}

@Composable
private fun TimelineCollage(
    covers: List<PhotoEntity>,
    extraCount: Int,
    scrolling: Boolean,
    thumbnailEdge: Int,
    favoriteUris: Set<String>,
    tileBackground: Color,
    enabled: Boolean,
    onOpenPhoto: (PhotoEntity) -> Unit,
    onOpenDay: () -> Unit,
) {
    val gap = 3.dp
    val shape = RoundedCornerShape(14.dp)
    when (covers.size) {
        0 -> Unit
        1 -> {
            TimelinePhotoTile(
                photo = covers[0],
                edge = thumbnailEdge,
                scrolling = scrolling,
                favorite = covers[0].uri in favoriteUris,
                extraCount = 0,
                background = tileBackground,
                enabled = enabled,
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(1.6f)
                    .clip(shape),
                onClick = { onOpenPhoto(covers[0]) },
            )
        }
        2 -> {
            Row(
                Modifier
                    .fillMaxWidth()
                    .clip(shape),
                horizontalArrangement = Arrangement.spacedBy(gap),
            ) {
                for (photo in covers) {
                    TimelinePhotoTile(
                        photo = photo,
                        edge = thumbnailEdge,
                        scrolling = scrolling,
                        favorite = photo.uri in favoriteUris,
                        extraCount = 0,
                        background = tileBackground,
                        enabled = enabled,
                        modifier = Modifier
                            .weight(1f)
                            .aspectRatio(0.95f),
                        onClick = { onOpenPhoto(photo) },
                    )
                }
            }
        }
        3 -> {
            Row(
                Modifier
                    .fillMaxWidth()
                    .height(192.dp)
                    .clip(shape),
                horizontalArrangement = Arrangement.spacedBy(gap),
            ) {
                TimelinePhotoTile(
                    photo = covers[0],
                    edge = thumbnailEdge,
                    scrolling = scrolling,
                    favorite = covers[0].uri in favoriteUris,
                    extraCount = 0,
                    background = tileBackground,
                    enabled = enabled,
                    modifier = Modifier
                        .weight(1.35f)
                        .fillMaxHeight(),
                    onClick = { onOpenPhoto(covers[0]) },
                )
                Column(
                    Modifier
                        .weight(1f)
                        .fillMaxHeight(),
                    verticalArrangement = Arrangement.spacedBy(gap),
                ) {
                    for (idx in 1..2) {
                        val photo = covers[idx]
                        TimelinePhotoTile(
                            photo = photo,
                            edge = thumbnailEdge,
                            scrolling = scrolling,
                            favorite = photo.uri in favoriteUris,
                            extraCount = 0,
                            background = tileBackground,
                            enabled = enabled,
                            modifier = Modifier
                                .fillMaxWidth()
                                .weight(1f),
                            onClick = { onOpenPhoto(photo) },
                        )
                    }
                }
            }
        }
        else -> {
            // 4+ photos: left hero + right top wide + right bottom pair (last shows +N if extraCount > 0)
            Row(
                Modifier
                    .fillMaxWidth()
                    .height(184.dp)
                    .clip(shape),
                horizontalArrangement = Arrangement.spacedBy(gap),
            ) {
                TimelinePhotoTile(
                    photo = covers[0],
                    edge = thumbnailEdge,
                    scrolling = scrolling,
                    favorite = covers[0].uri in favoriteUris,
                    extraCount = 0,
                    background = tileBackground,
                    enabled = enabled,
                    modifier = Modifier
                        .weight(1.25f)
                        .fillMaxHeight(),
                    onClick = { onOpenPhoto(covers[0]) },
                )
                Column(
                    Modifier
                        .weight(2f)
                        .fillMaxHeight(),
                    verticalArrangement = Arrangement.spacedBy(gap),
                ) {
                    TimelinePhotoTile(
                        photo = covers[1],
                        edge = thumbnailEdge,
                        scrolling = scrolling,
                        favorite = covers[1].uri in favoriteUris,
                        extraCount = 0,
                        background = tileBackground,
                        enabled = enabled,
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f),
                        onClick = { onOpenPhoto(covers[1]) },
                    )
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .weight(1f),
                        horizontalArrangement = Arrangement.spacedBy(gap),
                    ) {
                        TimelinePhotoTile(
                            photo = covers[2],
                            edge = thumbnailEdge,
                            scrolling = scrolling,
                            favorite = covers[2].uri in favoriteUris,
                            extraCount = 0,
                            background = tileBackground,
                            enabled = enabled,
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight(),
                            onClick = { onOpenPhoto(covers[2]) },
                        )
                        TimelinePhotoTile(
                            photo = covers[3],
                            edge = thumbnailEdge,
                            scrolling = scrolling,
                            favorite = covers[3].uri in favoriteUris,
                            extraCount = extraCount,
                            background = tileBackground,
                            enabled = enabled,
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight(),
                            onClick = if (extraCount > 0) onOpenDay else ({ onOpenPhoto(covers[3]) }),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun TimelinePhotoTile(
    photo: PhotoEntity,
    edge: Int,
    scrolling: Boolean,
    favorite: Boolean,
    extraCount: Int,
    background: Color,
    enabled: Boolean,
    modifier: Modifier,
    onClick: () -> Unit,
) {
    val context = LocalContext.current
    val revision = galleryPhotoRevision(photo.uri)
    val full = remember(photo, edge, revision) { photo.galleryThumbnail(edge, revision) }
    val quick = remember(full) { full.quickThumbnail() }
    val request = remember(context, full, quick, scrolling) {
        val model = if (scrolling) full.preferQuick(context.imageLoader.memoryCache) else full
        model.request(context, quick)
    }

    Box(
        modifier
            .background(background)
            .clickable(enabled = enabled, onClick = onClick),
    ) {
        AsyncImage(
            model = request,
            contentDescription = photo.displayName,
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize(),
            transform = { state ->
                val bitmap = when (state) {
                    is AsyncImagePainter.State.Success -> (state.result.drawable as? BitmapDrawable)?.bitmap
                    is AsyncImagePainter.State.Loading -> context.imageLoader.memoryCache?.get(quick.memoryKey)?.bitmap
                    else -> null
                }
                val crop = bitmap?.let(GalleryThumbnailBounds::get)
                if (bitmap != null && crop != null) {
                    val painter = BitmapPainter(
                        bitmap.asImageBitmap(),
                        IntOffset(crop.left, crop.top),
                        IntSize(crop.width, crop.height),
                    )
                    when (state) {
                        is AsyncImagePainter.State.Success -> state.copy(painter = painter)
                        is AsyncImagePainter.State.Loading -> state.copy(painter = painter)
                        else -> state
                    }
                } else state
            },
        )
        if (extraCount > 0) {
            Box(
                Modifier
                    .fillMaxSize()
                    .background(Color(0x8A121214)),
                contentAlignment = Alignment.Center,
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        text = "+$extraCount",
                        color = Color.White,
                        fontSize = 18.sp,
                        lineHeight = 20.sp,
                        fontWeight = FontWeight.Bold,
                    )
                    Text(
                        text = "查看全部",
                        color = Color.White.copy(alpha = 0.88f),
                        fontSize = 10.sp,
                        lineHeight = 13.sp,
                        fontWeight = FontWeight.Medium,
                    )
                }
            }
        } else {
            if (favorite) {
                Box(
                    Modifier
                        .align(Alignment.TopStart)
                        .padding(6.dp)
                        .size(20.dp)
                        .background(Color(0x5C000000), CircleShape),
                    contentAlignment = Alignment.Center,
                ) {
                    StudioIcon(StudioSymbol.HeartFilled, Modifier.size(11.dp), tint = TimelineFavoritePink)
                }
            }
            if (photo.isVideo) {
                val duration = photo.videoDurationMs?.let(::videoTime).orEmpty()
                if (duration.isNotEmpty()) {
                    Text(
                        text = duration,
                        color = Color.White,
                        fontSize = 10.5.sp,
                        lineHeight = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier
                            .align(Alignment.BottomEnd)
                            .padding(6.dp)
                            .background(Color(0x8C000000), CircleShape)
                            .padding(horizontal = 6.dp, vertical = 2.dp),
                    )
                }
            }
        }
    }
}
