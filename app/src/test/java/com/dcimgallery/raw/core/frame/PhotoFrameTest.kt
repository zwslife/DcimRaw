package com.dcimgallery.raw.core.frame

import com.dcimgallery.raw.core.exif.ExifInfo
import com.dcimgallery.raw.core.tone.PhotoEditClipboard
import com.dcimgallery.raw.core.tone.PhotoEdits
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PhotoFrameTest {

    @Test
    fun catalogContainsTenCuratedFramesWithUniqueIds() {
        val frames = PhotoFrameCatalog.frames
        assertEquals(10, frames.size)
        assertEquals(10, frames.map { it.id }.toSet().size)
        assertEquals(3, PhotoFrameCatalog.byCategory(PhotoFrameCategory.EXIF).size)
        assertEquals(3, PhotoFrameCatalog.byCategory(PhotoFrameCategory.GALLERY).size)
        assertEquals(2, PhotoFrameCatalog.byCategory(PhotoFrameCategory.FILM).size)
        assertEquals(2, PhotoFrameCatalog.byCategory(PhotoFrameCategory.PAPER).size)
    }

    @Test
    fun selectionNormalizationClampsWidthAndCoercesCaptionMode() {
        val clamped = PhotoFrameSelection("polaroid-classic", widthScale = 3.0f, captionMode = PhotoFrameCaptionMode.FULL).normalized()
        assertEquals(MaxPhotoFrameWidthScale, clamped.widthScale, 0.0001f)
        // Polaroid only supports MINIMAL / HIDDEN, so FULL coerces to MINIMAL
        assertEquals(PhotoFrameCaptionMode.MINIMAL, clamped.captionMode)

        val low = PhotoFrameSelection("exif-gallery-white", widthScale = 0.1f, captionMode = PhotoFrameCaptionMode.FULL).normalized()
        assertEquals(MinPhotoFrameWidthScale, low.widthScale, 0.0001f)
        assertEquals(PhotoFrameCaptionMode.FULL, low.captionMode)
    }

    @Test
    fun dynamicExifParsesCameraDeduplicationDatesAndBrandColors() {
        val exif = PhotoFrameExif.from(
            ExifInfo(
                dateTimeText = "2026年12月9日 15:42",
                camera = "Canon Canon EOS R5",
                lens = "RF 50mm F1.2L USM",
                focal = "50mm",
                aperture = "f/1.4",
                exposure = "1/640s",
                iso = "ISO 100",
            ),
        )
        assertTrue(exif.hasCameraSpecs)
        assertEquals("CANON EOS R5", exif.camera)
        assertEquals("50mm  f/1.4  1/640s  ISO 100", exif.exposureSummary)
        assertEquals("2026.12.09 · 15:42", exif.dateLine)
        assertEquals("Dec 09, 2026", exif.shortDate)
        assertEquals("26 12 09", exif.filmDate)
        assertEquals(0xFFD62828.toInt(), exif.accentDotColor)

        val sony = PhotoFrameExif.from(ExifInfo(camera = "SONY ILCE-7RM5"))
        assertEquals(0xFFE07A2F.toInt(), sony.accentDotColor)

        val empty = PhotoFrameExif.from(null)
        assertFalse(empty.hasCameraSpecs)
        assertEquals("", empty.exposureSummary)
        assertTrue(empty.dateLine.isNotBlank())
    }

    @Test
    fun metricsPreservePhotoDimensionsAndScaleMonotonically() {
        for (spec in PhotoFrameCatalog.frames) {
            val base = PhotoFrameRenderer.computeMetrics(
                1000f, 1250f,
                PhotoFrameSelection(spec.id, 1.0f, spec.captionModes.first()),
            )
            val wide = PhotoFrameRenderer.computeMetrics(
                1000f, 1250f,
                PhotoFrameSelection(spec.id, 1.5f, spec.captionModes.first()),
            )
            assertEquals(1000f, base.photoWidth, 0.01f)
            assertEquals(1250f, base.photoHeight, 0.01f)
            assertTrue("Total width should grow for ${spec.id}", wide.totalWidth > base.totalWidth)
            assertTrue("Total height should grow for ${spec.id}", wide.totalHeight > base.totalHeight)
        }

        val filmLand = PhotoFrameRenderer.computeMetrics(1500f, 1000f, PhotoFrameSelection("film-cinema-35mm"))
        val filmPort = PhotoFrameRenderer.computeMetrics(1000f, 1500f, PhotoFrameSelection("film-cinema-35mm"))
        assertTrue(filmLand.horizontalTrack)
        assertFalse(filmPort.horizontalTrack)
    }

    @Test
    fun clipboardPreservesPhotoFrameSelection() {
        val clipboard = PhotoEditClipboard()
        val frame = PhotoFrameSelection("exif-darkroom-black", 1.2f, PhotoFrameCaptionMode.MINIMAL)
        clipboard.copy(PhotoEdits(frame = frame))
        val pasted = clipboard.paste()
        assertNotNull(pasted)
        assertEquals(frame, pasted!!.frame)
    }
}
