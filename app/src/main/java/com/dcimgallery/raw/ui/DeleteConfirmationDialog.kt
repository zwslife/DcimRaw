package com.dcimgallery.raw.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.dcimgallery.raw.data.db.PhotoEntity
import com.dcimgallery.raw.data.db.isVideo

@Composable
internal fun DeleteConfirmationDialog(
    items: List<PhotoEntity>, onConfirm: () -> Unit, onDismiss: () -> Unit, permanent: Boolean = false,
) {
    val count = items.size
    val action = if (permanent) "彻底删除" else "删除"
    val title = when {
        items.all { it.isVideo } -> if (count == 1) "${action}这段视频？" else "$action $count 段视频？"
        items.any { it.isVideo } -> "$action $count 项照片和视频？"
        count == 1 -> "${action}这张原片？"
        else -> "$action $count 张原片？"
    }
    PhotoActionSheet(title, onDismiss) { colors, close ->
        Text(if (permanent) "删除后无法恢复。" else "可在「最近删除」中恢复。",
            color = colors.muted, modifier = Modifier.padding(bottom = 12.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            PhotoSheetButton(if (permanent) "彻底删除" else "确认删除", colors.danger, colors.dangerFill) { close(onConfirm) }
            PhotoSheetButton("取消", colors.ink, colors.neutral) { close(onDismiss) }
        }
    }
}

@Composable
internal fun MediaManagementDialog(onAuthorize: () -> Unit, onSkip: () -> Unit, onDismiss: () -> Unit) {
    PhotoActionSheet("免去重复系统授权", onDismiss) { colors, close ->
        Text("在接下来的系统设置中，允许糖水片管理媒体。授权后，删除系统相册的照片或视频无需逐次进行系统确认。使用删除按钮时仍会显示糖水片的确认弹窗。\n\n此权限用于您主动发起的删除操作，可随时在系统设置中撤销。也可暂不授权，继续逐次确认。",
            Modifier.padding(bottom = 16.dp), color = colors.muted, fontSize = 14.sp)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            PhotoSheetButton("暂不授权", colors.ink, colors.neutral) { close(onSkip) }
            PhotoSheetButton("前往授权", StudioColors.OnAccent, StudioColors.Accent) { close(onAuthorize) }
        }
    }
}
