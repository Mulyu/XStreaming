package com.xstreaming.app

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.xstreaming.app.navigation.XsApp
import com.xstreaming.core.ui.XsTheme
import com.xstreaming.platform.PlatformNavigation
import com.xstreaming.platform.launch.TitleLaunch
import com.xstreaming.platform.PlatformLocale
import com.xstreaming.settings.getSettings

/**
 * The app's single Activity. The manifest also keeps the old RN component
 * name `.MainActivity` as an alias of it, so launcher entries, pinned
 * shortcuts and widget tiles made by older versions still open here.
 */
class NativeMainActivity : ComponentActivity() {
    private var pendingLaunch by mutableStateOf<TitleLaunch?>(null)

    override fun attachBaseContext(newBase: Context) {
        // The in-app language setting; changing it restarts the process.
        val localized = runCatching {
            PlatformLocale.localizedContext(newBase, getSettings(newBase).locale)
        }.getOrDefault(newBase)
        super.attachBaseContext(localized)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null) pendingLaunch = PlatformNavigation.titleLaunchFrom(intent)
        val container = AppContainer.get(this)
        setContent {
            XsTheme {
                XsApp(
                    container = container,
                    pendingLaunch = pendingLaunch,
                    onLaunchHandled = { pendingLaunch = null },
                )
            }
        }
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        if (SearchKeys.isSearchKey(keyCode) && event.repeatCount == 0 && SearchKeys.press()) return true
        return super.onKeyDown(keyCode, event)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        PlatformNavigation.titleLaunchFrom(intent)?.let { pendingLaunch = it }
    }
}
