package com.xstreaming.core.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DisplayRefreshTest {
    @Test
    fun aSixtyFpsStreamAsksForNothing() {
        assertNull(DisplayRefresh.pick(60f, listOf(60f, 90f, 120f)))
        assertNull(DisplayRefresh.pick(30f, listOf(60f, 120f)))
    }

    @Test
    fun aDisplayWithNothingAboveSixtyGetsNoPreference() {
        assertNull(DisplayRefresh.pick(120f, listOf(60f)))
        assertNull(DisplayRefresh.pick(120f, emptyList()))
    }

    @Test
    fun anExactMultipleOfTheStreamRateComesFirst() {
        assertEquals(120f, DisplayRefresh.pick(120f, listOf(60f, 90f, 120f))!!, 0f)
        // A 144 Hz panel with a 120 Hz mode: 120, not the highest.
        assertEquals(120f, DisplayRefresh.pick(120f, listOf(60f, 120f, 144f))!!, 0f)
        // 119.96 Hz modes (common on phones) count as 120.
        assertEquals(119.96f, DisplayRefresh.pick(120f, listOf(60f, 119.96f))!!, 0f)
        // A 240 Hz panel with no 120 mode: 240 is a multiple of 120.
        assertEquals(240f, DisplayRefresh.pick(120f, listOf(60f, 240f))!!, 0f)
    }

    @Test
    fun withoutAMultipleTheHighestRateIsUsed() {
        assertEquals(90f, DisplayRefresh.pick(120f, listOf(60f, 90f))!!, 0f)
        assertEquals(144f, DisplayRefresh.pick(120f, listOf(60f, 100f, 144f))!!, 0f)
    }

    @Test
    fun theNoteShowsOnlyOnDisplaysThatCannotDoAbout120() {
        assertTrue(DisplayRefresh.needsHigherRefreshNote(60f))
        assertTrue(DisplayRefresh.needsHigherRefreshNote(90f))
        assertFalse(DisplayRefresh.needsHigherRefreshNote(120f))
        assertFalse(DisplayRefresh.needsHigherRefreshNote(144f))
    }
}
