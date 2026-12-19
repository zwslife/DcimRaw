package com.dcimgallery.raw.data.scan

import com.dcimgallery.raw.data.db.PhotoEntity
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import java.util.Locale

internal data class TimelineDay(
    val date: LocalDate,
    val photos: List<PhotoEntity>,
    val cities: List<String>,
    val displayCities: List<String>,
    val highlight: Boolean,
) {
    val covers: List<PhotoEntity> get() = photos.take(4)
    val extraCount: Int get() = (photos.size - 4).coerceAtLeast(0)
    val locationSummary: String get() = displayCities.joinToString(" · ")
}

internal data class TimelineMonthSection(
    val yearMonth: YearMonth,
    val days: List<TimelineDay>,
    val photoCount: Int,
    val cityCount: Int,
)

internal data class TimelineYearOption(
    val year: Int,
    val dayCount: Int,
    val photoCount: Int,
)

internal data class TimelineCityOption(
    val city: String,
    val displayName: String,
    val photoCount: Int,
)

internal data class TimelineFilter(
    val year: Int? = null,
    val city: String? = null,
) {
    val active: Boolean get() = year != null || city != null
}

internal data class GalleryTimelineState(
    val sections: List<TimelineMonthSection> = emptyList(),
    val years: List<TimelineYearOption> = emptyList(),
    val cities: List<TimelineCityOption> = emptyList(),
    val filter: TimelineFilter = TimelineFilter(),
    val totalPhotoCount: Int = 0,
    val totalDayCount: Int = 0,
    val loadingCities: Boolean = false,
    val loaded: Boolean = false,
)

internal val UnknownTimelineDate: LocalDate = LocalDate.of(1970, 1, 1)

internal fun PhotoEntity.timelineDate(zone: ZoneId = ZoneId.systemDefault()): LocalDate {
    val millis = captureTimeMillis?.takeIf { it > 0L } ?: takenAt
    return if (millis > 0L) Instant.ofEpochMilli(millis).atZone(zone).toLocalDate() else UnknownTimelineDate
}

internal fun shortCityDisplayName(city: String): String {
    val trimmed = city.trim()
    return if (trimmed.length >= 3 && trimmed.endsWith("市")) trimmed.dropLast(1) else trimmed
}

internal fun formatTimelineDayLabel(date: LocalDate, today: LocalDate): String = when {
    date == UnknownTimelineDate -> "未知日期"
    date == today -> "${date.monthValue}月${date.dayOfMonth}日"
    date == today.minusDays(1) -> "昨天"
    else -> "${date.monthValue}月${date.dayOfMonth}日"
}

internal fun formatTimelineDetailTitle(date: LocalDate): String =
    if (date == UnknownTimelineDate) "未知日期"
    else "${date.year}年${date.monthValue}月${date.dayOfMonth}日 · ${chineseWeekday(date.dayOfWeek)}"

internal fun chineseWeekday(dayOfWeek: DayOfWeek): String = when (dayOfWeek) {
    DayOfWeek.MONDAY -> "周一"
    DayOfWeek.TUESDAY -> "周二"
    DayOfWeek.WEDNESDAY -> "周三"
    DayOfWeek.THURSDAY -> "周四"
    DayOfWeek.FRIDAY -> "周五"
    DayOfWeek.SATURDAY -> "周六"
    DayOfWeek.SUNDAY -> "周日"
}

internal fun buildGalleryTimeline(
    photos: List<PhotoEntity>,
    photoCities: Map<String, String>,
    filter: TimelineFilter = TimelineFilter(),
    today: LocalDate = LocalDate.now(),
    zone: ZoneId = ZoneId.systemDefault(),
    loadingCities: Boolean = false,
): GalleryTimelineState {
    if (photos.isEmpty()) {
        return GalleryTimelineState(filter = TimelineFilter(), loadingCities = loadingCities, loaded = true)
    }

    val photoDates = HashMap<String, LocalDate>(photos.size)
    val yearDays = mutableMapOf<Int, MutableSet<LocalDate>>()
    val yearPhotoCounts = mutableMapOf<Int, Int>()
    val allDates = HashSet<LocalDate>()

    for (photo in photos) {
        val date = photo.timelineDate(zone)
        photoDates[photo.uri] = date
        allDates.add(date)
        if (date != UnknownTimelineDate) {
            yearDays.getOrPut(date.year) { HashSet() }.add(date)
            yearPhotoCounts[date.year] = (yearPhotoCounts[date.year] ?: 0) + 1
        }
    }

    val years = yearPhotoCounts.entries
        .sortedByDescending { it.key }
        .map { (year, count) -> TimelineYearOption(year, yearDays[year]?.size ?: 0, count) }

    val effectiveYear = filter.year?.takeIf { year -> years.any { it.year == year } }

    // City options reflect the active year scope so users only see reachable cities.
    val cityCounts = mutableMapOf<String, Int>()
    for (photo in photos) {
        val date = photoDates[photo.uri] ?: continue
        if (effectiveYear != null && date.year != effectiveYear) continue
        val city = photoCities[photo.uri] ?: continue
        cityCounts[city] = (cityCounts[city] ?: 0) + 1
    }
    val cities = cityCounts.entries
        .sortedWith(compareByDescending<Map.Entry<String, Int>> { it.value }.thenBy { it.key.lowercase(Locale.ROOT) })
        .map { (city, count) -> TimelineCityOption(city, shortCityDisplayName(city), count) }

    val effectiveCity = filter.city?.takeIf { selected -> cityCounts.containsKey(selected) }
    val effectiveFilter = TimelineFilter(year = effectiveYear, city = effectiveCity)

    val dayBuckets = LinkedHashMap<LocalDate, MutableList<PhotoEntity>>()
    for (photo in photos) {
        val date = photoDates[photo.uri] ?: continue
        if (effectiveYear != null && date.year != effectiveYear) continue
        if (effectiveCity != null && photoCities[photo.uri] != effectiveCity) continue
        dayBuckets.getOrPut(date) { ArrayList() }.add(photo)
    }

    val orderedDays = dayBuckets.entries
        .sortedByDescending { (date, _) -> date }
        .map { (date, items) ->
            val rawCities = LinkedHashSet<String>()
            for (item in items) {
                photoCities[item.uri]?.let { rawCities.add(it) }
            }
            val cityList = rawCities.toList()
            val displayList = cityList.map(::shortCityDisplayName).distinct()
            TimelineDay(
                date = date,
                photos = items,
                cities = cityList,
                displayCities = displayList,
                highlight = date == today || displayList.size >= 2,
            )
        }

    val monthBuckets = LinkedHashMap<YearMonth, MutableList<TimelineDay>>()
    for (day in orderedDays) {
        val ym = YearMonth.from(day.date)
        monthBuckets.getOrPut(ym) { ArrayList() }.add(day)
    }

    val sections = monthBuckets.entries.map { (ym, days) ->
        val distinctCities = LinkedHashSet<String>()
        var count = 0
        for (day in days) {
            count += day.photos.size
            distinctCities.addAll(day.cities)
        }
        TimelineMonthSection(
            yearMonth = ym,
            days = days,
            photoCount = count,
            cityCount = distinctCities.size,
        )
    }

    return GalleryTimelineState(
        sections = sections,
        years = years,
        cities = cities,
        filter = effectiveFilter,
        totalPhotoCount = photos.size,
        totalDayCount = allDates.size,
        loadingCities = loadingCities,
        loaded = true,
    )
}

internal fun filterTimelineDayPhotos(
    photos: List<PhotoEntity>,
    photoCities: Map<String, String>,
    date: LocalDate,
    cityFilter: String?,
    zone: ZoneId = ZoneId.systemDefault(),
): List<PhotoEntity> = photos.filter { photo ->
    photo.timelineDate(zone) == date && (cityFilter == null || photoCities[photo.uri] == cityFilter)
}
