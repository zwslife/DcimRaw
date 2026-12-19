package com.dcimgallery.raw.data.scan

import com.dcimgallery.raw.data.db.PhotoEntity
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.YearMonth
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GalleryTimelineTest {

    private val zone = ZoneId.of("Asia/Shanghai")
    private val today = LocalDate.of(2026, 12, 13)

    private fun millis(year: Int, month: Int, day: Int, hour: Int = 12, minute: Int = 0): Long =
        LocalDateTime.of(year, month, day, hour, minute).atZone(zone).toInstant().toEpochMilli()

    private fun photo(
        uri: String,
        takenAt: Long,
        captureTimeMillis: Long? = null,
        videoMimeType: String? = null,
    ) = PhotoEntity(
        uri = uri,
        displayName = uri.substringAfterLast('/'),
        sizeBytes = 1024L,
        lastModified = takenAt,
        takenAt = takenAt,
        folder = "DCIM",
        source = "local",
        videoMimeType = videoMimeType,
        captureTimeMillis = captureTimeMillis,
    )

    @Test
    fun groupsByCaptureTimePriorityAndPreservesNoLocationPhotos() {
        val photos = listOf(
            photo("p1", takenAt = millis(2026, 12, 13, 18), captureTimeMillis = millis(2026, 12, 13, 17)),
            photo("p2", takenAt = millis(2026, 12, 13, 16)),
            // File modified on Dec 13, but EXIF captureTimeMillis is Dec 12 -> must belong to Dec 12.
            photo("p3", takenAt = millis(2026, 12, 13, 10), captureTimeMillis = millis(2026, 12, 12, 20)),
            photo("p4", takenAt = millis(2026, 12, 6, 18)),
            photo("p5", takenAt = millis(2026, 12, 6, 9), videoMimeType = "video/mp4"),
        )
        val cities = mapOf(
            "p1" to "杭州市",
            "p2" to "杭州市",
            "p4" to "上海市",
            // p3 and p5 intentionally have no GPS city.
        )

        val state = buildGalleryTimeline(photos, cities, today = today, zone = zone)

        assertTrue(state.loaded)
        assertEquals(1, state.sections.size)
        val dec = state.sections.first()
        assertEquals(YearMonth.of(2026, 12), dec.yearMonth)
        assertEquals(5, dec.photoCount)
        assertEquals(2, dec.cityCount)
        assertEquals(3, dec.days.size)

        val day13 = dec.days[0]
        assertEquals(LocalDate.of(2026, 12, 13), day13.date)
        assertEquals(listOf("p1", "p2"), day13.photos.map { it.uri })
        assertEquals(listOf("杭州市"), day13.cities)
        assertEquals("杭州", day13.locationSummary)
        assertTrue(day13.highlight) // today

        val day12 = dec.days[1]
        assertEquals(LocalDate.of(2026, 12, 12), day12.date)
        assertEquals(listOf("p3"), day12.photos.map { it.uri })
        assertTrue(day12.cities.isEmpty())
        assertEquals("", day12.locationSummary)
        assertFalse(day12.highlight)

        val day6 = dec.days[2]
        assertEquals(listOf("p4", "p5"), day6.photos.map { it.uri })
        assertEquals("上海", day6.locationSummary)
    }

    @Test
    fun highlightsMultiCityDayAndFormatsCityNames() {
        val photos = listOf(
            photo("a", millis(2026, 10, 4, 18)),
            photo("b", millis(2026, 10, 4, 12)),
            photo("c", millis(2026, 10, 4, 9)),
            photo("d", millis(2026, 10, 4, 8)),
            photo("e", millis(2026, 10, 4, 7)),
        )
        val cities = mapOf(
            "a" to "上海市",
            "b" to "杭州市",
            "c" to "苏黎世",
            "d" to "杭州市",
        )

        val state = buildGalleryTimeline(photos, cities, today = today, zone = zone)
        val day = state.sections.single().days.single()

        assertTrue(day.highlight)
        assertEquals(listOf("上海市", "杭州市", "苏黎世"), day.cities)
        assertEquals("上海 · 杭州 · 苏黎世", day.locationSummary)
        assertEquals(4, day.covers.size)
        assertEquals(1, day.extraCount)
        assertEquals("市", shortCityDisplayName("市"))
        assertEquals("津市", shortCityDisplayName("津市"))
        assertEquals("北京", shortCityDisplayName("北京市"))
        assertEquals("苏黎世", shortCityDisplayName("苏黎世"))
    }

    @Test
    fun filtersByYearAndCityAndClearsStaleCityOnYearChange() {
        val photos = listOf(
            photo("y26_hz", millis(2026, 12, 13, 15)),
            photo("y26_sh", millis(2026, 12, 13, 10)),
            photo("y26_no_loc", millis(2026, 12, 13, 9)),
            photo("y25_zurich", millis(2025, 10, 2, 14)),
        )
        val cities = mapOf(
            "y26_hz" to "杭州市",
            "y26_sh" to "上海市",
            "y25_zurich" to "苏黎世",
        )

        // Filtering by Hangzhou in 2026 keeps only Hangzhou photos on that day.
        val filtered = buildGalleryTimeline(
            photos,
            cities,
            filter = TimelineFilter(year = 2026, city = "杭州市"),
            today = today,
            zone = zone,
        )
        assertEquals(TimelineFilter(year = 2026, city = "杭州市"), filtered.filter)
        assertEquals(listOf("y26_hz"), filtered.sections.single().days.single().photos.map { it.uri })
        assertEquals(listOf("y26_hz"), filterTimelineDayPhotos(photos, cities, LocalDate.of(2026, 12, 13), "杭州市", zone).map { it.uri })

        // Switching to 2025 when city was Hangzhou automatically drops the stale city filter.
        val switchedYear = buildGalleryTimeline(
            photos,
            cities,
            filter = TimelineFilter(year = 2025, city = "杭州市"),
            today = today,
            zone = zone,
        )
        assertEquals(2025, switchedYear.filter.year)
        assertNull(switchedYear.filter.city)
        assertEquals(listOf("苏黎世"), switchedYear.cities.map { it.city })
        assertEquals(listOf("y25_zurich"), switchedYear.sections.single().days.single().photos.map { it.uri })
    }

    @Test
    fun formatsDayLabelsAndDetailTitles() {
        assertEquals("12月13日", formatTimelineDayLabel(LocalDate.of(2026, 12, 13), today))
        assertEquals("昨天", formatTimelineDayLabel(LocalDate.of(2026, 12, 12), today))
        assertEquals("10月4日", formatTimelineDayLabel(LocalDate.of(2026, 10, 4), today))
        assertEquals("未知日期", formatTimelineDayLabel(UnknownTimelineDate, today))
        assertEquals("2026年12月13日 · 周日", formatTimelineDetailTitle(LocalDate.of(2026, 12, 13)))
    }
}
