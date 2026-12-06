package com.xstreaming.stream.gfn

import com.xstreaming.settings.Settings
import com.xstreaming.settings.gfnGraphqlLocale
import com.xstreaming.settings.gfnLocaleSlug

/** Reads the user's saved GFN settings (the "user.settings" blob) into session values. */
object GfnSettingsMapping {
    private val DEFAULTS = GfnStreamSettings()

    /**
     * Port of streamAdapter.ts's readGfnStreamSettings(). The codec stays H264:
     * it isn't a user setting, being the only one verified to negotiate
     * reliably on Android.
     */
    fun streamSettings(s: Settings): GfnStreamSettings = GfnStreamSettings(
        resolution = s.gfnResolution.takeIf { it.isNotEmpty() } ?: DEFAULTS.resolution,
        fps = s.gfnFps.takeIf { it > 0 }?.toInt() ?: DEFAULTS.fps,
        maxBitrateMbps = if (s.gfnBitrateMode == "custom" && s.gfnBitrate > 0) s.gfnBitrate else DEFAULTS.maxBitrateMbps,
        codec = DEFAULTS.codec,
    )

    /** e.g. "ja-JP" (CloudMatch's keyboardLayout). Hindi and unknown locales fall back to en-US. */
    fun localeSlug(appLocale: String): String = gfnLocaleSlug(appLocale)

    /** e.g. "ja_JP" (CloudMatch's languageCode): the language the game itself boots in. */
    fun languageCode(appLocale: String): String = gfnGraphqlLocale(appLocale)
}
