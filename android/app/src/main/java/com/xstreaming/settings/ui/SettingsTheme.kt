package com.xstreaming.settings.ui

import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.Color

// Mirrors src/shared/config/theme.ts (react-native-paper MD3 roles filled
// from palette.ts's Tokyo Night). The JS app is dark-only and never follows
// the system theme, so neither does this screen.
// Keep in sync with res/values/colors.xml settings_bg (window ground).
private val Bg = Color(0xFF16161E)
private val Surface = Color(0xFF1A1B26)
private val SurfaceHigh = Color(0xFF24283B)
private val Outline = Color(0xFF33385A)
private val Text = Color(0xFFC0CAF5)
private val TextSoft = Color(0xFF9AA5CE)
private val TextDim = Color(0xFF6C7597)
private val Danger = Color(0xFFF7768E)
private val Info = Color(0xFF7DCFFF)

private val Colors = darkColorScheme(
    primary = SettingsAccent,
    onPrimary = SettingsOnAccent,
    primaryContainer = Color(0xFF2A3C6E),
    onPrimaryContainer = Color(0xFFD6E2FF),
    secondary = TextSoft,
    onSecondary = SettingsOnAccent,
    secondaryContainer = SurfaceHigh,
    onSecondaryContainer = Text,
    tertiary = Info,
    onTertiary = SettingsOnAccent,
    tertiaryContainer = SurfaceHigh,
    onTertiaryContainer = Text,
    error = Danger,
    onError = Color(0xFF1F0A10),
    background = Bg,
    onBackground = Text,
    surface = Surface,
    onSurface = Text,
    surfaceVariant = SurfaceHigh,
    onSurfaceVariant = TextSoft,
    outline = TextDim,
    outlineVariant = Outline,
    scrim = Color.Black,
    inverseSurface = Text,
    inverseOnSurface = Surface,
    inversePrimary = Color(0xFF2A3C6E),
    surfaceTint = Surface,
)

@Composable
fun SettingsTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = Colors) {
        // Material3's MaterialTheme does not set LocalContentColor (Surface/Scaffold do). Settings
        // is a plain Column now, so without this every Text with no explicit color falls back to
        // the default black and the row titles vanish on the dark ground.
        CompositionLocalProvider(LocalContentColor provides Colors.onSurface, content = content)
    }
}
