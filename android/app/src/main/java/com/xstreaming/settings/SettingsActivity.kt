package com.xstreaming.settings

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import com.xstreaming.platform.PlatformLocale
import com.xstreaming.settings.ui.SettingsScreen
import com.xstreaming.settings.ui.SettingsTheme

/**
 * Hosts the Jetpack Compose Settings screen. No JS/RN bridge: launched
 * directly as a plain Android Activity (see SettingsLauncherModule) and
 * reads/writes settings straight through AppSettings.kt's MMKV bridge.
 */
class SettingsActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            val context = this
            // Read once here, not again inside SettingsScreen: both the
            // localized context and the screen itself need it, and this is
            // an MMKV JNI read + JSON parse, not a free call. The app's own
            // language choice is applied by PlatformLocale.
            val settings = remember { getSettings(context) }
            val localizedContext = remember { PlatformLocale.localizedContext(context, settings.locale) }
            CompositionLocalProvider(LocalContext provides localizedContext) {
                SettingsTheme {
                    SettingsScreen(initialSettings = settings, onBack = { finish() })
                }
            }
        }
    }
}
