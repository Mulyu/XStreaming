package com.xstreaming.chart

import org.junit.Assert.assertNotSame
import org.junit.Assert.assertSame
import org.junit.Test

class ChartListStatesTest {
    @Test fun theSameTabAndChartKeepsItsListState() {
        val states = ChartListStates()
        val first = states.get(StoreProvider.XCLOUD, ChartKind.BEST)
        assertSame(first, states.get(StoreProvider.XCLOUD, ChartKind.BEST))
    }

    @Test fun eachTabAndChartHasItsOwn() {
        val states = ChartListStates()
        val xboxBest = states.get(StoreProvider.XCLOUD, ChartKind.BEST)
        assertNotSame(xboxBest, states.get(StoreProvider.XCLOUD, ChartKind.NEW))
        assertNotSame(xboxBest, states.get(StoreProvider.GFN, ChartKind.BEST))
    }
}
