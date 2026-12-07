package com.dcimgallery.raw.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.dcimgallery.raw.core.tone.CurvePoint
import com.dcimgallery.raw.core.tone.ToneCurve
import com.dcimgallery.raw.core.tone.ToneParams
import com.dcimgallery.raw.ui.theme.LocalDarkAppearance
import kotlin.math.roundToInt


internal val CurvePlotFooterHeight = 28.dp
private val CurvePointInset = 6.dp

@Composable
internal fun CurveEditor(params: ToneParams, onChange: (ToneParams) -> Unit,
    scopeKey: String, channel: Int, onGesture: (Boolean) -> Unit) {
    var selectedPoint by remember(scopeKey, channel) { mutableIntStateOf(-1) }
    val current by rememberUpdatedState(params)
    val change by rememberUpdatedState(onChange)
    val gesture by rememberUpdatedState(onGesture)
    val curve = params.curves.getOrElse(channel) { ToneCurve() }
    val names = listOf("RGB", "红", "绿", "蓝")
    val dark = LocalDarkAppearance.current
    val ink = StudioColors.Ink
    val tint = when (channel) {
        1 -> if (dark) Color(0xFFF18A86) else Color(0xFFB73834)
        2 -> if (dark) Color(0xFF84C49A) else Color(0xFF21784A)
        3 -> if (dark) Color(0xFF82AEE7) else Color(0xFF275EBA)
        else -> ink
    }
    val grid = StudioColors.Track
    val diagonal = StudioColors.Muted.copy(alpha = .35f)
    val pointFill = StudioColors.Surface
    val samples = remember(curve) { curve.lut() }
    fun points() = current.curves.getOrElse(channel) { ToneCurve() }.points
    fun update(next: List<CurvePoint>) {
        val curves = List(4) { current.curves.getOrElse(it) { ToneCurve() } }.toMutableList()
        curves[channel] = ToneCurve(next)
        change(current.copy(curves = curves))
    }
    fun nearest(at: Offset, width: Float, height: Float, inset: Float, radius: Float): Int {
        return points().indices.minByOrNull { index ->
            val p = points()[index]
            (Offset(inset + p.x * width, inset + (1f - p.y) * height) - at).getDistance()
        }?.takeIf { index ->
            val p = points()[index]
            (Offset(inset + p.x * width, inset + (1f - p.y) * height) - at).getDistance() <= radius
        } ?: -1
    }
    fun selectOrAdd(at: Offset, width: Float, height: Float, inset: Float, radius: Float) {
        val found = nearest(at, width, height, inset, radius)
        if (found >= 0) { selectedPoint = found; return }
        val x = ((at.x - inset) / width).coerceIn(.008f, .992f)
        val p = points()
        if (x <= p.first().x + .008f || x >= p.last().x - .008f) { selectedPoint = -1; return }
        if (p.size >= 16 || p.any { kotlin.math.abs(it.x - x) < .008f }) { selectedPoint = -1; return }
        val next = (p + CurvePoint(x, (1f - (at.y - inset) / height).coerceIn(0f, 1f))).sortedBy { it.x }
        selectedPoint = next.indexOfFirst { it.x == x }
        update(next)
    }
    DisposableEffect(scopeKey, channel) { onDispose { gesture(false) } }
    BoxWithConstraints(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        val plotSize = minOf(maxWidth, (maxHeight - CurvePlotFooterHeight).coerceAtLeast(0.dp))
        Column(Modifier.width(plotSize)) {
            if (plotSize > 28.dp) Canvas(Modifier.size(plotSize)
                .semantics { contentDescription = "${names[channel]}曲线，点按添加控制点，拖动调整，双击删除中间点" }
                .pointerInput(scopeKey, channel) {
                    val inset = CurvePointInset.toPx()
                    detectDragGestures(onDragStart = { at ->
                        gesture(true)
                        selectOrAdd(at, size.width - inset*2, size.height - inset*2, inset, 24.dp.toPx())
                    }, onDragEnd = { gesture(false) }, onDragCancel = { gesture(false) }) { event, _ ->
                        event.consume()
                        val p = points(); val index = selectedPoint
                        if (index in p.indices) {
                            val lower = if (index == 0) 0f else p[index - 1].x + .004f
                            val upper = if (index == p.lastIndex) 1f else p[index + 1].x - .004f
                            val x = ((event.position.x - inset) / (size.width - inset*2)).coerceIn(lower, upper)
                            val y = (1f - (event.position.y - inset) / (size.height - inset*2)).coerceIn(0f, 1f)
                            update(p.toMutableList().also { it[index] = CurvePoint(x, y) })
                        }
                    }
                }.pointerInput(scopeKey, channel) {
                    val inset = CurvePointInset.toPx()
                    detectTapGestures(onTap = { at ->
                        gesture(true)
                        selectOrAdd(at, size.width - inset*2, size.height - inset*2, inset, 24.dp.toPx())
                        gesture(false)
                    }, onDoubleTap = { at ->
                        val index = nearest(at, size.width - inset*2, size.height - inset*2, inset, 24.dp.toPx())
                        if (index > 0 && index < points().lastIndex) {
                            gesture(true); update(points().filterIndexed { i, _ -> i != index })
                            selectedPoint = -1; gesture(false)
                        }
                    })
                }) {
                val inset = CurvePointInset.toPx(); val w = size.width - inset*2; val h = size.height - inset*2
                fun position(x: Float, y: Float) = Offset(inset + x*w, inset + (1f - y)*h)
                // Signed distance from the identity diagonal: transparent at neutral,
                // increasingly colored toward the upper-left/lower-right corners.
                val upper = listOf(Color.White, Color(0xFFE54B47), Color(0xFF36A45B), Color(0xFF457BE8))[channel]
                val lower = listOf(if (dark) Color.Black else ink, Color(0xFF10BFC7), Color(0xFFD34DB8), Color(0xFFE6C52E))[channel]
                val center = Offset(inset + w / 2f, inset + h / 2f)
                val normal = Offset(h, w) * (w * h / (w * w + h * h))
                drawRect(Brush.linearGradient(
                    0f to upper.copy(alpha = .48f), .5f to upper.copy(alpha = 0f),
                    1f to lower.copy(alpha = .48f),
                    start = center - normal, end = center + normal))
                repeat(5) { i ->
                    val f = i/4f
                    drawLine(grid, position(f, 0f), position(f, 1f), 1.dp.toPx())
                    drawLine(grid, position(0f, f), position(1f, f), 1.dp.toPx())
                }
                drawLine(diagonal, position(0f, 0f), position(1f, 1f), 1.dp.toPx())
                val path = Path()
                samples.forEachIndexed { i, y ->
                    val p = position(i/255f, y/255f)
                    if (i == 0) path.moveTo(p.x, p.y) else path.lineTo(p.x, p.y)
                }
                drawPath(path, tint, style = Stroke(2.dp.toPx()))
                curve.points.forEachIndexed { i, p ->
                    val center = position(p.x, p.y)
                    if (i == selectedPoint) drawCircle(tint.copy(alpha = .14f), 11.dp.toPx(), center)
                    drawCircle(pointFill, 5.dp.toPx(), center)
                    drawCircle(tint, 5.dp.toPx(), center, style = Stroke(1.5.dp.toPx()))
                }
            }
            val point = curve.points.getOrNull(selectedPoint)
            Row(Modifier.fillMaxWidth().height(CurvePlotFooterHeight), verticalAlignment = Alignment.CenterVertically) {
                Text("${names[channel]}通道", fontSize = 11.sp, color = tint,
                    modifier = Modifier.padding(end = 8.dp))
                if (point != null) {
                    Text("输入 ${(point.x * 255).roundToInt()} · 输出 ${(point.y * 255).roundToInt()}",
                        fontSize = 10.sp, color = StudioColors.Muted)
                } else {
                    Text("点按加点 · 双击删点", fontSize = 10.sp, color = StudioColors.Muted)
                }
                Spacer(Modifier.weight(1f))
                if (selectedPoint > 0 && selectedPoint < curve.points.lastIndex) {
                    Text("删点", color = StudioColors.Accent, fontSize = 11.sp, modifier = Modifier.clickable {
                        gesture(true); update(points().filterIndexed { i, _ -> i != selectedPoint })
                        selectedPoint = -1; gesture(false)
                    }.padding(horizontal = 8.dp, vertical = 4.dp))
                }
                val changed = curve != ToneCurve()
                Text("复位本通道", color = if (changed) StudioColors.Accent else StudioColors.Muted, fontSize = 11.sp,
                    modifier = Modifier.clickable(enabled = changed) {
                        update(ToneCurve().points)
                        selectedPoint = -1
                    }.padding(horizontal = 8.dp, vertical = 4.dp))
            }
        }
    }
}
