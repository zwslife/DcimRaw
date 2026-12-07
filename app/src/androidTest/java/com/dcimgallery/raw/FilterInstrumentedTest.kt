package com.dcimgallery.raw

import android.graphics.Bitmap
import android.graphics.Color
import android.net.Uri
import android.provider.MediaStore
import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.dcimgallery.raw.core.geometry.PhotoGeometry
import com.dcimgallery.raw.core.geometry.PhotoGeometryRenderer
import com.dcimgallery.raw.core.raw.RawDecodeRepository
import com.dcimgallery.raw.core.tone.CubeLuts
import com.dcimgallery.raw.core.tone.FilterCatalog
import com.dcimgallery.raw.core.tone.FilterCollection
import com.dcimgallery.raw.core.tone.FilterSelection
import com.dcimgallery.raw.core.tone.PhotoEdits
import com.dcimgallery.raw.core.tone.ToneParams
import com.dcimgallery.raw.core.tone.render
import com.dcimgallery.raw.ui.FilterPreviews
import java.io.ByteArrayOutputStream
import kotlin.system.measureTimeMillis
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.util.UUID

@RunWith(AndroidJUnit4::class)
class FilterInstrumentedTest {
    private val app get() = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as GalleryApp

    @Test fun bundledTablesAreBrowsableAndTransformPixels() = runBlocking<Unit> {
        val counts = mapOf(
            FilterCollection.PORTRAIT to 32,
            FilterCollection.CAMERA to 43,
            FilterCollection.FILM to 37,
            FilterCollection.CINEMA to 19,
            FilterCollection.LANDSCAPE to 16,
            FilterCollection.MOOD to 25,
            FilterCollection.GUOFENG to 8,
            FilterCollection.BW to 16,
        )
        val all = FilterCatalog.choices(FilterCollection.ALL, null)
        assertEquals(196, all.size)
        assertEquals(196, all.map { it.id }.toSet().size)
        assertEquals(counts, all.groupingBy { it.collection }.eachCount())
        val featured = FilterCatalog.choices(FilterCollection.HOT, null)
        assertEquals(7, featured.size)
        for ((collection, count) in counts) {
            val entries = FilterCatalog.choices(collection, null)
            assertEquals(count, entries.size)
            val groups = FilterCatalog.groups(collection)
            assertEquals(entries.toSet(), groups.flatMap { FilterCatalog.choices(collection, it) }.toSet())
        }
        featured.forEach { assertTrue(it in FilterCatalog.choices(it.collection, it.group)) }

        val source = fixture(128, 128)
        val previews = FilterPreviews(source, CubeLuts(app.assets))
        try {
            val first = all.take(5)
            val firstPage = measureTimeMillis {
                first.map { filter -> async { assertNotNull(filter.id, previews.load(filter.id)) } }.awaitAll()
            }
            val browse = measureTimeMillis {
                for (filter in all) {
                    val preview = checkNotNull(previews.load(filter.id)) { filter.id }
                    assertFalse(filter.id, preview.sameAs(source))
                }
            }
            assertNull(previews.cached(first.first().id))
            assertNotNull(previews.cached(all.last().id))
            Log.i("FilterValidation", "Cold first 5 thumbnails: ${firstPage}ms. Browse ${all.size}: ${browse}ms.")
        } finally {
            source.recycle()
        }
    }

    @Test fun fullRenderAppliesFilterAfterToneAndBeforeGeometry() {
        val source = fixture()
        val geometry = PhotoGeometry(quarterTurns = 1)
        val filter = FilterSelection("forest-v1", 70)
        val edits = PhotoEdits(tone = ToneParams(exposure = .4f))
        val beforeFilter = edits.render(source, app.cubeLuts)
        val expected = beforeFilter.copy(Bitmap.Config.ARGB_8888, true)
        assertTrue(app.cubeLuts.apply(expected, filter))
        val expectedRotated = PhotoGeometryRenderer.render(expected, geometry)
        val actual = edits.copy(geometry = geometry, filter = filter).render(source, app.cubeLuts)
        assertTrue(actual.sameAs(expectedRotated))
        val zero = edits.copy(filter = filter.copy(strength = 0)).render(source, app.cubeLuts)
        assertTrue(zero.sameAs(beforeFilter))
        listOf(source, beforeFilter, expected, expectedRotated, actual, zero).forEach(Bitmap::recycle)
    }

    @Test fun strengthZeroRemainsSelectedOnDiskAndCanBeCleared() {
        val store = app.photoEdits
        val uri = "content://ruotu-instrumentation/filter/${UUID.randomUUID()}"
        val baseline = PhotoEdits(ToneParams(exposure = .25f), geometry = PhotoGeometry(quarterTurns = 1))
        val filtered = baseline.copy(filter = FilterSelection("soft-film-v1", 0))
        try {
            store.save(uri, filtered)
            assertEquals(filtered, store.load(uri))
            store.save(uri, baseline)
            assertEquals(baseline, store.load(uri))
        } finally {
            store.delete(uri)
        }
    }

    @Test fun legacyIdsAndStrengthsRemainUsableFromDisk() {
        val store = app.photoEdits
        val ids = listOf("soft-film-v1", "daylight-v1", "forest-v1", "amber-v1", "mist-silver-v1", "silver-v1")
        val source = fixture(128, 96)
        try {
            ids.forEachIndexed { index, id ->
                val uri = "content://ruotu-instrumentation/legacy-filter/${UUID.randomUUID()}"
                val selection = FilterSelection(id, 30 + index * 9)
                val edits = PhotoEdits(filter = selection)
                try {
                    store.save(uri, edits)
                    val saved = checkNotNull(store.load(uri))
                    assertEquals(edits, saved)
                    assertNotNull(FilterCatalog[id])
                    val rendered = saved.render(source, app.cubeLuts)
                    try {
                        assertNotSame(source, rendered)
                        assertFalse(id, rendered.sameAs(source))
                    } finally {
                        if (rendered !== source) rendered.recycle()
                    }
                } finally {
                    store.delete(uri)
                }
            }
        } finally {
            source.recycle()
        }
    }

    @Test fun removedFiltersRemainReadableAndPreserveOtherEdits() {
        val store = app.photoEdits
        val uri = "content://ruotu-instrumentation/retired-filter/${UUID.randomUUID()}"
        val source = fixture()
        val baseline = PhotoEdits(tone = ToneParams(exposure = .25f))
        val expected = baseline.render(source, app.cubeLuts)
        try {
            val removed = listOf("cool-v1", "dcimraw-ember-portrait-v1",
                "dcimraw-rose-fade-v1", "dcimraw-ink-stone-v1")
            val assets = app.assets.list("filters/tables").orEmpty()
            for (id in removed) {
                assertNull(FilterCatalog[id])
                assertFalse("$id.lut" in assets)
                val edits = baseline.copy(filter = FilterSelection(id, 70))
                store.save(uri, edits)
                val saved = checkNotNull(store.load(uri))
                assertEquals(edits, saved)
                val rendered = saved.render(source, app.cubeLuts)
                try {
                    assertTrue(rendered.sameAs(expected))
                } finally {
                    rendered.recycle()
                }
            }
        } finally {
            store.delete(uri)
            source.recycle()
            expected.recycle()
        }
    }

    @Test fun representativeFiltersUseTheSamePreviewAndPublishedJpegColors() = runBlocking<Unit> {
        val source = fixture(128, 96)
        val input = app.cacheDir.resolve("filter-${UUID.randomUUID()}.png")
        val resolver = app.contentResolver
        val collection = MediaStore.Images.Media.EXTERNAL_CONTENT_URI
        val repo = RawDecodeRepository(app)
        val ids = listOf("pixcake-ft00000002-v1", "forest-v1",
            FilterCatalog.choices(FilterCollection.CAMERA, "其他相机").first().id)
        try {
            input.outputStream().use { assertTrue(source.compress(Bitmap.CompressFormat.PNG, 100, it)) }
            for (id in ids) {
                val filter = FilterSelection(id, 67)
                val preview = source.copy(Bitmap.Config.ARGB_8888, true)
                try {
                    assertTrue(id, app.cubeLuts.apply(preview, filter.copy(strength = 0)))
                    assertTrue(preview.sameAs(source))
                    assertTrue(id, app.cubeLuts.apply(preview, filter))
                    assertFalse(preview.sameAs(source))
                    val expected = ByteArrayOutputStream().use { stream ->
                        assertTrue(preview.compress(Bitmap.CompressFormat.JPEG, 92, stream))
                        stream.toByteArray()
                    }
                    val name = "lut-validation-${UUID.randomUUID()}.jpg"
                    assertNull(id, repo.exportJpeg(Uri.fromFile(input).toString(), name, PhotoEdits(filter = filter)))
                    val exported = resolver.query(collection, arrayOf(MediaStore.Images.Media._ID),
                        "${MediaStore.Images.Media.DISPLAY_NAME} = ?", arrayOf(name), null)?.use { cursor ->
                        check(cursor.moveToFirst())
                        Uri.withAppendedPath(collection, cursor.getLong(0).toString())
                    }
                    checkNotNull(exported)
                    try {
                        val actual = resolver.openInputStream(exported)?.use { it.readBytes() }
                        assertArrayEquals(id, expected, actual)
                    } finally {
                        resolver.delete(exported, null, null)
                    }
                } finally {
                    preview.recycle()
                }
            }
        } finally {
            source.recycle()
            input.delete()
        }
    }

    private fun fixture(width: Int = 4, height: Int = 2) =
        Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888).apply {
            for (y in 0 until height) for (x in 0 until width) {
                setPixel(x, y, Color.rgb(x * 255 / (width - 1), y * 255 / (height - 1), (x * 13 + y * 23) % 256))
            }
        }
}
