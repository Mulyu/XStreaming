package com.xstreaming.core.ui

import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider

/**
 * The app-wide Material 3 theme for native screens. Same colour roles as
 * settings/ui/SettingsTheme.kt (which S10 will point at this one), built only
 * from [Palette] tokens.
 */
private val XsColors = darkColorScheme(
    primary = Palette.accent,
    onPrimary = Palette.onAccent,
    primaryContainer = Palette.accentContainer,
    onPrimaryContainer = Palette.onAccentContainer,
    secondary = Palette.textSoft,
    onSecondary = Palette.onAccent,
    secondaryContainer = Palette.surfaceHigh,
    onSecondaryContainer = Palette.text,
    tertiary = Palette.info,
    onTertiary = Palette.onAccent,
    tertiaryContainer = Palette.surfaceHigh,
    onTertiaryContainer = Palette.text,
    error = Palette.danger,
    onError = Palette.onSale,
    background = Palette.bg,
    onBackground = Palette.text,
    surface = Palette.surface,
    onSurface = Palette.text,
    surfaceVariant = Palette.surfaceHigh,
    onSurfaceVariant = Palette.textSoft,
    outline = Palette.textDim,
    outlineVariant = Palette.outline,
    scrim = Palette.black,
    inverseSurface = Palette.text,
    inverseOnSurface = Palette.surface,
    inversePrimary = Palette.accentContainer,
    surfaceTint = Palette.surface,
)

@Composable
fun XsTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = XsColors) {
        // MaterialTheme (M3) leaves LocalContentColor at its black default; only Surface/Scaffold
        // set it. Screens built from plain Columns need the theme's text colour as the baseline.
        CompositionLocalProvider(LocalContentColor provides XsColors.onSurface, content = content)
    }
}
