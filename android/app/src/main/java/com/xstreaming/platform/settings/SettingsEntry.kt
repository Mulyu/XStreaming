package com.xstreaming.platform.settings

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import com.xstreaming.app.AppContainer
import com.xstreaming.platform.PlatformLocale
import com.xstreaming.settings.ui.SettingsScreen
import com.xstreaming.settings.ui.SettingsTheme

/**
 * The Settings screen as a NavHost route of the Kotlin app, instead of its
 * own Activity. Same screen and storage as SettingsActivity (which the RN
 * app keeps using); differences:
 * - "Key mapping" navigates to the in-app route through [onOpenInputMapping]
 * - every change goes through [AppContainer.settings], so other screens
 *   observing SettingsRepository see it without a reload
 */
@Composable
fun SettingsEntry(
    container: AppContainer,
    onBack: () -> Unit,
    onOpenInputMapping: () -> Unit,
) {
    val baseContext = LocalContext.current
    // Settings may have been written by the RN app since the repository last read.
    val initial = remember(container) {
        container.settings.reload()
        container.settings.settings.value
    }
    val localized = remember(baseContext, initial.locale) {
        PlatformLocale.localizedContext(baseContext, initial.locale)
    }
    CompositionLocalProvider(LocalContext provides localized) {
        SettingsTheme {
            SettingsScreen(
                initialSettings = initial,
                onBack = onBack,
                onOpenInputMapping = onOpenInputMapping,
                // SettingsScreen has already saved it; this only publishes the new value.
                onSettingsChanged = { container.settings.reload() },
            )
        }
    }
}
