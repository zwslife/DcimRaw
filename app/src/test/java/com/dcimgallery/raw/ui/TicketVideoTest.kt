package com.dcimgallery.raw.ui

import androidx.compose.ui.geometry.Offset
import com.dcimgallery.raw.data.db.PhotoEntity
import org.junit.Assert.*
import org.junit.Test

class TicketVideoTest {
    private val video = PhotoEntity("video/1", "sample.mp4", 1, 1, 1, "", "local",
        videoMimeType = "video/mp4", videoDurationMs = 65_999L)

    @Test fun ticketUsesMediaDurationAndOmitsUnavailableFields() {
        fun label(photo: PhotoEntity) = TicketLabel(Ticket(photo, 1), 2, "35mm")
        assertEquals("视频  ·  01:05", label(video).settings)
        assertEquals("视频", label(video.copy(videoDurationMs = null)).settings)
        assertEquals("视频", label(video.copy(videoDurationMs = 0)).settings)
        assertEquals("35mm", label(video.copy(videoMimeType = null)).settings)
    }

    @Test fun playbackAreaExcludesUpperPileAndTicketStub() {
        for (layout in listOf(TicketLayout(1080f, 2340f, 400f), TicketLayout(2340f, 1080f, 220f))) {
            val center = layout.width / 2
            assertTrue(Offset(center, layout.height * .445f) in layout.media)
            assertFalse(Offset(center, layout.peek / 2) in layout.media)
            assertFalse(Offset(center, layout.top + layout.h * .88f) in layout.media)
            assertFalse(Offset(0f, layout.media.center.y) in layout.media)
        }
    }
}
