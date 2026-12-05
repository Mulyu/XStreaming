package com.xstreaming.platform

import android.content.Context
import android.content.Intent
import androidx.compose.runtime.Composable
import androidx.navigation.NavGraphBuilder
import androidx.navigation.compose.composable
import com.xstreaming.app.AppContainer
import com.xstreaming.platform.launch.TitleLaunch
import com.xstreaming.platform.launch.TitleLaunchIntents
import com.xstreaming.platform.settings.SettingsEntry
import com.xstreaming.platform.update.UpdatePrompt
import com.xstreaming.settings.SettingsActivity

/**
 * Owned by S10 (platform): how the app shell reaches Settings, the updater
 * and launch intents.
 *
 * Wiring the app shell (app/navigation/XsApp.kt, app/NativeMainActivity.kt)
 * belongs to S0/cutover; until then [openSettings] keeps opening the Compose
 * SettingsActivity, exactly as the RN tab does. To move Settings into the
 * NavHost, the shell needs three lines:
 * - in the NavHost builder: `platformGraph(container, onBack = back, onOpenInputMapping = {
 *     navController.navigate(Routes.INPUT_MAPPING) })`
 * - the Settings tab: `navController.navigate(PlatformNavigation.SETTINGS_ROUTE)` instead of [openSettings]
 * - once, at the root above the NavHost: `PlatformNavigation.Overlays(container)`
 */
object PlatformNavigation {
    const val SETTINGS_ROUTE = "settings"

    fun openSettings(context: Context) {
        context.startActivity(Intent(context, SettingsActivity::class.java))
    }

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
