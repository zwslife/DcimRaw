package com.dcimgallery.raw.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AlbumTransitionTest {
    @Test fun eachTileTakesOverOnlyAfterItsCoverLandsWithoutAnOpacityGap() {
        for (index in 0..3) {
            for (frame in 0..1000) {
                val time = frame / 1000f
                val tile = coverTileAlpha(time, index)
                val overlay = coverOverlayAlpha(time, index)
                if (tile > 0f) assertEquals(1f, coverProgress(time, index), .0001f)
                assertEquals(1f, overlay + (1f - overlay) * tile, .0001f)
            }
            assertEquals(0f, coverOverlayAlpha(1f, index), .0001f)
            assertEquals(1f, coverTileAlpha(1f, index), .0001f)
        }
    }

    @Test fun eachPhotoStartsInItsPocketAndEndsOnItsTile() {
        for (index in 0..3) {
            val samples = (0..100).map { coverProgress(it / 100f, index) }
            assertEquals(0f, samples.first(), .0001f)
            assertEquals(1f, samples.last(), .0001f)
            assertTrue(samples.zipWithNext().all { (a, b) -> a <= b })
            assertTrue(samples.all { it in 0f..1f })
        }
    }

    @Test fun heroLeadsAndTheMinisUnfoldInOrder() {
        assertTrue(coverProgress(.04f, 0) > 0f)
        assertEquals(0f, coverProgress(.04f, 1), .0001f)
        val positions = (0..3).map { coverProgress(.4f, it) }
        assertTrue(positions.zipWithNext().all { (a, b) -> a > b })
    }
}
