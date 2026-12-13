package com.dcimgallery.raw.ui

import androidx.compose.runtime.MonotonicFrameClock
import com.dcimgallery.raw.data.db.PhotoEntity
import com.dcimgallery.raw.core.exif.ExifInfo
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import org.junit.Assert.*
import org.junit.Test

class QuickSortSessionTest {
    private val photos = List(4) { PhotoEntity("photo/$it", "$it.jpg", 1, 1, 1, "", "local") }
    private class Clock(val onFrame: () -> Unit = {}) : MonotonicFrameClock {
        private var now = 0L
        override suspend fun <R> withFrameNanos(onFrame: (Long) -> R): R {
            this.onFrame()
            now += 16_000_000L
            return onFrame(now)
        }
    }

    private class DeferredClock : MonotonicFrameClock {
        private var nanos = 0L
        override suspend fun <R> withFrameNanos(onFrame: (Long) -> R): R {
            yield()
            nanos += 16_000_000L
            return onFrame(nanos)
        }
    }

    @Test fun rapidSwipesTransferOwnershipBeforeAnyAnimationFrame() = runBlocking(DeferredClock()) {
        val session = QuickSortSession(photos, 0)
        val decisions = listOf(SortAction.Favorite, SortAction.Delete, SortAction.Favorite)
        val jobs = decisions.mapIndexed { i, action ->
            session.drag(horizontal = action.direction * .4f)
            val before = 1f - revealProgress(session.x)
            launch(start = CoroutineStart.UNDISPATCHED) { session.choose(action) }.also {
                assertEquals(photos[i+1], session.current)
                assertEquals(before, session.outgoing.last().remaining, .0001f)
            }
        }
        assertEquals(photos.take(3), session.outgoing.map { it.ticket.photo })
        assertEquals(listOf(photos[0].uri, photos[2].uri), session.favorites())
        assertEquals(listOf(photos[1]), session.deletions())
        session.drag(horizontal = .21f)
        jobs.forEach { it.join() }
        assertEquals(.21f, session.x, 0f)
        assertTrue(session.outgoing.isEmpty())
        for (i in 2 downTo 0) {
            session.undo()
            assertEquals(photos[i], session.current)
        }
    }

    @Test fun undoCanCatchAnOutgoingPrint() = runBlocking(DeferredClock()) {
        val session = QuickSortSession(photos, 0)
        session.drag(horizontal = .43f)
        val fly = launch(start = CoroutineStart.UNDISPATCHED) { session.choose(SortAction.Delete) }
        val undo = launch(start = CoroutineStart.UNDISPATCHED) { session.undo() }
        assertTrue(session.outgoing.isEmpty())
        assertEquals(.43f, session.x, 0f)
        assertEquals(photos[0], session.current)
        assertTrue(session.deletions().isEmpty())
        fly.join()
        undo.join()
        assertEquals(0f, session.x, 0f)
    }

    @Test fun stackCanReverseWhilePreviousTurnIsSettling() = runBlocking(DeferredClock()) {
        val session = QuickSortSession(photos, 0)
        val jobs = listOf(1,1,-1).map { step ->
            session.drag(vertical = .45f * step)
            val before = session.cursor + session.y
            launch(start = CoroutineStart.UNDISPATCHED) { session.turn(step) }.also {
                assertEquals(before, session.cursor + session.y, .0001f)
            }
        }
        assertEquals(photos[1], session.current)
        jobs.forEach { it.join() }
        assertEquals(0f, session.y, 0f)
        assertEquals(photos[1], session.current)
        assertFalse(session.canUndo)
    }

    @Test fun ticketUsesOnlyPresentCaptureSettings() {
        val info = ExifInfo(focal = "35mm（等效 52mm）", aperture = "f/2.8", exposure = "1/500″", iso = "ISO 100")
        assertEquals("35mm  ·  f/2.8  ·  1/500s  ·  ISO 100", info.ticketSettings())
        assertEquals("35mm  ·  ISO 100", info.copy(aperture = null, exposure = null).ticketSettings())
        assertEquals("", ExifInfo().ticketSettings())
    }

    @Test fun parkedPhotosAreLifoAndNeverDecisions() = runBlocking(Clock()) {
        val session = QuickSortSession(photos, 0)
        session.turn(-1)
        assertEquals(photos[0], session.current)
        repeat(3) { session.turn(1) }
        session.turn(1)
        assertEquals(photos[3], session.current)
        repeat(3) {
            session.turn(-1)
            assertEquals(photos[2-it], session.current)
        }
        assertFalse(session.canUndo)
        assertTrue(session.deletions().isEmpty())
        assertTrue(session.favorites().isEmpty())
    }

    @Test fun swipeUndoAndPartialDrags() = runBlocking(Clock()) {
        val session = QuickSortSession(photos, 1)
        session.drag(horizontal = -.12f)
        session.turn(0)
        assertEquals(0f, session.x, 0f)
        assertFalse(session.canUndo)
        session.choose(SortAction.Favorite)
        session.choose(SortAction.Delete)
        assertEquals(listOf(photos[1].uri), session.favorites())
        assertEquals(listOf(photos[2]), session.deletions())
        session.undo()
        assertEquals(photos[2], session.current)
        assertTrue(session.deletions().isEmpty())
        session.undo()
        assertEquals(photos[1], session.current)
        assertFalse(session.canUndo)
    }

    @Test fun autoReturnNeverShowsEmptyFrame() {
        val session = QuickSortSession(photos, photos.lastIndex)
        runBlocking(Clock { assertNotNull(session.current) }) {
            session.choose(SortAction.Delete)
            assertEquals(photos[2], session.current)
            assertEquals(0f, session.y, 0f)
        }
    }

    @Test fun lastDecisionIsReversible() = runBlocking(Clock()) {
        val session = QuickSortSession(photos.take(1), 0)
        session.choose(SortAction.Delete)
        assertNull(session.current)
        session.undo()
        assertEquals(photos.first(), session.current)
        assertTrue(session.deletions().isEmpty())
    }

    @Test fun largeAlbumOnlyReadsTheTicketWindow() = runBlocking(Clock()) {
        var reads = 0
        val library = object : AbstractList<PhotoEntity>() {
            override val size = 100_000
            override fun get(index: Int): PhotoEntity {
                reads++
                return photos.first().copy(uri = "photo/$index")
            }
        }
        val session = QuickSortSession(library, 50_000)
        assertEquals(0, reads)
        assertEquals(8, session.visible().size)
        assertEquals(8, reads)
        session.choose(SortAction.Delete)
        session.turn(-1)
        session.undo()
        assertEquals("photo/50000", session.current?.uri)
        assertTrue(reads < 20)
    }

    @Test fun mixedNavigationPreservesOrderAndUniqueTickets() = runBlocking(Clock()) {
        val items = List(40) { photos.first().copy(uri = "photo/$it") }
        val session = QuickSortSession(items, 17)
        val expected = items.toMutableList()
        val history = mutableListOf<PhotoEntity>()
        var index = 17
        val random = kotlin.random.Random(88)
        repeat(250) {
            when (random.nextInt(4)) {
                0 -> if (index > 0) { session.turn(-1); index-- }
                1 -> if (index < expected.lastIndex) { session.turn(1); index++ }
                2 -> if (expected.isNotEmpty()) {
                    session.choose(SortAction.Favorite)
                    history.add(expected.removeAt(index))
                    if (index > 0 && index == expected.size) index--
                }
                3 -> if (history.isNotEmpty()) {
                    session.undo()
                    expected.add(index, history.removeAt(history.lastIndex))
                }
            }
            assertEquals(index, session.cursor)
            assertEquals(expected.getOrNull(index), session.current)
            val window = expected.subList(maxOf(0, index - 4), minOf(index + 4, expected.size))
            assertEquals(window, session.visible().map { it.second.photo })
        }
    }
}
