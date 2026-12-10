package com.dcimgallery.raw.core.collage

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CollageFrameManifestParserTest {

    @Test
    fun builtinManifestParsesAllFourteenFramesAcrossCategories() {
        val candidates = listOf(
            File("src/main/assets/collage/frames/builtin/manifest.json"),
            File("app/src/main/assets/collage/frames/builtin/manifest.json"),
        )
        val manifestFile = candidates.firstOrNull { it.isFile }
            ?: error("Cannot locate builtin manifest.json from ${File(".").absolutePath}")

        val pack = CollageFrameManifestParser.parse(
            jsonText = manifestFile.readText(Charsets.UTF_8),
            source = FramePackSource.BUILTIN,
            rootPath = "collage/frames/builtin",
        )
        assertEquals("builtin-default", pack.packId)
        assertEquals(14, pack.frames.size)

        val categories = pack.frames.map { it.category }.toSet()
        assertTrue(FrameCategory.MINIMAL in categories)
        assertTrue(FrameCategory.MAGAZINE in categories)
        assertTrue(FrameCategory.KIDS in categories)
        assertTrue(FrameCategory.FESTIVAL in categories)
        assertTrue(FrameCategory.FILM in categories)
        assertTrue(FrameCategory.GALLERY in categories)
        assertTrue(FrameCategory.MOOD in categories)
    }

    @Test
    fun unknownOrnamentTypeIsSafelyIgnoredForForwardCompatibility() {
        val json = """
            {
              "schemaVersion": 1,
              "packId": "future-pack",
              "packName": "Future Pack",
              "packVersion": 2,
              "minEngineVersion": 1,
              "frames": [
                {
                  "id": "f1",
                  "name": "Test Frame",
                  "category": "magazine",
                  "background": { "type": "solid", "color": "#FAF8F4" },
                  "ornaments": [
                    { "type": "futureHologram", "intensity": 0.9 },
                    { "type": "doubleLine", "color": "#C8A662" }
                  ]
                }
              ]
            }
        """.trimIndent()
        val pack = CollageFrameManifestParser.parse(json, FramePackSource.EXTERNAL_LOCAL, "/tmp/future")
        assertEquals(1, pack.frames.size)
        assertEquals(1, pack.frames[0].ornaments.size)
        assertTrue(pack.frames[0].ornaments[0] is FrameOrnamentSpec.DoubleLine)
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsPackRequiringNewerEngineVersion() {
        val json = """
            {
              "schemaVersion": 2,
              "packId": "too-new",
              "minEngineVersion": 99,
              "frames": [{ "id": "a", "name": "A" }]
            }
        """.trimIndent()
        CollageFrameManifestParser.parse(json, FramePackSource.EXTERNAL_LOCAL, "/tmp/new")
    }

    @Test
    fun parseHexColorHandlesRgbRrggbbAndAarrggbb() {
        assertEquals(0xFFFFFFFF.toInt(), CollageFrameManifestParser.parseHexColor("#FFF", 0))
        assertEquals(0xFFFFE050.toInt(), CollageFrameManifestParser.parseHexColor("#FFE050", 0))
        assertEquals(0x80FFE050.toInt(), CollageFrameManifestParser.parseHexColor("#80FFE050", 0))
        assertEquals(0xFF123456.toInt(), CollageFrameManifestParser.parseHexColor("not-a-color", 0xFF123456.toInt()))
    }
}
