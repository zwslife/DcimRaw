package com.dcimgallery.raw.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.dialog
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** Shared by the album draft, media details and deletion prompts. */
@Composable
internal fun GallerySheet(
    title: String,
    onDismiss: () -> Unit,
    closeLabel: String = "关闭",
    interceptDismiss: (() -> Unit)? = null,
    content: @Composable ColumnScope.(close: (() -> Unit) -> Unit) -> Unit,
) {
    val progress = remember { Animatable(0f) }
    var afterClose by remember { mutableStateOf<(() -> Unit)?>(null) }
    // Leave the modal barrier in place until the first accepted action finishes sliding out.
    val close: (() -> Unit) -> Unit = { action -> if (afterClose == null) afterClose = action }
    val dismiss = {
        if (afterClose == null) {
            if (interceptDismiss != null) interceptDismiss() else close(onDismiss)
        }
    }
    BackHandler(onBack = dismiss)
    LaunchedEffect(afterClose) {
        val action = afterClose
        if (action == null) progress.animateTo(1f, tween(220))
        else {
            progress.animateTo(0f, tween(180))
            action()
        }
    }
    Box(Modifier.fillMaxSize().semantics { dialog(); paneTitle = title }, contentAlignment = Alignment.BottomCenter) {
        Box(Modifier.matchParentSize().drawBehind { drawRect(Color.Black, alpha = .27f * progress.value) }
            .clickable(interactionSource = null, indication = null, onClick = dismiss)
            .semantics { contentDescription = closeLabel })
        Box(Modifier.windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Top))
            .imePadding()) {
            Column(Modifier.fillMaxWidth().graphicsLayer { translationY = (1f - progress.value) * size.height }
                .clip(RoundedCornerShape(topStart = 30.dp, topEnd = 30.dp)).background(AlbumPaper)
                .pointerInput(Unit) { detectTapGestures {} }
                .navigationBarsPadding().padding(horizontal = 18.dp, vertical = 10.dp)) {
                Spacer(Modifier.align(Alignment.CenterHorizontally).size(36.dp, 4.dp)
                    .background(AlbumMuted.copy(alpha = .35f), CircleShape))
                Spacer(Modifier.height(16.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(title, Modifier.weight(1f).padding(end = 8.dp), fontSize = 21.sp, lineHeight = 28.sp,
                        color = AlbumInk, fontWeight = FontWeight.Bold)
                    AlbumCircle(StudioSymbol.X, closeLabel, dismiss)
                }
                Spacer(Modifier.height(14.dp))
                Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState())) {
                    content(close)
                }
            }
        }
    }
}

internal enum class SheetAction { Primary, Secondary, Destructive }

@Composable
internal fun GallerySheetButton(text: String, enabled: Boolean = true, style: SheetAction = SheetAction.Primary,
    onClick: () -> Unit) {
    Box(Modifier.fillMaxWidth().heightIn(min = 52.dp).alpha(if (enabled) 1f else .48f)
        .background(if (style == SheetAction.Primary) AlbumGold else AlbumSurface, RoundedCornerShape(16.dp))
        .studioPressable(enabled, onClick = onClick).padding(vertical = 10.dp),
        contentAlignment = Alignment.Center) {
        Text(text, fontWeight = FontWeight.SemiBold, fontSize = 15.sp,
            color = when (style) {
                SheetAction.Primary -> AlbumAccentInk
                SheetAction.Secondary -> AlbumInk
                SheetAction.Destructive -> StudioColors.Danger
            })
    }
}
