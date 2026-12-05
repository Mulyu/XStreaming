package com.xstreaming.catalog

private val NON_LETTER_OR_DIGIT = Regex("[^\\p{L}\\p{N}]+")

/**
 * Port of entities/catalog-title/api/gfnCatalog.ts's normalizeTitle: the
 * catalog-wide identity key ([CatalogTitle.key]). Lower-cases, then turns
 * every run of non-letter/non-digit characters (any script) into one space,
 * so "Marvel's Spider-Man: Remastered" and "MARVEL'S SPIDER MAN REMASTERED"
 * collapse to the same key while Japanese-only titles keep their own letters.
 *
 * Must stay byte-for-byte compatible with the JS version: favorites and
 * per-game provider preferences in MMKV are keyed by it.
 */
fun normalizeTitle(title: String): String =
    title.trim().lowercase().replace(NON_LETTER_OR_DIGIT, " ").trim()
