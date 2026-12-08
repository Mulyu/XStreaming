package com.xstreaming.core.ui

import androidx.compose.ui.Alignment
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SessionTimePositionTest {

    @Test
    fun anUnknownValueFallsBackToTheDefaultCorner() {
        assertEquals(SessionTimePosition.TOP_END, SessionTimePosition.resolve(null))
        assertEquals(SessionTimePosition.TOP_END, SessionTimePosition.resolve(""))
        assertEquals(SessionTimePosition.TOP_END, SessionTimePosition.resolve("middle"))
        SessionTimePosition.ALL.forEach { assertEquals(it, SessionTimePosition.resolve(it)) }
    }

    @Test
    fun theOldBooleanMapsToOffOrTheDefault() {
        assertEquals(SessionTimePosition.OFF, SessionTimePosition.fromLegacyShow(false))
        assertEquals(SessionTimePosition.TOP_END, SessionTimePosition.fromLegacyShow(true))
    }

    @Test
    fun offHasNoPlacement() {
        assertNull(SessionTimePosition.placement(SessionTimePosition.OFF, statsShown = false))
        assertNull(SessionTimePosition.placement(SessionTimePosition.OFF, statsShown = true))
    }

    @Test
    fun eachCornerAlignsAndInsetsFromItsOwnEdges() {
        val topEnd = SessionTimePosition.placement(SessionTimePosition.TOP_END, statsShown = false)!!
        assertEquals(Alignment.TopEnd, topEnd.alignment)
        assertEquals(6, topEnd.topDp)
        assertEquals(8, topEnd.endDp)
        assertEquals(0, topEnd.startDp)
        assertEquals(0, topEnd.bottomDp)

        val topStart = SessionTimePosition.placement(SessionTimePosition.TOP_START, statsShown = false)!!
        assertEquals(Alignment.TopStart, topStart.alignment)
        assertEquals(8, topStart.startDp)
        assertEquals(0, topStart.endDp)

        val bottomEnd = SessionTimePosition.placement(SessionTimePosition.BOTTOM_END, statsShown = false)!!
        assertEquals(Alignment.BottomEnd, bottomEnd.alignment)
        assertEquals(8, bottomEnd.bottomDp)
        assertEquals(8, bottomEnd.endDp)
        assertEquals(0, bottomEnd.topDp)

        val bottomStart = SessionTimePosition.placement(SessionTimePosition.BOTTOM_START, statsShown = false)!!
        assertEquals(Alignment.BottomStart, bottomStart.alignment)
        assertEquals(8, bottomStart.bottomDp)
        assertEquals(8, bottomStart.startDp)
    }

    @Test
    fun onlyTheTopCornersMakeRoomForTheStatsStrip() {
        assertEquals(26, SessionTimePosition.placement(SessionTimePosition.TOP_END, statsShown = true)!!.topDp)
        assertEquals(26, SessionTimePosition.placement(SessionTimePosition.TOP_START, statsShown = true)!!.topDp)
        assertEquals(0, SessionTimePosition.placement(SessionTimePosition.BOTTOM_END, statsShown = true)!!.topDp)
        assertEquals(8, SessionTimePosition.placement(SessionTimePosition.BOTTOM_START, statsShown = true)!!.bottomDp)
    }
}
