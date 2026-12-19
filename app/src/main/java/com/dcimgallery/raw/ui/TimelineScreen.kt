package com.dcimgallery.raw.ui

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.dcimgallery.raw.data.db.PhotoEntity
import com.dcimgallery.raw.data.scan.GalleryTimelineState
import com.dcimgallery.raw.data.scan.TimelineDay
import com.dcimgallery.raw.data.scan.TimelineMonthSection
import com.dcimgallery.raw.ui.theme.LocalDarkAppearance
import java.time.LocalDate
import java.time.YearMonth

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun TimelineScreen(
    state: GalleryTimelineState,
    listState: LazyListState,
    interactive: Boolean,
    thumbnailEdge: Int,
    scanning: Boolean,
    localSource: Boolean,
    directoryError: String?,
    favoriteUris: Set<String>,
    locationPermissionMissing: Boolean,
    onRequestLocation: () -> Unit,
    onOpenYearSheet: () -> Unit,
    onSelectCity: (String?) -> Unit,
    onResetFilters: () -> Unit,
    onRetryDirectory: () -> Unit,
    onChangeDir: () -> Unit,
    onOpenDay: (TimelineDay) -> Unit,
    onOpenPhoto: (TimelineDay, PhotoEntity) -> Unit,
    sourceControl: @Composable () -> Unit,
) {
    val dark = LocalDarkAppearance.current
    if (interactive) GallerySystemBars(dark, bright = dark, brightNavigation = dark)
    val safeBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    var fastScrolling by remember { mutableStateOf(false) }
    var bannerDismissed by remember(localSource) { mutableStateOf(false) }
    val today = remember { LocalDate.now() }

    val itemLabels = remember(state.sections) {
        buildList {
            for (section in state.sections) {
                val label = formatMonthLabel(section.yearMonth)
                add(label) // sticky header item
                repeat(section.days.size) { add(label) }
            }
        }
    }

    val allPhotosInTimeline = remember(state.sections) {
        state.sections.flatMap { section -> section.days.flatMap { it.covers } }
    }
    if (interactive && allPhotosInTimeline.isNotEmpty()) {
        PrefetchGalleryThumbnails(allPhotosInTimeline, thumbnailEdge, ahead = 16, behind = 6) {
            val visible = listState.layoutInfo.visibleItemsInfo
            val first = visible.minOfOrNull { it.index } ?: return@PrefetchGalleryThumbnails IntRange.EMPTY
            val approxStart = (first * 3).coerceIn(0, allPhotosInTimeline.lastIndex)
            val approxEnd = ((visible.maxOf { it.index } + 1) * 4).coerceIn(approxStart, allPhotosInTimeline.lastIndex)
            approxStart..approxEnd
        }
    }

    val scrolling = !interactive || fastScrolling || listState.isScrollInProgress
    val directoryProblem = directoryError.takeIf { !localSource }

    Box(Modifier.fillMaxSize().background(AlbumPaper)) {
        Column(
            Modifier
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal)),
        ) {
            // Header
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(start = 19.dp, end = 19.dp, top = 12.dp, bottom = 8.dp)
                    .heightIn(min = 46.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(
                    text = "时间轴",
                    modifier = Modifier.weight(1f),
                    fontSize = 33.sp,
                    lineHeight = 46.sp,
                    letterSpacing = (-1).sp,
                    fontWeight = FontWeight.Bold,
                    color = AlbumInk,
                    maxLines = 1,
                )
                sourceControl()
            }

            // Year + City filter chips row
            if (state.totalPhotoCount > 0) {
                TimelineFilterRow(
                    state = state,
                    enabled = interactive,
                    onOpenYearSheet = onOpenYearSheet,
                    onSelectCity = { city ->
                        onSelectCity(city)
                        listState.requestScrollToItem(0)
                    },
                )
            }

            // Gentle location permission prompt for local photos
            if (locationPermissionMissing && !bannerDismissed && state.totalPhotoCount > 0) {
                TimelineLocationBanner(
                    dark = dark,
                    enabled = interactive,
                    onGrant = onRequestLocation,
                    onDismiss = { bannerDismissed = true },
                )
            }

            // Body
            Box(Modifier.weight(1f).fillMaxWidth()) {
                when {
                    state.sections.isEmpty() && !state.loaded -> Unit
                    state.sections.isEmpty() -> {
                        TimelineEmptyState(
                            hasActiveFilter = state.filter.active,
                            scanning = scanning,
                            directoryProblem = directoryProblem,
                            onResetFilters = {
                                onResetFilters()
                                listState.requestScrollToItem(0)
                            },
                            onRetryDirectory = onRetryDirectory,
                            onChangeDir = onChangeDir,
                        )
                    }
                    else -> {
                        LazyColumn(
                            state = listState,
                            userScrollEnabled = interactive && !fastScrolling,
                            contentPadding = PaddingValues(bottom = safeBottom + GalleryHomeTabSpace + 12.dp),
                            modifier = Modifier.fillMaxSize(),
                        ) {
                            for (section in state.sections) {
                                stickyHeader(key = "month:${section.yearMonth}") {
                                    TimelineMonthHeader(section)
                                }
                                items(
                                    items = section.days,
                                    key = { day -> "day:${day.date}" },
                                ) { day ->
                                    TimelineDayEntry(
                                        day = day,
                                        today = today,
                                        isLastInMonth = day == section.days.last(),
                                        scrolling = scrolling,
                                        thumbnailEdge = thumbnailEdge,
                                        favoriteUris = favoriteUris,
                                        enabled = interactive,
                                        onOpenDay = { onOpenDay(day) },
                                        onOpenPhoto = { photo -> onOpenPhoto(day, photo) },
                                    )
                                }
                            }
                        }

                        TimelineFastScroller(
                            itemLabels = itemLabels,
                            listState = listState,
                            dark = dark,
                            top = 48.dp,
                            bottom = safeBottom + GalleryHomeTabSpace + 14.dp,
                            enabled = interactive,
                            onDraggingChanged = { fastScrolling = it },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun TimelineFilterRow(
    state: GalleryTimelineState,
    enabled: Boolean,
    onOpenYearSheet: () -> Unit,
    onSelectCity: (String?) -> Unit,
) {
    val dark = LocalDarkAppearance.current
    val dividerColor = if (dark) Color(0xFF343438) else Color(0xFFE3E2DC)
    val selectedBg = if (dark) AlbumGold else AlbumInk
    val selectedInk = if (dark) AlbumAccentInk else Color.White

    LazyRow(
        contentPadding = PaddingValues(horizontal = 18.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 2.dp, bottom = 10.dp),
    ) {
        item(key = "year-picker") {
            val yearSelected = state.filter.year != null
            val yearText = state.filter.year?.let { "${it}年" } ?: "全部年份"
            Row(
                Modifier
                    .height(34.dp)
                    .shadow(if (yearSelected) 0.dp else 1.dp, CircleShape)
                    .clip(CircleShape)
                    .background(if (yearSelected) selectedBg else AlbumSurface)
                    .then(if (yearSelected) Modifier else Modifier.border(1.dp, dividerColor, CircleShape))
                    .studioPressable(enabled = enabled, selected = yearSelected, onClick = onOpenYearSheet)
                    .padding(start = 12.dp, end = 9.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text(
                    text = yearText,
                    color = if (yearSelected) selectedInk else AlbumInk,
                    fontSize = 13.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                )
                StudioIcon(
                    StudioSymbol.ChevronRight,
                    Modifier.size(13.dp).rotate(90f),
                    tint = if (yearSelected) selectedInk else AlbumMuted,
                )
            }
        }

        if (state.cities.isNotEmpty()) {
            item(key = "divider") {
                Box(
                    Modifier
                        .padding(horizontal = 2.dp)
                        .width(1.dp)
                        .height(18.dp)
                        .background(dividerColor),
                )
            }
            item(key = "city-all") {
                val active = state.filter.city == null
                TimelineFilterChip(
                    label = "全部",
                    count = null,
                    selected = active,
                    selectedBg = selectedBg,
                    selectedInk = selectedInk,
                    enabled = enabled,
                    onClick = { onSelectCity(null) },
                )
            }
            items(state.cities, key = { "city:${it.city}" }) { city ->
                val active = state.filter.city == city.city
                TimelineFilterChip(
                    label = city.displayName,
                    count = city.photoCount,
                    selected = active,
                    selectedBg = selectedBg,
                    selectedInk = selectedInk,
                    enabled = enabled,
                    onClick = { onSelectCity(city.city) },
                )
            }
        }
    }
}

@Composable
private fun TimelineFilterChip(
    label: String,
    count: Int?,
    selected: Boolean,
    selectedBg: Color,
    selectedInk: Color,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    Row(
        Modifier
            .height(34.dp)
            .shadow(if (selected) 0.dp else 1.dp, CircleShape)
            .clip(CircleShape)
            .background(if (selected) selectedBg else AlbumSurface)
            .studioPressable(enabled = enabled, selected = selected, onClick = onClick)
            .padding(horizontal = 13.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        Text(
            text = label,
            color = if (selected) selectedInk else AlbumInk,
            fontSize = 13.5.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
        )
        if (count != null) {
            Text(
                text = "$count",
                color = (if (selected) selectedInk else AlbumMuted).copy(alpha = 0.72f),
                fontSize = 11.5.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
            )
        }
    }
}

@Composable
private fun TimelineLocationBanner(
    dark: Boolean,
    enabled: Boolean,
    onGrant: () -> Unit,
    onDismiss: () -> Unit,
) {
    val bg = if (dark) Color(0xFF2F2A1A) else Color(0xFFFFF8DC)
    val border = if (dark) Color(0xFF57491D) else Color(0xFFF3DF91)
    val ink = if (dark) Color(0xFFF5DC86) else Color(0xFF5C470B)

    Row(
        Modifier
            .fillMaxWidth()
            .padding(start = 18.dp, end = 18.dp, bottom = 10.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(bg)
            .border(1.dp, border, RoundedCornerShape(14.dp))
            .padding(start = 12.dp, end = 8.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        StudioIcon(StudioSymbol.AlbumLocation, Modifier.size(16.dp), tint = ink)
        Text(
            text = "授权读取照片位置，补齐城市足迹",
            color = ink,
            fontSize = 12.5.sp,
            lineHeight = 17.sp,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        Text(
            text = "去授权",
            color = AlbumAccentInk,
            fontSize = 12.sp,
            fontWeight = FontWeight.Bold,
            modifier = Modifier
                .clip(CircleShape)
                .background(AlbumGold)
                .clickable(enabled = enabled, onClick = onGrant)
                .padding(horizontal = 10.dp, vertical = 5.dp),
        )
        Box(
            Modifier
                .size(26.dp)
                .clip(CircleShape)
                .clickable(enabled = enabled, onClick = onDismiss),
            contentAlignment = Alignment.Center,
        ) {
            StudioIcon(StudioSymbol.X, Modifier.size(14.dp), label = "关闭提示", tint = ink.copy(alpha = 0.72f))
        }
    }
}

@Composable
private fun TimelineMonthHeader(section: TimelineMonthSection) {
    val meta = if (section.cityCount > 0) {
        "${section.days.size} 天 · ${section.cityCount} 城"
    } else {
        "${section.days.size} 天 · ${section.photoCount} 张"
    }
    Row(
        Modifier
            .fillMaxWidth()
            .background(AlbumPaper.copy(alpha = 0.94f))
            .padding(horizontal = 18.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(
            text = formatMonthTitle(section.yearMonth),
            color = AlbumInk,
            fontSize = 15.sp,
            fontWeight = FontWeight.Bold,
            letterSpacing = (-0.2).sp,
            maxLines = 1,
        )
        Text(
            text = meta,
            color = AlbumMuted,
            fontSize = 12.sp,
            maxLines = 1,
        )
    }
}

@Composable
private fun TimelineEmptyState(
    hasActiveFilter: Boolean,
    scanning: Boolean,
    directoryProblem: String?,
    onResetFilters: () -> Unit,
    onRetryDirectory: () -> Unit,
    onChangeDir: () -> Unit,
) {
    Box(Modifier.fillMaxSize().padding(horizontal = 24.dp), contentAlignment = Alignment.Center) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            StudioIcon(StudioSymbol.AlbumTimeline, Modifier.size(40.dp), tint = AlbumMuted)
            val headline = when {
                hasActiveFilter -> "没有符合条件的拍摄记录"
                directoryProblem != null -> directoryProblem
                scanning -> "正在整理拍摄时间轴…"
                else -> "当前来源还没有照片或视频"
            }
            Text(headline, color = AlbumInk, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
            if (hasActiveFilter) {
                Text("换个年份或城市试试，或清空筛选查看全部", color = AlbumMuted, fontSize = 13.sp)
                Spacer(Modifier.height(4.dp))
                Box(
                    Modifier
                        .clip(CircleShape)
                        .background(AlbumAccent)
                        .studioPressable(onClick = onResetFilters)
                        .padding(horizontal = 18.dp, vertical = 9.dp),
                ) {
                    Text("重置筛选", color = AlbumAccentInk, fontSize = 13.5.sp, fontWeight = FontWeight.Bold)
                }
            } else if (directoryProblem != null) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    StudioPillButton("重试", onRetryDirectory, enabled = !scanning)
                    StudioPillButton("重新授权", onChangeDir)
                }
            }
        }
    }
}

@Composable
internal fun TimelineYearSheet(
    state: GalleryTimelineState,
    onDismiss: () -> Unit,
    onPickYear: (Int?) -> Unit,
) {
    GallerySheet(title = "按年份筛选", onDismiss = onDismiss) { close ->
        TimelineYearOptionRow(
            label = "全部年份",
            meta = "${state.totalDayCount} 天 · ${state.totalPhotoCount} 张",
            selected = state.filter.year == null,
            onClick = { close { onPickYear(null); onDismiss() } },
        )
        for (option in state.years) {
            Spacer(Modifier.height(8.dp))
            TimelineYearOptionRow(
                label = "${option.year}年",
                meta = "${option.dayCount} 天 · ${option.photoCount} 张",
                selected = state.filter.year == option.year,
                onClick = { close { onPickYear(option.year); onDismiss() } },
            )
        }
        Spacer(Modifier.height(8.dp))
    }
}

@Composable
private fun TimelineYearOptionRow(
    label: String,
    meta: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(AlbumSurface)
            .studioPressable(selected = selected, onClick = onClick)
            .padding(horizontal = 15.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(
            text = label,
            color = AlbumInk,
            fontSize = 15.sp,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.weight(1f),
        )
        Text(
            text = meta,
            color = AlbumMuted,
            fontSize = 12.5.sp,
        )
        if (selected) {
            StudioIcon(StudioSymbol.Check, Modifier.size(18.dp), tint = Color(0xFFE5A900))
        }
    }
}

private fun formatMonthTitle(ym: YearMonth): String =
    if (ym.year == 1970 && ym.monthValue == 1) "未知日期" else "${ym.year}年 ${ym.monthValue}月"

private fun formatMonthLabel(ym: YearMonth): String =
    if (ym.year == 1970 && ym.monthValue == 1) "未知日期" else "${ym.year}年${ym.monthValue}月"
