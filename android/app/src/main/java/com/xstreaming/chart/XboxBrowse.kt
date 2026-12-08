package com.xstreaming.chart

import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.xstreaming.catalog.CatalogHttpClient
import com.xstreaming.core.data.KeyValueStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.util.Base64
import java.util.Locale
import kotlin.random.Random

/**
 * What the browse response itself says about one product: the name, cover, price, rating and
 * genre the Store screen otherwise fetches from DisplayCatalog. A fallback for when that
 * fetch has nothing for the id.
 */
data class XboxInline(
    val title: String? = null,
    val imageUrl: String? = null,
    val price: PriceInfo? = null,
    val rating: RatingInfo? = null,
    val genre: String? = null,
)

/** One page of Xbox's cloud-gaming browse results: bare Store product ids. */
data class XboxBrowsePage(
    val productIds: List<String>,
    val totalCount: Int? = null,
    /** Continuation token for the next page; null at the end. */
    val nextCT: String? = null,
    /** [XboxInline] by uppercase product id; empty for a page cached before this was kept. */
    val inline: Map<String, XboxInline> = emptyMap(),
)

enum class XboxBrowseSort(val value: String) {
    MOST_POPULAR("MostPopular desc"),
    RELEASE_DATE("ReleaseDate desc"),
}

/**
 * Port of features/store-charts/api/xboxBrowse.ts: xbox.com's own "Browse
 * games" search, filtered to cloud gaming, 25 ids a page, paged by an opaque
 * continuation token. Only the first page is cached (12h), under the RN
 * app's key `store.xboxBrowse.<sort>.<locale>` = `{ts, page}`.
 */
class XboxBrowseClient(
    private val store: KeyValueStore,
    private val post: (url: String, body: String, headers: Map<String, String>) -> String? = ::httpPost,
    private val now: () -> Long = System::currentTimeMillis,
) {
    fun cachedFirstPage(sort: XboxBrowseSort, locale: String, cloudOnly: Boolean = false): XboxBrowsePage? {
        val root = try {
            store.getString(cacheKey(sort, locale, cloudOnly))?.let { JsonParser.parseString(it) }
                ?.takeIf { it.isJsonObject }?.asJsonObject
        } catch (e: Exception) {
            null
        } ?: return null
        val ts = root.get("ts")?.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isNumber }?.asLong ?: return null
        if (now() - ts >= CACHE_TTL_MS) return null
        val page = root.get("page")?.takeIf { it.isJsonObject }?.asJsonObject ?: return null
        val ids = page.get("productIds")?.takeIf { it.isJsonArray }?.asJsonArray ?: return null
        return XboxBrowsePage(
            productIds = ids.mapNotNull { e -> e.takeIf { it.isJsonPrimitive }?.asString },
            totalCount = page.get("totalCount")?.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isNumber }?.asInt,
            nextCT = page.get("nextCT")?.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isString }?.asString,
            inline = page.get("inline")?.takeIf { it.isJsonObject }?.asJsonObject?.let(::inlineFromJson).orEmpty(),
        )
    }

    /** One page; pass the previous page's [XboxBrowsePage.nextCT] to continue. Empty on any failure. */
    suspend fun fetchPage(
        sort: XboxBrowseSort,
        locale: String,
        encodedCT: String? = null,
        cloudOnly: Boolean = false,
    ): XboxBrowsePage =
        withContext(Dispatchers.IO) {
            val body = JsonObject().apply {
                addProperty("Filters", encodeFilters(sort, cloudOnly))
                addProperty("ReturnFilters", encodedCT == null)
                addProperty("ChannelKeyToBeUsedInResponse", CHANNEL_KEY)
                encodedCT?.let { addProperty("EncodedCT", it) }
            }
            val url = BROWSE_URL.toHttpUrl().newBuilder().addQueryParameter("locale", locale).build().toString()
            val headers = mapOf(
                "X-MS-API-Version" to API_VERSION,
                "MS-CV" to correlationVector(),
            )
            val page = try {
                post(url, body.toString(), headers)?.let(::parsePage)
            } catch (e: Exception) {
                com.xstreaming.core.diag.Diagnostics.logError("chart xbox page", e)
                null
            } ?: return@withContext XboxBrowsePage(emptyList())
            if (encodedCT == null && page.productIds.isNotEmpty()) save(sort, locale, page, cloudOnly)
            page
        }

    private fun save(sort: XboxBrowseSort, locale: String, page: XboxBrowsePage, cloudOnly: Boolean) {
        val json = JsonObject().apply {
            addProperty("ts", now())
            add(
                "page",
                JsonObject().apply {
                    add("productIds", JsonArray().apply { page.productIds.forEach { add(it) } })
                    page.totalCount?.let { addProperty("totalCount", it) }
                    page.nextCT?.let { addProperty("nextCT", it) }
                    // Additive: older caches have no "inline" and read as empty.
                    if (page.inline.isNotEmpty()) add("inline", inlineToJson(page.inline))
                },
            )
        }
        try {
            store.putString(cacheKey(sort, locale, cloudOnly), json.toString())
        } catch (e: Exception) {
            // Cache only; the next visit fetches again.
        }
    }

    companion object {
        private const val BROWSE_URL = "https://emerald.xboxservices.com/xboxcomfd/browse"
        private const val API_VERSION = "1.1"
        private const val CHANNEL_KEY = "browse"
        private const val CACHE_TTL_MS = 12L * 60 * 60 * 1000
        private const val BASE64_CHARS = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/"

        /** Fixed server-side. */
        const val PAGE_SIZE = 25

        /** The cloud-only key is the RN app's; the whole Store gets its own. */
        fun cacheKey(sort: XboxBrowseSort, locale: String, cloudOnly: Boolean = false) =
            if (cloudOnly) "store.xboxBrowse.${sort.value}.$locale" else "store.xboxBrowse.all.${sort.value}.$locale"

        /** base64 of the JSON the page's own script builds from its URL filters. */
        fun encodeFilters(sort: XboxBrowseSort, cloudOnly: Boolean = false): String {
            val playWith = if (cloudOnly) "\"PlayWith\":{\"id\":\"PlayWith\",\"choices\":[{\"id\":\"CloudGaming\"}]}," else ""
            val json = "{" + playWith +
                "\"orderby\":{\"id\":\"orderby\",\"choices\":[{\"id\":\"${sort.value}\"}]}}"
            return Base64.getEncoder().encodeToString(json.toByteArray(Charsets.UTF_8))
        }

        fun parsePage(body: String): XboxBrowsePage {
            val root = JsonParser.parseString(body).asJsonObject
            val channel = root.getAsJsonObject("channels")?.getAsJsonObject(CHANNEL_KEY)
                ?: return XboxBrowsePage(emptyList())
            val products = channel.get("products")?.takeIf { it.isJsonArray }?.asJsonArray
            val ids = products?.mapNotNull { p ->
                p.takeIf { it.isJsonObject }?.asJsonObject?.get("productId")
                    ?.takeIf { it.isJsonPrimitive }?.asString?.takeIf { it.isNotEmpty() }
            }.orEmpty()
            return XboxBrowsePage(
                productIds = ids,
                totalCount = channel.get("totalItems")?.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isNumber }?.asInt,
                nextCT = channel.get("encodedCT")?.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isString }
                    ?.asString?.takeIf { it.isNotEmpty() },
                inline = parseInline(root),
            )
        }

        private fun JsonObject.str(name: String): String? =
            get(name)?.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isString }?.asString?.takeIf { it.isNotEmpty() }

        private fun JsonObject.num(name: String): Double? =
            get(name)?.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isNumber }?.asDouble?.takeIf { it.isFinite() }

        /**
         * `productSummaries` of the browse response by uppercase product id. One product with an
         * unexpected shape is skipped without affecting the others.
         */
        fun parseInline(root: JsonObject): Map<String, XboxInline> {
            val summaries = root.get("productSummaries")?.takeIf { it.isJsonArray }?.asJsonArray ?: return emptyMap()
            val out = LinkedHashMap<String, XboxInline>()
            for (element in summaries) {
                try {
                    val summary = element.takeIf { it.isJsonObject }?.asJsonObject ?: continue
                    val id = summary.str("productId")?.uppercase(Locale.ROOT) ?: continue
                    val rating = summary.num("averageRating")?.let { average ->
                        val count = summary.num("ratingCount")?.toLong() ?: 0L
                        if (average > 0 && count > 0) RatingInfo(average, count) else null
                    }
                    out[id] = XboxInline(
                        title = summary.str("title"),
                        imageUrl = summary.get("images")?.takeIf { it.isJsonObject }?.asJsonObject
                            ?.let { images -> listOf("boxArt", "poster", "logo").firstNotNullOfOrNull { images.imageUrl(it) } },
                        price = inlinePrice(summary),
                        rating = rating,
                        genre = summary.get("categories")?.takeIf { it.isJsonArray }?.asJsonArray
                            ?.firstOrNull { it.isJsonPrimitive }?.asString?.trim()?.takeIf { it.isNotEmpty() },
                    )
                } catch (e: RuntimeException) {
                    // Skip this product only.
                }
            }
            return out
        }

        private fun JsonObject.imageUrl(name: String): String? =
            get(name)?.takeIf { it.isJsonObject }?.asJsonObject?.str("url")

        /** The cheapest purchasable offer of `specificPrices`; a 0 price is a free game. */
        private fun inlinePrice(summary: JsonObject): PriceInfo? {
            val offers = summary.get("specificPrices")?.takeIf { it.isJsonObject }?.asJsonObject
                ?.get("purchaseable")?.takeIf { it.isJsonArray }?.asJsonArray ?: return null
            var best: PriceInfo? = null
            for (offer in offers) {
                val o = offer.takeIf { it.isJsonObject }?.asJsonObject ?: continue
                val actions = o.get("availabilityActions")?.takeIf { it.isJsonArray }?.asJsonArray?.map { it.asString }
                if (actions != null && actions.isNotEmpty() && "Purchase" !in actions) continue
                val list = o.num("listPrice") ?: continue
                if (list < 0) continue
                val msrp = o.num("msrp")?.takeIf { it > 0 } ?: list
                if (best == null || list < best.listPrice) {
                    best = PriceInfo(list, msrp, o.str("currency").orEmpty(), msrp > list)
                }
            }
            return best
        }

        private fun inlineToJson(inline: Map<String, XboxInline>): JsonObject = JsonObject().apply {
            inline.forEach { (id, v) ->
                add(
                    id,
                    JsonObject().apply {
                        v.title?.let { addProperty("t", it) }
                        v.imageUrl?.let { addProperty("i", it) }
                        v.genre?.let { addProperty("g", it) }
                        v.price?.let {
                            add(
                                "p",
                                JsonObject().apply {
                                    addProperty("l", it.listPrice)
                                    addProperty("m", it.msrp)
                                    addProperty("c", it.currencyCode)
                                },
                            )
                        }
                        v.rating?.let {
                            add(
                                "r",
                                JsonObject().apply {
                                    addProperty("a", it.average)
                                    addProperty("n", it.count)
                                },
                            )
                        }
                    },
                )
            }
        }

        private fun inlineFromJson(obj: JsonObject): Map<String, XboxInline> {
            val out = LinkedHashMap<String, XboxInline>()
            for ((id, value) in obj.entrySet()) {
                val v = value.takeIf { it.isJsonObject }?.asJsonObject ?: continue
                val p = v.get("p")?.takeIf { it.isJsonObject }?.asJsonObject
                val r = v.get("r")?.takeIf { it.isJsonObject }?.asJsonObject
                val list = p?.num("l")
                val average = r?.num("a")
                out[id] = XboxInline(
                    title = v.str("t"),
                    imageUrl = v.str("i"),
                    genre = v.str("g"),
                    price = if (p != null && list != null) {
                        val msrp = p.num("m") ?: list
                        PriceInfo(list, msrp, p.str("c").orEmpty(), msrp > list)
                    } else {
                        null
                    },
                    rating = if (average != null) RatingInfo(average, r.num("n")?.toLong() ?: 0L) else null,
                )
            }
            return out
        }

        /** A plausible MS correlation vector; the server checks only its shape. */
        private fun correlationVector(): String =
            (1..22).map { BASE64_CHARS[Random.nextInt(BASE64_CHARS.length)] }.joinToString("") + ".0"

        private fun httpPost(url: String, body: String, headers: Map<String, String>): String? {
            val request = Request.Builder()
                .url(url)
                .post(body.toRequestBody("application/json".toMediaType()))
                .apply { headers.forEach { (k, v) -> header(k, v) } }
                .build()
            CatalogHttpClient.instance.newCall(request).execute().use { response ->
                return if (response.isSuccessful) response.body?.string() else null
            }
        }
    }
}
