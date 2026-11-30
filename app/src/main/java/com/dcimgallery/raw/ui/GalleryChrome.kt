package com.dcimgallery.raw.ui

import android.app.Activity
import android.content.ContextWrapper
import android.os.Build
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Easing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.filterNotNull

private val MaskInk = Color(0xFF090A0D)
private val SmoothStep = Easing { it * it * (3f - 2f * it) }
internal val GalleryHeaderHeight = 64.dp
internal val GalleryTopControlInset = 2.dp // 44 dp touch area, 40 dp visible fill.
internal val GalleryTopGlyphSize = 16.dp
internal val GalleryTopCapsuleWidth = 88.dp
internal val GalleryFavoriteRed = Color(0xFFE5484D)

internal fun galleryControlFill(dark: Boolean) = if (dark) Color(0xFF25262D) else Color(0xFFF8FAFF)
internal fun galleryControlInk(dark: Boolean) = if (dark) Color.White else Color.Black

@Composable
internal fun GalleryCircleButton(
    symbol: StudioSymbol, label: String, onClick: () -> Unit, fill: Color, tint: Color,
    modifier: Modifier = Modifier, enabled: Boolean = true,
    touchSize: Dp = 44.dp, iconSize: Dp = GalleryTopGlyphSize,
) {
    FloatingToolbar(modifier.width(touchSize), fill = fill,
        horizontalInset = GalleryTopControlInset, verticalInset = GalleryTopControlInset) {
        FloatingToolbarAction(symbol, label, onClick, Modifier.width(touchSize),
            enabled = enabled, tint = tint, iconSize = iconSize, touchHeight = touchSize)
    }
}

@Stable
internal class GalleryChrome(private val dark: Boolean) {
    private val text = Animatable(1f)
    private val maskRetraction = Animatable(0f)
    private var whiteText by mutableStateOf(false)
    var immersed by mutableStateOf(false)
        private set

    val alpha: Float get() = text.value
    val bright: Boolean get() = dark || whiteText
    val ink: Color get() = when {
        whiteText -> Color.White
        dark -> Color(0xFFF3F3F6)
        else -> Color(0xFF191A1D)
    }

    fun maskAlpha(rowTop: Int, titleTop: Int, maskHeight: Float): Float {
        val approach = (maskHeight - titleTop).coerceAtLeast(1f)
        val coverage = (1f + (titleTop - rowTop) / approach).coerceIn(0f, 1f)
        return coverage * (1f - maskRetraction.value)
    }

    fun shadow(overlap: Float, surface: Color, density: Float): Shadow {
        return if (bright) {
            Shadow(MaskInk.copy(alpha = .85f * overlap), Offset(0f, density), 2f * density)
        } else {
            Shadow(surface.copy(alpha = .75f * overlap), blurRadius = 4f * density)
        }
    }

    suspend fun transition(next: Boolean, initial: Boolean) {
        immersed = next
        val useWhite = next && !dark
        if (initial) {
            whiteText = useWhite
            text.snapTo(1f)
            maskRetraction.snapTo(if (next) 1f else 0f)
            return
        }
        // Restore the mask before changing the caption on the way back.
        if (!next && maskRetraction.value > 0f) {
            maskRetraction.animateTo(0f, tween(100, easing = SmoothStep))
        }
        if (whiteText != useWhite) {
            text.animateTo(0f, tween(70, easing = SmoothStep))
            whiteText = useWhite
        }
        if (text.value < 1f) text.animateTo(1f, tween(105, easing = SmoothStep))
        if (next && maskRetraction.value < 1f) {
            maskRetraction.animateTo(1f, tween(150, easing = SmoothStep))
        }
    }
}

internal fun LazyGridState.galleryFirstRowTop(): Int? {
    val layout = layoutInfo
    if (layout.totalItemsCount == 0) return null
    val first = layout.visibleItemsInfo.firstOrNull { it.index == 0 }
    return when {
        first != null -> first.offset.y + layout.beforeContentPadding
        firstVisibleItemIndex > 0 -> 0
        else -> null
    }
}

@Composable
internal fun rememberGalleryChrome(
    grid: LazyGridState, titleTop: Int, hasPhotos: Boolean, dark: Boolean, interactive: Boolean,
): GalleryChrome {
    val chrome = remember(grid, dark) { GalleryChrome(dark) }
    val threshold by rememberUpdatedState(titleTop)
    val animate by rememberUpdatedState(interactive)
    val returnSlop = with(LocalDensity.current) { 8.dp.roundToPx() }
    LaunchedEffect(chrome, hasPhotos, returnSlop) {
        if (!hasPhotos) {
            chrome.transition(next = false, initial = true)
            return@LaunchedEffect
        }
        var firstLayout = true
        snapshotFlow {
            grid.galleryFirstRowTop()?.let { rowTop ->
                val immersed = rowTop <= threshold + if (chrome.immersed) returnSlop else 0
                immersed to animate
            }
        }.filterNotNull().collectLatest { (next, animateTransition) ->
            val initial = firstLayout || !animateTransition
            firstLayout = false
            chrome.transition(next, initial)
        }
    }
    return chrome
}

internal fun Modifier.galleryScrim(height: Dp, top: Boolean, alpha: () -> Float = { 1f }): Modifier = drawWithCache {
    val extent = height.toPx().coerceAtMost(size.height)
    val start = if (top) 0f else size.height - extent
    val end = start + extent.coerceAtLeast(1f)
    val ink = MaskInk.copy(alpha = if (top) .59f else .52f)
    val clear = MaskInk.copy(alpha = 0f)
    val brush = Brush.verticalGradient(if (top) listOf(ink, clear) else listOf(clear, ink), startY = start, endY = end)
    onDrawBehind {
        val opacity = alpha()
        if (extent > 0f && opacity > 0f) {
            drawRect(brush, topLeft = Offset(0f, start), size = size.copy(height = extent), alpha = opacity)
        }
    }
}

@Composable
internal fun GallerySystemBars(dark: Boolean, bright: Boolean, brightNavigation: Boolean = true) {
    val view = LocalView.current
    val window = remember(view) {
        generateSequence(view.context) { (it as? ContextWrapper)?.baseContext }
            .filterIsInstance<Activity>().firstOrNull()?.window
    } ?: return
    val controller = remember(window, view) { WindowCompat.getInsetsController(window, view) }
    val latestDark by rememberUpdatedState(dark)
    @Suppress("DEPRECATION") // Android 8–14 uses these window colors with edge-to-edge.
    DisposableEffect(window) {
        val statusColor = window.statusBarColor
        val navigationColor = window.navigationBarColor
        val statusContrast = Build.VERSION.SDK_INT >= 29 && window.isStatusBarContrastEnforced
        val navigationContrast = Build.VERSION.SDK_INT >= 29 && window.isNavigationBarContrastEnforced
        onDispose {
            window.statusBarColor = statusColor
            window.navigationBarColor = navigationColor
            if (Build.VERSION.SDK_INT >= 29) {
                window.isStatusBarContrastEnforced = statusContrast
                window.isNavigationBarContrastEnforced = navigationContrast
            }
            controller.isAppearanceLightStatusBars = !latestDark
            controller.isAppearanceLightNavigationBars = !latestDark
        }
    }
    @Suppress("DEPRECATION")
    SideEffect {
        window.statusBarColor = android.graphics.Color.TRANSPARENT
        window.navigationBarColor = android.graphics.Color.TRANSPARENT
        if (Build.VERSION.SDK_INT >= 29) {
            window.isStatusBarContrastEnforced = false
            window.isNavigationBarContrastEnforced = false
        }
        controller.isAppearanceLightStatusBars = !bright
        controller.isAppearanceLightNavigationBars = !brightNavigation
    }
}
