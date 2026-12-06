package com.xstreaming.stream.ui

import com.xstreaming.gfn.KEY_MOD_CTRL
import com.xstreaming.gfn.KEY_MOD_SHIFT
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class GfnKeyLatchTest {
    private data class Sent(val vk: Int, val mods: Int, val down: Boolean)

    @Test
    fun latchedShiftAppliesToTheNextKeyUntilTappedAgain() {
        val sent = ArrayList<Sent>()
        val latch = GfnKeyLatch { vk, mods, down -> sent += Sent(vk, mods, down) }

        latch.toggleModifier(GfnKeyLatch.VK_LSHIFT, KEY_MOD_SHIFT)
        latch.keyDown(0x41)
        latch.keyUp(0x41)
        latch.toggleModifier(GfnKeyLatch.VK_LSHIFT, KEY_MOD_SHIFT)
        latch.keyDown(0x41)

        assertEquals(
            listOf(
                // A modifier's own packet leaves its own bit out, as the RN app did.
                Sent(GfnKeyLatch.VK_LSHIFT, 0, true),
                Sent(0x41, KEY_MOD_SHIFT, true),
                Sent(0x41, KEY_MOD_SHIFT, false),
                Sent(GfnKeyLatch.VK_LSHIFT, 0, false),
                Sent(0x41, 0, true),
            ),
            sent,
        )
    }

    @Test
    fun releaseAllLetsGoOfEveryLatchedModifier() {
        val sent = ArrayList<Sent>()
        val latch = GfnKeyLatch { vk, mods, down -> sent += Sent(vk, mods, down) }
        latch.toggleModifier(GfnKeyLatch.VK_LSHIFT, KEY_MOD_SHIFT)
        latch.toggleModifier(GfnKeyLatch.VK_LCTRL, KEY_MOD_CTRL)
        assertEquals(KEY_MOD_SHIFT, sent.last().mods)
        sent.clear()

        latch.releaseAll()

        assertEquals(
            setOf(Sent(GfnKeyLatch.VK_LSHIFT, 0, false), Sent(GfnKeyLatch.VK_LCTRL, 0, false)),
            sent.toSet(),
        )
        assertTrue(latch.latched.isEmpty())
        assertEquals(0, latch.modifierMask())
    }
}
