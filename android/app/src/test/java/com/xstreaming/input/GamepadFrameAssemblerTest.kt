package com.xstreaming.input

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class GamepadFrameAssemblerTest {
    private val defaults = GamepadMapping.toKeyCodeBindings(GamepadMapping.DEFAULT_NATIVE_MAP)

    @Test
    fun keysGoThroughTheBindings() {
        val a = GamepadFrameAssembler(defaults)
        assertTrue(a.onKey(0, 96, true))
        assertTrue(a.frames()[0].isPressed(GamepadButtons.A))
        a.onKey(0, 96, false)
        assertFalse(a.frames()[0].isPressed(GamepadButtons.A))
        assertFalse(a.onKey(0, 4242, true))
    }

    @Test
    fun hatPressesAndReleasesOnlyWhatItPressed() {
        val a = GamepadFrameAssembler(defaults)
        a.onHat(0, AndroidGamepadReader.hatKeyCodes(-0.86f, 1f))
        val f = a.frames()[0]
        assertTrue(f.isPressed(GamepadButtons.DPAD_LEFT))
        assertTrue(f.isPressed(GamepadButtons.DPAD_DOWN))
        a.onKey(0, 19, true) // D-pad up as a key
        a.onHat(0, emptyList())
        val g = a.frames()[0]
        assertFalse(g.isPressed(GamepadButtons.DPAD_LEFT))
        assertFalse(g.isPressed(GamepadButtons.DPAD_DOWN))
        assertTrue(g.isPressed(GamepadButtons.DPAD_UP))
    }

    @Test
    fun deadZoneRescalesAxes() {
        val a = GamepadFrameAssembler(defaults, deadZone = 0.1f)
        a.onSticks(0, 0.05f, -1f, 0.55f, 0f)
        val f = a.frames()[0]
        assertEquals(0f, f.leftX, 1e-6f)
        assertEquals(-1f, f.leftY, 1e-6f)
        assertEquals(0.5f, f.rightX, 1e-6f)
    }

    @Test
    fun digitalTriggersCountUntilAnalogShowsUp() {
        val a = GamepadFrameAssembler(defaults)
        a.onKey(0, 104, true)
        assertEquals(1f, a.frames()[0].leftTrigger, 0f)
        a.onKey(0, 104, false)
        a.onTriggers(0, 0.5f, 0.02f)
        assertEquals(0.5f, a.frames()[0].leftTrigger, 0f)
        assertEquals(0f, a.frames()[0].rightTrigger, 0f)
        a.onKey(0, 105, true)
        assertEquals(0f, a.frames()[0].rightTrigger, 0f)
    }

    @Test
    fun coopGivesTheFirstFourControllersTheirOwnFrame() {
        val a = GamepadFrameAssembler(defaults, coop = true)
        a.onKey(5, 96, true)
        a.onKey(2, 97, true)
        a.onKey(9, 99, true)
        a.onKey(11, 100, true)
        a.onKey(12, 96, true) // a fifth controller is dropped
        a.onKey(-1, 100, true) // not a controller
        val frames = a.frames()
        assertEquals(4, frames.size)
        assertEquals(GamepadButtons.A, frames[0].buttons)
        assertEquals(GamepadButtons.B, frames[1].buttons)
        assertEquals(GamepadButtons.X, frames[2].buttons)
        assertEquals(3, frames[3].index)
    }

    @Test
    fun assigningASlotSwapsWithItsHolderAndKeepsHeldState() {
        val a = GamepadFrameAssembler(defaults, coop = true)
        a.onKey(0, 96, true) // pad 0 -> slot 0 holding A
        a.onKey(1, 97, true) // pad 1 -> slot 1 holding B
        a.assignSlot(0, 1)
        assertEquals(mapOf(0 to 1, 1 to 0), a.slots())
        assertEquals(listOf(GamepadButtons.B, GamepadButtons.A), a.frames().take(2).map { it.buttons })
        a.assignSlot(0, 3) // an empty slot: the old one is simply free
        assertEquals(3, a.ensureSlot(0))
        assertEquals(GamepadButtons.A, a.frames()[3].buttons)
        assertEquals(null, GamepadFrameAssembler(defaults).ensureSlot(0))
    }

    @Test
    fun removingAControllerReleasesItsInputAndFreesItsSlot() {
        val a = GamepadFrameAssembler(defaults, coop = true)
        a.onKey(5, 96, true)
        a.onKey(2, 97, true)
        a.releaseController(5)
        assertEquals(listOf(0, GamepadButtons.B), a.frames().take(2).map { it.buttons })
        a.onKey(7, 99, true) // a new pad takes the freed slot 0
        assertEquals(listOf(GamepadButtons.X, GamepadButtons.B), a.frames().take(2).map { it.buttons })

        val solo = GamepadFrameAssembler(defaults)
        solo.onKey(0, 96, true)
        solo.onSticks(0, 1f, 0f, 0f, 0f)
        solo.releaseController(0)
        assertEquals(GamepadFrame(), solo.frames()[0])
    }

    @Test
    fun withoutCoopEveryControllerDrivesFrameZero() {
        val a = GamepadFrameAssembler(defaults)
        a.onKey(-1, 96, true)
        a.onKey(3, 97, true)
        assertEquals(GamepadButtons.A or GamepadButtons.B, a.frames().single().buttons)
    }

    @Test
    fun usbReportsUseTheXbox360Mask() {
        val a = GamepadFrameAssembler(emptyMap(), deadZone = 0f)
        a.onUsbReport(4096 or 1 or 1024, 0.3f, 1f, 0.2f, -0.4f, 0f, 0f)
        val f = a.frames()[0]
        assertEquals(GamepadButtons.A or GamepadButtons.DPAD_UP or GamepadButtons.NEXUS, f.buttons)
        assertEquals(0.3f, f.leftTrigger, 0f)
        assertEquals(-0.4f, f.leftY, 0f)
        a.reset()
        assertEquals(GamepadFrame(), a.frames()[0])
    }

    @Test
    fun radialDeadZoneAndJoyConRemap() {
        assertEquals(0f to 0f, AndroidGamepadReader.radialDeadZone(0.06f, 0.06f))
        assertEquals(1f to -0.5f, AndroidGamepadReader.radialDeadZone(1.2f, -0.5f))
        assertEquals(JoyConRemap.Remap(21, 21), JoyConRemap.remap(0x2006, 546))
        assertEquals(JoyConRemap.Remap(96), JoyConRemap.remap(0x2007, 304))
        assertEquals(null, JoyConRemap.remap(0x2007, 1))
    }

    @Test
    fun rumbleAmplitudeMatchesGamepadManager() {
        assertEquals(255, GamepadRumble.singleAmplitude(200, 100, 3))
        assertEquals(60, GamepadRumble.singleAmplitude(80, 50, 1))
        assertEquals(0, GamepadRumble.singleAmplitude(0, 0, 5))
    }
}
