package com.dcimgallery.raw.ui

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerId
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker

internal fun Modifier.editorImageGestures(
    gestureState: PagerGestureState,
    maskMode: Boolean,
    transformEnabled: () -> Boolean = { true },
    onTransformActive: (Boolean) -> Unit = {},
    onSingleTap: () -> Unit = {},
    onPinch: (scale: Float, startedZoomed: Boolean) -> Boolean = { _, _ -> false },
): Modifier =
    pointerInput(gestureState, maskMode) {
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            val startedZoomed = gestureState.isZoomed
            gestureState.onTouchStart()
            var transformActive = false
            try {
                val prevPositions = hashMapOf<PointerId, Offset>(down.id to down.position)
                var trackedCount = 1
                var velocityTracker = VelocityTracker().apply { addPosition(down.uptimeMillis, down.position) }
                var movedWhileZoomed = false
                var movedBeyondSlop = false
                var pinching = false
                var pinchHandled = false
                var pinchScale = 1f
                while (true) {
                    val event = awaitPointerEvent(PointerEventPass.Initial)
                    val pressed = event.changes.filter { it.pressed }
                    if (pressed.isEmpty()) {
                        if (pinching) event.changes.forEach { it.consume() }
                        if (movedWhileZoomed && !pinchHandled) {
                            val released = event.changes.filter { it.previousPressed }
                            if (trackedCount == 1 && released.size == 1) {
                                velocityTracker.addPosition(released[0].uptimeMillis, released[0].position)
                            }
                            val velocity = velocityTracker.calculateVelocity()
                            gestureState.fling(Offset(velocity.x, velocity.y))
                        } else if (!maskMode && !pinching && !movedBeyondSlop && trackedCount == 1 && !pinchHandled) {
                            onSingleTap()
                        }
                        break
                    }
                    if (!movedBeyondSlop && pressed.size == 1 &&
                        (pressed[0].position - down.position).getDistance() > viewConfiguration.touchSlop) {
                        movedBeyondSlop = true
                        if (!pinching && !maskMode && !gestureState.isZoomed) {
                            return@awaitEachGesture
                        }
                    }
                    if (pinchHandled) {
                        event.changes.forEach { it.consume() }
                        continue
                    }
                    val positions = pressed.map { it.position }
                    val centroid = positions.centroid()
                    if (pressed.size != trackedCount) {
                        trackedCount = pressed.size
                        pinchScale = 1f
                        velocityTracker = VelocityTracker()
                        movedWhileZoomed = false
                        velocityTracker.addPosition(pressed[0].uptimeMillis, centroid)
                    }
                    var zoom = 1f
                    if (pressed.size >= 2) {
                        pinching = true
                        movedBeyondSlop = true
                        val prevD0 = prevPositions[pressed[0].id]
                        val prevD1 = prevPositions[pressed[1].id]
                        if (prevD0 != null && prevD1 != null) {
                            val prevDist = (prevD0 - prevD1).getDistance()
                            val curDist =
                                (pressed[0].position - pressed[1].position).getDistance()
                            if (prevDist > 0f && curDist > 0f) {
                                zoom = curDist / prevDist
                                pinchScale *= zoom
                            }
                        }
                    }
                    val prevList = pressed.mapNotNull { prevPositions[it.id] }
                    val pan = if (prevList.size == pressed.size) {
                        centroid - prevList.centroid()
                    } else {
                        Offset.Zero
                    }
                    if (pressed.size >= 2 && onPinch(pinchScale, startedZoomed)) pinchHandled = true
                    if (!pinchHandled && transformEnabled() &&
                        (pressed.size >= 2 || !maskMode && gestureState.isZoomed) &&
                        (zoom != 1f || pan != Offset.Zero)) {
                        if (!transformActive) {
                            transformActive = true
                            onTransformActive(true)
                        }
                        gestureState.onTransform(centroid, pan, zoom)
                        if (gestureState.isZoomed && pan != Offset.Zero) {
                            velocityTracker.addPosition(pressed[0].uptimeMillis, centroid)
                            movedWhileZoomed = true
                        }
                        event.changes.forEach { it.consume() }
                    }
                    if (pinching) event.changes.forEach { it.consume() }
                    prevPositions.clear()
                    pressed.forEach { prevPositions[it.id] = it.position }
                }
            } finally {
                if (transformActive) onTransformActive(false)
                gestureState.onTouchEnd()
            }
        }
    }

private fun List<Offset>.centroid(): Offset =
    fold(Offset.Zero) { sum, point -> sum + point } / size.toFloat()
