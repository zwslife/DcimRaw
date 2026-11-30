package com.dcimgallery.raw.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.dialog
import androidx.compose.ui.semantics.invisibleToUser
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.dcimgallery.raw.ui.theme.LocalDarkAppearance
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch

private val SlideIn = spring(dampingRatio = .68f, stiffness = 460f, visibilityThreshold = .001f)
private val SlideOut = CubicBezierEasing(.4f, 0f, .85f, .5f)
private val SheetBottomGap = 12.dp

@OptIn(ExperimentalComposeUiApi::class)
internal fun Modifier.behindPhotoSheet(presented: Boolean): Modifier =
    if (presented) focusProperties { canFocus = false }.clearAndSetSemantics { invisibleToUser() } else this

internal class PhotoSheetColors(dark: Boolean) {
    val surface = if (dark) Color(0xFF25262A) else Color.White
    val neutral = if (dark) Color(0xFF37383E) else Color(0xFFEDEDF0)
    val ink = if (dark) Color(0xFFF3F3F6) else Color(0xFF191A1D)
    val muted = if (dark) Color(0xFFB9BAC3) else Color(0xFF5A5D66)
    val danger = if (dark) Color(0xFFFFB7AE) else Color(0xFF8D211F)
    val dangerFill = if (dark) Color(0xFF512927) else Color(0xFFFAE7E5)
}

@Composable
internal fun PhotoActionSheet(
    title: String,
    onDismiss: () -> Unit,
    content: @Composable ColumnScope.(PhotoSheetColors, close: (() -> Unit) -> Unit) -> Unit,
) {
    val latestDismiss by rememberUpdatedState(onDismiss)
    val dark = LocalDarkAppearance.current
    val colors = remember(dark) { PhotoSheetColors(dark) }
    val slide = remember { Animatable(0f) }
    val dim = remember { Animatable(0f) }
    var afterClose by remember { mutableStateOf<(() -> Unit)?>(null) }
    val close: (() -> Unit) -> Unit = { action -> if (afterClose == null) afterClose = action }
    val dismiss = { close { latestDismiss() } }
    val focusManager = LocalFocusManager.current

    BackHandler(onBack = dismiss)
    LaunchedEffect(Unit) { focusManager.clearFocus(force = true) }

    LaunchedEffect(afterClose) {
        val action = afterClose
        val entering = action == null
        val target = if (entering) 1f else 0f
        coroutineScope {
            launch { dim.animateTo(target, tween(if (entering) 200 else 180, easing = LinearOutSlowInEasing)) }
            launch { slide.animateTo(target, if (entering) SlideIn else tween(210, easing = SlideOut)) }
        }
        action?.invoke()
    }

    val density = LocalDensity.current
    val bottomGap = WindowInsets.navigationBars.getBottom(density) + with(density) { SheetBottomGap.toPx() }
    BoxWithConstraints(
        Modifier.fillMaxSize().clipToBounds().semantics { dialog(); paneTitle = title },
        contentAlignment = Alignment.BottomCenter,
    ) {
        val panelWidth = (maxWidth * .84f).coerceAtMost(360.dp)
        val maxPanelHeight = maxHeight * .8f
        Box(Modifier.matchParentSize().drawBehind { drawRect(Color.Black.copy(alpha = dim.value / 3f)) }
            .clickable(interactionSource = null, indication = null, onClick = dismiss)
            .semantics { contentDescription = "关闭弹窗" })
        Box(Modifier.navigationBarsPadding().padding(bottom = SheetBottomGap).width(panelWidth)) {
            Column(
                Modifier.fillMaxWidth().heightIn(max = maxPanelHeight)
                    .graphicsLayer { translationY = (size.height + bottomGap) * (1f - slide.value) }
                    .clip(RoundedCornerShape(20.dp)).background(colors.surface)
                    .pointerInput(Unit) { detectTapGestures {} }
                    .verticalScroll(rememberScrollState()).padding(16.dp),
            ) {
                Text(title, Modifier.padding(bottom = 14.dp), color = colors.ink, fontSize = 18.sp,
                    lineHeight = 25.sp, fontWeight = FontWeight.SemiBold)
                content(colors, close)
            }
        }
    }
}

@Composable
internal fun RowScope.PhotoSheetButton(label: String, ink: Color, fill: Color, enabled: Boolean = true, onClick: () -> Unit) {
    Box(Modifier.weight(1f).heightIn(min = 44.dp).clip(RoundedCornerShape(10.dp)).background(fill)
        .clickable(enabled = enabled, onClick = onClick), contentAlignment = Alignment.Center) {
        Text(label, color = ink, fontSize = 14.sp)
    }
}
