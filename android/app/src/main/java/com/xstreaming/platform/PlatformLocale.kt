package com.xstreaming.platform

import android.content.Context
import android.content.res.Configuration
import java.util.Locale

/**
 * The app's own language choice (settings.locale), independent of the
 * device's, applied to resources the way src/i18n.ts applies it to the RN
 * screens. Moved here from SettingsActivity so the native app shell and the
 * Settings route share one mapping.
 *
 * Codes are AppSettings.kt's normalizeAppLocale() values:
 * en, ja, zh, zht, de, pt, es, ko, hi.
 */
object PlatformLocale {
    /** A Context whose stringResource() lookups follow [code]. */
    fun localizedContext(context: Context, code: String): Context {
        val config = Configuration(context.resources.configuration)
        config.setLocale(localeFor(code))
        return context.createConfigurationContext(config)
    }

    /**
     * "zht" (Traditional Chinese) isn't an ISO language tag, so it maps to
     * zh-TW, which resolves values-zh-rTW. Every other code is a plain
     * language and resolves values-<code>, falling back to values/.
     */
    fun localeFor(code: String): Locale =
        if (code == "zht") Locale("zh", "TW") else Locale(code)
}
