package com.xstreaming.platform.launch

/**
 * Pure list logic behind the "recently played" widget, ported from
 * src/features/launch-title/model/recentList.ts (same rules, so both apps
 * agree on the list they share).
 */
object RecentList {
    /** Enough for the largest the widget can be resized to (5 x 6 tiles). */
    const val LIMIT = 30

    private val NON_LETTER_OR_DIGIT = Regex("[^\\p{L}\\p{N}]+")

    /**
     * Same title launched through a different provider/store is still the
     * same game, so identity is the name, not the provider ids.
     */
    fun key(titleName: String): String =
        titleName.lowercase().replace(NON_LETTER_OR_DIGIT, "").trim()

    /**
     * Puts [entry] first, drops any earlier entry for the same game, keeps at
     * most [limit]. A relaunch from a shortcut/widget carries no artwork URL,
     * so the previous entry's one is kept rather than blanked.
     */
    fun push(list: List<TitleLaunch>, entry: TitleLaunch, limit: Int = LIMIT): List<TitleLaunch> {
        val key = key(entry.titleName)
        if (key.isEmpty()) return list
        val previous = list.firstOrNull { key(it.titleName) == key }
        val next = entry.copy(iconUrl = entry.iconUrl.ifEmpty { previous?.iconUrl.orEmpty() })
        return (listOf(next) + list.filter { key(it.titleName) != key }).take(limit)
    }
}
