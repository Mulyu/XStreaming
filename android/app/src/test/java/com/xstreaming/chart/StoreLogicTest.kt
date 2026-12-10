package com.xstreaming.chart

import com.xstreaming.catalog.CatalogTitle
import com.xstreaming.catalog.GfnEntry
import com.xstreaming.catalog.GfnVariant
import com.xstreaming.catalog.XcloudEntry
import com.xstreaming.catalog.normalizeTitle
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/** Ported from src/pages/chart/__tests__/storeLogic.test.ts. */
class StoreLogicTest {
    private fun xbox(productId: String, title: String, streamingId: String? = null) = CatalogTitle(
        key = normalizeTitle(title),
        title = title,
        imageUrl = "https://img/$productId.jpg",
        xcloud = XcloudEntry(productId, streamingId, hasEntitlement = true),
    )

    private fun gfn(steamAppId: String, title: String) = CatalogTitle(
        key = normalizeTitle(title),
        title = title,
        gfn = GfnEntry(listOf(GfnVariant(steamAppId, "Steam", title, steamAppId = steamAppId))),
    )

    // ---- hasMorePages ----

    @Test fun stopsOnAnEmptyPage() = assertFalse(StoreLogic.hasMorePages(0, 100, 5000))
    @Test fun continuesWhenTotalIsUnknown() = assertTrue(StoreLogic.hasMorePages(25, 25, null))
    @Test fun continuesUnderTotal() = assertTrue(StoreLogic.hasMorePages(50, 50, 100))
    @Test fun stopsAtTotal() = assertFalse(StoreLogic.hasMorePages(50, 100, 100))
    @Test fun keepsPagingOnAShortPage() = assertTrue(StoreLogic.hasMorePages(98, 200, 5617))

    // ---- dedupeByKey ----

    @Test fun dedupeKeepsTheFirstInOrder() {
        assertEquals(emptyList<String>(), StoreLogic.dedupeByKey(emptyList<String>()) { it })
        assertEquals(listOf("a", "b", "c", "d"), StoreLogic.dedupeByKey(listOf("a", "b", "a", "c", "b", "d")) { it })
        assertEquals(listOf("Apex", "Halo"), StoreLogic.dedupeByKey(listOf("Apex", "APEX", "apex", "Halo")) { it.lowercase() })
    }

    // ---- buildXboxStoreRows ----

    @Test fun ranksByChartPositionSkippingUnmatched() {
        val lookup = StoreLogic.xcloudByProductId(listOf(xbox("AAA", "Game A"), xbox("CCC", "Game C")))
        val rows = StoreLogic.buildXboxStoreRows(listOf("AAA", "BBB", "CCC"), lookup, emptyMap())
        assertEquals(listOf("AAA", "CCC"), rows.map { it.id })
        assertEquals(listOf(1, 3), rows.map { it.rank })
    }

    @Test fun keepsUnmatchedIdsOnceBasicsAreKnown() {
        val lookup = StoreLogic.xcloudByProductId(listOf(xbox("AAA", "Game A")))
        val basics = mapOf("BBB" to ProductBasics("Game B", "https://img/b.jpg"))
        val rows = StoreLogic.buildXboxStoreRows(listOf("AAA", "bbb", "CCC"), lookup, emptyMap(), basics, availableOnly = false)
        assertEquals(listOf("AAA" to 1, "bbb" to 2), rows.map { it.id to it.rank })
        assertNotNull(rows[0].catalogTitle)
        assertNull(rows[1].catalogTitle)
        assertEquals("Game B", rows[1].title)
        assertEquals("https://img/b.jpg", rows[1].imageUrl)
    }

    @Test fun dropsUnmatchedIdsWhenAvailableOnly() {
        val rows = StoreLogic.buildXboxStoreRows(
            listOf("BBB"), emptyMap(), emptyMap(), mapOf("BBB" to ProductBasics("Game B", null)), availableOnly = true,
        )
        assertTrue(rows.isEmpty())
    }

    @Test fun pricesASaleWithTheOriginalStruckThrough() {
        val lookup = StoreLogic.xcloudByProductId(listOf(xbox("AAA", "Game A")))
        val prices = mapOf("AAA" to PriceInfo(5.0, 10.0, "USD", onSale = true, saleEndDate = null))
        val row = StoreLogic.buildXboxStoreRows(listOf("AAA"), lookup, prices).single()
        assertEquals("\$5.00", row.price)
        assertEquals("\$10.00", row.originalPrice)
        assertEquals(50, row.discountPercent)
    }

    @Test fun showsTheEditionNameFromTheBrowseResponseOverTheCatalogGameName() {
        val lookup = StoreLogic.xcloudByProductId(listOf(xbox("AAA", "007 First Light")))
        val inline = mapOf("AAA" to XboxInline(title = "007 First Light - Free Starter Pack", price = PriceInfo(0.0, 0.0, "JPY", false)))
        val row = StoreLogic.buildXboxStoreRows(listOf("AAA"), lookup, emptyMap(), inline = inline).single()
        assertEquals("007 First Light - Free Starter Pack", row.title)
        assertTrue(row.free)
        // Without a browse name the catalog's is used.
        assertEquals("007 First Light", StoreLogic.buildXboxStoreRows(listOf("AAA"), lookup, emptyMap()).single().title)
    }

    @Test fun omitsTheOriginalWithoutARealDiscount() {
        val lookup = StoreLogic.xcloudByProductId(listOf(xbox("AAA", "Game A")))
        val prices = mapOf("AAA" to PriceInfo(10.0, 10.0, "USD", onSale = false, saleEndDate = null))
        val row = StoreLogic.buildXboxStoreRows(listOf("AAA"), lookup, prices).single()
        assertEquals("\$10.00", row.price)
        assertNull(row.originalPrice)
        assertNull(row.discountPercent)
    }

    @Test fun matchesProductIdsCaseInsensitively() {
        val lookup = StoreLogic.xcloudByProductId(listOf(xbox("aaa", "Game A")))
        val rows = StoreLogic.buildXboxStoreRows(listOf("aaa"), lookup, emptyMap())
        assertEquals("aaa", rows.single().id)
    }

    @Test fun twoProductsWithOneKeyKeepDistinctIds() {
        val lookup = StoreLogic.xcloudByProductId(
            listOf(xbox("AAA", "Marvel's Spider-Man: Remastered"), xbox("BBB", "MARVEL'S SPIDER MAN REMASTERED")),
        )
        val rows = StoreLogic.buildXboxStoreRows(listOf("AAA", "BBB"), lookup, emptyMap())
        assertEquals(rows[0].catalogTitle?.key, rows[1].catalogTitle?.key)
        assertNotEquals(rows[0].id, rows[1].id)
    }

    @Test fun attachesStarsAndGenreByUppercaseId() {
        val lookup = StoreLogic.xcloudByProductId(listOf(xbox("AAA", "Game A")))
        val row = StoreLogic.buildXboxStoreRows(
            listOf("aaa"), lookup, emptyMap(),
            ratings = mapOf("AAA" to RatingInfo(4.3, 1204)),
            genres = mapOf("AAA" to "Shooter"),
        ).single()
        assertEquals(StoreRating.Stars(4.3, 1204), row.rating)
        assertEquals(listOf("Shooter"), row.genres)
        val bare = StoreLogic.buildXboxStoreRows(listOf("AAA"), lookup, emptyMap()).single()
        assertNull(bare.rating)
        assertNull(bare.genres)
    }

    // ---- the browse response's own price / rating as a fallback ----

    @Test fun fallsBackToTheBrowsePriceRatingAndGenre() {
        val lookup = StoreLogic.xcloudByProductId(listOf(xbox("AAA", "Game A")))
        val inline = mapOf(
            "AAA" to XboxInline(
                price = PriceInfo(listPrice = 3000.0, msrp = 6000.0, currencyCode = "JPY", onSale = true),
                rating = RatingInfo(4.5, 17),
                genre = "アクション",
            ),
        )
        val row = StoreLogic.buildXboxStoreRows(listOf("AAA"), lookup, emptyMap(), inline = inline).single()
        assertEquals("¥3,000", row.price)
        assertEquals("¥6,000", row.originalPrice)
        assertEquals(StoreRating.Stars(4.5, 17), row.rating)
        assertEquals(listOf("アクション"), row.genres)
    }

    @Test fun theCatalogsFiguresWinOverTheBrowseOnes() {
        val lookup = StoreLogic.xcloudByProductId(listOf(xbox("AAA", "Game A")))
        val inline = mapOf("AAA" to XboxInline(price = PriceInfo(1.0, 1.0, "JPY", false), rating = RatingInfo(1.0, 1)))
        val row = StoreLogic.buildXboxStoreRows(
            listOf("AAA"), lookup, mapOf("AAA" to PriceInfo(2000.0, 2000.0, "JPY", false)),
            ratings = mapOf("AAA" to RatingInfo(4.0, 100)), inline = inline,
        ).single()
        assertEquals("¥2,000", row.price)
        assertEquals(StoreRating.Stars(4.0, 100), row.rating)
    }

    @Test fun aZeroPriceIsFreeNotMissing() {
        val lookup = StoreLogic.xcloudByProductId(listOf(xbox("AAA", "Game A")))
        val inline = mapOf("AAA" to XboxInline(price = PriceInfo(0.0, 0.0, "JPY", false)))
        val row = StoreLogic.buildXboxStoreRows(listOf("AAA"), lookup, emptyMap(), inline = inline).single()
        assertTrue(row.free)
        assertNull(row.price)
        val paid = StoreLogic.buildXboxStoreRows(listOf("AAA"), lookup, mapOf("AAA" to PriceInfo(500.0, 500.0, "JPY", false))).single()
        assertFalse(paid.free)
    }

    @Test fun anIdOutsideTheCatalogDrawsFromTheBrowseNameAndCover() {
        val inline = mapOf("ZZZ" to XboxInline(title = "Outside", imageUrl = "https://img/z.jpg"))
        val rows = StoreLogic.buildXboxStoreRows(listOf("ZZZ"), emptyMap(), emptyMap(), availableOnly = false, inline = inline)
        assertEquals("Outside", rows.single().title)
        assertEquals("https://img/z.jpg", rows.single().imageUrl)
        assertTrue(StoreLogic.buildXboxStoreRows(listOf("ZZZ"), emptyMap(), emptyMap(), availableOnly = true, inline = inline).isEmpty())
    }

    // ---- mergeXcloudLookup ----

    @Test fun mergeReturnsTheCatalogWhenNothingElseIsKnown() {
        val catalog = StoreLogic.xcloudByProductId(listOf(xbox("AAA", "Call of Duty", "CALLOFDUTYHQ")))
        assertSame(catalog, StoreLogic.mergeXcloudLookup(catalog, emptyMap()))
    }

    @Test fun mergeResolvesAnotherEditionToTheAccountsEntry() {
        val title = xbox("AAA", "Call of Duty", "CALLOFDUTYHQ")
        val catalog = StoreLogic.xcloudByProductId(listOf(title))
        val merged = StoreLogic.mergeXcloudLookup(catalog, mapOf("bbb" to "callofdutyhq", "DDD" to "OTHER", "AAA" to "OTHER"))
        assertSame(title, merged["BBB"])
        assertFalse("DDD" in merged)
        assertSame(title, merged["AAA"])
    }

    // ---- buildGfnStoreRows ----

    @Test fun keepsEveryChartEntry() {
        val lookup = StoreLogic.gfnBySteamAppId(listOf(gfn("1", "Game A"), gfn("3", "Game C")))
        val rows = StoreLogic.buildGfnStoreRows(
            listOf(SteamChartEntry("1", "Game A"), SteamChartEntry("2", "Game B"), SteamChartEntry("3", "Game C")),
            lookup,
        )
        assertEquals(listOf("1", "2", "3"), rows.map { it.id })
        assertEquals(listOf(1, 2, 3), rows.map { it.rank })
        assertEquals(listOf(true, false, true), rows.map { it.catalogTitle != null })
    }

    @Test fun carriesTheSteamVerdict() {
        val rating = StoreRating.Review("Very Positive", StoreRating.Sentiment.POSITIVE, 92, 5000)
        val row = StoreLogic.buildGfnStoreRows(listOf(SteamChartEntry("1", "Game A", rating = rating)), emptyMap()).single()
        assertEquals(rating, row.rating)
    }

    // ---- filters, keys and the wishlist ----

    @Test fun visibleRowsAppliesBothFilters() {
        val owned = StoreRow("1", 1, "A", catalogTitle = gfn("1", "A"), originalPrice = "\$2")
        val plain = StoreRow("2", 2, "B")
        assertEquals(listOf(owned, plain), StoreLogic.visibleRows(listOf(owned, plain), saleOnly = false, availableOnly = false))
        assertEquals(listOf(owned), StoreLogic.visibleRows(listOf(owned, plain), saleOnly = true, availableOnly = false))
        assertEquals(listOf(owned), StoreLogic.visibleRows(listOf(owned, plain), saleOnly = false, availableOnly = true))
    }

    @Test fun aStoreOnlyRowSavesUnderItsNormalizedName() {
        val row = StoreRow("P1", 1, "Hollow Knight", imageUrl = "row.png", price = "¥1,480", originalPrice = "¥1,980", discountPercent = 25)
        assertEquals("hollow knight", StoreLogic.rowKey(row))
        val entry = StoreLogic.wishlistEntry(row, StoreProvider.GFN, 42L)
        assertEquals("hollow knight", entry.key)
        assertEquals("P1", entry.refs?.steam)
        assertNull(entry.refs?.xbox)
        assertEquals("¥1,480", entry.snapshot?.price)
        assertEquals(25, entry.snapshot?.discountPercent)
        assertEquals("P1", StoreLogic.rowRefs(row, StoreProvider.XCLOUD).xbox)
    }

    @Test fun storeUrlsFollowTheTab() {
        val row = StoreRow("9NBLGGH4R315", 1, "X")
        assertEquals("https://www.xbox.com/games/store/-/9NBLGGH4R315", StoreLogic.storeUrl(row, StoreProvider.XCLOUD))
        assertEquals("https://store.steampowered.com/app/9NBLGGH4R315", StoreLogic.storeUrl(row, StoreProvider.GFN))
    }
}
