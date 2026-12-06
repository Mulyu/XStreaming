package com.xstreaming.gamepad.model

/** A keyboard key a GFN key button can send: Windows VK_* code and its face label. */
data class PickableKey(val vk: Int, val label: String)

/** Port of features/virtual-keyboard/lib/virtualKeys.ts (the key picker's groups). */
object VirtualKeys {
    enum class Category { LETTERS, NUMBERS, MODIFIERS, NAVIGATION, FUNCTION, EDITING }

    private val letters = "QWERTYUIOPASDFGHJKLZXCVBNM".map { PickableKey(it.code, it.toString()) }
    private val numbers = (0..9).map { PickableKey(0x30 + it, it.toString()) }
    private val modifiers = listOf(
        PickableKey(0xa0, "Shift"),
        PickableKey(0xa2, "Ctrl"),
        PickableKey(0xa4, "Alt"),
        PickableKey(0x5b, "Win"),
    )
    private val navigation = listOf(
        PickableKey(0x26, "↑"),
        PickableKey(0x28, "↓"),
        PickableKey(0x25, "←"),
        PickableKey(0x27, "→"),
        PickableKey(0x24, "Home"),
        PickableKey(0x23, "End"),
        PickableKey(0x21, "PgUp"),
        PickableKey(0x22, "PgDn"),
        PickableKey(0x2d, "Ins"),
        PickableKey(0x2e, "Del"),
    )
    private val functionKeys = listOf(PickableKey(0x1b, "Esc")) + (1..12).map { PickableKey(0x6f + it, "F$it") }
    private val editing = listOf(
        PickableKey(0x0d, "Enter"),
        PickableKey(0x08, "⌫"),
        PickableKey(0x09, "Tab"),
        PickableKey(0x20, "Space"),
        PickableKey(0x14, "Caps"),
        PickableKey(0xc0, "`"),
        PickableKey(0xbd, "-"),
        PickableKey(0xbb, "="),
        PickableKey(0xdb, "["),
        PickableKey(0xdd, "]"),
        PickableKey(0xdc, "\\"),
        PickableKey(0xba, ";"),
        PickableKey(0xde, "'"),
        PickableKey(0xbc, ","),
        PickableKey(0xbe, "."),
        PickableKey(0xbf, "/"),
    )

    fun keys(category: Category): List<PickableKey> = when (category) {
        Category.LETTERS -> letters
        Category.NUMBERS -> numbers
        Category.MODIFIERS -> modifiers
        Category.NAVIGATION -> navigation
        Category.FUNCTION -> functionKeys
        Category.EDITING -> editing
    }
}
