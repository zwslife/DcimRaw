package com.dcimgallery.raw.ui

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.dcimgallery.raw.data.db.PhotoEntity
import com.dcimgallery.raw.data.db.isVideo

internal fun deletionTitle(items: List<PhotoEntity>, permanent: Boolean): String {
    val count = items.size
    val action = if (permanent) "彻底删除" else "删除"
    return when {
        items.all { it.isVideo } -> if (count == 1) "${action}这段视频？" else "$action $count 段视频？"
        items.any { it.isVideo } -> "$action $count 项照片和视频？"
        count == 1 -> "${action}这张原片？"
        else -> "$action $count 张原片？"
    }
}

@Composable
internal fun DeleteConfirmationDialog(
    items: List<PhotoEntity>, onConfirm: () -> Unit, onDismiss: () -> Unit, permanent: Boolean = false,
) {
    GallerySheet(deletionTitle(items, permanent), onDismiss, closeLabel = "取消删除") { close ->
        Text(if (permanent) "彻底删除后无法恢复。" else "删除后可在「最近删除」中恢复。",
            Modifier.padding(bottom = 16.dp), color = AlbumMuted, fontSize = 15.sp)
        GallerySheetButton(if (permanent) "彻底删除" else "确认删除", style = SheetAction.Destructive) { close(onConfirm) }
        Spacer(Modifier.height(16.dp))
        GallerySheetButton("取消") { close(onDismiss) }
    }
}

@Composable
internal fun MediaManagementDialog(onAuthorize: () -> Unit, onSkip: () -> Unit, onDismiss: () -> Unit) {
    GallerySheet("免去重复系统授权", onDismiss) { close ->
        Text("在接下来的系统设置中，允许糖水片管理媒体。授权后，删除系统相册的照片或视频无需逐次进行系统确认。在大图或列表中删除时，糖水片仍会弹窗确认。快删中的标记可在退出前撤销，退出时统一移入「最近删除」。\n\n此权限用于您主动发起的删除操作，可随时在系统设置中撤销。也可暂不授权，继续逐次确认。",
            Modifier.padding(bottom = 16.dp), color = AlbumMuted, fontSize = 14.sp, lineHeight = 22.sp)
        GallerySheetButton("前往授权") { close(onAuthorize) }
        Spacer(Modifier.height(8.dp))
        GallerySheetButton("暂不授权", style = SheetAction.Secondary) { close(onSkip) }
    }
}
