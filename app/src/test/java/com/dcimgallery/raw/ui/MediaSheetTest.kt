package com.dcimgallery.raw.ui

import androidx.compose.ui.unit.IntSize
import com.dcimgallery.raw.core.exif.ExifInfo
import com.dcimgallery.raw.core.raw.PhotoFileType
import com.dcimgallery.raw.data.db.PhotoEntity
import org.junit.Assert.*
import org.junit.Test

class MediaSheetTest {
    private val photo = PhotoEntity("test/1", "IMG.jpg", 10, 1, 1, "", "local")
    private val video = photo.copy(uri = "test/2", displayName = "Clip.mp4", videoMimeType = "video/mp4")
    private val capture = PhotoCaptureInfo(ExifInfo(camera = "Camera", lens = "  ", aperture = "f/2.0",
        imageWidth = 2000, imageHeight = 3000), "测试地点")

    @Test fun deletionPromptDistinguishesMixedAndPermanentSelections() {
        assertEquals("删除这张原片？", deletionTitle(listOf(photo), false))
        assertEquals("彻底删除这段视频？", deletionTitle(listOf(video), true))
        assertEquals("删除 2 项照片和视频？", deletionTitle(listOf(photo, video), false))
        assertEquals("彻底删除 2 张原片？", deletionTitle(listOf(photo, photo.copy(uri = "test/3")), true))
    }

    @Test fun photoOmitsMissingSettingsAndRespectsLocationPermission() {
        fun fields(allowed: Boolean) = mediaDetails(photo, capture, allowed, PhotoFileType.JPEG, 0, null)
        val details = fields(false)
        assertEquals("JPEG", details.format)
        assertEquals(listOf("分辨率" to "2000 × 3000"), details.file)
        assertEquals(listOf("相机" to "Camera", "光圈" to "f/2.0"), details.camera)
        assertEquals("测试地点", fields(true).file.toMap()["拍摄地点"])
    }

    @Test fun videoUsesOnlyVideoDimensionsAndFallsBackToPlayerDuration() {
        val details = mediaDetails(video, capture, true, PhotoFileType.UNKNOWN, 65999, IntSize(1280, 720))
        assertEquals("MP4", details.format)
        assertTrue(details.camera.isEmpty())
        assertEquals(listOf("时长" to "01:05", "分辨率" to "1280 × 720"), details.file)
        val pending = mediaDetails(video.copy(videoDurationMs = 4000), null, false, PhotoFileType.UNKNOWN, 0, IntSize.Zero)
        assertEquals(listOf("时长" to "00:04"), pending.file)
    }
}
