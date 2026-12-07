package com.xstreaming.core.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class UiModeTest {
    @Test
    fun autoFollowsTheDevice() {
        assertTrue(UiMode.resolve(UiMode.AUTO, deviceIsTelevision = true))
        assertFalse(UiMode.resolve(UiMode.AUTO, deviceIsTelevision = false))
    }

    @Test
    fun phoneAndTvOverrideTheDevice() {
        assertFalse(UiMode.resolve(UiMode.PHONE, deviceIsTelevision = true))
        assertFalse(UiMode.resolve(UiMode.PHONE, deviceIsTelevision = false))
        assertTrue(UiMode.resolve(UiMode.TV, deviceIsTelevision = true))
        assertTrue(UiMode.resolve(UiMode.TV, deviceIsTelevision = false))
    }

    @Test
    fun unknownOrMissingValuesFollowTheDevice() {
        assertTrue(UiMode.resolve(null, deviceIsTelevision = true))
        assertFalse(UiMode.resolve("", deviceIsTelevision = false))
        assertTrue(UiMode.resolve("watch", deviceIsTelevision = true))
    }

    @Test
    fun setNormalisesUnknownValuesToAuto() {
        UiMode.set("bogus")
        assertEquals(UiMode.AUTO, UiMode.mode.value)
        UiMode.set(UiMode.TV)
        assertEquals(UiMode.TV, UiMode.mode.value)
        UiMode.resetForTest()
    }
}
