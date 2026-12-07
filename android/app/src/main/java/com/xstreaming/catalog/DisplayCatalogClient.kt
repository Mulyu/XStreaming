package com.xstreaming.catalog

import com.google.gson.Gson
import com.google.gson.stream.JsonReader
import com.google.gson.stream.JsonToken
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.EOFException
import java.io.IOException
import java.io.Reader
import java.util.concurrent.TimeUnit

private val gson = Gson()

/**
 * Kotlin port of entities/catalog-title/api/storePrice.ts's DisplayCatalog
 * fetch (CATALOG_URL) -- Microsoft Store's public (no-auth) per-product
 * pricing/rating/detail JSON, keyed by "big id" (Store id).
 *
 * Unlike the catalog-title fetchers ported so far, storePrice.ts's own
 * extraction (extractPrice/extractRating/extractCategory/extractDetails/
 * extractInGamePass/extractBasics), formatting (formatPrice/discountPercent/
 * isSaleForDisplay/formatSaleEnd) and orchestration (chunking, capped
 * concurrency, retry-with-backoff) logic stays in JS: it's pure, synchronous
 * field extraction with no I/O, already covered by its own dedicated unit
 * tests (gamePass.test.ts, storeGenres.test.ts, fetchPricesGamePass.test.ts),
 * and some of it (getPrice/getRating/formatPrice/discountPercent/
 * isSaleForDisplay/formatSaleEnd/deriveMarketLanguage) is display-layer code
 * other JS modules call directly. Only the network request itself -- the
 * actual I/O storePrice.ts used axios for -- moves here.
 */
object DisplayCatalogClient {
    private const val CATALOG_URL = "https://displaycatalog.mp.microsoft.com/v7.0/products"

    // The 15s callTimeout of the shared catalog client covered a download that was
    // then parsed outside the call. Parsing now happens while the body is read, so
    // a slow phone's parse time counts too: give this call room for both (the
    // connect/read timeouts and the connection pool are still the shared ones).
    private val client: OkHttpClient by lazy {
        CatalogHttpClient.instance.newBuilder().callTimeout(60, TimeUnit.SECONDS).build()
    }

    // Same request shape and 15s timeout as both axios.get call sites in
    // storePrice.ts used (bulk -- bigIds a comma-joined chunk -- and
    // single-id, in fetchTitleDetails), so one method serves both;
    // CatalogHttpClient's shared 15s connect/read/callTimeout matches the
    // `timeout: 15000` those axios calls passed explicitly.
    //
    // The "details" template returns ~100KB of localized JSON per product
    // (a 100-id batch was 11MB). Reading it as one String and parsing the whole
    // thing into generic Maps/Lists multiplied that several times over and, with
    // every batch of a sweep alive at once, ran the heap out (OutOfMemoryError on
    // a 512MB device). So the body is streamed and each product is handed to
    // [onProduct] as soon as it is parsed, then dropped: only one product tree
    // is alive at a time.
    fun fetchProducts(bigIds: String, market: String, language: String, onProduct: (Map<*, *>) -> Unit) {
        val url = CATALOG_URL.toHttpUrl().newBuilder()
            .addQueryParameter("bigIds", bigIds)
            .addQueryParameter("market", market)
            .addQueryParameter("languages", language)
            .addQueryParameter("fieldsTemplate", "details")
            .build()
        val request = Request.Builder()
            .url(url)
            .header("MS-CV", "0")
            .build()
        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) {
                // Matches axios's default throw-on-non-2xx -- both JS call
                // sites already catch this (per chunk, or per retry attempt).
                throw IOException("DisplayCatalog fetch failed (${response.code})")
            }
            val body = response.body ?: return
            parseProducts(body.charStream(), onProduct)
        }
    }

    /** The "Products" array of a DisplayCatalog response, one product at a time. */
    internal fun parseProducts(source: Reader, onProduct: (Map<*, *>) -> Unit) {
        JsonReader(source).use { reader ->
            // gson.fromJson(String, ...) was lenient (NaN, unquoted names, a )]}' prefix); keep that.
            reader.isLenient = true
            // An empty body is "no products", as it was when the body was one String.
            val first = try { reader.peek() } catch (e: EOFException) { return }
            if (first != JsonToken.BEGIN_OBJECT) return
            reader.beginObject()
            while (reader.hasNext()) {
                if (reader.nextName() == "Products" && reader.peek() == JsonToken.BEGIN_ARRAY) {
                    reader.beginArray()
                    while (reader.hasNext()) {
                        (gson.fromJson<Any?>(reader, Any::class.java) as? Map<*, *>)?.let(onProduct)
                    }
                    reader.endArray()
                } else {
                    reader.skipValue()
                }
            }
        }
    }
}
