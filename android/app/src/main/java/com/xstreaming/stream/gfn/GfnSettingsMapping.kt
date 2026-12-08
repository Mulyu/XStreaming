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
    fun streamSettings(s: Settings): GfnStreamSettings {
        val fps = s.gfnFps.takeIf { it > 0 }?.toInt() ?: DEFAULTS.fps
        return GfnStreamSettings(
            resolution = s.gfnResolution.takeIf { it.isNotEmpty() } ?: DEFAULTS.resolution,
            fps = fps,
            maxBitrateMbps = if (s.gfnBitrateMode == "custom" && s.gfnBitrate > 0) s.gfnBitrate else autoBitrateMbps(fps),
            codec = normalizeCodec(s.gfnCodec),
        )
    }

    /** An unknown or empty stored codec falls back to H.264. */
    fun normalizeCodec(raw: String): String =
        GFN_CODECS.firstOrNull { it.equals(raw, ignoreCase = true) } ?: DEFAULTS.codec

    val GFN_CODECS = listOf("H264", "H265", "AV1")

    /**
     * The "auto" bitrate cap. The default 30 Mbps is what suits up to 60 fps; GeForce NOW's docs
     * ask for about 35 Mbps for 1440p at 120 fps, so a high frame rate gets headroom above that,
     * still within the 50 Mbps top of the custom slider.
     */
    fun autoBitrateMbps(fps: Int): Double = if (fps > 60) HIGH_FPS_AUTO_BITRATE_MBPS else DEFAULTS.maxBitrateMbps

    private const val HIGH_FPS_AUTO_BITRATE_MBPS = 45.0

    /** e.g. "ja-JP" (CloudMatch's keyboardLayout). Hindi and unknown locales fall back to en-US. */
    fun localeSlug(appLocale: String): String = gfnLocaleSlug(appLocale)

    /** e.g. "ja_JP" (CloudMatch's languageCode): the language the game itself boots in. */
    fun languageCode(appLocale: String): String = gfnGraphqlLocale(appLocale)
}
