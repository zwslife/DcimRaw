package com.dcimgallery.raw.ui

import kotlin.math.abs

internal fun editorSliderValue(x: Float, width: Float, inset: Float, range: ClosedFloatingPointRange<Float>): Float {
    val fraction = ((x - inset) / (width - inset * 2).coerceAtLeast(1f)).coerceIn(0f, 1f)
    return range.start + fraction * (range.endInclusive - range.start)
}

/** Fine single-tap step size matching the displayed parameter precision. */
internal fun editorSliderStepFor(range: ClosedFloatingPointRange<Float>): Float {
    val span = range.endInclusive - range.start
    return when {
        abs(range.start - (-2f)) < 0.001f && abs(range.endInclusive - 2f) < 0.001f -> 0.05f
        abs(range.start - 0.5f) < 0.001f && abs(range.endInclusive - 3f) < 0.001f -> 0.1f
        span >= 180f -> 1f
        span >= 95f -> 1f
        span >= 45f -> 0.5f
        else -> 0.01f
    }
}

/** Single-tap left/right of thumb produces fine ±step increment instead of jumping to tap position. */
internal fun editorSliderStepTap(
    current: Float,
    tapX: Float,
    thumbX: Float,
    range: ClosedFloatingPointRange<Float>,
    step: Float = editorSliderStepFor(range),
    deadzonePx: Float = 6f,
): Float {
    val delta = when {
        tapX < thumbX - deadzonePx -> -step
        tapX > thumbX + deadzonePx -> step
        else -> 0f
    }
    if (delta == 0f) return current
    return (current + delta).coerceIn(range.start, range.endInclusive)
}

/** Magnetic snap to default/zero point during slider dragging. */
internal fun editorSliderZeroSnap(
    value: Float,
    default: Float,
    range: ClosedFloatingPointRange<Float>,
    snapFraction: Float = 0.018f,
): Float {
    val span = (range.endInclusive - range.start).coerceAtLeast(0.0001f)
    return if (abs(value - default) <= span * snapFraction) default else value
}
