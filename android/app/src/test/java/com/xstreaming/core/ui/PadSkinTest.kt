package com.xstreaming.core.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PadSkinTest {

    @Test
    fun theDefaultIsTheStandardArtwork() {
        assertEquals(PadSkin.STANDARD, PadSkin.DEFAULT)
        assertEquals("standard", PadSkin.STANDARD.key)
    }

    @Test
    fun everySkinIsFoundByItsStoredKey() {
        PadSkin.values().forEach { assertEquals(it, PadSkin.fromKey(it.key)) }
        assertEquals(listOf("standard", "dark_metal", "line", "keycap"), PadSkin.values().map { it.key })
    }

    @Test
    fun aMissingOrUnknownKeyIsTheDefault() {
        assertEquals(PadSkin.DEFAULT, PadSkin.fromKey(null))
        assertEquals(PadSkin.DEFAULT, PadSkin.fromKey(""))
        assertEquals(PadSkin.DEFAULT, PadSkin.fromKey("angular"))
        assertEquals(PadSkin.DEFAULT, PadSkin.fromKey("KEYCAP"))
    }

    @Test
    fun keysAreDistinct() {
        assertTrue(PadSkin.values().map { it.key }.toSet().size == PadSkin.values().size)
    }
}
