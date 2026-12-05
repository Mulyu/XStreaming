package com.xstreaming.platform

import android.content.Context
import android.content.Intent
import com.xstreaming.settings.SettingsActivity

/**
 * Owned by S10 (platform). For now the Settings tab opens the existing
 * Compose SettingsActivity, exactly as the RN tab does; S10 replaces this
 * with an in-NavHost route.
 */
object PlatformNavigation {
    fun openSettings(context: Context) {
        context.startActivity(Intent(context, SettingsActivity::class.java))
    }
}
