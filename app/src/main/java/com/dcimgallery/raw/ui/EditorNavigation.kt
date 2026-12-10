package com.dcimgallery.raw.ui

import com.dcimgallery.raw.core.frame.PhotoFrameCategory
import com.dcimgallery.raw.core.frame.PhotoFrameSelection
import com.dcimgallery.raw.core.frame.hasEffect as hasFrameEffect
import com.dcimgallery.raw.core.geometry.PhotoGeometry
import com.dcimgallery.raw.core.tone.FilterCollection
import com.dcimgallery.raw.core.tone.FilterSelection
import com.dcimgallery.raw.core.tone.MaskLayer
import com.dcimgallery.raw.core.tone.ToneParams
import com.dcimgallery.raw.core.tone.hasEffect
import kotlin.math.abs

enum class EditorRootTab(val label: String) {
    FILTER("滤镜"),
    TONE("调色"),
    CROP("构图"),
    EFFECT("效果"),
    PORTRAIT("人像"),
    FRAME("相框"),
}

enum class ToneSubTab(val label: String, val maskSupported: Boolean) {
    LIGHT("光影", true),
    COLOR("色彩", true),
    HSL("混色", true),
    CURVE("曲线", false),
    GRADING("分级", true),
}

enum class HslDimension(val label: String) {
    HUE("色相"),
    SATURATION("饱和度"),
    LUMINANCE("明度"),
}

enum class CurveChannelTab(val label: String, val index: Int) {
    RGB("RGB", 0),
    RED("红", 1),
    GREEN("绿", 2),
    BLUE("蓝", 3),
}

enum class EditorDrillMode {
    FILTER,
    TONE,
    HSL,
    CURVE,
    MASK_RANGE,
}

enum class EditorTransitionKind {
    NONE,
    DRILL_IN,
    DRILL_OUT,
    ROOT_SWITCH,
    SUB_SWITCH,
}

internal data class EditorSnapshot(
    val tone: ToneParams,
    val layers: List<MaskLayer>,
    val geometry: PhotoGeometry,
    val filter: FilterSelection? = null,
    val frame: PhotoFrameSelection? = null,
)

internal data class EditorDrillEntry(
    val mode: EditorDrillMode,
    val snapshot: EditorSnapshot,
    val createdMaskId: String? = null,
)

/**
 * Pure state machine enforcing "up to 3 tab levels, max 2 visible on screen":
 * - Depth 0 (stack empty): bottom bar shows 5 root tabs; upper bar shows L2 tabs.
 * - Depth >= 1: bottom bar shows `[x] | sub-level tabs | [v]`; L1 hides; upper bar shows L3 (or hidden for Curve).
 * - Intra-HSL dimension switch & intra-Curve channel switch emit `EditorTransitionKind.NONE` (zero jump animation).
 */
internal data class EditorNavState(
    val rootTab: EditorRootTab = EditorRootTab.FILTER,
    val stack: List<EditorDrillEntry> = emptyList(),
    val filterCollection: FilterCollection = FilterCollection.HOT,
    val frameCategory: PhotoFrameCategory = PhotoFrameCategory.ALL,
    val toneSubTab: ToneSubTab = ToneSubTab.LIGHT,
    val hslDimension: HslDimension = HslDimension.HUE,
    val curveChannel: CurveChannelTab = CurveChannelTab.RGB,
    val lastTransition: EditorTransitionKind = EditorTransitionKind.NONE,
    val transitionTick: Int = 0,
) {
    val activeDrill: EditorDrillEntry? get() = stack.lastOrNull()
    val drillMode: EditorDrillMode? get() = activeDrill?.mode
    val isDrilled: Boolean get() = stack.isNotEmpty()
    val isMaskRangeMode: Boolean get() = drillMode == EditorDrillMode.MASK_RANGE

    fun selectRootTab(tab: EditorRootTab): EditorNavState {
        if (!isDrilled && rootTab == tab) return this
        return copy(
            rootTab = tab,
            stack = emptyList(),
            lastTransition = EditorTransitionKind.ROOT_SWITCH,
            transitionTick = transitionTick + 1,
        )
    }

    fun openFilterCollection(collection: FilterCollection, snapshot: EditorSnapshot): EditorNavState {
        if (drillMode == EditorDrillMode.FILTER) {
            if (filterCollection == collection) return this
            return copy(
                filterCollection = collection,
                lastTransition = EditorTransitionKind.SUB_SWITCH,
                transitionTick = transitionTick + 1,
            )
        }
        return copy(
            rootTab = EditorRootTab.FILTER,
            filterCollection = collection,
            stack = stack + EditorDrillEntry(EditorDrillMode.FILTER, snapshot),
            lastTransition = EditorTransitionKind.DRILL_IN,
            transitionTick = transitionTick + 1,
        )
    }

    fun openToneSubTab(sub: ToneSubTab, snapshot: EditorSnapshot, maskScoped: Boolean): EditorNavState {
        if (maskScoped && !sub.maskSupported) return this
        return when (sub) {
            ToneSubTab.HSL -> {
                if (drillMode == EditorDrillMode.HSL) return this
                copy(
                    rootTab = EditorRootTab.TONE,
                    toneSubTab = ToneSubTab.HSL,
                    stack = stack + EditorDrillEntry(EditorDrillMode.HSL, snapshot),
                    lastTransition = EditorTransitionKind.DRILL_IN,
                    transitionTick = transitionTick + 1,
                )
            }
            ToneSubTab.CURVE -> {
                if (drillMode == EditorDrillMode.CURVE) return this
                copy(
                    rootTab = EditorRootTab.TONE,
                    toneSubTab = ToneSubTab.CURVE,
                    stack = stack + EditorDrillEntry(EditorDrillMode.CURVE, snapshot),
                    lastTransition = EditorTransitionKind.DRILL_IN,
                    transitionTick = transitionTick + 1,
                )
            }
            else -> {
                if (drillMode == EditorDrillMode.TONE) {
                    if (toneSubTab == sub) return this
                    copy(
                        toneSubTab = sub,
                        lastTransition = EditorTransitionKind.SUB_SWITCH,
                        transitionTick = transitionTick + 1,
                    )
                } else {
                    copy(
                        rootTab = EditorRootTab.TONE,
                        toneSubTab = sub,
                        stack = stack + EditorDrillEntry(EditorDrillMode.TONE, snapshot),
                        lastTransition = EditorTransitionKind.DRILL_IN,
                        transitionTick = transitionTick + 1,
                    )
                }
            }
        }
    }

    /** Switching Hue/Sat/Lum inside HSL keeps exact layout structure -> zero animation. */
    fun selectHslDimension(dimension: HslDimension): EditorNavState =
        if (hslDimension == dimension) this else copy(
            hslDimension = dimension,
            lastTransition = EditorTransitionKind.NONE,
        )

    /** Switching RGB/R/G/B inside Curve keeps exact layout structure -> zero animation. */
    fun selectCurveChannel(channel: CurveChannelTab): EditorNavState =
        if (curveChannel == channel) this else copy(
            curveChannel = channel,
            lastTransition = EditorTransitionKind.NONE,
        )

    fun selectFrameCategory(category: PhotoFrameCategory): EditorNavState =
        if (frameCategory == category) this else copy(
            frameCategory = category,
            lastTransition = EditorTransitionKind.NONE,
        )

    fun enterMaskRange(snapshot: EditorSnapshot, createdMaskId: String? = null): EditorNavState {
        if (drillMode == EditorDrillMode.MASK_RANGE) return this
        return copy(
            stack = stack + EditorDrillEntry(EditorDrillMode.MASK_RANGE, snapshot, createdMaskId),
            lastTransition = EditorTransitionKind.DRILL_IN,
            transitionTick = transitionTick + 1,
        )
    }

    /** Confirming Mask Range auto-lands in Tone -> Light so user can immediately drag Exposure locally. */
    fun confirmMaskRangeToLight(postRangeSnapshot: EditorSnapshot): EditorNavState {
        val trimmed = if (drillMode == EditorDrillMode.MASK_RANGE) stack.dropLast(1) else stack
        val targetStack = if (trimmed.lastOrNull()?.mode == EditorDrillMode.TONE) trimmed
        else listOf(EditorDrillEntry(EditorDrillMode.TONE, postRangeSnapshot))
        return copy(
            rootTab = EditorRootTab.TONE,
            toneSubTab = ToneSubTab.LIGHT,
            stack = targetStack,
            lastTransition = EditorTransitionKind.DRILL_OUT,
            transitionTick = transitionTick + 1,
        )
    }

    fun confirmDrill(): EditorNavState {
        if (stack.isEmpty()) return this
        val nextStack = stack.dropLast(1)
        val restoredToneSub = if (nextStack.lastOrNull()?.mode == EditorDrillMode.TONE &&
            (toneSubTab == ToneSubTab.HSL || toneSubTab == ToneSubTab.CURVE)) {
            ToneSubTab.LIGHT
        } else toneSubTab
        return copy(
            stack = nextStack,
            toneSubTab = restoredToneSub,
            lastTransition = EditorTransitionKind.DRILL_OUT,
            transitionTick = transitionTick + 1,
        )
    }

    fun cancelDrill(): Pair<EditorNavState, EditorDrillEntry?> {
        val popped = stack.lastOrNull() ?: return this to null
        val nextStack = stack.dropLast(1)
        val restoredToneSub = if (nextStack.lastOrNull()?.mode == EditorDrillMode.TONE &&
            (toneSubTab == ToneSubTab.HSL || toneSubTab == ToneSubTab.CURVE)) {
            ToneSubTab.LIGHT
        } else toneSubTab
        return copy(
            stack = nextStack,
            toneSubTab = restoredToneSub,
            lastTransition = EditorTransitionKind.DRILL_OUT,
            transitionTick = transitionTick + 1,
        ) to popped
    }

    /** If switching scope into a mask while in Curve (global-only), fall back to Light cleanly. */
    fun coerceForMaskScope(maskScoped: Boolean): EditorNavState {
        if (!maskScoped) return this
        var next = this
        if (next.drillMode == EditorDrillMode.CURVE) {
            next = next.copy(
                stack = next.stack.dropLast(1),
                toneSubTab = ToneSubTab.LIGHT,
                lastTransition = EditorTransitionKind.DRILL_OUT,
                transitionTick = next.transitionTick + 1,
            )
        } else if (next.toneSubTab == ToneSubTab.CURVE) {
            next = next.copy(toneSubTab = ToneSubTab.LIGHT)
        }
        return next
    }
}

private const val EditEps = 0.0005f

internal fun isControlEdited(value: Float, default: Float): Boolean = abs(value - default) > EditEps

internal fun hasLightEdits(t: ToneParams): Boolean =
    abs(t.exposure) > EditEps || abs(t.contrast) > EditEps || abs(t.highlights) > EditEps ||
        abs(t.shadows) > EditEps || abs(t.whites) > EditEps || abs(t.blacks) > EditEps

internal fun hasColorEdits(t: ToneParams): Boolean =
    abs(t.temperature) > EditEps || abs(t.tint) > EditEps || abs(t.vibrance) > EditEps ||
        abs(t.saturation) > EditEps || t.blackWhite || t.bwMix.any { abs(it) > EditEps }

internal fun hasHslColorEdits(t: ToneParams, colorIndex: Int): Boolean =
    t.hsl.getOrNull(colorIndex)?.let { !it.isNeutral } == true

internal fun hasHslDimensionEdits(t: ToneParams, colorIndex: Int, dimension: HslDimension): Boolean {
    val a = t.hsl.getOrNull(colorIndex) ?: return false
    return when (dimension) {
        HslDimension.HUE -> abs(a.hue) > EditEps
        HslDimension.SATURATION -> abs(a.sat) > EditEps
        HslDimension.LUMINANCE -> abs(a.lum) > EditEps
    }
}

internal fun hasHslEdits(t: ToneParams): Boolean = t.hsl.any { !it.isNeutral }

internal fun hasCurveChannelEdits(t: ToneParams, channel: Int): Boolean =
    t.curves.getOrNull(channel)?.let { !it.isNeutral } == true

internal fun hasCurveEdits(t: ToneParams): Boolean = t.curves.any { !it.isNeutral }

internal fun hasGradingZoneEdits(t: ToneParams, zone: Int): Boolean =
    t.grading.getOrNull(zone)?.let { !it.isNeutral } == true

internal fun hasGradingEdits(t: ToneParams): Boolean =
    t.grading.any { !it.isNeutral } || abs(t.gradingBalance) > EditEps || abs(t.gradingBlending - 0.5f) > EditEps

internal fun hasEffectEdits(t: ToneParams): Boolean =
    abs(t.texture) > EditEps || abs(t.clarity) > EditEps || abs(t.dehaze) > EditEps ||
        abs(t.vignette) > EditEps || abs(t.grain) > EditEps || abs(t.sharpening) > EditEps

internal fun hasToneSubTabEdits(sub: ToneSubTab, t: ToneParams): Boolean = when (sub) {
    ToneSubTab.LIGHT -> hasLightEdits(t)
    ToneSubTab.COLOR -> hasColorEdits(t)
    ToneSubTab.HSL -> hasHslEdits(t)
    ToneSubTab.CURVE -> hasCurveEdits(t)
    ToneSubTab.GRADING -> hasGradingEdits(t)
}

internal fun hasRootTabEdits(
    tab: EditorRootTab,
    activeTone: ToneParams,
    layers: List<MaskLayer>,
    geometry: PhotoGeometry,
    activeFilter: FilterSelection?,
    activeFrame: PhotoFrameSelection? = null,
): Boolean = when (tab) {
    EditorRootTab.FILTER -> activeFilter.hasEffect
    EditorRootTab.TONE -> hasLightEdits(activeTone) || hasColorEdits(activeTone) ||
        hasHslEdits(activeTone) || hasCurveEdits(activeTone) || hasGradingEdits(activeTone)
    EditorRootTab.CROP -> !geometry.isIdentity
    EditorRootTab.EFFECT -> hasEffectEdits(activeTone)
    EditorRootTab.PORTRAIT -> layers.any { it.id.startsWith("face-light:") && it.enabled && !it.tone.isNeutral }
    EditorRootTab.FRAME -> activeFrame.hasFrameEffect
}
