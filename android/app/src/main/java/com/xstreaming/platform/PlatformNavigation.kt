package com.xstreaming.platform

import android.content.Intent
import androidx.compose.runtime.Composable
import androidx.navigation.NavGraphBuilder
import androidx.navigation.compose.composable
import com.xstreaming.app.AppContainer
import com.xstreaming.platform.launch.TitleLaunch
import com.xstreaming.platform.launch.TitleLaunchIntents
import com.xstreaming.platform.settings.SettingsEntry
import com.xstreaming.platform.update.UpdatePrompt

/**
 * How the app shell reaches Settings, the updater and launch intents: the
 * NavHost registers [platformGraph], the Settings tab navigates to
 * [SETTINGS_ROUTE], and [Overlays] sits once above the NavHost.
 */
object PlatformNavigation {
    const val SETTINGS_ROUTE = "settings"

    /** App-wide dialogs that aren't tied to one screen (today: the updater). */
    @Composable
    fun Overlays(container: AppContainer) {
        UpdatePrompt(PlatformModule.get(container).updater)
    }

    /**
     * The title a pinned shortcut or widget tile asks to open, from the
     * launching Activity's intent (onCreate and onNewIntent). GFN launches
     * can go straight to [TitleLaunch.toStreamRequestOrNull]; xCloud ones
     * need the library to resolve [TitleLaunch.productId] first.
     */
    fun titleLaunchFrom(intent: Intent?): TitleLaunch? = TitleLaunchIntents.parse(intent)
}

/** Registers the platform-owned routes (Settings). */
fun NavGraphBuilder.platformGraph(
    container: AppContainer,
    onBack: () -> Unit,
    onOpenInputMapping: () -> Unit,
) {
    composable(PlatformNavigation.SETTINGS_ROUTE) {
        SettingsEntry(container = container, onBack = onBack, onOpenInputMapping = onOpenInputMapping)
    }
}
