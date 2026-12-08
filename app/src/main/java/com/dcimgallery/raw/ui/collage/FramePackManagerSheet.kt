package com.dcimgallery.raw.ui.collage

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.dcimgallery.raw.core.collage.FramePackSource
import com.dcimgallery.raw.core.collage.InstalledFramePack
import com.dcimgallery.raw.core.collage.RemoteCatalogState
import com.dcimgallery.raw.ui.PhotoActionSheet
import com.dcimgallery.raw.ui.StudioColors
import com.dcimgallery.raw.ui.theme.EditorDarkroomPalette
import com.dcimgallery.raw.ui.theme.EditorDarkroomTheme

@Composable
internal fun FramePackManagerSheet(
    packs: List<InstalledFramePack>,
    remoteState: RemoteCatalogState,
    importing: Boolean,
    onImportLocalZip: () -> Unit,
    onRefreshRemote: () -> Unit,
    onUninstallPack: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    EditorDarkroomTheme {
        PhotoActionSheet("相框包管理", onDismiss = onDismiss) { colors, _ ->
            // 1. Remote server catalog placeholder section
            Column(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(EditorDarkroomPalette.Card)
                    .border(1.dp, EditorDarkroomPalette.Hairline, RoundedCornerShape(12.dp))
                    .padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        "在线相框库",
                        color = colors.ink,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        "即将上线",
                        color = EditorDarkroomPalette.Accent,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier
                            .clip(RoundedCornerShape(999.dp))
                            .background(EditorDarkroomPalette.AccentDim)
                            .padding(horizontal = 8.dp, vertical = 2.dp),
                    )
                }
                val remoteText = when (remoteState) {
                    is RemoteCatalogState.Placeholder -> remoteState.message
                    RemoteCatalogState.Loading -> "正在检查在线相框库…"
                    is RemoteCatalogState.Ready -> "发现 ${remoteState.catalog.packs.size} 套在线相框包"
                    is RemoteCatalogState.Error -> remoteState.message
                }
                Text(remoteText, color = colors.muted, fontSize = 12.sp, lineHeight = 17.sp)
                Box(
                    Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .background(EditorDarkroomPalette.CardElevated)
                        .clickable(onClick = onRefreshRemote)
                        .padding(horizontal = 10.dp, vertical = 6.dp),
                ) {
                    Text("检查云端更新（占位）", color = colors.ink, fontSize = 12.sp)
                }
            }

            Spacer(Modifier.height(12.dp))

            // 2. Local external .zip import button
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(44.dp)
                    .clip(RoundedCornerShape(11.dp))
                    .background(if (importing) EditorDarkroomPalette.CardElevated else StudioColors.Accent)
                    .clickable(enabled = !importing, onClick = onImportLocalZip),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    if (importing) "正在导入并校验相框包…" else "+ 导入本地相框包 (.zip)",
                    color = if (importing) colors.muted else StudioColors.OnAccent,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                )
            }

            Spacer(Modifier.height(14.dp))
            Text("已安装相框包 (${packs.size})", color = colors.muted, fontSize = 12.sp, fontWeight = FontWeight.Medium)
            Spacer(Modifier.height(8.dp))

            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                packs.forEach { pack ->
                    val isBuiltin = pack.source == FramePackSource.BUILTIN
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(EditorDarkroomPalette.Card)
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                pack.packName,
                                color = colors.ink,
                                fontSize = 13.5.sp,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                "v${pack.packVersion} · ${pack.frames.size} 款相框 · " +
                                    when (pack.source) {
                                        FramePackSource.BUILTIN -> "内置"
                                        FramePackSource.EXTERNAL_LOCAL -> "本地导入"
                                        FramePackSource.REMOTE_CACHE -> "在线缓存"
                                    },
                                color = colors.muted,
                                fontSize = 11.5.sp,
                            )
                        }
                        if (!isBuiltin) {
                            Box(
                                Modifier
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(Color(0xFF472326))
                                    .clickable { onUninstallPack(pack.packId) }
                                    .padding(horizontal = 10.dp, vertical = 6.dp),
                            ) {
                                Text("卸载", color = Color(0xFFFF9BA0), fontSize = 12.sp, fontWeight = FontWeight.Medium)
                            }
                        }
                    }
                }
            }
        }
    }
}
