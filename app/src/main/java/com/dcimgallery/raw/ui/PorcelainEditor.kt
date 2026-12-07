package com.dcimgallery.raw.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupProperties
import com.dcimgallery.raw.core.tone.ToneParams
import com.dcimgallery.raw.ui.theme.EditorDarkroomPalette
import com.dcimgallery.raw.ui.theme.LocalDarkAppearance
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.roundToInt


internal data class EditTool(val label: String, val symbol: StudioSymbol)
internal typealias EditorMenuActions = @Composable (dismiss: () -> Unit) -> Unit

internal val ToneTools = listOf(
    EditTool("光线", StudioSymbol.Sun), EditTool("色彩", StudioSymbol.Palette),
    EditTool("混色", StudioSymbol.CircleDot), EditTool("效果", StudioSymbol.Sparkles),
    EditTool("分级", StudioSymbol.Aperture), EditTool("细节", StudioSymbol.Focus),
    EditTool("曲线", StudioSymbol.Curve),
)
internal val MaskToolEntry = EditTool("蒙版", StudioSymbol.Scan)
internal val CropToolEntry = EditTool("旋转裁切", StudioSymbol.Frame)
internal val PortraitToolEntry = EditTool("人像", StudioSymbol.Focus)
internal val FilterToolEntry = EditTool("滤镜", StudioSymbol.Filter)
private val ToolMenuOrder = listOf(0, 6, 1, 2, 3, 4, 5)

@Composable
internal fun EditorEditedDot(visible: Boolean, modifier: Modifier = Modifier) {
    Box(
        modifier
            .size(3.5.dp)
            .clip(CircleShape)
            .background(if (visible) StudioColors.Accent else Color.Transparent)
    )
}

@Composable
internal fun PorcelainPanel(modifier: Modifier = Modifier.fillMaxSize(), content: @Composable ColumnScope.() -> Unit) {
    Column(modifier.clip(RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp))
        .background(StudioColors.Surface)
        .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal))
        .padding(top = 8.dp), content = content)
}

@Composable
internal fun EditorToolPicker(tool: EditTool, onPick: (EditTool) -> Unit, maskOnly: Boolean = false,
    modifier: Modifier = Modifier, menuActions: EditorMenuActions? = null) {
    var expanded by remember { mutableStateOf(false) }
    val choices = buildList {
        if (!maskOnly) add(FilterToolEntry)
        for (index in ToolMenuOrder) {
            if (maskOnly && index == 6) continue
            add(ToneTools[index])
        }
        if (!maskOnly) addAll(listOf(PortraitToolEntry, MaskToolEntry, CropToolEntry))
    }
    Box(modifier) {
        Row(Modifier.heightIn(min = 44.dp).studioPressable { expanded = true }, verticalAlignment = Alignment.CenterVertically) {
            Row(Modifier.heightIn(min = 32.dp).galleryGlass(galleryControlFill(LocalDarkAppearance.current))
                .padding(horizontal = 8.dp, vertical = 3.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                StudioIcon(tool.symbol, Modifier.size(14.dp), tint = StudioColors.Accent)
                Text(tool.label, fontSize = 13.sp, lineHeight = 18.sp, maxLines = 1)
                StudioIcon(StudioSymbol.ChevronRight, Modifier.size(12.dp).rotate(90f), tint = StudioColors.Muted)
            }
        }
        DropdownMenu(expanded, onDismissRequest = { expanded = false }, containerColor = StudioColors.Surface,
            shape = RoundedCornerShape(18.dp), modifier = Modifier.width(248.dp)) {
            choices.chunked(2).forEach { pair ->
                Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp)) {
                    pair.forEach { entry ->
                        StudioChoice(entry.label, {
                            expanded = false
                            onPick(entry)
                        }, Modifier.weight(1f), symbol = entry.symbol, selected = entry == tool)
                    }
                    if (pair.size == 1) Spacer(Modifier.weight(1f))
                }
            }
            if (menuActions != null) {
                HorizontalDivider(Modifier.padding(horizontal = 8.dp, vertical = 3.dp))
                menuActions { expanded = false }
            }
        }
    }
}

@Composable
internal fun EditorAction(symbol: StudioSymbol, label: String, onClick: () -> Unit,
    enabled: Boolean = true, tint: Color = StudioColors.Muted) {
    Box(Modifier.size(44.dp).studioPressable(enabled, onClick = onClick), contentAlignment = Alignment.Center) {
        StudioIcon(symbol, Modifier.size(18.dp), label, tint)
    }
}

private val GradeChoices = listOf(
    Triple("阴影", StudioSymbol.Moon, StudioSymbol.MoonActive),
    Triple("中间调", StudioSymbol.Contrast, StudioSymbol.ContrastActive),
    Triple("高光", StudioSymbol.Sun, StudioSymbol.SunActive),
    Triple("全局", StudioSymbol.Aperture, StudioSymbol.ApertureActive),
)

@Composable
internal fun GradeTabs(grade: Int, onSelect: (Int) -> Unit, modifier: Modifier = Modifier) {
    Row(modifier.widthIn(max = 176.dp)) {
        GradeChoices.forEachIndexed { index, (name, regular, active) ->
            val selected = index == grade
            Box(Modifier.weight(1f).height(44.dp).studioPressable(selected = selected) { onSelect(index) },
                contentAlignment = Alignment.Center) {
                StudioIcon(if (selected) active else regular, Modifier.size(19.dp), name,
                    if (selected) StudioColors.Accent else StudioColors.Muted)
            }
        }
    }
}

internal val EditorSwatches = listOf(
    0xFFF34444, 0xFFFF900A, 0xFFF4CF20, 0xFF47A84A,
    0xFF00AEBE, 0xFF248CE3, 0xFF923CB1, 0xFFE42675,
).map { Color(it) }
private val CurveSwatches = listOf(null, EditorSwatches[0], EditorSwatches[3], EditorSwatches[5])

@Composable
internal fun EditorColorTabs(
    selected: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
    curves: Boolean = false,
    editedFlags: List<Boolean> = emptyList(),
) {
    val names = if (curves) listOf("RGB", "红", "绿", "蓝") else ToneParams.HSL_NAMES
    val colors = if (curves) CurveSwatches else EditorSwatches
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        names.forEachIndexed { index, name ->
            val active = selected == index
            val color = colors[index]
            val edited = editedFlags.getOrElse(index) { false }
            Column(
                Modifier
                    .weight(1f)
                    .height(44.dp)
                    .studioPressable(selected = active) { onSelect(index) }
                    .semantics { contentDescription = name },
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                Box(Modifier.size(22.dp), contentAlignment = Alignment.Center) {
                    Canvas(Modifier.size(if (active) 20.dp else 17.dp)) {
                        if (color != null) drawCircle(color)
                        else listOf(EditorSwatches[0], EditorSwatches[3], EditorSwatches[5]).forEachIndexed { i, ink ->
                            drawArc(ink, -150f + i * 120f, 120f, useCenter = true)
                        }
                        if (active) {
                            drawCircle(
                                color = Color.White,
                                radius = size.minDimension / 2f + 1.5.dp.toPx(),
                                style = androidx.compose.ui.graphics.drawscope.Stroke(1.5.dp.toPx()),
                            )
                        }
                    }
                    if (active) {
                        StudioIcon(StudioSymbol.Check, Modifier.offset(y = 0.6.dp).size(12.dp),
                            tint = Color.Black.copy(alpha = .45f))
                        StudioIcon(StudioSymbol.Check, Modifier.size(11.dp), tint = Color.White)
                    }
                }
                Spacer(Modifier.height(3.dp))
                EditorEditedDot(edited)
            }
        }
    }
}

internal fun sliderGradientFor(controlId: String, hslIndex: Int = 0, gradeHue: Float = 0f): List<Color>? {
    return when (controlId) {
        "色温" -> listOf(Color(0xFF4EA2FF), Color(0xFF565A66), Color(0xFFFFC152))
        "色调" -> listOf(Color(0xFF4CD984), Color(0xFF565A66), Color(0xFFF066C6))
        "hsl_h" -> {
            val prev = EditorSwatches[(hslIndex + EditorSwatches.size - 1) % EditorSwatches.size]
            val cur = EditorSwatches[hslIndex.coerceIn(0, EditorSwatches.lastIndex)]
            val next = EditorSwatches[(hslIndex + 1) % EditorSwatches.size]
            listOf(prev, cur, next)
        }
        "hsl_s" -> {
            val cur = EditorSwatches[hslIndex.coerceIn(0, EditorSwatches.lastIndex)]
            listOf(Color(0xFF5A5E68), cur)
        }
        "hsl_l" -> {
            val cur = EditorSwatches[hslIndex.coerceIn(0, EditorSwatches.lastIndex)]
            listOf(Color(0xFF1A1C22), cur, Color(0xFFF4F5F7))
        }
        "grade_hue" -> listOf(
            Color(0xFFFF4D4D), Color(0xFFFFD84D), Color(0xFF4CD964),
            Color(0xFF3CCCE8), Color(0xFF4C8DFF), Color(0xFFE052D4), Color(0xFFFF4D4D),
        )
        "grade_sat" -> listOf(Color(0xFF5A5E68), Color.hsv((gradeHue * 360f).coerceIn(0f, 359.9f), 0.82f, 0.95f))
        else -> null
    }
}

/**
 * Compact darkroom floating slider supporting:
 * - Single-tap left/right of thumb -> fine ±1 step (never jumps to tap position)
 * - Double-tap track or value -> reset to default with haptic feedback
 * - Dragging -> PixCake Gold floating value bubble + center-zero magnetic snap + haptic
 * - Optional chromatic gradient track & expandable sub-slider button
 */
@Composable
internal fun FloatingParameterSlider(
    label: String,
    display: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    default: Float,
    controlKey: String,
    onChange: (Float) -> Unit,
    onGesture: (Boolean) -> Unit = {},
    trackGradient: List<Color>? = null,
    expandable: Boolean = false,
    expanded: Boolean = false,
    onToggleExpand: (() -> Unit)? = null,
    showHint: Boolean = false,
    onDismissHint: (() -> Unit)? = null,
    compact: Boolean = false,
    modifier: Modifier = Modifier,
) {
    val current by rememberUpdatedState(value)
    val change by rememberUpdatedState(onChange)
    val gesture by rememberUpdatedState(onGesture)
    val haptic = LocalHapticFeedback.current
    val density = LocalDensity.current
    var dragging by remember(controlKey) { mutableStateOf(false) }
    var thumbXFraction by remember(controlKey) { mutableFloatStateOf(0.5f) }
    var trackWidthPx by remember(controlKey) { mutableFloatStateOf(1f) }
    var snappedAtZero by remember(controlKey) { mutableStateOf(abs(value - default) < 0.0005f) }

    DisposableEffect(controlKey) {
        onDispose {
            if (dragging) gesture(false)
            dragging = false
        }
    }

    val edited = abs(value - default) > 0.0005f
    val span = (range.endInclusive - range.start).coerceAtLeast(0.0001f)
    thumbXFraction = ((value.coerceIn(range) - range.start) / span).coerceIn(0f, 1f)

    Column(modifier.fillMaxWidth()) {
        Box(Modifier.fillMaxWidth()) {
            // Floating PixCake Gold value bubble above thumb while dragging (Popup avoids deck clip!)
            if (dragging) {
                val insetPx = with(density) { 10.dp.toPx() }
                val labelColPx = with(density) { (if (compact) 58.dp else 64.dp).toPx() }
                val usableW = (trackWidthPx - insetPx * 2).coerceAtLeast(1f)
                val bubbleHalfW = with(density) { 26.dp.toPx() }
                val centerX = (labelColPx + insetPx + thumbXFraction * usableW - bubbleHalfW).roundToInt().coerceAtLeast(0)
                val offsetY = -with(density) { 32.dp.toPx() }.roundToInt()
                Popup(
                    alignment = Alignment.TopStart,
                    offset = IntOffset(centerX, offsetY),
                    properties = PopupProperties(focusable = false, clippingEnabled = false),
                ) {
                    Box(
                        Modifier
                            .clip(RoundedCornerShape(999.dp))
                            .background(EditorDarkroomPalette.Accent)
                            .padding(horizontal = 9.dp, vertical = 3.dp)
                    ) {
                        Text(
                            display,
                            color = EditorDarkroomPalette.OnAccent,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            fontFamily = FontFamily.Monospace,
                            maxLines = 1,
                        )
                    }
                }
            }

            Row(
                Modifier
                    .fillMaxWidth()
                    .height(if (compact) 36.dp else 44.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    label,
                    color = if (edited) StudioColors.Ink else StudioColors.Muted,
                    fontSize = if (compact) 11.sp else 12.sp,
                    fontWeight = if (edited) FontWeight.Medium else FontWeight.Normal,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.width(if (compact) 58.dp else 64.dp),
                )

                val trackColor = EditorDarkroomPalette.Track
                val accentColor = StudioColors.Accent
                val tickColor = Color.White.copy(alpha = 0.45f)
                val thumbColor = Color.White

                Canvas(
                    Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .semantics {
                            contentDescription = label
                            stateDescription = display
                            progressBarRangeInfo = ProgressBarRangeInfo(value.coerceIn(range), range)
                            setProgress { next -> gesture(true); change(next.coerceIn(range)); gesture(false); true }
                        }
                        .pointerInput(controlKey, range, default) {
                            detectHorizontalDragGestures(
                                onDragStart = { point ->
                                    dragging = true
                                    gesture(true)
                                    val raw = editorSliderValue(point.x, size.width.toFloat(), 10.dp.toPx(), range)
                                    val snapped = editorSliderZeroSnap(raw, default, range)
                                    snappedAtZero = snapped == default
                                    change(snapped)
                                },
                                onDragEnd = {
                                    dragging = false
                                    gesture(false)
                                },
                                onDragCancel = {
                                    dragging = false
                                    gesture(false)
                                },
                            ) { event, _ ->
                                event.consume()
                                val raw = editorSliderValue(event.position.x, size.width.toFloat(), 10.dp.toPx(), range)
                                val snapped = editorSliderZeroSnap(raw, default, range)
                                val nowAtZero = snapped == default
                                if (nowAtZero && !snappedAtZero) {
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                }
                                snappedAtZero = nowAtZero
                                change(snapped)
                            }
                        }
                        .pointerInput(controlKey, range, default) {
                            detectTapGestures(
                                onTap = { point ->
                                    val inset = 10.dp.toPx()
                                    val usable = (size.width.toFloat() - inset * 2).coerceAtLeast(1f)
                                    val curThumbX = inset + ((current.coerceIn(range) - range.start) / span) * usable
                                    val stepped = editorSliderStepTap(current, point.x, curThumbX, range)
                                    if (stepped != current) {
                                        gesture(true)
                                        change(stepped)
                                        gesture(false)
                                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    }
                                },
                                onDoubleTap = {
                                    gesture(true)
                                    change(default)
                                    gesture(false)
                                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                },
                            )
                        }
                ) {
                    trackWidthPx = size.width
                    val inset = 10.dp.toPx()
                    val usable = (size.width - inset * 2).coerceAtLeast(1f)
                    fun xOf(v: Float) = inset + ((v.coerceIn(range) - range.start) / span) * usable
                    val y = size.height / 2f
                    val origin = xOf(if (range.start < 0f && range.endInclusive > 0f) 0f else default.coerceIn(range))
                    val thumb = xOf(current)
                    val trackStroke = if (trackGradient != null) 4.5.dp.toPx() else 3.dp.toPx()

                    if (trackGradient != null && trackGradient.size >= 2) {
                        drawLine(
                            brush = Brush.horizontalGradient(trackGradient, startX = inset, endX = size.width - inset),
                            start = Offset(inset, y),
                            end = Offset(size.width - inset, y),
                            strokeWidth = trackStroke,
                            cap = StrokeCap.Round,
                        )
                    } else {
                        drawLine(trackColor, Offset(inset, y), Offset(size.width - inset, y), trackStroke, StrokeCap.Round)
                        drawLine(accentColor, Offset(origin, y), Offset(thumb, y), trackStroke, StrokeCap.Round)
                    }

                    // Default / Zero tick
                    drawLine(tickColor, Offset(origin, y - 4.5.dp.toPx()), Offset(origin, y + 4.5.dp.toPx()), 1.2.dp.toPx())

                    // Thumb shadow + ring + fill
                    val r = if (dragging) 9.5.dp.toPx() else 8.dp.toPx()
                    drawCircle(Color.Black.copy(alpha = 0.42f), r + 2.dp.toPx(), Offset(thumb, y + 1.dp.toPx()))
                    if (dragging || edited) {
                        drawCircle(accentColor, r + 1.2.dp.toPx(), Offset(thumb, y))
                    }
                    drawCircle(thumbColor, r, Offset(thumb, y))
                }

                // Value readout: double-tap resets to default
                Text(
                    display,
                    color = if (edited) StudioColors.Accent else StudioColors.Muted,
                    fontSize = 11.5.sp,
                    fontFamily = FontFamily.Monospace,
                    fontWeight = if (edited) FontWeight.SemiBold else FontWeight.Normal,
                    textAlign = TextAlign.End,
                    maxLines = 1,
                    modifier = Modifier
                        .width(44.dp)
                        .pointerInput(controlKey, default) {
                            detectTapGestures(onDoubleTap = {
                                gesture(true)
                                change(default)
                                gesture(false)
                                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                            })
                        },
                )

                if (expandable && onToggleExpand != null) {
                    Box(
                        Modifier
                            .padding(start = 6.dp)
                            .size(28.dp)
                            .clip(CircleShape)
                            .background(if (expanded) EditorDarkroomPalette.AccentDim else Color.White.copy(alpha = 0.08f))
                            .border(
                                1.dp,
                                if (expanded) EditorDarkroomPalette.Accent.copy(alpha = 0.6f) else EditorDarkroomPalette.Hairline,
                                CircleShape,
                            )
                            .clickable(onClick = onToggleExpand),
                        contentAlignment = Alignment.Center,
                    ) {
                        StudioIcon(
                            StudioSymbol.ChevronRight,
                            Modifier
                                .size(13.dp)
                                .rotate(if (expanded) -90f else 90f),
                            label = if (expanded) "收起子参数" else "展开子参数",
                            tint = if (expanded) StudioColors.Accent else StudioColors.Ink,
                        )
                    }
                }
            }
        }

        if (showHint && onDismissHint != null) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(top = 2.dp)
                    .clickable(onClick = onDismissHint),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    "轻点左右 ±1 微调 · 双击恢复默认",
                    color = StudioColors.Muted.copy(alpha = 0.8f),
                    fontSize = 10.sp,
                )
            }
        }
    }
}

/** Expandable upward sub-slider bubble for Effect parameters (暗角 / 颗粒 / 锐化). */
@Composable
internal fun EditorSubSliderBubble(
    visible: Boolean,
    title: String,
    controls: List<ChipDef>,
    params: ToneParams,
    scopeKey: String,
    onChange: (ToneParams) -> Unit,
    onGesture: (Boolean) -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
) {
    AnimatedVisibility(
        visible = visible && controls.isNotEmpty(),
        enter = slideInVertically(initialOffsetY = { it / 2 }) + fadeIn(),
        exit = slideOutVertically(targetOffsetY = { it / 2 }) + fadeOut(),
        modifier = modifier,
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 6.dp)
                .clip(RoundedCornerShape(16.dp))
                .background(EditorDarkroomPalette.FloatDeck)
                .border(1.dp, EditorDarkroomPalette.HairlineStrong, RoundedCornerShape(16.dp))
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Row(Modifier.fillMaxWidth().padding(bottom = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("$title · 细节参数", color = StudioColors.Accent, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.weight(1f))
                Text(
                    "收起",
                    color = StudioColors.Muted,
                    fontSize = 11.sp,
                    modifier = Modifier.clickable(onClick = onClose).padding(horizontal = 4.dp, vertical = 2.dp),
                )
            }
            controls.forEach { def ->
                val v = def.get(params)
                FloatingParameterSlider(
                    label = def.label,
                    display = def.format(v),
                    value = v,
                    range = def.range,
                    default = def.default,
                    controlKey = "$scopeKey:sub:${def.id}",
                    onChange = { onChange(def.set(params, it)) },
                    onGesture = onGesture,
                    compact = true,
                )
            }
        }
    }
}

/** Legacy wrapper kept for backward compatibility with auxiliary panels. */
@Composable
internal fun ParameterSlider(label: String, display: String, value: Float, range: ClosedFloatingPointRange<Float>,
    default: Float, controlKey: String, onChange: (Float) -> Unit, onGesture: (Boolean) -> Unit = {},
    ruler: Boolean = false) {
    if (!ruler) {
        FloatingParameterSlider(
            label = label,
            display = display,
            value = value,
            range = range,
            default = default,
            controlKey = controlKey,
            onChange = onChange,
            onGesture = onGesture,
        )
        return
    }
    val current by rememberUpdatedState(value)
    val change by rememberUpdatedState(onChange)
    val gesture by rememberUpdatedState(onGesture)
    DisposableEffect(controlKey) { onDispose { gesture(false) } }
    Column(Modifier.fillMaxWidth().height(56.dp)) {
        Row(Modifier.fillMaxWidth().height(24.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center) {
            Text(display, color = if (abs(value - default) > .0001f) StudioColors.Accent else StudioColors.Muted,
                fontSize = 12.sp, fontFamily = FontFamily.Monospace, maxLines = 1)
        }
        val trackColor = StudioColors.Track
        val accentColor = StudioColors.Accent
        Canvas(Modifier.fillMaxWidth().weight(1f)
            .semantics {
                contentDescription = label
                stateDescription = display
                progressBarRangeInfo = ProgressBarRangeInfo(value.coerceIn(range), range)
                setProgress { next -> gesture(true); change(next.coerceIn(range)); gesture(false); true }
            }
            .pointerInput(controlKey, range) {
                detectHorizontalDragGestures(onDragStart = { point ->
                    gesture(true)
                    change(editorSliderValue(point.x, size.width.toFloat(), 10.dp.toPx(), range))
                }, onDragEnd = { gesture(false) }, onDragCancel = { gesture(false) }) { event, _ ->
                    event.consume()
                    change(editorSliderValue(event.position.x, size.width.toFloat(), 10.dp.toPx(), range))
                }
            }.pointerInput(controlKey, range) {
                detectTapGestures(onDoubleTap = { gesture(true); change(default); gesture(false) })
            }) {
            val inset = 10.dp.toPx()
            val span = (size.width - inset * 2).coerceAtLeast(1f)
            val y = size.height / 2
            val spacing = 8.dp.toPx()
            val center = size.width / 2
            val ticks = floor(span / (2 * spacing)).toInt()
            val shift = (current / 2f) * spacing
            for (index in -ticks..ticks) {
                val x = center + index * spacing - shift % spacing
                drawLine(trackColor, Offset(x, y - 5.dp.toPx()), Offset(x, y + 5.dp.toPx()), 1.dp.toPx())
            }
            drawLine(accentColor, Offset(center, y - 10.dp.toPx()), Offset(center, y + 10.dp.toPx()), 1.5.dp.toPx())
        }
    }
}
