package com.dcimgallery.raw.ui

import com.dcimgallery.raw.core.frame.PhotoFrameSelection
import com.dcimgallery.raw.core.geometry.PhotoGeometry
import com.dcimgallery.raw.core.tone.ColorGrade
import com.dcimgallery.raw.core.tone.CurvePoint
import com.dcimgallery.raw.core.tone.FilterCatalog
import com.dcimgallery.raw.core.tone.FilterCollection
import com.dcimgallery.raw.core.tone.FilterSelection
import com.dcimgallery.raw.core.tone.HslAdjust
import com.dcimgallery.raw.core.tone.MaskLayer
import com.dcimgallery.raw.core.tone.ToneCurve
import com.dcimgallery.raw.core.tone.ToneParams
import kotlin.math.abs

fun main() {
    // 1. Six root tabs exact order
    check(EditorRootTab.entries.map { it.label } == listOf("滤镜", "调色", "构图", "效果", "人像", "相框")) {
        "Root tabs must be strictly 6: 滤镜/调色/构图/效果/人像/相框"
    }

    // 2. Deduplicated 196-LUT effect-grouped catalog & legacy alias compatibility
    check(FilterCatalog.entries.size == 196) { "Expected 196 deduplicated LUT filters, got ${FilterCatalog.entries.size}" }
    check(FilterCollection.entries.map { it.label } == listOf("全部", "热门", "人像", "相机模拟", "胶片", "电影", "风光城市", "氛围", "国风", "黑白"))
    check(FilterCatalog.choices(FilterCollection.HOT, null).size == 7)
    check(FilterCatalog.groups(FilterCollection.CAMERA) == listOf("富士", "徕卡", "哈苏", "松下", "理光", "CCD", "其他相机"))
    check(FilterCatalog.groups(FilterCollection.FILM) == listOf("经典胶卷", "胶片质感", "复古褪色"))
    check(FilterCatalog["archive-ricoh-positive-v1"]?.id == "archive-kodak-ektar-100-v1") {
        "Deduplicated legacy filter IDs must resolve to their retained twin"
    }

    val initialTone = ToneParams(exposure = 0.25f)
    val initialFilter = FilterSelection("pixcake-ft00000046-v1", 70)
    val initialSnap = EditorSnapshot(initialTone, emptyList(), PhotoGeometry(), initialFilter)

    // 3. Filter collection L2 -> drill in -> collection switch -> cancel rollback (including FilterSelection)
    var nav = EditorNavState()
    check(!nav.isDrilled && nav.rootTab == EditorRootTab.FILTER)
    nav = nav.selectRootTab(EditorRootTab.TONE)
    check(nav.rootTab == EditorRootTab.TONE && nav.lastTransition == EditorTransitionKind.ROOT_SWITCH)
    nav = nav.selectRootTab(EditorRootTab.FILTER)
    check(!nav.isDrilled && nav.lastTransition == EditorTransitionKind.ROOT_SWITCH)
    nav = nav.openFilterCollection(FilterCollection.CAMERA, initialSnap)
    check(nav.drillMode == EditorDrillMode.FILTER && nav.filterCollection == FilterCollection.CAMERA)
    check(nav.lastTransition == EditorTransitionKind.DRILL_IN)
    nav = nav.openFilterCollection(FilterCollection.FILM, initialSnap)
    check(nav.filterCollection == FilterCollection.FILM && nav.lastTransition == EditorTransitionKind.SUB_SWITCH)
    val (afterFilterCancel, poppedFilter) = nav.cancelDrill()
    check(!afterFilterCancel.isDrilled && afterFilterCancel.lastTransition == EditorTransitionKind.DRILL_OUT)
    check(poppedFilter?.snapshot == initialSnap && poppedFilter?.snapshot?.filter == initialFilter)

    // 4. Tone -> Light/Color/Grading drill + HSL bottom-most tabs (ZERO anim!) + Curve bottom-most tabs (ZERO anim!)
    nav = afterFilterCancel.selectRootTab(EditorRootTab.TONE)
    nav = nav.openToneSubTab(ToneSubTab.LIGHT, initialSnap, maskScoped = false)
    check(nav.drillMode == EditorDrillMode.TONE && nav.toneSubTab == ToneSubTab.LIGHT && nav.lastTransition == EditorTransitionKind.DRILL_IN)
    nav = nav.openToneSubTab(ToneSubTab.COLOR, initialSnap, maskScoped = false)
    check(nav.drillMode == EditorDrillMode.TONE && nav.toneSubTab == ToneSubTab.COLOR && nav.lastTransition == EditorTransitionKind.SUB_SWITCH)

    val hslSnap = EditorSnapshot(ToneParams(exposure = 0.5f), emptyList(), PhotoGeometry(), initialFilter)
    nav = nav.openToneSubTab(ToneSubTab.HSL, hslSnap, maskScoped = false)
    check(nav.drillMode == EditorDrillMode.HSL && nav.lastTransition == EditorTransitionKind.DRILL_IN)
    check(HslDimension.entries.map { it.label } == listOf("色相", "饱和度", "明度"))
    nav = nav.selectHslDimension(HslDimension.SATURATION)
    check(nav.hslDimension == HslDimension.SATURATION && nav.lastTransition == EditorTransitionKind.NONE)
    nav = nav.selectHslDimension(HslDimension.LUMINANCE)
    check(nav.hslDimension == HslDimension.LUMINANCE && nav.lastTransition == EditorTransitionKind.NONE)
    val (afterHslCancel, poppedHsl) = nav.cancelDrill()
    check(afterHslCancel.drillMode == EditorDrillMode.TONE && poppedHsl?.snapshot == hslSnap)

    nav = afterHslCancel.openToneSubTab(ToneSubTab.CURVE, hslSnap, maskScoped = false)
    check(nav.drillMode == EditorDrillMode.CURVE && nav.lastTransition == EditorTransitionKind.DRILL_IN)
    check(CurveChannelTab.entries.map { it.label } == listOf("RGB", "红", "绿", "蓝"))
    for (ch in listOf(CurveChannelTab.RED, CurveChannelTab.GREEN, CurveChannelTab.BLUE, CurveChannelTab.RGB)) {
        nav = nav.selectCurveChannel(ch)
        check(nav.curveChannel == ch && nav.lastTransition == EditorTransitionKind.NONE)
    }

    val coerced = nav.coerceForMaskScope(maskScoped = true)
    check(coerced.drillMode != EditorDrillMode.CURVE && coerced.toneSubTab == ToneSubTab.LIGHT)
    val blockedCurve = coerced.openToneSubTab(ToneSubTab.CURVE, hslSnap, maskScoped = true)
    check(blockedCurve.drillMode != EditorDrillMode.CURVE)

    // 5. Mask Range unified flow: enter -> confirm auto-lands in Tone -> Light!
    val preMaskSnap = EditorSnapshot(ToneParams(), emptyList(), PhotoGeometry(), null)
    val maskLayer = MaskLayer(id = "m1", name = "画笔 1")
    val postMaskSnap = EditorSnapshot(ToneParams(), listOf(maskLayer), PhotoGeometry(), null)
    val maskNav = EditorNavState().enterMaskRange(preMaskSnap, createdMaskId = "m1")
    check(maskNav.isMaskRangeMode && maskNav.lastTransition == EditorTransitionKind.DRILL_IN)
    val confirmedMaskNav = maskNav.confirmMaskRangeToLight(postMaskSnap)
    check(!confirmedMaskNav.isMaskRangeMode && confirmedMaskNav.drillMode == EditorDrillMode.TONE &&
        confirmedMaskNav.toneSubTab == ToneSubTab.LIGHT)
    val (cancelledMaskNav, cancelledEntry) = maskNav.cancelDrill()
    check(!cancelledMaskNav.isDrilled && cancelledEntry?.createdMaskId == "m1" && cancelledEntry.snapshot == preMaskSnap)

    // 6. Slider single-tap fine ±1 stepping & center-zero magnetic snap
    val evRange = -2f..2f
    check(abs(editorSliderStepTap(0f, tapX = 40f, thumbX = 100f, range = evRange) - (-0.05f)) < 0.0001f)
    check(abs(editorSliderStepTap(0f, tapX = 160f, thumbX = 100f, range = evRange) - 0.05f) < 0.0001f)
    check(editorSliderStepTap(0f, tapX = 102f, thumbX = 100f, range = evRange) == 0f)
    val pctRange = -1f..1f
    check(abs(editorSliderStepTap(0.10f, tapX = 200f, thumbX = 100f, range = pctRange) - 0.11f) < 0.0001f)
    check(editorSliderZeroSnap(0.015f, 0f, pctRange) == 0f)
    check(abs(editorSliderZeroSnap(0.12f, 0f, pctRange) - 0.12f) < 0.0001f)

    // 7. Effect primary + expandable sub-sliders & edited dots
    check(effectPrimaryControls().map { it.id } == listOf("纹理", "清晰度", "去朦胧", "暗角", "颗粒", "锐化"))
    check(effectSubControls("暗角").size == 4)
    check(effectSubControls("颗粒").size == 2)
    check(effectSubControls("锐化").size == 3)
    val editedTone = ToneParams(
        exposure = 0.4f,
        hsl = List(ToneParams.HSL_COUNT) { if (it == 0) HslAdjust(0.2f, 0.3f, 0f) else HslAdjust() },
        grading = List(4) { if (it == 0) ColorGrade(0.2f, 0.5f, 0.1f) else ColorGrade() },
        curves = List(4) {
            if (it == 0) ToneCurve(listOf(CurvePoint(0f, 0f), CurvePoint(0.5f, 0.65f), CurvePoint(1f, 1f)))
            else ToneCurve()
        },
    )
    check(hasLightEdits(editedTone) && hasHslEdits(editedTone) && hasHslDimensionEdits(editedTone, 0, HslDimension.SATURATION))
    check(hasCurveChannelEdits(editedTone, 0) && !hasCurveChannelEdits(editedTone, 1))
    check(hasRootTabEdits(EditorRootTab.TONE, editedTone, emptyList(), PhotoGeometry(), null))
    check(hasRootTabEdits(EditorRootTab.FILTER, ToneParams(), emptyList(), PhotoGeometry(), initialFilter))
    check(!hasRootTabEdits(EditorRootTab.FILTER, ToneParams(), emptyList(), PhotoGeometry(), FilterSelection("pixcake-ft00000046-v1", 0)))
    check(hasRootTabEdits(EditorRootTab.CROP, ToneParams(), emptyList(), PhotoGeometry(straighten = 3.5f), null))

    check(!hasRootTabEdits(EditorRootTab.FRAME, ToneParams(), emptyList(), PhotoGeometry(), null))
    check(hasRootTabEdits(EditorRootTab.FRAME, ToneParams(), emptyList(), PhotoGeometry(), null,
        PhotoFrameSelection("exif-gallery-white")))

    println("PASS: 196-LUT catalog & collections, 6-tab root, 3->2 drill-down & rollback, zero-anim HSL/Curve switches, mask-range flow, ±1 tap stepping, zero-snap & edited dots")
}
