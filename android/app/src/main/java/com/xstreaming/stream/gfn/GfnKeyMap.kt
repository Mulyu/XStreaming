package com.xstreaming.stream.gfn

import com.xstreaming.gfn.KEY_MOD_ALT
import com.xstreaming.gfn.KEY_MOD_CTRL
import com.xstreaming.gfn.KEY_MOD_META
import com.xstreaming.gfn.KEY_MOD_SHIFT

/**
 * Android KeyEvent.KEYCODE_* -> Windows virtual-key (VK_*) codes, for turning
 * a physical keyboard's events into GFN key packets. Port of
 * entities/gfn-input/model/androidKeyMap.ts. US layout; keys with no PC
 * equivalent are absent.
 */
object GfnKeyMap {
    private const val VK_LSHIFT = 0xa0
    private const val VK_RSHIFT = 0xa1
    private const val VK_LCTRL = 0xa2
    private const val VK_RCTRL = 0xa3
    private const val VK_LALT = 0xa4
    private const val VK_RALT = 0xa5
    private const val VK_META = 0x5b
    private const val VK_ENTER = 0x0d

    private val ANDROID_TO_VK: Map<Int, Int> = buildMap {
        // 0-9 (KEYCODE_0 = 7) and A-Z (KEYCODE_A = 29)
        for (i in 0..9) put(7 + i, 0x30 + i)
        for (i in 0..25) put(29 + i, 0x41 + i)
        // Punctuation
        put(55, 0xbc) // comma
        put(56, 0xbe) // period
        put(68, 0xc0) // grave
        put(69, 0xbd) // minus
        put(70, 0xbb) // equals
        put(71, 0xdb) // [
        put(72, 0xdd) // ]
        put(73, 0xdc) // backslash
        put(74, 0xba) // ;
        put(75, 0xde) // '
        put(76, 0xbf) // /
        // Modifiers
        put(57, VK_LALT)
        put(58, VK_RALT)
        put(59, VK_LSHIFT)
        put(60, VK_RSHIFT)
        put(113, VK_LCTRL)
        put(114, VK_RCTRL)
        put(117, VK_META)
        put(118, VK_META)
        // Editing / whitespace
        put(61, 0x09) // tab
        put(62, 0x20) // space
        put(66, VK_ENTER)
        put(67, 0x08) // KEYCODE_DEL -> backspace
        put(111, 0x1b) // escape
        put(112, 0x2e) // KEYCODE_FORWARD_DEL -> delete
        put(115, 0x14) // caps lock
        put(116, 0x91) // scroll lock
        put(120, 0x2a) // KEYCODE_SYSRQ -> print screen
        put(121, 0x13) // KEYCODE_BREAK -> pause
        put(124, 0x2d) // insert
        // Navigation
        put(19, 0x26) // up
        put(20, 0x28) // down
        put(21, 0x25) // left
        put(22, 0x27) // right
        put(92, 0x21) // page up
        put(93, 0x22) // page down
        put(122, 0x24) // home
        put(123, 0x23) // end
        // F1-F12 (KEYCODE_F1 = 131)
        for (i in 0..11) put(131 + i, 0x70 + i)
        // Numpad
        put(143, 0x90) // num lock
        for (i in 0..9) put(144 + i, 0x60 + i)
        put(154, 0x6f) // divide
        put(155, 0x6a) // multiply
        put(156, 0x6d) // subtract
        put(157, 0x6b) // add
        put(158, 0x6e) // decimal
        put(160, VK_ENTER) // KEYCODE_NUMPAD_ENTER
    }

    private val VK_TO_MOD_BIT: Map<Int, Int> = mapOf(
        VK_LSHIFT to KEY_MOD_SHIFT,
        VK_RSHIFT to KEY_MOD_SHIFT,
        VK_LCTRL to KEY_MOD_CTRL,
        VK_RCTRL to KEY_MOD_CTRL,
        VK_LALT to KEY_MOD_ALT,
        VK_RALT to KEY_MOD_ALT,
        VK_META to KEY_MOD_META,
    )

    fun toVk(keyCode: Int): Int? = ANDROID_TO_VK[keyCode]

    /** The modifier bit a VK stands for, or 0 when it isn't a modifier. */
    fun modifierBit(vk: Int): Int = VK_TO_MOD_BIT[vk] ?: 0
}

/**
 * Live modifier bitmask GFN wants alongside every key packet. [KeyInput] has
 * no meta state, so this tracks which modifier keys are held. A modifier
 * key's own event leaves its own bit out, as the RN path did.
 */
class GfnModifierTracker {
    private val held = HashSet<Int>()

    /** Records [vk]'s new state and returns the mask to send with it. */
    @Synchronized
    fun onKey(vk: Int, down: Boolean): Int {
        if (GfnKeyMap.modifierBit(vk) != 0) {
            if (down) held.add(vk) else held.remove(vk)
        }
        var mask = 0
        for (key in held) mask = mask or GfnKeyMap.modifierBit(key)
        val own = GfnKeyMap.modifierBit(vk)
        // The other side's key (e.g. right Shift while left Shift is held)
        // still counts, so only clear our bit if no other key holds it.
        if (own != 0 && held.none { it != vk && GfnKeyMap.modifierBit(it) == own }) {
            mask = mask and own.inv()
        }
        return mask
    }

    @Synchronized
    fun clear() = held.clear()
}
