package com.xstreaming.core.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class TvGridFocusLogicTest {
    @Test
    fun downMovesOneRow() {
        assertEquals(4, TvGridFocusLogic.target(1, 1, columns = 3, count = 10))
        assertEquals(9, TvGridFocusLogic.target(6, 1, columns = 3, count = 10))
    }

    @Test
    fun downIntoAShorterLastRowLandsOnItsLastItem() {
        // 10 items in 3 columns: the last row is just item 9.
        assertEquals(9, TvGridFocusLogic.target(7, 1, columns = 3, count = 10))
        assertEquals(9, TvGridFocusLogic.target(8, 1, columns = 3, count = 10))
    }

    @Test
    fun downFromTheLastRowGoesNowhere() {
        assertNull(TvGridFocusLogic.target(9, 1, columns = 3, count = 10))
        assertNull(TvGridFocusLogic.target(5, 1, columns = 3, count = 6))
    }

    @Test
    fun upMovesOneRowAndStopsAtTheTop() {
        assertEquals(1, TvGridFocusLogic.target(4, -1, columns = 3, count = 10))
        assertNull(TvGridFocusLogic.target(2, -1, columns = 3, count = 10))
    }

    @Test
    fun badInputIsIgnored() {
        assertNull(TvGridFocusLogic.target(-1, 1, columns = 3, count = 10))
        assertNull(TvGridFocusLogic.target(10, 1, columns = 3, count = 10))
        assertNull(TvGridFocusLogic.target(0, 1, columns = 0, count = 10))
    }
}
