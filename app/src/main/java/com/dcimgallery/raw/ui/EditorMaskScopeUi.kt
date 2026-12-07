package com.dcimgallery.raw.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import com.dcimgallery.raw.core.tone.MaskLayer
import com.dcimgallery.raw.core.tone.MaskTool
import com.dcimgallery.raw.ui.theme.EditorDarkroomPalette
import kotlin.math.roundToInt

internal enum class MaskRangeParam(val label: String) {
    SIZE("大小"),
    FEATHER("羽化"),
    OPACITY("不透明度"),
    ROTATION("旋转"),
}

internal fun maskToolLabel(tool: MaskTool): String = when (tool) {
    MaskTool.BRUSH -> "画笔"
    MaskTool.LINEAR -> "线性"
    MaskTool.RADIAL -> "径向"
}

/** Anchored darkroom Scope Popup: switch between 全图 / existing masks / create new mask (画笔·线性·径向·智能人脸). */
@Composable
internal fun MaskScopePopup(
    layers: List<MaskLayer>,
    scopeMaskId: String?,
    detectingFace: Boolean,
    onSelectGlobal: () -> Unit,
    onSelectMask: (String) -> Unit,
    onEditMaskRange: (String) -> Unit,
    onToggleMaskEnabled: (String) -> Unit,
    onDuplicateMask: (String) -> Unit,
    onRenameMask: (String, String) -> Unit,
    onDeleteMask: (String) -> Unit,
    onCreateMask: (MaskTool) -> Unit,
    onCreateFaceMask: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var renamingLayer by remember { mutableStateOf<MaskLayer?>(null) }
    var renameText by remember { mutableStateOf("") }

    Column(
        modifier
            .widthIn(min = 256.dp, max = 312.dp)
            .clip(RoundedCornerShape(18.dp))
            .background(Color(0xF017191F))
            .border(1.dp, EditorDarkroomPalette.HairlineStrong, RoundedCornerShape(18.dp))
            .padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text(
            "调色作用域",
            color = StudioColors.Muted,
            fontSize = 11.sp,
            fontWeight = FontWeight.Medium,
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
        )

        // Global scope option
        val globalActive = scopeMaskId == null
        Row(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
                .background(if (globalActive) EditorDarkroomPalette.AccentDim else Color.White.copy(alpha = 0.04f))
                .border(
                    1.dp,
                    if (globalActive) EditorDarkroomPalette.Accent.copy(alpha = 0.55f) else Color.Transparent,
                    RoundedCornerShape(12.dp),
                )
                .clickable { onSelectGlobal(); onDismiss() }
                .padding(horizontal = 10.dp, vertical = 9.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            StudioIcon(StudioSymbol.Images, Modifier.size(16.dp), tint = if (globalActive) StudioColors.Accent else StudioColors.Ink)
            Text(
                "全图调色",
                color = if (globalActive) StudioColors.Accent else StudioColors.Ink,
                fontSize = 13.sp,
                fontWeight = if (globalActive) FontWeight.SemiBold else FontWeight.Normal,
                modifier = Modifier.weight(1f),
            )
            if (globalActive) StudioIcon(StudioSymbol.Check, Modifier.size(14.dp), tint = StudioColors.Accent)
        }

        if (layers.isNotEmpty()) {
            HorizontalDivider(color = EditorDarkroomPalette.Hairline)
            layers.forEach { layer ->
                val active = layer.id == scopeMaskId
                val primaryTool = layer.components.firstOrNull()?.tool ?: MaskTool.BRUSH
                val typeTag = if (layer.id.startsWith("face-light:")) "人脸" else maskToolLabel(primaryTool)
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(if (active) EditorDarkroomPalette.AccentDim else Color.White.copy(alpha = 0.03f))
                        .border(
                            1.dp,
                            if (active) EditorDarkroomPalette.Accent.copy(alpha = 0.55f) else Color.Transparent,
                            RoundedCornerShape(12.dp),
                        )
                        .clickable { onSelectMask(layer.id); onDismiss() }
                        .padding(horizontal = 10.dp, vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Box(
                        Modifier
                            .size(8.dp)
                            .clip(CircleShape)
                            .background(if (layer.enabled) Color(0xFFFF525C) else StudioColors.Muted.copy(alpha = 0.4f))
                    )
                    Column(Modifier.weight(1f)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(
                                layer.name,
                                color = if (active) StudioColors.Accent else StudioColors.Ink,
                                fontSize = 12.5.sp,
                                fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                typeTag,
                                color = StudioColors.Muted,
                                fontSize = 9.5.sp,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(4.dp))
                                    .background(Color.White.copy(alpha = 0.07f))
                                    .padding(horizontal = 4.dp, vertical = 1.dp),
                            )
                        }
                    }
                    // Quick actions: range, toggle, rename, duplicate, delete
                    ScopeSmallAction(StudioSymbol.Brush, "调整范围") { onEditMaskRange(layer.id); onDismiss() }
                    ScopeSmallAction(
                        if (layer.enabled) StudioSymbol.Sun else StudioSymbol.CircleOff,
                        if (layer.enabled) "隐藏蒙版" else "启用蒙版",
                        tint = if (layer.enabled) StudioColors.Ink else StudioColors.Muted,
                    ) { onToggleMaskEnabled(layer.id) }
                    ScopeSmallAction(StudioSymbol.Pencil, "重命名") {
                        renamingLayer = layer
                        renameText = layer.name
                    }
                    ScopeSmallAction(StudioSymbol.Copy, "复制蒙版") { onDuplicateMask(layer.id) }
                    ScopeSmallAction(StudioSymbol.Trash2, "删除蒙版", tint = StudioColors.Danger) { onDeleteMask(layer.id) }
                }
            }
        }

        HorizontalDivider(color = EditorDarkroomPalette.Hairline)
        Text(
            "+ 添加局部蒙版",
            color = StudioColors.Muted,
            fontSize = 11.sp,
            fontWeight = FontWeight.Medium,
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
        )
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            MaskCreateCard(StudioSymbol.Brush, "画笔", Modifier.weight(1f)) { onCreateMask(MaskTool.BRUSH); onDismiss() }
            MaskCreateCard(StudioSymbol.RectangleHorizontal, "线性", Modifier.weight(1f)) { onCreateMask(MaskTool.LINEAR); onDismiss() }
            MaskCreateCard(StudioSymbol.CircleDashed, "径向", Modifier.weight(1f)) { onCreateMask(MaskTool.RADIAL); onDismiss() }
            MaskCreateCard(
                StudioSymbol.Focus,
                if (detectingFace) "识别中" else "智能人脸",
                Modifier.weight(1f),
                enabled = !detectingFace,
            ) { onCreateFaceMask(); onDismiss() }
        }
    }

    renamingLayer?.let { layer ->
        Dialog(onDismissRequest = { renamingLayer = null }) {
            Column(
                Modifier
                    .clip(RoundedCornerShape(18.dp))
                    .background(EditorDarkroomPalette.Panel)
                    .border(1.dp, EditorDarkroomPalette.HairlineStrong, RoundedCornerShape(18.dp))
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text("重命名蒙版", color = StudioColors.Ink, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                BasicTextField(
                    value = renameText,
                    onValueChange = { renameText = it.take(18) },
                    singleLine = true,
                    textStyle = TextStyle(color = StudioColors.Ink, fontSize = 14.sp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(EditorDarkroomPalette.Card)
                        .border(1.dp, EditorDarkroomPalette.HairlineStrong, RoundedCornerShape(10.dp))
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                )
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    Text(
                        "取消",
                        color = StudioColors.Muted,
                        fontSize = 13.sp,
                        modifier = Modifier.clickable { renamingLayer = null }.padding(horizontal = 12.dp, vertical = 6.dp),
                    )
                    Text(
                        "确定",
                        color = StudioColors.Accent,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.clickable {
                            val trimmed = renameText.trim()
                            if (trimmed.isNotEmpty()) onRenameMask(layer.id, trimmed)
                            renamingLayer = null
                        }.padding(horizontal = 12.dp, vertical = 6.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun ScopeSmallAction(
    symbol: StudioSymbol,
    label: String,
    tint: Color = StudioColors.Muted,
    onClick: () -> Unit,
) {
    Box(
        Modifier
            .size(26.dp)
            .clip(CircleShape)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        StudioIcon(symbol, Modifier.size(14.dp), label = label, tint = tint)
    }
}

@Composable
private fun MaskCreateCard(
    symbol: StudioSymbol,
    label: String,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    Column(
        modifier
            .height(54.dp)
            .studioPressable(enabled = enabled, onClick = onClick)
            .clip(RoundedCornerShape(12.dp))
            .background(EditorDarkroomPalette.Card)
            .border(1.dp, EditorDarkroomPalette.Hairline, RoundedCornerShape(12.dp))
            .padding(vertical = 7.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.SpaceBetween,
    ) {
        StudioIcon(symbol, Modifier.size(17.dp), label = label, tint = StudioColors.Accent)
        Text(label, color = StudioColors.Ink, fontSize = 10.5.sp, maxLines = 1)
    }
}

/** Floating slider deck while painting/dragging mask range. */
@Composable
internal fun MaskRangeFloatingDeck(
    tool: MaskTool,
    subtract: Boolean,
    activeParam: MaskRangeParam,
    radius: Float,
    feather: Float,
    opacity: Float,
    rotation: Float,
    onRadius: (Float) -> Unit,
    onFeather: (Float) -> Unit,
    onOpacity: (Float) -> Unit,
    onRotation: (Float) -> Unit,
    onGesture: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    val guideText = when (tool) {
        MaskTool.BRUSH -> if (subtract) "手指在画面上涂抹以擦除蒙版区域" else "手指在画面上直接涂抹以绘制蒙版区域"
        MaskTool.LINEAR -> "拖动画面上的渐变控制点调整线性范围"
        MaskTool.RADIAL -> "拖动中心/边缘或旋转手柄调整椭圆范围"
    }
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(
            guideText,
            color = StudioColors.Accent.copy(alpha = 0.9f),
            fontSize = 11.sp,
            modifier = Modifier.padding(bottom = 1.dp),
        )
        when (activeParam) {
            MaskRangeParam.SIZE -> FloatingParameterSlider(
                label = "画笔大小",
                display = "${(radius * 100).roundToInt()}",
                value = radius,
                range = 0.015f..0.22f,
                default = 0.06f,
                controlKey = "mask:size",
                onChange = onRadius,
                onGesture = onGesture,
            )
            MaskRangeParam.FEATHER -> FloatingParameterSlider(
                label = "羽化",
                display = "${(feather * 100).roundToInt()}%",
                value = feather,
                range = 0f..1f,
                default = 0.45f,
                controlKey = "mask:feather",
                onChange = onFeather,
                onGesture = onGesture,
            )
            MaskRangeParam.OPACITY -> FloatingParameterSlider(
                label = "不透明度",
                display = "${(opacity * 100).roundToInt()}%",
                value = opacity,
                range = 0.05f..1f,
                default = 1f,
                controlKey = "mask:opacity",
                onChange = onOpacity,
                onGesture = onGesture,
            )
            MaskRangeParam.ROTATION -> FloatingParameterSlider(
                label = "旋转角度",
                display = "${rotation.roundToInt()}°",
                value = rotation,
                range = -180f..180f,
                default = 0f,
                controlKey = "mask:rotation",
                onChange = onRotation,
                onGesture = onGesture,
            )
        }
    }
}

/** Upper strip for Mask Range mode: Brush (涂抹/擦除/大小/羽化/不透明度/反转) or Linear/Radial (羽化/旋转/不透明度/反转). */
@Composable
internal fun MaskRangeToolsStrip(
    tool: MaskTool,
    subtract: Boolean,
    inverted: Boolean,
    activeParam: MaskRangeParam,
    onSubtract: (Boolean) -> Unit,
    onSelectParam: (MaskRangeParam) -> Unit,
    onToggleInvert: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = 12.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (tool == MaskTool.BRUSH) {
            RangeChipButton(StudioSymbol.Brush, "涂抹", active = !subtract) { onSubtract(false) }
            RangeChipButton(StudioSymbol.Minus, "擦除", active = subtract) { onSubtract(true) }
            Box(Modifier.width(1.dp).height(26.dp).background(EditorDarkroomPalette.HairlineStrong))
            RangeChipButton(StudioSymbol.Radius, "大小", active = activeParam == MaskRangeParam.SIZE) {
                onSelectParam(MaskRangeParam.SIZE)
            }
        }
        RangeChipButton(StudioSymbol.Blend, "羽化", active = activeParam == MaskRangeParam.FEATHER) {
            onSelectParam(MaskRangeParam.FEATHER)
        }
        if (tool == MaskTool.RADIAL) {
            RangeChipButton(StudioSymbol.RotateCw, "旋转", active = activeParam == MaskRangeParam.ROTATION) {
                onSelectParam(MaskRangeParam.ROTATION)
            }
        }
        RangeChipButton(StudioSymbol.Droplet, "不透明度", active = activeParam == MaskRangeParam.OPACITY) {
            onSelectParam(MaskRangeParam.OPACITY)
        }
        RangeChipButton(StudioSymbol.FlipHorizontal, "反转", active = inverted) {
            onToggleInvert()
        }
    }
}

@Composable
private fun RangeChipButton(
    symbol: StudioSymbol,
    label: String,
    active: Boolean,
    onClick: () -> Unit,
) {
    val tint = if (active) StudioColors.Accent else StudioColors.Muted
    Column(
        Modifier
            .widthIn(min = 52.dp)
            .height(48.dp)
            .studioPressable(selected = active, onClick = onClick)
            .clip(RoundedCornerShape(12.dp))
            .background(if (active) EditorDarkroomPalette.AccentDim else EditorDarkroomPalette.Card)
            .border(
                1.dp,
                if (active) EditorDarkroomPalette.Accent.copy(alpha = 0.5f) else EditorDarkroomPalette.Hairline,
                RoundedCornerShape(12.dp),
            )
            .padding(horizontal = 10.dp, vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.SpaceBetween,
    ) {
        StudioIcon(symbol, Modifier.size(16.dp), label = label, tint = tint)
        Text(label, color = if (active) StudioColors.Accent else StudioColors.Ink, fontSize = 10.5.sp, maxLines = 1)
    }
}
