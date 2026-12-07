package com.dcimgallery.raw.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color

internal val LocalDarkAppearance = staticCompositionLocalOf { false }

private val LightColors = lightColorScheme(
    primary = Color(0xFFFFE050),
    onPrimary = Color(0xFF141206),
    secondary = Color(0xFFFFE050),
    onSecondary = Color(0xFF141206),
    tertiary = Color(0xFF9C7200),
    background = Color(0xFFE9EAEC),
    onBackground = Color(0xFF202124),
    surface = Color.White,
    onSurface = Color(0xFF202124),
    surfaceVariant = Color(0xFFEDF0F3),
    onSurfaceVariant = Color(0xFF656972),
    outline = Color(0xFFD8DCDF),
    outlineVariant = Color(0xFFE2E5E8),
    error = Color(0xFFB4232B),
    errorContainer = Color(0xFFB4232B),
    onErrorContainer = Color.White,
    surfaceTint = Color.Transparent,
    surfaceContainer = Color.White,
    surfaceContainerHigh = Color.White,
    surfaceContainerHighest = Color.White,
    surfaceContainerLow = Color.White,
    surfaceContainerLowest = Color.White,
)

private val DarkColors = darkColorScheme(
    primary = Color(0xFFFFE050),
    onPrimary = Color(0xFF141206),
    secondary = Color(0xFFFFE050),
    onSecondary = Color(0xFF141206),
    tertiary = Color(0xFFFFE050),
    background = Color(0xFF111214),
    onBackground = Color(0xFFF4F4F6),
    surface = Color(0xFF1C1D20),
    onSurface = Color(0xFFF4F4F6),
    surfaceVariant = Color(0xFF292B30),
    onSurfaceVariant = Color(0xFFB1B3BB),
    outline = Color(0xFF52555C),
    outlineVariant = Color(0xFF393B41),
    error = Color(0xFFFFA4A8),
    errorContainer = Color(0xFF8F3037),
    onErrorContainer = Color.White,
    surfaceTint = Color.Transparent,
    surfaceContainer = Color(0xFF232428),
    surfaceContainerHigh = Color(0xFF292B30),
    surfaceContainerHighest = Color(0xFF33353B),
    surfaceContainerLow = Color(0xFF1C1D20),
    surfaceContainerLowest = Color(0xFF111214),
)

internal fun appColorScheme(dark: Boolean) = if (dark) DarkColors else LightColors

internal object EditorDarkroomPalette {
    val Canvas = Color(0xFF09090B)
    val Panel = Color(0xFF111215)
    val Dock = Color(0xFF0D0E11)
    val FloatDeck = Color(0xD6121317)
    val Card = Color(0xFF191B20)
    val CardElevated = Color(0xFF22252C)
    val Accent = Color(0xFFFFE050)
    val AccentDim = Color(0x2BFFE050)
    val OnAccent = Color(0xFF141206)
    val Ink = Color(0xFFF4F5F7)
    val Muted = Color(0xFF8A8F9A)
    val Hairline = Color(0x17FFFFFF)
    val HairlineStrong = Color(0x29FFFFFF)
    val Track = Color(0xFF3E414B)
    val Danger = Color(0xFFFF6B70)
}

private val EditorDarkroomColors = darkColorScheme(
    primary = EditorDarkroomPalette.Accent,
    onPrimary = EditorDarkroomPalette.OnAccent,
    secondary = EditorDarkroomPalette.Accent,
    onSecondary = EditorDarkroomPalette.OnAccent,
    background = EditorDarkroomPalette.Canvas,
    onBackground = EditorDarkroomPalette.Ink,
    surface = EditorDarkroomPalette.Panel,
    onSurface = EditorDarkroomPalette.Ink,
    surfaceVariant = EditorDarkroomPalette.Card,
    onSurfaceVariant = EditorDarkroomPalette.Muted,
    outline = EditorDarkroomPalette.Track,
    outlineVariant = EditorDarkroomPalette.Hairline,
    error = EditorDarkroomPalette.Danger,
    errorContainer = Color(0xFF5A1D22),
    onErrorContainer = Color.White,
    surfaceTint = Color.Transparent,
    surfaceContainer = EditorDarkroomPalette.Dock,
    surfaceContainerHigh = EditorDarkroomPalette.FloatDeck,
    surfaceContainerHighest = EditorDarkroomPalette.CardElevated,
    surfaceContainerLow = EditorDarkroomPalette.Panel,
    surfaceContainerLowest = EditorDarkroomPalette.Canvas,
)

@Composable
fun AppTheme(dark: Boolean, content: @Composable () -> Unit) {
    CompositionLocalProvider(LocalDarkAppearance provides dark) {
        MaterialTheme(colorScheme = appColorScheme(dark), content = content)
    }
}

/** Dedicated darkroom surface with PixCake Gold accent scoped strictly to the photo editor. */
@Composable
fun EditorDarkroomTheme(content: @Composable () -> Unit) {
    CompositionLocalProvider(LocalDarkAppearance provides true) {
        MaterialTheme(colorScheme = EditorDarkroomColors, content = content)
    }
}
