package com.xstreaming.gamepad

import com.xstreaming.core.ui.PadSkin
import com.xstreaming.gamepad.model.ButtonConfig
import com.xstreaming.gamepad.ui.PadDirection
import com.xstreaming.gamepad.ui.PadIcon
import com.xstreaming.gamepad.ui.PadShape
import com.xstreaming.gamepad.ui.PadSkinPainters
import com.xstreaming.gamepad.ui.PadSkinSpec
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/** What each skin draws (Xbox glyphs) and which painter a skin selects. */
class PadSkinSpecTest {

    private val padButtons = listOf(
        "A", "B", "X", "Y",
        "DPadUp", "DPadDown", "DPadLeft", "DPadRight",
        "LeftShoulder", "RightShoulder", "LeftTrigger", "RightTrigger",
        "LeftThumb", "RightThumb", "View", "Menu", "Nexus",
        "Macro1", "Macro2", "Macro3",
    )

    @Test
    fun everyPadButtonHasAShapeAndKeyChipsAreLeftToTheStandardArt() {
        padButtons.forEach { assertTrue(it, PadSkinSpec.shape(it) != PadShape.UNSKINNED) }
        assertEquals(PadShape.STICK, PadSkinSpec.shape(ButtonConfig.LEFT_STICK))
        assertEquals(PadShape.STICK, PadSkinSpec.shape(ButtonConfig.RIGHT_STICK))
        assertEquals(PadShape.UNSKINNED, PadSkinSpec.shape("KeyW"))
        assertEquals(PadShape.UNSKINNED, PadSkinSpec.shape("SwipeAim"))
    }

    @Test
    fun shapesGroupTheControlsLikeAPhysicalPad() {
        listOf("A", "B", "X", "Y", "Macro1").forEach { assertEquals(it, PadShape.FACE, PadSkinSpec.shape(it)) }
        listOf("DPadUp", "DPadDown", "DPadLeft", "DPadRight").forEach { assertEquals(PadShape.DPAD, PadSkinSpec.shape(it)) }
        listOf("LeftShoulder", "RightShoulder", "LeftTrigger", "RightTrigger").forEach { assertEquals(PadShape.BAR, PadSkinSpec.shape(it)) }
        listOf("LeftThumb", "RightThumb", "View", "Menu", "Nexus").forEach { assertEquals(PadShape.SMALL, PadSkinSpec.shape(it)) }
    }

    @Test
    fun labelsAreTheXboxGlyphs() {
        assertEquals("A", PadSkinSpec.label("A"))
        assertEquals("LB", PadSkinSpec.label("LeftShoulder"))
        assertEquals("RB", PadSkinSpec.label("RightShoulder"))
        assertEquals("LT", PadSkinSpec.label("LeftTrigger"))
        assertEquals("RT", PadSkinSpec.label("RightTrigger"))
        assertEquals("L3", PadSkinSpec.label("LeftThumb"))
        assertEquals("R3", PadSkinSpec.label("RightThumb"))
        assertEquals("M1", PadSkinSpec.label("Macro1"))
        // Arrows and icons are drawn, not written.
        assertNull(PadSkinSpec.label("DPadUp"))
        assertNull(PadSkinSpec.label("View"))
        assertNull(PadSkinSpec.label(ButtonConfig.LEFT_STICK))
    }

    @Test
    fun iconsAndDirectionsAreRecognised() {
        assertEquals(PadIcon.VIEW, PadSkinSpec.icon("View"))
        assertEquals(PadIcon.MENU, PadSkinSpec.icon("Menu"))
        assertEquals(PadIcon.XBOX, PadSkinSpec.icon("Nexus"))
        assertNull(PadSkinSpec.icon("A"))
        assertEquals(PadDirection.UP, PadSkinSpec.direction("DPadUp"))
        assertEquals(PadDirection.RIGHT, PadSkinSpec.direction("DPadRight"))
        assertNull(PadSkinSpec.direction("A"))
        // Opposite arms point opposite ways.
        assertEquals(0f, PadDirection.UP.dy + PadDirection.DOWN.dy, 0f)
        assertEquals(0f, PadDirection.LEFT.dx + PadDirection.RIGHT.dx, 0f)
    }

    @Test
    fun theStandardSkinHasNoPainterAndEachOtherSkinHasItsOwn() {
        assertNull(PadSkinPainters.of(PadSkin.STANDARD))
        val others = listOf(PadSkin.DARK_METAL, PadSkin.LINE, PadSkin.KEYCAP).map { PadSkinPainters.of(it) }
        others.forEach { assertNotNull(it) }
        assertEquals(listOf(PadSkin.DARK_METAL, PadSkin.LINE, PadSkin.KEYCAP), others.map { it!!.skin })
        assertEquals(3, others.toSet().size)
        assertSame(others[0], PadSkinPainters.of(PadSkin.DARK_METAL))
    }

    @Test
    fun onlyTheKeycapSinksItsLabel() {
        assertEquals(0f, PadSkinSpec.labelShift(PadSkin.STANDARD, true), 0f)
        assertEquals(0f, PadSkinSpec.labelShift(PadSkin.DARK_METAL, true), 0f)
        assertEquals(0f, PadSkinSpec.labelShift(PadSkin.LINE, true), 0f)
        val up = PadSkinSpec.labelShift(PadSkin.KEYCAP, false)
        val down = PadSkinSpec.labelShift(PadSkin.KEYCAP, true)
        assertTrue("the face sits above its depth", up < 0f)
        assertEquals(PadSkinSpec.KEYCAP_SINK, down - up, 1e-6f)
    }

    @Test
    fun aFixedCapTravelsTheRoomItHasInsideItsSocket() {
        assertEquals(60f, PadSkinSpec.fixedCapTravel(100f, 40f), 0f)
        assertEquals(0f, PadSkinSpec.fixedCapTravel(30f, 40f), 0f)
        val rings = PadSkinSpec.stickRings
        assertTrue(0f < rings.inner && rings.inner < rings.well && rings.well < 1f)
    }
}
