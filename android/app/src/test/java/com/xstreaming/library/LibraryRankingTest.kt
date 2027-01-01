package com.xstreaming.library

import com.xstreaming.catalog.CatalogTitle
import com.xstreaming.catalog.GfnEntry
import com.xstreaming.catalog.GfnVariant
import com.xstreaming.catalog.SteamPriceInfo
import com.xstreaming.catalog.XcloudEntry
import com.xstreaming.chart.PriceInfo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LibraryRankingTest {
    private fun xcloud(key: String, productId: String) = CatalogTitle(
        key = key,
        title = key,
        xcloud = XcloudEntry(productId = productId, streamingId = "s", hasEntitlement = false),
    )

    private fun gfn(key: String, appId: String, steam: String? = null) = CatalogTitle(
        key = key,
        title = key,
        gfn = GfnEntry(listOf(GfnVariant(appId = appId, store = "Steam", title = key, steamAppId = steam))),
    )

    private val both = ProviderScope.of(filterXcloud = false, filterGfn = false)

    @Test fun storeDefaultsToDiscountAndOffersRankSorts() {
        assertEquals(SortMode.DISCOUNT, defaultSort(LibraryMode.STORE))
        assertEquals(SortMode.RECENT, defaultSort(LibraryMode.OWNED))
        assertTrue(SortMode.POPULAR in sortOptions(LibraryMode.STORE))
        assertTrue(SortMode.NEWEST in sortOptions(LibraryMode.OWNED))
    }

    @Test fun discountSortPutsBiggestSaleFirstAcrossServices() {
        val extras = LibraryExtras(
            xboxPrices = mapOf("P1" to PriceInfo(listPrice = 5.0, msrp = 10.0, currencyCode = "USD", onSale = true)),
            steamPrices = mapOf("70" to SteamPriceInfo("USD", 1000, 250, 75)),
        )
        val list = LibraryList.build(
            listOf(xcloud("a", "p1"), gfn("b", "1", steam = "70"), xcloud("c", "p3")),
            LibraryFilters(mode = LibraryMode.STORE, wishlist = false, sort = SortMode.DISCOUNT),
            emptySet(),
            emptyList(),
            emptyMap(),
            extras,
        )
        assertEquals(listOf("b", "a", "c"), list.map { it.key })
        assertEquals(Sale(75, SaleProvider.GFN), LibraryRanking.sale(list[0].title, extras, both))
        // With only Xbox looked at, the Steam sale doesn't count.
        assertEquals(0, LibraryRanking.sale(list[0].title, extras, ProviderScope.of(true, false)).percent)
    }

    // Onimusha-like: the Xbox price is full, Steam (GeForce NOW's store) is 20% off.
    private fun onimusha() = CatalogTitle(
        key = "onimusha",
        title = "Onimusha",
        xcloud = XcloudEntry(productId = "p9", streamingId = "s", hasEntitlement = false),
        gfn = GfnEntry(listOf(GfnVariant(appId = "9", store = "Steam", title = "Onimusha", steamAppId = "2000"))),
    )

    @Test fun steamOnlySaleCountsEvenWhenXboxIsFullPrice() {
        val extras = LibraryExtras(
            xboxPrices = mapOf("P9" to PriceInfo(listPrice = 8990.0, msrp = 8990.0, currencyCode = "JPY", onSale = false)),
            steamPrices = mapOf("2000" to SteamPriceInfo("JPY", 899000, 719200, 20)),
        )
        assertEquals(Sale(20, SaleProvider.GFN), LibraryRanking.sale(onimusha(), extras, both))
        val list = LibraryList.build(
            listOf(xcloud("a", "p1"), onimusha()),
            LibraryFilters(mode = LibraryMode.STORE, wishlist = false, sort = SortMode.DISCOUNT),
            emptySet(),
            emptyList(),
            emptyMap(),
            extras,
        )
        assertEquals("onimusha", list.first().key)
    }

    @Test fun saleRuleTakesTheBiggestDiscountAndKeepsXboxOnATie() {
        assertEquals(Sale(30, SaleProvider.XBOX), SaleRule.best(listOf(Sale(30, SaleProvider.XBOX), Sale(30, SaleProvider.GFN))))
        assertEquals(Sale(40, SaleProvider.GFN), SaleRule.best(listOf(Sale(30, SaleProvider.XBOX), Sale(40, SaleProvider.GFN))))
        assertEquals(0, SaleRule.best(listOf(Sale(0, SaleProvider.XBOX), Sale(0, SaleProvider.GFN))).percent)
    }

    @Test fun popularUsesBestStandingAndNewestPrefersXcloud() {
        val extras = LibraryExtras(
            xcloudPopular = mapOf("P1" to 3, "P2" to 0),
            gfnPopular = mapOf("10" to 0, "11" to 9),
            xcloudNewest = mapOf("p1" to 0),
            gfnNewest = mapOf("11" to 0),
        )
        val titles = listOf(xcloud("a", "p1"), xcloud("b", "p2"), gfn("c", "11"), gfn("d", "99"))
        val tables = LibraryRanking.tables(extras, both)
        val popular = titles.sortedBy { LibraryRanking.popularityScore(it, tables) }.map { it.key }
        assertEquals(listOf("b", "a", "c", "d"), popular)
        val newest = titles.sortedBy { LibraryRanking.newestScore(it, tables) }.map { it.key }
        assertEquals(listOf("a", "c", "b", "d"), newest)
    }

    @Test fun catalogChipKeepsGamePassTitlesOnly() {
        val extras = LibraryExtras(gamePass = setOf("P1"))
        val list = LibraryList.build(
            listOf(xcloud("a", "p1"), xcloud("b", "p2")),
            LibraryFilters(mode = LibraryMode.STORE, wishlist = false, catalog = true, sort = SortMode.NAME),
            emptySet(),
            emptyList(),
            emptyMap(),
            extras,
        )
        assertEquals(listOf("a"), list.map { it.key })
        assertFalse(LibraryRanking.inGamePass(list[0].title, extras, ProviderScope.of(false, true)))
    }

    @Test fun leavingSoonMarksListedXcloudTitlesOnly() {
        val extras = LibraryExtras(leavingSoon = mapOf("P1" to 1L, "P3" to null))
        val a = xcloud("a", "p1")
        val b = xcloud("b", "p2")
        val c = xcloud("c", "p3")
        val xboxSide = ProviderScope.of(true, false)
        assertTrue(LibraryRanking.leavingSoon(a, extras, xboxSide))
        assertFalse(LibraryRanking.leavingSoon(b, extras, xboxSide))
        assertTrue(LibraryRanking.leavingSoon(c, extras, xboxSide)) // end time unknown, still marked
        assertFalse(LibraryRanking.leavingSoon(a, extras, ProviderScope.of(false, true)))
        assertFalse(LibraryRanking.leavingSoon(a, LibraryExtras(), xboxSide)) // empty list
    }

    @Test fun releaseDateRankSkipsFutureDates() {
        val now = 1_700_000_000_000L
        val rank = LibraryRanking.releaseDateRank(
            listOf("A", "B", "C"),
            mapOf("A" to "2020-01-01T00:00:00.0000000Z", "B" to "2022-06-01T00:00:00Z", "C" to "2999-01-01T00:00:00Z"),
            now,
        )
        assertEquals(mapOf("B" to 0, "A" to 1), rank)
    }

    @Test fun wishlistSaleCountUsesSnapshotOutsideCatalog() {
        val entry = WishlistEntry(
            key = "w",
            title = "W",
            addedAt = 1,
            refs = WishlistRefs(steam = "5"),
            snapshot = WishlistSnapshot(discountPercent = 30),
        )
        assertEquals(1, LibraryList.wishlistSaleCount(emptyMap(), listOf(entry), LibraryExtras(), both))
        assertEquals(0, LibraryList.wishlistSaleCount(emptyMap(), listOf(entry), LibraryExtras(), ProviderScope.of(true, false)))
    }
}
