package com.xstreaming.stream.gfn

import com.xstreaming.gfn.GAMEPAD_A
import com.xstreaming.gfn.GAMEPAD_DPAD_UP
import com.xstreaming.gfn.GAMEPAD_GUIDE
import com.xstreaming.gfn.GAMEPAD_START
import com.xstreaming.gfn.KEY_MOD_CTRL
import com.xstreaming.gfn.KEY_MOD_SHIFT
import com.xstreaming.gfn.MOUSE_LEFT
import com.xstreaming.gfn.MOUSE_RIGHT
import com.xstreaming.input.GamepadButtons
import com.xstreaming.input.GamepadFrame
import com.xstreaming.stream.StreamStats
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class GfnInputTest {
    @Test
    fun gamepadFrameMapsButtonsAndInvertsY() {
        val input = GfnInputMapping.toGfn(
            GamepadFrame(
                buttons = GamepadButtons.A or GamepadButtons.DPAD_UP or GamepadButtons.MENU or GamepadButtons.NEXUS,
                leftX = 1f,
                leftY = -1f,
                rightY = 0.5f,
                leftTrigger = 1f,
                rightTrigger = Float.NaN,
            ),
        )
        assertEquals(GAMEPAD_A or GAMEPAD_DPAD_UP or GAMEPAD_START or GAMEPAD_GUIDE, input.buttons)
        assertEquals(32767, input.leftStickX)
        assertEquals(32767, input.leftStickY)
        assertEquals(-16383, input.rightStickY) // Math.round(-16383.5), as in JS
        assertEquals(255, input.leftTrigger)
        assertEquals(0, input.rightTrigger)
        assertEquals(0, input.controllerId)
    }

    @Test
    fun pointerButtonChanges() {
        assertEquals(listOf(MOUSE_LEFT) to emptyList<Int>(), GfnInputMapping.buttonChanges(0, 1))
        assertEquals(listOf(MOUSE_RIGHT) to listOf(MOUSE_LEFT), GfnInputMapping.buttonChanges(1, 2))
        assertEquals(emptyList<Int>() to emptyList<Int>(), GfnInputMapping.buttonChanges(3, 3))
    }

    @Test
    fun keyMapAndModifiers() {
        assertEquals(0x41, GfnKeyMap.toVk(29)) // A
        assertEquals(0x39, GfnKeyMap.toVk(16)) // 9
        assertEquals(0x7b, GfnKeyMap.toVk(142)) // F12
        assertEquals(0x69, GfnKeyMap.toVk(153)) // numpad 9
        assertEquals(0x0d, GfnKeyMap.toVk(160)) // numpad enter
        assertNull(GfnKeyMap.toVk(4)) // back: no PC key

        val tracker = GfnModifierTracker()
        // Shift's own down leaves its own bit out.
        assertEquals(0, tracker.onKey(0xa0, true))
        assertEquals(KEY_MOD_SHIFT, tracker.onKey(0x41, true))
        assertEquals(KEY_MOD_SHIFT or KEY_MOD_CTRL, tracker.onKey(0xa2, true).let { it or tracker.onKey(0x42, true) })
        tracker.onKey(0xa0, false)
        tracker.onKey(0xa2, false)
        assertEquals(0, tracker.onKey(0x41, false))
    }

    @Test
    fun localeAndSettings() {
        assertEquals("ja-JP", GfnSettingsMapping.localeSlug("ja"))
        assertEquals("ja_JP", GfnSettingsMapping.languageCode("ja"))
        assertEquals("en-US", GfnSettingsMapping.localeSlug("hi"))
        assertEquals("zh_TW", GfnSettingsMapping.languageCode("zht"))
    }

    @Test
    fun statsUseDeltasBetweenSamples() {
        val collector = GfnStatsCollector()
        fun video(ts: Double, bytes: Double, decode: Double, frames: Double) = GfnStatEntry(
            "inbound-rtp",
            "v",
            ts,
            mapOf(
                "kind" to "video",
                "frameWidth" to 1920L,
                "frameHeight" to 1080L,
                "framesPerSecond" to 60.0,
                "packetsLost" to 1L,
                "packetsReceived" to 99L,
                "bytesReceived" to bytes,
                "totalDecodeTime" to decode,
                "framesDecoded" to frames,
            ),
        )
        val pair = GfnStatEntry("candidate-pair", "p", 0.0, mapOf("state" to "succeeded", "currentRoundTripTime" to 0.025))
        val first = collector.collect(listOf(video(0.0, 0.0, 0.0, 0.0), pair), "jp-01")
        assertEquals(StreamStats(1920, 1080, 60.0, 0.0, 25.0, 1.0, 0.0, "jp-01"), first)
        // 1 s later, 2.5 MB more -> 20000 kbps; 60 frames in 0.3 s -> 5 ms each.
        val second = collector.collect(listOf(video(1_000_000.0, 2_500_000.0, 0.3, 60.0)), "")
        assertEquals(20000.0, second.bitrateKbps, 0.001)
        assertEquals(5.0, second.decodeMs, 0.001)
        assertNull(second.regionLabel)
    }
}
