package com.xstreaming.catalog

/**
 * Port of entities/catalog-title/api/gfnLocale.ts and xcloudCatalogApi.ts's
 * resolveCatalogLang: which locale each catalog is fetched (and cached) in.
 */
object CatalogLocale {
    private val GFN_LOCALE_SLUGS = mapOf(
        "en" to "en-US",
        "de" to "de-DE",
        "es" to "es-ES",
        "pt" to "pt-BR",
        "ko" to "ko-KR",
        "ja" to "ja-JP",
        "zh" to "zh-CN",
        "zht" to "zh-TW",
    )
    private const val DEFAULT_GFN_LOCALE_SLUG = "en-US"

    /** e.g. "ja-JP": GFN's cache-key suffix, from the app locale ("hi" falls back to English). */
    fun gfnSlug(appLocale: String): String = GFN_LOCALE_SLUGS[appLocale] ?: DEFAULT_GFN_LOCALE_SLUG

    /** e.g. "ja_JP": the same locale as GFN's GraphQL API spells it. */
    fun gfnGraphqlLocale(appLocale: String): String = gfnSlug(appLocale).replace('-', '_')

    /** xCloud hydration language from preferred_game_language; Chinese is zh-TW. */
    fun xcloudLang(preferredGameLanguage: String?): String {
        val preferred = preferredGameLanguage?.takeIf { it.isNotEmpty() } ?: "en-US"
        return if (preferred.contains("zh")) "zh-TW" else preferred
    }
}
