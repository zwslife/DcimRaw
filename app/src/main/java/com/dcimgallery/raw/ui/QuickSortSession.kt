package com.dcimgallery.raw.ui

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.tween
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateListOf
import com.dcimgallery.raw.data.db.PhotoEntity
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.pow

internal data class Ticket(val photo: PhotoEntity, val number: Int)
internal enum class SortAction(val direction: Float) { Favorite(-1f), Delete(1f) }

internal fun revealProgress(x: Float): Float {
    val t = (abs(x) / 1.03f).coerceAtMost(1f)
    return t * t * (3f - 2f * t)
}

// Each released print owns its own displacement. The next gesture never writes
// to these values, even if several prints are still crossing the screen.
internal class FlyingTicket(val ticket: Ticket, start: Float, dy: Float) {
    var x by mutableFloatStateOf(start)
    var lift by mutableFloatStateOf(dy)
    val remaining get() = 1f - revealProgress(x)
}

/** A stable snapshot keeps library rescans from changing which photo is under a finger.
 * Entries before the cursor form the top pile. Decisions stay reversible until exit. */
internal class QuickSortSession(photos: List<PhotoEntity>, initialIndex: Int) {
    // Each pile reads its untouched tail directly from the immutable gallery
    // snapshot. No copying all photos on entry or shifting them on each decision.
    private class Pile(val photos: List<PhotoEntity>, start: Int, val step: Int) {
        private var head by mutableIntStateOf(start)
        private val pushed = mutableStateListOf<Ticket>()
        val size get() = pushed.size + if (step > 0) photos.size - head else head + 1

        operator fun get(offset: Int): Ticket {
            if (offset < pushed.size) return pushed[pushed.lastIndex - offset]
            val index = head + (offset - pushed.size) * step
            return Ticket(photos[index], index + 1)
        }

        fun pop(): Ticket = if (pushed.isNotEmpty()) pushed.removeAt(pushed.lastIndex)
            else get(0).also { head += step }

        fun push(ticket: Ticket) {
            if (pushed.isEmpty() && ticket.number - 1 == head - step) head -= step
            else pushed.add(ticket)
        }
    }

    private val above = Pile(photos, initialIndex - 1, -1)
    private val below = Pile(photos, initialIndex, 1)
    private val history = mutableListOf<Pair<Ticket, SortAction>>()
    private val flights = mutableStateListOf<FlyingTicket>()
    val outgoing: List<FlyingTicket> get() = flights
    val total = photos.size
    val cursor get() = above.size
    val current get() = if (below.size > 0) below[0].photo else null
    val lastTicket get() = history.lastOrNull()?.first
    val lastDecision get() = lastTicket?.photo
    val canUndo get() = above.size + below.size < total
    val canAdvance get() = below.size > 1
    val canReturn get() = above.size > 0
    // A turn changes ownership on release too. The residual displacement
    // decays independently so another finger can drag the stack immediately.
    private var fingerX by mutableFloatStateOf(0f)
    private var fingerY by mutableFloatStateOf(0f)
    private var fingerLift by mutableFloatStateOf(0f)
    private var restX by mutableFloatStateOf(0f)
    private var restY by mutableFloatStateOf(0f)
    private var restLift by mutableFloatStateOf(0f)
    private var generation = 0
    val x get() = fingerX + restX
    val y get() = fingerY + restY
    val lift get() = fingerLift + restLift
    val horizontalDrag get() = fingerX
    val verticalDrag get() = fingerY

    fun visible() = buildList {
        val center = cursor
        for (i in minOf(center, 4) downTo 1) add(center - i to above[i - 1])
        repeat(minOf(below.size, 4)) { add(center + it to below[it]) }
    }
    fun favorites() = history.filter { it.second == SortAction.Favorite }.map { it.first.photo.uri }
    fun deletions() = history.filter { it.second == SortAction.Delete }.map { it.first.photo }

    fun drag(horizontal: Float = 0f, vertical: Float = 0f, dy: Float = 0f) {
        fingerX = horizontal
        fingerY = vertical
        fingerLift = dy
    }

    private fun rebase(dx: Float, dy: Float, offset: Float): Int {
        drag()
        restX = dx
        restY = dy
        restLift = offset
        return ++generation
    }

    private suspend fun settle(dx: Float, dy: Float, offset: Float, duration: Int, bounce: Boolean = false) {
        val id = rebase(dx, dy, offset)
        try {
            animate(0f, 1f, animationSpec = tween(duration, easing = LinearEasing)) { t, _ ->
                if (id == generation) {
                    val rest = (1f - t).pow(if (dy == 0f) 3f else 2.4f)
                    restX = dx * rest * (if (bounce) cos(t * 4) else 1f)
                    restY = dy * rest
                    restLift = offset * rest
                }
            }
        } finally {
            if (id == generation) {
                restX = 0f
                restY = 0f
                restLift = 0f
            }
        }
    }

    suspend fun turn(step: Int) {
        val shift = when {
            step == 1 && canAdvance -> { above.push(below.pop()); 1 }
            step == -1 && canReturn -> { below.push(above.pop()); -1 }
            else -> 0
        }
        val duration = if (shift == 0) 265 else (390 - 120 * abs(fingerY)).toInt()
        settle(x, y - shift, lift, duration)
    }

    suspend fun choose(action: SortAction) {
        if (below.size == 0) return
        val from = x
        val dy = lift
        val duration = maxOf(195, (360 - abs(from) * 135).toInt())
        val ticket = below.pop()
        history.add(ticket to action)
        val flight = FlyingTicket(ticket, from, dy)
        flights.add(flight)
        // Resolve the next owner before the first frame. A parked last photo
        // returns in parallel with the departing print.
        val returning = canReturn && below.size == 0
        if (returning) below.push(above.pop())
        val id = rebase(0f, if (returning) 1f else 0f, 0f)
        val totalMs = if (returning) 390 else duration
        try {
            animate(0f, 1f, animationSpec = tween(totalMs, easing = LinearEasing)) { t, _ ->
                val u = (t * totalMs / duration).coerceAtMost(1f)
                val progress = u * (1.55f - .55f * u)
                flight.x = from + (1.65f * action.direction - from) * progress
                flight.lift = dy * (1 - progress)
                if (returning && id == generation) restY = (1 - t).pow(2.4f)
            }
        } finally {
            flights.remove(flight)
            if (returning && id == generation) restY = 0f
        }
    }

    suspend fun undo() {
        val (ticket, action) = history.removeLastOrNull() ?: return
        below.push(ticket)
        val flight = flights.firstOrNull { it.ticket == ticket }
        if (flight != null) flights.remove(flight)
        settle(flight?.x ?: action.direction * 1.65f, 0f, flight?.lift ?: 0f, 370, bounce = true)
    }
}
