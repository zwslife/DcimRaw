package com.dcimgallery.raw.ui

import android.content.Context
import android.net.Uri
import android.util.LruCache
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.State
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.platform.LocalContext
import com.dcimgallery.raw.core.coil.hasRawName
import com.dcimgallery.raw.core.exif.ExifReader
import com.dcimgallery.raw.core.exif.ExifInfo
import com.dcimgallery.raw.core.exif.PhotoPlaceIndex
import com.dcimgallery.raw.core.raw.PhotoFileType
import com.dcimgallery.raw.core.raw.PhotoFormatProbe
import com.dcimgallery.raw.data.db.PhotoEntity
import com.dcimgallery.raw.data.db.isVideo
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.withContext

internal data class GalleryCaptureSummary(val date: String = "", val place: String = "")

private data class GalleryCapture(val date: LocalDate?, val city: String?)
@OptIn(ExperimentalCoroutinesApi::class)
internal val CaptureWorkers = Dispatchers.IO.limitedParallelism(2)
private val CaptureDateFormat = DateTimeFormatter.ofPattern("uuuu年M月d日", Locale.CHINA)

@Composable
internal fun rememberGalleryCaptureSummary(
    photos: List<PhotoEntity>,
    grid: LazyGridState,
    headerBottom: Int,
    originalMedia: Boolean,
    localSource: Boolean,
): State<GalleryCaptureSummary> {
    val context = LocalContext.current.applicationContext
    val cache = remember(context, originalMedia) { LruCache<PhotoEntity, GalleryCapture>(512) }
    val source = if (localSource) "local" else "external"
    // A source or permission change should never show metadata from the previous source.
    return key(localSource, originalMedia) {
        produceState(GalleryCaptureSummary(), photos, grid, headerBottom, cache) {
            if (photos.isEmpty()) {
                value = GalleryCaptureSummary()
                return@produceState
            }
            snapshotFlow {
                val layout = grid.layoutInfo
                layout.visibleItemsInfo.mapNotNull { tile ->
                    val top = tile.offset.y + layout.beforeContentPadding
                    if (top + tile.size.height <= headerBottom || top >= layout.viewportSize.height) null
                    else photos.getOrNull(tile.index)?.takeIf { it.uri == tile.key && it.source == source }
                }
            }.collectLatest { visible ->
                if (visible.isEmpty()) return@collectLatest
                val cached = visible.map(cache::get)
                val captures = if (cached.none { it == null }) cached.filterNotNull() else withContext(CaptureWorkers) {
                    visible.mapIndexed { index, photo ->
                        async {
                            cached[index] ?: cache.get(photo) ?: readGalleryCapture(context, photo, originalMedia)
                                .also { cache.put(photo, it) }
                        }
                    }.awaitAll()
                }
                value = summarize(captures, LocalDate.now())
            }
        }
    }
}

private suspend fun readGalleryCapture(context: Context, photo: PhotoEntity, originalMedia: Boolean): GalleryCapture {
    if (photo.isVideo) {
        val day = photo.takenAt.takeIf { it > 0 }?.captureDay()
        return GalleryCapture(day, null)
    }
    val exif = readGalleryExif(context, photo, originalMedia)
    val date = parseCaptureDay(exif?.dateTimeText) ?: photo.captureTimeMillis?.captureDay()
        ?: if (photo.source == "local") parseCaptureDay(ExifReader.readMediaCaptureDate(context, Uri.parse(photo.uri))) else null
    val city = exif?.coordinates?.let { PhotoPlaceIndex.label(context, it, includeDistrict = false) }
    return GalleryCapture(date, city)
}

internal suspend fun readGalleryCaptureDay(context: Context, photo: PhotoEntity): LocalDate? {
    photo.captureTimeMillis?.let { return it.captureDay() }
    if (!photo.isVideo) parseCaptureDay(readGalleryExif(context, photo, false)?.dateTimeText)?.let { return it }
    return if (photo.source == "local") parseCaptureDay(ExifReader.readMediaCaptureDate(context, Uri.parse(photo.uri))) else null
}

internal fun Long.captureDay(): LocalDate = Instant.ofEpochMilli(this).atZone(ZoneId.systemDefault()).toLocalDate()

private fun parseCaptureDay(text: String?): LocalDate? =
    text?.let { runCatching { LocalDate.parse(it.substringBefore(' '), CaptureDateFormat) }.getOrNull() }

private suspend fun readGalleryExif(context: Context, photo: PhotoEntity, originalMedia: Boolean): ExifInfo? {
    val uri = Uri.parse(photo.uri)
    val local = photo.source == "local"
    val type = if (photo.hasRawName()) PhotoFormatProbe.read(context, photo.uri, photo.sizeBytes, photo.lastModified)
        else PhotoFormatProbe.cached(photo.uri, photo.sizeBytes, photo.lastModified)
    return ExifReader.read(context, uri, type == PhotoFileType.CR3, originalMedia = local && originalMedia)
}

private fun summarize(captures: List<GalleryCapture>, today: LocalDate): GalleryCaptureSummary {
    val dates = captures.mapNotNull { it.date }
    val start = dates.minOrNull()
    val end = dates.maxOrNull()
    fun label(day: LocalDate): String = when {
        day == today -> "今天"
        day == today.minusDays(1) -> "昨天"
        day.year != today.year || start?.year != end?.year -> day.format(CaptureDateFormat)
        else -> "${day.monthValue}月${day.dayOfMonth}日"
    }
    val range = if (start == null || end == null) "" else if (start == end) label(start) else "${label(start)}至${label(end)}"
    return GalleryCaptureSummary(range, captures.mapNotNull { it.city }.distinct().joinToString("、"))
}
