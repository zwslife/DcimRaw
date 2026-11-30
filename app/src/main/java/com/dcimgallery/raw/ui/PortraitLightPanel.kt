package com.dcimgallery.raw.ui

import android.graphics.Bitmap
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.dcimgallery.raw.core.geometry.PhotoGeometry
import com.dcimgallery.raw.core.tone.MaskLayer
import com.dcimgallery.raw.core.tone.findFaceLightMasks
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
internal fun PortraitLightPanel(frame: Bitmap, geometry: PhotoGeometry, layers: List<MaskLayer>,
    busy: Boolean, onApply: (List<MaskLayer>) -> Unit, onPick: (EditTool) -> Unit, menuActions: EditorMenuActions) {
    var running by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf("") }
    var addedMaskId by remember { mutableStateOf<String?>(null) }
    val currentLayers by rememberUpdatedState(layers)
    val currentBusy by rememberUpdatedState(busy)
    val applyLayers by rememberUpdatedState(onApply)
    LaunchedEffect(running) {
        if (!running) return@LaunchedEffect
        val before = currentLayers
        try {
            val result = withContext(Dispatchers.Default) { findFaceLightMasks(frame, geometry, before) }
            if (!currentBusy && currentLayers == before) {
                message = when {
                    result.detected == 0 -> "未检测到清晰人脸，可用径向蒙版手动提亮"
                    result.layers.isEmpty() -> "没有需要新增提亮蒙版的人脸"
                    else -> {
                        applyLayers(before + result.layers)
                        addedMaskId = result.layers.last().id
                        "已提亮 ${result.layers.size} 张脸"
                    }
                }
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            message = "暂时无法检测人脸，可用径向蒙版手动提亮"
        } finally {
            running = false
        }
    }
    PorcelainPanel {
        Box(Modifier.fillMaxWidth().padding(horizontal = 12.dp)) {
            EditorToolPicker(PortraitToolEntry, onPick, menuActions = menuActions)
        }
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            StudioPillButton(if (running) "正在检测…" else "面部提亮", { running = true; message = "" },
                icon = StudioSymbol.Sun, filled = true, enabled = !busy && !running)
            if (message.isNotEmpty()) Text(message, color = StudioColors.Muted, fontSize = 12.sp)
            if (layers.any { it.id == addedMaskId }) {
                StudioChoice("调整蒙版", { onPick(MaskToolEntry) }, symbol = StudioSymbol.Scan)
            }
        }
    }
}
