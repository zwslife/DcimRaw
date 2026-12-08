package com.dcimgallery.raw.core.collage

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class CollageLayoutTest {

    @Test
    fun allTemplatesCoverTwoToNinePhotosAndValidNormalizedSlots() {
        assertEquals(41, CollageLayouts.allTemplates.size)
        val ids = mutableSetOf<String>()
        for (count in 2..9) {
            val templates = CollageLayouts.forCount(count)
            assertTrue("Expected at least 4 templates for $count photos", templates.size >= 4)
            for (tpl in templates) {
                assertTrue("Duplicate template id: ${tpl.id}", ids.add(tpl.id))
                assertEquals("Slot count mismatch for ${tpl.id}", count, tpl.slots.size)
                var totalArea = 0f
                for (i in tpl.slots.indices) {
                    val s = tpl.slots[i]
                    assertTrue("${tpl.id}[$i] left out of bounds", s.left in 0f..1f)
                    assertTrue("${tpl.id}[$i] top out of bounds", s.top in 0f..1f)
                    assertTrue("${tpl.id}[$i] right out of bounds", s.right in 0f..1f)
                    assertTrue("${tpl.id}[$i] bottom out of bounds", s.bottom in 0f..1f)
                    assertTrue("${tpl.id}[$i] width <= 0", s.width > 0.01f)
                    assertTrue("${tpl.id}[$i] height <= 0", s.height > 0.01f)
                    totalArea += s.width * s.height
                    for (j in i + 1 until tpl.slots.size) {
                        val o = tpl.slots[j]
                        val overlapX = minOf(s.right, o.right) - maxOf(s.left, o.left)
                        val overlapY = minOf(s.bottom, o.bottom) - maxOf(s.top, o.top)
                        assertTrue(
                            "Slots $i and $j overlap in ${tpl.id}",
                            overlapX <= 1e-4f || overlapY <= 1e-4f,
                        )
                    }
                }
                assertTrue("Total normalized area should be 1.0 in ${tpl.id}, was $totalArea", abs(totalArea - 1f) < 1e-3f)
            }
        }
    }

    @Test
    fun computeLayoutGridAndStitchProduceBoundedCells() {
        val frame = CollageFrameSpec(
            id = "test-frame",
            packId = "test",
            name = "Test",
            category = FrameCategory.MAGAZINE,
            headerBand = FrameHeaderBandSpec(heightRatio = 0.1f, title = "TITLE"),
            footerBand = FrameFooterBandSpec(heightRatio = 0.06f, leftText = "FOOTER"),
        )
        val gridTpl = CollageLayouts.defaultForCount(4)
        val gridLayout = CollageLayouts.computeLayout(
            canvasWidth = 2100f,
            canvasHeight = 2800f,
            template = gridTpl,
            photoAspects = listOf(1.5f, 0.75f, 1f, 1.33f),
            frame = frame,
            outerPaddingRatio = 0.04f,
            cellGapRatio = 0.02f,
            cornerRadiusRatio = 0.01f,
        )
        assertEquals(4, gridLayout.cellRects.size)
        gridLayout.cellRects.forEach { cell ->
            assertTrue(cell.width > 100f)
            assertTrue(cell.height > 100f)
            assertTrue(cell.left >= gridLayout.contentRect.left - 0.5f)
            assertTrue(cell.right <= gridLayout.contentRect.right + 0.5f)
        }

        // Verify extreme vertical stitch clamps to maxMainAxis
        val stitchTpl = CollageLayouts.forCount(9).first { it.mode == CollageLayoutMode.STITCH_VERTICAL }
        val (w, h) = CollageLayouts.computeCanvasSize(
            template = stitchTpl,
            aspectRatio = CollageAspectRatio.RATIO_3_4,
            photoAspects = List(9) { 0.5f },
            frame = frame,
            outerPaddingRatio = 0.03f,
            cellGapRatio = 0.02f,
            stitchCrossAxis = 1600,
            stitchMaxMainAxis = 12000,
        )
        assertEquals(12000, h)
        assertTrue(w in 64..1600)
    }
}
