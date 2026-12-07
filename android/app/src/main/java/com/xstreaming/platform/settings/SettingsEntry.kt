package com.xstreaming.platform.settings

import androidx.activity.compose.LocalActivityResultRegistryOwner
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import com.xstreaming.app.AppContainer
import com.xstreaming.platform.PlatformLocale
import com.xstreaming.settings.ui.SettingsScreen
import com.xstreaming.settings.ui.SettingsTheme
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

// The catalog refresh after a GFN account change has to outlive the screen.
private val accountRefreshScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

/**
 * The Settings screen as a NavHost route of the Kotlin app, instead of its
 * own Activity. Same screen and storage as SettingsActivity (which the RN
 * app keeps using); differences:
 * - "Key mapping" navigates to the in-app route through [onOpenInputMapping]
 * - every change goes through [AppContainer.settings], so other screens
 *   observing SettingsRepository see it without a reload
 * - a GFN sign-in or sign-out re-reads [AppContainer.auth] and refetches the
 *   catalog (the RN title screen read the GFN tokens on every press, so a
 *   change made in Settings applied at once)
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
    // The localized Context is a createConfigurationContext() copy that no longer wraps the
    // Activity, so the default lookup (LocalContext -> Activity) finds no result registry
    // below; hand the Activity's one down explicitly (the log download's file picker needs it).
    val resultRegistryOwner = LocalActivityResultRegistryOwner.current
    val locals = listOfNotNull(
        LocalContext provides localized,
        resultRegistryOwner?.let { LocalActivityResultRegistryOwner provides it },
    ).toTypedArray()
    CompositionLocalProvider(*locals) {
        SettingsTheme {
            SettingsScreen(
                initialSettings = initial,
                onBack = onBack,
                onOpenInputMapping = onOpenInputMapping,
                // SettingsScreen has already saved it; this only publishes the new value.
                onSettingsChanged = { container.settings.reload() },
                onGfnAccountChanged = {
                    container.auth.reload()
                    accountRefreshScope.launch {
                        runCatching { container.catalog.refresh(force = true) }
                    }
                },
            )
        }
    }
}
