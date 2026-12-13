package com.dcimgallery.raw.ui

import android.graphics.Bitmap
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.dcimgallery.raw.core.media.videoTime
import kotlin.math.roundToInt

/** Only the front ticket owns a playback surface. Keep it attached but hidden
 * during a partial drag so a cancelled swipe can resume at the same position. */
@Composable
internal fun TicketVideo(
    player: GalleryVideoPlayback,
    layout: TicketLayout,
    poster: Bitmap?,
    centered: Boolean,
) {
    val bounds = layout.media
    val density = LocalDensity.current
    val viewport = with(density) {
        Modifier.absoluteOffset { IntOffset(bounds.left.roundToInt(), bounds.top.roundToInt()) }
            .size(bounds.width.toDp(), bounds.height.toDp())
            .graphicsLayer { alpha = if (centered) 1f else 0f }
            .clip(RoundedCornerShape(layout.radius.toDp()))
    }
    Box(viewport, contentAlignment = Alignment.Center) {
        GalleryVideoSurface(player, poster?.let { it.width.toFloat() / it.height },
            Modifier.fillMaxSize().graphicsLayer { alpha = if (player.frameAvailable) 1f else 0f })
        if (player.requested && !player.ready) {
            CircularProgressIndicator(Modifier.size(32.dp), color = Color.White, strokeWidth = 3.dp)
        } else if (!player.playing) {
            Box(Modifier.size(54.dp).background(Color.Black.copy(alpha = .5f), CircleShape),
                contentAlignment = Alignment.Center) {
                StudioIcon(StudioSymbol.Play, Modifier.size(26.dp), tint = Color.White)
            }
        }
        if (player.failed) {
            Text("无法播放，轻点重试", color = Color.White, fontSize = 13.sp,
                modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 14.dp)
                    .background(Color.Black.copy(alpha = .6f), CircleShape).padding(10.dp, 5.dp))
        } else if (player.ready) {
            val seconds by remember(player) { derivedStateOf { player.position / 1000L } }
            Row(Modifier.align(Alignment.BottomStart).padding(12.dp)
                .background(Color.Black.copy(alpha = .55f), CircleShape).padding(9.dp, 5.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically) {
                StudioIcon(if (player.playing) StudioSymbol.Pause else StudioSymbol.Play,
                    Modifier.size(13.dp), tint = Color.White)
                Text(videoTime(seconds * 1000) + " / " + videoTime(player.duration.toLong()),
                    color = Color.White, fontSize = 12.sp)
            }
        }
    }
}
