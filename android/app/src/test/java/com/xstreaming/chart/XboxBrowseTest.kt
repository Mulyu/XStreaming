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
            val decoded = JsonParser.parseString(String(Base64.getDecoder().decode(XboxBrowseClient.encodeFilters(sort))))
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
        assertEquals("store.xboxBrowse.MostPopular desc.ja-JP", XboxBrowseClient.cacheKey(XboxBrowseSort.MOST_POPULAR, "ja-JP"))
    }

    @Test fun theWholeStoreDropsThePlayWithFilter() {
        for (sort in XboxBrowseSort.values()) {
            val decoded = JsonParser.parseString(String(Base64.getDecoder().decode(XboxBrowseClient.encodeFilters(sort, cloudOnly = false))))
            val expected = JsonParser.parseString("{\"orderby\":{\"id\":\"orderby\",\"choices\":[{\"id\":\"${sort.value}\"}]}}")
            assertEquals(expected, decoded)
        }
    }

    @Test fun theWholeStoreHasItsOwnCacheKey() {
        assertEquals(
            "store.xboxBrowse.all.MostPopular desc.ja-JP",
            XboxBrowseClient.cacheKey(XboxBrowseSort.MOST_POPULAR, "ja-JP", cloudOnly = false),
        )
    }
}
