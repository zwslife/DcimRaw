package com.dcimgallery.raw.ui

import android.text.format.Formatter
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.dcimgallery.raw.core.media.videoTime
import com.dcimgallery.raw.core.raw.PhotoFileType
import com.dcimgallery.raw.data.db.PhotoEntity
import com.dcimgallery.raw.data.db.isVideo
import java.util.Locale

internal data class MediaDetails(
    val format: String,
    val file: List<Pair<String, String>>,
    val camera: List<Pair<String, String>>,
)

internal fun mediaDetails(
    photo: PhotoEntity, capture: PhotoCaptureInfo?, locationAccess: Boolean, fileType: PhotoFileType,
    videoDuration: Int, videoSize: IntSize?,
): MediaDetails {
    val exif = capture?.exif
    val extension = photo.displayName.substringAfterLast('.', "").uppercase(Locale.ROOT)
    val format = when {
        photo.isVideo -> extension
        fileType == PhotoFileType.JPEG -> "JPEG"
        fileType == PhotoFileType.CR3 -> "CR3"
        else -> extension
    }
    fun fields(vararg rows: Pair<String, String?>) = rows.mapNotNull { (label, value) ->
        value?.takeIf { it.isNotBlank() }?.let { label to it }
    }
    val size = if (photo.isVideo) videoSize else exif?.let { IntSize(it.imageWidth, it.imageHeight) }
    val duration = if (photo.isVideo) photo.videoDurationMs?.takeIf { it > 0 }
        ?: videoDuration.toLong().takeIf { it > 0 } else null
    val file = fields(
        "拍摄时间" to exif?.dateTimeText,
        "拍摄地点" to capture?.place?.takeIf { !photo.isVideo && (photo.source != "local" || locationAccess) },
        "时长" to duration?.let(::videoTime),
        "分辨率" to size?.takeIf { it.width > 0 && it.height > 0 }?.let { "${it.width} × ${it.height}" },
    )
    val camera = if (photo.isVideo || exif == null) emptyList() else fields(
        "相机" to exif.camera, "镜头" to exif.lens, "光圈" to exif.aperture, "快门" to exif.exposure,
        "感光度" to exif.iso, "焦距" to exif.focal, "闪光灯" to exif.flash, "白平衡" to exif.whiteBalance,
    )
    return MediaDetails(format, file, camera)
}

@Composable
internal fun MediaInfoSheet(
    photo: PhotoEntity, capture: PhotoCaptureInfo?, locationAccess: Boolean, fileType: PhotoFileType,
    videoDuration: Int, videoSize: IntSize?, onDismiss: () -> Unit,
) {
    val details = mediaDetails(photo, capture, locationAccess, fileType, videoDuration, videoSize)
    GallerySheet(if (photo.isVideo) "视频信息" else "照片信息", onDismiss) { close ->
        Column(Modifier.fillMaxWidth().background(AlbumSurface, RoundedCornerShape(16.dp)).padding(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                AlbumThumbnail(photo, Modifier.size(52.dp).clip(RoundedCornerShape(10.dp)).background(AlbumPaper), 160)
                Column(Modifier.weight(1f)) {
                    Text(photo.displayName, fontWeight = FontWeight.SemiBold, fontSize = 16.sp, lineHeight = 21.sp,
                        color = AlbumInk, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    val bytes = photo.sizeBytes.takeIf { it > 0 }?.let { Formatter.formatShortFileSize(LocalContext.current, it) }
                    val summary = listOfNotNull(details.format.takeIf { it.isNotBlank() }, bytes).joinToString("  ·  ")
                    if (summary.isNotEmpty()) Text(summary, color = AlbumMuted, fontSize = 13.sp, lineHeight = 20.sp)
                }
            }
            if (capture == null || details.file.isNotEmpty()) {
                Spacer(Modifier.padding(vertical = 12.dp).fillMaxWidth().height(1.dp).background(AlbumMuted.copy(alpha = .15f)))
                if (capture == null) Text("读取中…", color = AlbumMuted, fontSize = 14.sp)
                InfoRows(details.file)
            }
        }
        if (details.camera.isNotEmpty()) {
            Spacer(Modifier.height(12.dp))
            Column(Modifier.fillMaxWidth().background(AlbumSurface, RoundedCornerShape(16.dp)).padding(14.dp)) {
                InfoRows(details.camera)
            }
        }
        Spacer(Modifier.height(16.dp))
        GallerySheetButton("关闭") { close(onDismiss) }
    }
}

@Composable
private fun InfoRows(rows: List<Pair<String, String>>) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        rows.forEach { (label, value) ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                Text(label, color = AlbumMuted, fontSize = 14.sp, lineHeight = 21.sp)
                Text(value, Modifier.weight(1f), color = AlbumInk, fontSize = 14.sp, lineHeight = 21.sp,
                    textAlign = TextAlign.End, fontWeight = FontWeight.Medium)
            }
        }
    }
}
