package com.xstreaming.chart

import com.google.gson.JsonParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.util.Base64

/** Ported from src/features/store-charts/api/__tests__/xboxBrowse.test.ts. */
class XboxBrowseTest {
    @Test fun filtersRoundTripToTheExpectedShape() {
        for (sort in XboxBrowseSort.values()) {
            val decoded = JsonParser.parseString(String(Base64.getDecoder().decode(XboxBrowseClient.encodeFilters(sort, cloudOnly = true))))
            val expected = JsonParser.parseString(
                "{\"PlayWith\":{\"id\":\"PlayWith\",\"choices\":[{\"id\":\"CloudGaming\"}]}," +
                    "\"orderby\":{\"id\":\"orderby\",\"choices\":[{\"id\":\"${sort.value}\"}]}}",
            )
            assertEquals(expected, decoded)
        }
    }

    @Test fun parsesAPage() {
        val page = XboxBrowseClient.parsePage(
            "{\"channels\":{\"browse\":{\"products\":[{\"productId\":\"9AAA\"},{\"productId\":\"\"},{\"x\":1}]," +
                "\"totalItems\":120,\"encodedCT\":\"abc\"}}}",
        )
        assertEquals(XboxBrowsePage(listOf("9AAA"), 120, "abc"), page)
    }

    @Test fun anEmptyChannelIsAnEmptyPage() {
        val page = XboxBrowseClient.parsePage("{\"channels\":{}}")
        assertEquals(emptyList<String>(), page.productIds)
        assertNull(page.nextCT)
    }

    @Test fun cacheKeyMatchesTheRnApp() {
        assertEquals("store.xboxBrowse.MostPopular desc.ja-JP", XboxBrowseClient.cacheKey(XboxBrowseSort.MOST_POPULAR, "ja-JP", cloudOnly = true))
    }

    @Test fun theWholeStoreDropsThePlayWithFilter() {
        for (sort in XboxBrowseSort.values()) {
            val decoded = JsonParser.parseString(String(Base64.getDecoder().decode(XboxBrowseClient.encodeFilters(sort))))
            val expected = JsonParser.parseString("{\"orderby\":{\"id\":\"orderby\",\"choices\":[{\"id\":\"${sort.value}\"}]}}")
            assertEquals(expected, decoded)
        }
    }

    @Test fun theWholeStoreHasItsOwnCacheKey() {
        assertEquals(
            "store.xboxBrowse.all.MostPopular desc.ja-JP",
            XboxBrowseClient.cacheKey(XboxBrowseSort.MOST_POPULAR, "ja-JP"),
        )
    }

    private val summaries = """{"channels":{"browse":{"products":[{"productId":"9PL3KW681MSD"},{"productId":"BT5P2X999VH2"}],"totalItems":2}},
        "productSummaries":[
          {"productId":"9PL3KW681MSD","title":"Starter Pack","averageRating":4.5,"ratingCount":17,"categories":["アクション & アドベンチャー"],
           "images":{"boxArt":{"url":"https://img/box.jpg"}},
           "specificPrices":{"purchaseable":[{"availabilityActions":["Details","Purchase"],"listPrice":0.0,"msrp":0.0,"currency":"JPY"}]}},
          {"productId":"BT5P2X999VH2","title":"Paid","averageRating":0,"ratingCount":0,
           "specificPrices":{"purchaseable":[{"listPrice":3000.0,"msrp":6000.0,"currency":"JPY"},{"listPrice":4000.0,"msrp":6000.0,"currency":"JPY"}]}},
          {"x":1}]}"""

    @Test fun readsPriceRatingAndGenreFromTheBrowseResponse() {
        val inline = XboxBrowseClient.parsePage(summaries).inline
        val free = inline.getValue("9PL3KW681MSD")
        assertEquals("Starter Pack", free.title)
        assertEquals("https://img/box.jpg", free.imageUrl)
        assertEquals(PriceInfo(0.0, 0.0, "JPY", false), free.price)
        assertEquals(RatingInfo(4.5, 17), free.rating)
        assertEquals("アクション & アドベンチャー", free.genre)
        val paid = inline.getValue("BT5P2X999VH2")
        assertEquals(PriceInfo(3000.0, 6000.0, "JPY", true), paid.price)
        assertNull(paid.rating)
    }

    @Test fun anOldPageWithoutSummariesHasNoInline() {
        assertEquals(emptyMap<String, XboxInline>(), XboxBrowseClient.parsePage("{\"channels\":{\"browse\":{\"products\":[]}}}").inline)
    }

    @Test fun inlineSurvivesTheFirstPageCache() {
        val map = HashMap<String, String>()
        val store = object : com.xstreaming.core.data.KeyValueStore {
            override fun getString(key: String): String? = map[key]
            override fun putString(key: String, value: String) { map[key] = value }
            override fun remove(key: String) { map.remove(key) }
        }
        val client = XboxBrowseClient(store, post = { _, _, _ -> summaries })
        kotlinx.coroutines.runBlocking { client.fetchPage(XboxBrowseSort.MOST_POPULAR, "ja-JP") }
        val cached = client.cachedFirstPage(XboxBrowseSort.MOST_POPULAR, "ja-JP")!!
        assertEquals(XboxBrowseClient.parsePage(summaries).inline, cached.inline)
    }
}
