package com.xstreaming.input

/** Port of physical-input/model/keyNames.ts: short labels for Android key codes. */
object KeyLabels {
    private val NAMED: Map<Int, String> = mapOf(
        19 to "↑",
        20 to "↓",
        21 to "←",
        22 to "→",
        55 to ",",
        56 to ".",
        57 to "Alt",
        58 to "Alt",
        59 to "Shift",
        60 to "Shift",
        61 to "Tab",
        62 to "Space",
        66 to "Enter",
        67 to "Backspace",
        68 to "`",
        69 to "-",
        70 to "=",
        71 to "[",
        72 to "]",
        73 to "\\",
        74 to ";",
        75 to "'",
        76 to "/",
        92 to "PgUp",
        93 to "PgDn",
        111 to "Esc",
        112 to "Del",
        113 to "Ctrl",
        114 to "Ctrl",
        115 to "Caps",
        122 to "Home",
        123 to "End",
        124 to "Ins",
    )

    fun label(keyCode: Int): String {
        NAMED[keyCode]?.let { return it }
        if (keyCode in 29..54) return ('A' + (keyCode - 29)).toString()
        if (keyCode in 7..16) return (keyCode - 7).toString()
        if (keyCode in 131..142) return "F${keyCode - 130}"
        return "#$keyCode"
    }
}
