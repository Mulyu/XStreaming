package com.xstreaming.stream.ui

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ThermalWarningGateTest {
    @Test
    fun staysQuietBelowSevere() {
        val gate = ThermalWarningGate()
        for (status in 0..2) assertFalse(gate.onStatus(status))
    }

    @Test
    fun warnsOnceWhileHot() {
        val gate = ThermalWarningGate()
        assertTrue(gate.onStatus(3))
        assertFalse(gate.onStatus(3))
        assertFalse(gate.onStatus(4))
        assertFalse(gate.onStatus(6))
    }

    @Test
    fun warnsAgainAfterCoolingDown() {
        val gate = ThermalWarningGate()
        assertTrue(gate.onStatus(4))
        assertFalse(gate.onStatus(2))
        assertTrue(gate.onStatus(3))
    }
}
