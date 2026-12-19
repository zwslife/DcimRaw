package com.dcimgallery.raw.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.dcimgallery.raw.R
import com.dcimgallery.raw.ui.theme.LocalDarkAppearance

object StudioColors {
    val Canvas: Color
        @Composable @ReadOnlyComposable get() = MaterialTheme.colorScheme.background
    val Surface: Color
        @Composable @ReadOnlyComposable get() = MaterialTheme.colorScheme.surface
    val Ink: Color
        @Composable @ReadOnlyComposable get() = MaterialTheme.colorScheme.onSurface
    val Muted: Color
        @Composable @ReadOnlyComposable get() = MaterialTheme.colorScheme.onSurfaceVariant
    val Accent: Color
        @Composable @ReadOnlyComposable get() = MaterialTheme.colorScheme.primary
    val AccentText: Color
        @Composable @ReadOnlyComposable get() = if (LocalDarkAppearance.current) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.tertiary
    val OnAccent: Color
        @Composable @ReadOnlyComposable get() = MaterialTheme.colorScheme.onPrimary
    val Tint: Color
        @Composable @ReadOnlyComposable get() = MaterialTheme.colorScheme.surfaceVariant
    val Line: Color
        @Composable @ReadOnlyComposable get() = MaterialTheme.colorScheme.outlineVariant
    val Track: Color
        @Composable @ReadOnlyComposable get() = MaterialTheme.colorScheme.outline
    val Danger: Color
        @Composable @ReadOnlyComposable get() = MaterialTheme.colorScheme.error
    val DangerFill: Color
        @Composable @ReadOnlyComposable get() = MaterialTheme.colorScheme.errorContainer
    val OnDanger: Color
        @Composable @ReadOnlyComposable get() = MaterialTheme.colorScheme.onErrorContainer
}

internal fun Modifier.edgeScrim(color: Color, top: Boolean = true): Modifier = drawWithCache {
    val stops = listOf(color.copy(alpha = .96f), color.copy(alpha = .72f), Color.Transparent)
    val brush = Brush.verticalGradient(if (top) stops else stops.asReversed(), endY = size.height)
    onDrawBehind { drawRect(brush) }
}

internal fun Modifier.studioPressable(enabled: Boolean = true, selected: Boolean? = null,
    onClick: () -> Unit): Modifier = composed {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(if (pressed && enabled) .95f else 1f, tween(120), label = "button press")
    val input = if (selected == null) Modifier.clickable(interaction, null, enabled, role = Role.Button, onClick = onClick)
    else Modifier.selectable(selected, interaction, null, enabled, role = Role.Tab, onClick = onClick)
    graphicsLayer { scaleX = scale; scaleY = scale }.then(input)
}

@Composable
internal fun StudioPillButton(label: String, onClick: () -> Unit, modifier: Modifier = Modifier,
    icon: StudioSymbol? = null, filled: Boolean = false, enabled: Boolean = true, destructive: Boolean = false) {
    val foreground = when {
        destructive -> StudioColors.Danger
        filled -> StudioColors.OnAccent
        else -> StudioColors.AccentText
    }
    val glass = galleryControlFill(LocalDarkAppearance.current)
    val background = when {
        destructive -> lerp(glass, StudioColors.Danger, .12f)
        filled -> StudioColors.Accent
        else -> glass
    }
    Row(modifier.heightIn(min = 44.dp).studioPressable(enabled, onClick = onClick)
        .galleryGlass(background)
        .padding(horizontal = 14.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp, Alignment.CenterHorizontally)) {
        if (icon != null) StudioIcon(icon, Modifier.size(17.dp), tint = foreground)
        Text(label, color = foreground, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
    }
}

enum class StudioSymbol(val resource: Int, val toolbarResource: Int = resource) {
    AlbumStack(R.drawable.album_stack),
    AlbumBook(R.drawable.album_book),
    AlbumPicture(R.drawable.album_picture),
    AlbumTimeline(R.drawable.album_timeline),
    AlbumSearch(R.drawable.album_search),
    AlbumLocation(R.drawable.album_location),
    ArrowLeft(R.drawable.studio_arrow_left, R.drawable.studio_arrow_left_bold),
    ChartNoAxesColumn(R.drawable.studio_chart_no_axes_column, R.drawable.studio_chart_no_axes_column_bold),
    Info(R.drawable.studio_info, R.drawable.studio_info_bold),
    Heart(R.drawable.studio_heart),
    HeartFilled(R.drawable.studio_heart_filled),
    Play(R.drawable.studio_play),
    Pause(R.drawable.studio_pause),
    Settings(R.drawable.studio_sliders_horizontal),
    Ellipsis(R.drawable.studio_ellipsis, R.drawable.studio_ellipsis_bold),
    EllipsisVertical(R.drawable.studio_ellipsis_vertical_bold),
    RefreshCw(R.drawable.studio_refresh_cw),
    FolderOpen(R.drawable.studio_folder_open, R.drawable.studio_folder_open_bold),
    Sun(R.drawable.studio_sun),
    Palette(R.drawable.studio_palette),
    CircleDot(R.drawable.studio_circle_dot),
    Sparkles(R.drawable.studio_sparkles),
    Aperture(R.drawable.studio_aperture),
    Focus(R.drawable.studio_focus),
    Curve(R.drawable.studio_curve),
    Check(R.drawable.studio_check, R.drawable.studio_check_bold),
    RotateCcw(R.drawable.studio_rotate_ccw),
    Undo2(R.drawable.studio_undo_2, R.drawable.studio_undo_2_bold),
    Redo2(R.drawable.studio_redo_2, R.drawable.studio_redo_2_bold),
    Scan(R.drawable.studio_scan),
    ArrowUpFromLine(R.drawable.studio_arrow_up_from_line),
    Trash2(R.drawable.studio_trash2, R.drawable.studio_trash2_bold),
    TrashBold(R.drawable.studio_trash_bold),
    Plus(R.drawable.studio_plus),
    FlipHorizontal(R.drawable.studio_flip_horizontal),
    Copy(R.drawable.studio_copy),
    Paste(R.drawable.studio_clipboard_paste),
    Pencil(R.drawable.studio_pencil),
    SquarePencil(R.drawable.studio_square_pencil),
    ExportTray(R.drawable.studio_export_tray),
    Share2(R.drawable.studio_share_2_bold),
    Layers2(R.drawable.studio_layers2),
    Brush(R.drawable.studio_brush),
    RectangleHorizontal(R.drawable.studio_rectangle_horizontal),
    CircleDashed(R.drawable.studio_circle_dashed),
    Minus(R.drawable.studio_minus),
    Blend(R.drawable.studio_blend),
    Droplet(R.drawable.studio_droplet),
    RotateCw(R.drawable.studio_rotate_cw),
    Radius(R.drawable.studio_radius),
    HardDrive(R.drawable.studio_hard_drive),
    Contrast(R.drawable.studio_contrast),
    SunMedium(R.drawable.studio_sun_medium),
    Eclipse(R.drawable.studio_eclipse),
    Circle(R.drawable.studio_circle),
    Thermometer(R.drawable.studio_thermometer),
    Pipette(R.drawable.studio_pipette),
    Droplets(R.drawable.studio_droplets),
    Flower2(R.drawable.studio_flower2),
    Rainbow(R.drawable.studio_rainbow),
    SunDim(R.drawable.studio_sun_dim),
    Crop(R.drawable.studio_crop),
    Frame(R.drawable.studio_frame),
    Collage(R.drawable.studio_collage),
    Filter(R.drawable.studio_filter),
    Grip(R.drawable.studio_grip),
    CircleOff(R.drawable.studio_circle_off),
    Scale(R.drawable.studio_scale),
    X(R.drawable.studio_x, R.drawable.studio_x_bold),
    ChevronRight(R.drawable.studio_chevron_right),
    SquareCheck(R.drawable.studio_square_check, R.drawable.studio_square_check_bold),
    Images(R.drawable.studio_images, R.drawable.studio_images_bold),
    Compare(R.drawable.studio_compare),
    Moon(R.drawable.studio_moon),
    MoonActive(R.drawable.studio_moon_active),
    ContrastActive(R.drawable.studio_contrast_active),
    SunActive(R.drawable.studio_sun_active),
    ApertureActive(R.drawable.studio_aperture_active);

}

@Composable
fun StudioIcon(symbol: StudioSymbol, modifier: Modifier = Modifier, label: String? = null, tint: Color = StudioColors.Ink) {
    Icon(painterResource(symbol.resource), label, modifier.size(24.dp), tint = tint)
}

@Composable
fun StudioIconButton(symbol: StudioSymbol, label: String, onClick: () -> Unit,
    modifier: Modifier = Modifier, selected: Boolean = false, filled: Boolean = false, enabled: Boolean = true) {
    Box(modifier.size(44.dp).studioPressable(enabled, onClick = onClick), contentAlignment = Alignment.Center) {
        if (filled || symbol in listOf(StudioSymbol.Undo2, StudioSymbol.Redo2, StudioSymbol.Ellipsis)) {
            Box(Modifier.size(30.dp).galleryGlass(
                if (filled) StudioColors.Accent else galleryControlFill(LocalDarkAppearance.current),
            ))
        }
        StudioStateIcon(symbol, label, selected, if (filled) StudioColors.OnAccent else StudioColors.Ink)
    }
}

@Composable
internal fun StudioStateIcon(symbol: StudioSymbol, label: String? = null, selected: Boolean = false,
    tint: Color = StudioColors.Ink) {
    Box(Modifier.size(18.dp)) {
        StudioIcon(symbol, Modifier.fillMaxSize(), label, if (selected) StudioColors.Accent else tint)
        if (selected) {
            Box(Modifier.align(Alignment.BottomEnd).size(9.dp).background(StudioColors.Surface, CircleShape),
                contentAlignment = Alignment.Center) {
                StudioIcon(StudioSymbol.Check, Modifier.size(9.dp), tint = StudioColors.Accent)
            }
        }
    }
}

@Composable
internal fun FloatingToolbar(modifier: Modifier = Modifier, fill: Color = galleryControlFill(LocalDarkAppearance.current),
    horizontalInset: Dp = 4.dp, verticalInset: Dp = 6.dp, content: @Composable RowScope.() -> Unit) {
    Box(modifier, contentAlignment = Alignment.Center) {
        Box(Modifier.matchParentSize().padding(horizontal = horizontalInset, vertical = verticalInset)
            .galleryGlass(fill))
        Row(verticalAlignment = Alignment.CenterVertically, content = content)
    }
}

@Composable
internal fun FloatingToolbarAction(symbol: StudioSymbol, label: String, onClick: () -> Unit,
    modifier: Modifier = Modifier, enabled: Boolean = true, active: Boolean = false, tint: Color = Color.Black,
    iconSize: Dp = 20.dp, touchHeight: Dp = 44.dp) {
    Box(
        modifier.widthIn(min = 40.dp).height(touchHeight).studioPressable(enabled, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        if (active) Box(Modifier.size(28.dp).galleryGlass(StudioColors.Accent.copy(alpha = .92f), insetHighlight = true))
        Icon(painterResource(symbol.toolbarResource), label, Modifier.size(iconSize),
            tint = if (active) StudioColors.OnAccent else tint)
    }
}

@Composable
internal fun CompareButton(photoKey: String?, comparing: Boolean, onCompare: (Boolean) -> Unit,
    modifier: Modifier = Modifier) {
    val change by rememberUpdatedState(onCompare)
    var focused by remember { mutableStateOf(false) }
    val windowFocused = LocalWindowInfo.current.isWindowFocused
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(windowFocused) { if (!windowFocused) change(false) }
    DisposableEffect(lifecycle) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_PAUSE) change(false)
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }
    Box(modifier.size(44.dp)
        .onFocusChanged { focus ->
            if (focused && !focus.isFocused) change(false)
            focused = focus.isFocused
        }
        .onPreviewKeyEvent { event ->
            when (event.key) {
                Key.Spacebar, Key.Enter, Key.NumPadEnter, Key.DirectionCenter -> when (event.type) {
                    KeyEventType.KeyDown -> {
                        if (event.nativeKeyEvent.repeatCount == 0) change(true)
                        true
                    }
                    KeyEventType.KeyUp -> { change(false); true }
                    else -> false
                }
                else -> false
            }
        }
        .focusable()
        .semantics {
            contentDescription = "原图对比"
            role = Role.Button
            stateDescription = if (comparing) "原图" else "编辑后"
            // A screen reader activation has no corresponding release action.
            onClick(label = if (comparing) "查看编辑后" else "查看原图") { change(!comparing); true }
        }
        .pointerInput(photoKey) {
            detectTapGestures(onPress = {
                change(true)
                try { tryAwaitRelease() } finally { change(false) }
            })
        }, contentAlignment = Alignment.Center) {
        if (focused) Box(Modifier.size(36.dp).border(2.dp, StudioColors.Accent, CircleShape))
        Box(Modifier.size(28.dp).galleryGlass(galleryControlFill(LocalDarkAppearance.current)),
            contentAlignment = Alignment.Center) {
            StudioIcon(StudioSymbol.Compare, Modifier.size(18.dp), tint = StudioColors.Ink)
        }
    }
}

@Composable
fun StudioPanelHeader(title: String, onClose: () -> Unit, onReset: (() -> Unit)? = null) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(title, Modifier.weight(1f), style = MaterialTheme.typography.titleSmall, color = StudioColors.Ink)
        if (onReset != null) StudioIconButton(StudioSymbol.RotateCcw, "复位", onReset)
        StudioIconButton(StudioSymbol.Check, "完成", onClose, filled = true)
    }
}

/** Inline choices keep a single 44 dp touch target without stacking an icon above its label. */
@Composable
fun StudioChoice(label: String, onClick: () -> Unit, modifier: Modifier = Modifier,
    symbol: StudioSymbol? = null, selected: Boolean? = null, expandable: Boolean = false) {
    Row(modifier.height(44.dp).studioPressable(selected = selected, onClick = onClick).clip(CircleShape)
        .padding(horizontal = 10.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        if (symbol != null) StudioStateIcon(symbol, selected = selected == true, tint = StudioColors.Muted)
        Text(label, style = MaterialTheme.typography.labelMedium, maxLines = 1,
            color = if (selected == true) StudioColors.Accent else StudioColors.Muted)
        if (expandable) StudioIcon(StudioSymbol.ChevronRight, Modifier.size(14.dp).rotate(90f), tint = StudioColors.Muted)
    }
}
