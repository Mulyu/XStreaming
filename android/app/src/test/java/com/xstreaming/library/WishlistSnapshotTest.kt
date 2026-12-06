package com.xstreaming.library

import com.xstreaming.catalog.SteamPriceInfo
import com.xstreaming.chart.PriceInfo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class WishlistSnapshotTest {
    private fun entry(key: String, xbox: String? = null, steam: String? = null) =
        WishlistEntry(key = key, title = key, addedAt = 0L, refs = WishlistRefs(xbox = xbox, steam = steam))

    @Test fun keepsTheDeepestDiscount() {
        val out = WishlistLogic.snapshotsFrom(
            listOf(entry("a", xbox = "9abc", steam = "10")),
            mapOf("9ABC" to PriceInfo(listPrice = 15.0, msrp = 20.0, currencyCode = "USD", onSale = true)),
            mapOf("10" to SteamPriceInfo(currencyCode = "USD", initial = 2000, final = 1000, discountPercent = 50)),
        )
        assertEquals(WishlistSnapshot("$10.00", "$20.00", 50), out["a"])
    }

    @Test fun notOnSaleKeepsFirstAnswerAndSkipsUnknown() {
        val out = WishlistLogic.snapshotsFrom(
            listOf(entry("a", xbox = "X1", steam = "10"), entry("b", steam = "99")),
            mapOf("X1" to PriceInfo(listPrice = 30.0, msrp = 30.0, currencyCode = "USD", onSale = false)),
            mapOf("10" to SteamPriceInfo(currencyCode = "USD", initial = 2500, final = 2500, discountPercent = 0)),
        )
        assertEquals(WishlistSnapshot("$30.00", null, 0), out["a"])
        assertNull(out["b"])
    }
}
