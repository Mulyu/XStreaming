package com.xstreaming.core.ui

/**
 * How the on-screen virtual controller is drawn (Settings > Common > "Controller skin"). Only the
 * drawing differs between skins: positions, hit areas, opacity and scale come from the layout.
 * Stored as [key] in the settings JSON (`pad_skin`); [STANDARD] is the artwork the app always had.
 */
enum class PadSkin(val key: String) {
    STANDARD("standard"),
    DARK_METAL("dark_metal"),
    LINE("line"),
    KEYCAP("keycap"),
    ;

    companion object {
        val DEFAULT = STANDARD

        /** The skin stored as [raw]; an absent, unknown or hand-edited value is [DEFAULT]. */
        fun fromKey(raw: String?): PadSkin = values().firstOrNull { it.key == raw } ?: DEFAULT
    }
}
