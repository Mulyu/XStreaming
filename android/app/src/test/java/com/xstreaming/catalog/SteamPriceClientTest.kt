package com.xstreaming.catalog

import com.xstreaming.core.data.HttpStubHook
import com.xstreaming.e2e.StubNetwork
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** Steam's batch price lookup against a stubbed network: priced, unpriced and throttled ids. */
class SteamPriceClientTest {
    private val network = StubNetwork()

    @Before fun install() {
        HttpStubHook.stub = network
    }

    @After fun uninstall() {
        HttpStubHook.stub = null
    }

    @Test fun anIdSteamDoesNotPriceIsNotAFailure() = runBlocking {
        network.stub(
            "store.steampowered.com",
            "/api/appdetails",
            """{"1": {"success": true, "data": {"price_overview": {"currency": "JPY", "initial": 899000, "final": 719200, "discount_percent": 20}}},
               "2": {"success": false}}""",
        )
        val fetch = SteamPriceClient.fetchPricesDetailed(listOf("1", "2"), "JP", retryDelayMs = 0)
        assertEquals(setOf("1"), fetch.prices.keys)
        assertEquals(20, fetch.prices.getValue("1").discountPercent)
        assertTrue(fetch.complete)
    }

    @Test fun anOddlyShapedEntryDoesNotFailItsNeighbours() = runBlocking {
        network.stub(
            "store.steampowered.com",
            "/api/appdetails",
            """{"1": {"success": true, "data": {"price_overview": {"currency": "JPY", "initial": 100, "final": 80, "discount_percent": 20}}},
               "3": {"success": true, "data": {"price_overview": []}}}""",
        )
        val fetch = SteamPriceClient.fetchPricesDetailed(listOf("1", "3"), "JP", retryDelayMs = 0)
        assertEquals(setOf("1"), fetch.prices.keys)
        assertTrue(fetch.complete)
    }

    @Test fun aThrottledSweepNamesTheIdsItMissed() = runBlocking {
        network.stub("store.steampowered.com", "/api/appdetails", "{}", status = 429)
        val fetch = SteamPriceClient.fetchPricesDetailed(listOf("1", "2"), "JP", retryDelayMs = 0)
        assertTrue(fetch.prices.isEmpty())
        assertEquals(setOf("1", "2"), fetch.failedIds)
        assertFalse(fetch.complete)
    }
}
