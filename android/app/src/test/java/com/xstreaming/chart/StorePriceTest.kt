package com.xstreaming.chart

import com.xstreaming.core.data.InMemoryKeyValueStore
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** formatPrice, the market and the DisplayCatalog extractors, ported from storePrice.ts and its tests. */
class StorePriceTest {
    @Test fun formatsCommonCurrencies() {
        assertEquals("\$19.99", StorePrice.formatPrice(19.99, "USD"))
        assertEquals("¥7,750", StorePrice.formatPrice(7750.0, "JPY"))
        assertEquals("\$1,234,567.50", StorePrice.formatPrice(1234567.5, "USD"))
        assertEquals("12.50 XYZ", StorePrice.formatPrice(12.5, "XYZ"))
    }

    @Test fun roundsLikeToFixed() {
        // 1.005 is 1.00499999... in binary, so JS's toFixed(2) gives "1.00".
        assertEquals("\$1.00", StorePrice.formatPrice(1.005, "USD"))
        assertEquals("¥1,481", StorePrice.formatPrice(1480.5, "JPY"))
    }

    @Test fun discountRoundsHalfUp() {
        assertEquals(50, StorePrice.discountPercent(PriceInfo(5.0, 10.0, "USD", true, null)))
        assertEquals(0, StorePrice.discountPercent(PriceInfo(5.0, 10.0, "USD", false, null)))
        assertEquals(0, StorePrice.discountPercent(PriceInfo(5.0, 0.0, "USD", true, null)))
        assertFalse(StorePrice.isSaleForDisplay(PriceInfo(9.98, 10.0, "USD", true, null)))
        assertTrue(StorePrice.isSaleForDisplay(PriceInfo(9.9, 10.0, "USD", true, null)))
    }

    @Test fun parsesRegions() {
        assertEquals("TW", StorePrice.parseRegion("zh-Hant-TW"))
        assertEquals("US", StorePrice.parseRegion("en-US"))
        assertEquals("", StorePrice.parseRegion("ja"))
        assertEquals("419", StorePrice.parseRegion("es-419"))
        assertEquals("", StorePrice.parseRegion(null))
    }

    @Test fun marketFollowsDeviceThenLanguageThenUs() {
        assertEquals(StorePrice.MarketLanguage("JP", "en-US"), StorePrice.deriveMarketLanguage("en-US", "JP"))
        assertEquals(StorePrice.MarketLanguage("GB", "en-GB"), StorePrice.deriveMarketLanguage("en-GB", null))
        assertEquals(StorePrice.MarketLanguage("US", "ja"), StorePrice.deriveMarketLanguage("ja", ""))
        assertEquals(StorePrice.MarketLanguage("US", "en-US"), StorePrice.deriveMarketLanguage(null, null))
    }

    @Test fun readsTheStoreGenre() {
        assertEquals("Shooter", StorePrice.extractCategory(mapOf("Properties" to mapOf("Category" to "Shooter"))))
        assertEquals("Racing & flying", StorePrice.extractCategory(mapOf("Properties" to mapOf("Category" to " Racing & flying "))))
        assertNull(StorePrice.extractCategory(emptyMap<String, Any>()))
    }

    @Test fun findsGamePassProducts() {
        val sub = mapOf(
            "DisplaySkuAvailabilities" to listOf(
                mapOf(
                    "Availabilities" to listOf(
                        mapOf(
                            "LicensingData" to mapOf(
                                "SatisfyingEntitlementKeys" to listOf(
                                    mapOf("EntitlementKeys" to listOf("xbx:Subscription:66bc4555-fa25-428f-baac-8c057955d892:Full")),
                                ),
                            ),
                        ),
                    ),
                ),
            ),
        )
        assertTrue(StorePrice.extractInGamePass(sub))
        assertFalse(StorePrice.extractInGamePass(mapOf("DisplaySkuAvailabilities" to emptyList<Any>())))
    }

    @Test fun readsBasicsWithAnAbsoluteCover() {
        val basics = StorePrice.extractBasics(
            mapOf(
                "LocalizedProperties" to listOf(
                    mapOf(
                        "ProductTitle" to "Game",
                        "Images" to listOf(
                            mapOf("ImagePurpose" to "Tile", "Uri" to "//store-images.s-microsoft.com/tile"),
                        ),
                    ),
                ),
            ),
        )
        assertEquals(ProductBasics("Game", "https://store-images.s-microsoft.com/tile"), basics)
    }

    @Test fun lookupTriesTheUppercaseId() {
        assertEquals(1, StorePrice.lookup(mapOf("9ABC" to 1), "9abc"))
        assertNull(StorePrice.lookup(mapOf("9ABC" to 1), null))
    }

    @Test fun cacheRoundTripsInTheRnShape() {
        val store = InMemoryKeyValueStore()
        var now = 1_000L
        val cache = StorePriceCache(store) { now }
        val products = StoreProducts(
            prices = mapOf("AAA" to PriceInfo(5.0, 10.0, "USD", true, "2026-12-31T00:00:00Z")),
            ratings = mapOf("AAA" to RatingInfo(4.5, 10)),
            genres = mapOf("AAA" to "Shooter"),
            gamePass = setOf("AAA"),
            basics = emptyMap(),
            ok = true,
        )
        cache.save(products, "US", "US:1")
        val raw = store.getString(StorePriceCache.KEY)
        assertNotNull(raw)
        assertTrue(raw!!.contains("\"priceMap\""))
        assertTrue(raw.contains("\"gamePassMap\":{\"AAA\":true}"))
        val entry = cache.fresh("US")
        assertNotNull(entry)
        assertEquals(products.prices, entry!!.prices)
        assertTrue(entry.complete)
        assertNull(cache.fresh("JP"))
        now += 25L * 60 * 60 * 1000
        assertNull(cache.fresh("US"))
    }
}
