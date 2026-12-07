package com.xstreaming.chart

import com.xstreaming.catalog.DisplayCatalogClient
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.StringReader

/** The DisplayCatalog sweep reads one product at a time and keeps only what it extracts (the OOM fix). */
class StorePriceStreamingTest {
    private fun product(id: String, category: String, filler: Int = 0) =
        """{"ProductId":"$id","Properties":{"Category":"$category","Blob":"${"x".repeat(filler)}"}}"""

    private fun response(vararg products: String, before: String = "", after: String = "") =
        """{$before"Products":[${products.joinToString(",")}]$after}"""

    private fun parse(json: String): List<Map<*, *>> {
        val out = ArrayList<Map<*, *>>()
        DisplayCatalogClient.parseProducts(StringReader(json)) { out += it }
        return out
    }

    @Test fun readsEveryProductInOrder() {
        val ids = parse(response(product("A", "Shooter"), product("B", "Racing"), product("C", "Puzzle")))
            .map { it["ProductId"] }
        assertEquals(listOf("A", "B", "C"), ids)
    }

    @Test fun skipsOtherKeysWhateverTheirPosition() {
        val json = response(
            product("A", "Shooter"),
            before = """"Meta":{"nested":[1,2,{"Products":[]}]},"TotalResultCount":1,""",
            after = ""","Trailer":["x"]""",
        )
        assertEquals(listOf("A"), parse(json).map { it["ProductId"] })
    }

    @Test fun noProductsOrNoBodyIsEmpty() {
        assertTrue(parse("""{"TotalResultCount":0}""").isEmpty())
        assertTrue(parse("""{"Products":null}""").isEmpty())
        assertTrue(parse("").isEmpty())
        assertTrue(parse("[]").isEmpty())
    }

    @Test fun parsesAPayloadLargerThanAnyOneProduct() {
        // 100 products of ~100KB each, the size of a real details response.
        val json = response(*Array(100) { product("P$it", "Shooter", filler = 100_000) })
        var count = 0
        DisplayCatalogClient.parseProducts(StringReader(json)) { count++ }
        assertEquals(100, count)
    }

    @Test fun mergesEveryBatch() = runBlocking {
        val client = StorePriceClient { ids, _, _, onProduct ->
            ids.split(",").forEach { onProduct(mapOf("ProductId" to it, "Properties" to mapOf("Category" to "Cat-$it"))) }
        }
        val ids = (1..250).map { "id$it" }
        val result = client.fetch(ids, "US", "en-US")
        assertTrue(result.ok)
        assertEquals(250, result.genres.size)
        assertEquals("Cat-id7", result.genres["ID7"])
    }

    @Test fun aFailedBatchKeepsTheOthersAndDropsItsOwnPartialProducts() = runBlocking {
        val client = StorePriceClient { ids, _, _, onProduct ->
            val list = ids.split(",")
            list.forEach { onProduct(mapOf("ProductId" to it, "Properties" to mapOf("Category" to "C"))) }
            if ("id150" in list) error("connection reset mid-stream")
        }
        val result = client.fetch((1..250).map { "id$it" }, "US", "en-US")
        assertFalse(result.ok)
        assertEquals(150, result.genres.size) // batches 1-100 and 201-250 only
        assertFalse("ID150" in result.genres || "ID101" in result.genres)
    }

    @Test fun anOutOfMemoryBatchFailsInsteadOfKillingTheApp() = runBlocking {
        val client = StorePriceClient { ids, _, _, onProduct ->
            if (ids.startsWith("id1,")) throw OutOfMemoryError("test")
            ids.split(",").forEach { onProduct(mapOf("ProductId" to it, "Properties" to mapOf("Category" to "C"))) }
        }
        val result = client.fetch((1..200).map { "id$it" }, "US", "en-US")
        assertFalse(result.ok)
        assertEquals(100, result.genres.size)
    }

    @Test fun oneMalformedProductDoesNotFailItsBatch() = runBlocking {
        val client = StorePriceClient { _, _, _, onProduct ->
            // "Properties" is a string here, not an object: the extractors must not bring the batch down.
            onProduct(mapOf("ProductId" to "BAD", "Properties" to "oops", "LocalizedProperties" to 5))
            onProduct(mapOf("ProductId" to "GOOD", "Properties" to mapOf("Category" to "Shooter")))
        }
        val result = client.fetch(listOf("BAD", "GOOD"), "US", "en-US")
        assertTrue(result.ok)
        assertEquals("Shooter", result.genres["GOOD"])
    }

    @Test fun cancellationIsNotTurnedIntoAFailedBatch() {
        val client = StorePriceClient { _, _, _, _ -> throw kotlinx.coroutines.CancellationException("left the screen") }
        val thrown = runCatching { runBlocking { client.fetch(listOf("a"), "US", "en-US") } }.exceptionOrNull()
        assertTrue(thrown is kotlinx.coroutines.CancellationException)
    }

    @Test fun toleratesLenientJsonOutsideTheProducts() {
        val json = """{"Meta":{"v":NaN},"Products":[${product("A", "Shooter")}]}"""
        assertEquals(listOf("A"), parse(json).map { it["ProductId"] })
    }
}
