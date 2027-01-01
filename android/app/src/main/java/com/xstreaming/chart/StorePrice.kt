package com.xstreaming.chart

import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.xstreaming.catalog.DisplayCatalogClient
import com.xstreaming.core.data.KeyValueStore
import com.xstreaming.core.diag.Diagnostics
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.math.BigDecimal
import java.math.RoundingMode
import java.util.Locale
import kotlin.math.roundToInt

/**
 * Microsoft Store prices, ratings and genres for Xbox titles: port of the
 * parts of entities/catalog-title/api/storePrice.ts the Store screen uses.
 * The request itself is S2's [DisplayCatalogClient]; extraction and
 * formatting live here.
 *
 * catalog に上げたい: the Library and title detail need the same prices.
 */
data class PriceInfo(
    /** Current buyable price (already reflects any discount). */
    val listPrice: Double,
    /** Original price. */
    val msrp: Double,
    val currencyCode: String,
    val onSale: Boolean,
    /** ISO string, only present while on sale. */
    val saleEndDate: String? = null,
)

data class RatingInfo(val average: Double, val count: Long)

/** Name and cover of a product the account's catalog doesn't hold. */
data class ProductBasics(val title: String, val imageUrl: String? = null)

object StorePrice {
    private val ZERO_DECIMAL_CURRENCIES = setOf(
        "JPY", "KRW", "CLP", "VND", "ISK", "PYG", "UGX", "RWF",
        "XAF", "XOF", "XPF", "DJF", "GNF", "KMF", "BIF", "VUV",
    )
    private val THREE_DECIMAL_CURRENCIES = setOf("KWD", "BHD", "OMR", "JOD", "TND", "IQD", "LYD")
    private val CURRENCY_SYMBOLS = mapOf(
        "USD" to "$", "JPY" to "¥", "EUR" to "€", "GBP" to "£", "KRW" to "₩",
        "CNY" to "¥", "TWD" to "NT$", "HKD" to "HK$", "AUD" to "A$", "CAD" to "CA$",
        "NZD" to "NZ$", "SGD" to "S$", "BRL" to "R$", "INR" to "₹", "RUB" to "₽",
        "MXN" to "MX$", "ZAR" to "R", "TRY" to "₺", "THB" to "฿", "PHP" to "₱",
        "PLN" to "zł", "ILS" to "₪", "SAR" to "﷼", "AED" to "د.إ",
    )
    private val ALPHA2 = Regex("^[A-Za-z]{2}$")

    data class MarketLanguage(val market: String, val language: String)

    /**
     * deriveMarketLanguage: the market (currency) follows the device region,
     * then the game language's region, then US; the language localizes titles.
     */
    fun deriveMarketLanguage(preferredGameLanguage: String?, deviceRegion: String?): MarketLanguage {
        val language = preferredGameLanguage?.takeIf { it.isNotEmpty() } ?: "en-US"
        fun alpha2(region: String?): String = region?.takeIf { ALPHA2.matches(it) } ?: ""
        val market = alpha2(deviceRegion).ifEmpty { alpha2(parseRegion(language)) }.ifEmpty { "US" }
        return MarketLanguage(market.uppercase(Locale.ROOT), language)
    }

    /** locale.ts's parseRegion: "zh-Hant-TW" -> "TW", "en-US" -> "US", "ja" -> "". */
    fun parseRegion(tag: String?): String {
        if (tag.isNullOrEmpty()) return ""
        val parts = tag.split('@')[0].replace('_', '-').split('-')
        val core = mutableListOf<String>()
        for ((i, part) in parts.withIndex()) {
            if (i >= 1 && part.length == 1) break
            core += part
        }
        for (i in core.size - 1 downTo 1) {
            val part = core[i]
            if (Regex("^[A-Za-z]{2}$").matches(part) || Regex("^\\d{3}$").matches(part)) {
                return part.uppercase(Locale.ROOT)
            }
        }
        return ""
    }

    private fun amount(value: Any?): Double {
        val n = when (value) {
            is Number -> value.toDouble()
            is String -> value.trim().toDoubleOrNull() ?: Double.NaN
            else -> Double.NaN
        }
        return if (n.isFinite()) n else 0.0
    }

    private fun Any?.asMap(): Map<*, *>? = this as? Map<*, *>
    private fun Any?.asList(): List<*>? = this as? List<*>

    /** The cheapest purchasable offer (extractPrice). */
    fun extractPrice(product: Map<*, *>): PriceInfo? {
        val skus = product["DisplaySkuAvailabilities"].asList() ?: return null
        var best: PriceInfo? = null
        var bestEnd: String? = null
        for (sku in skus) {
            val availabilities = sku.asMap()?.get("Availabilities").asList() ?: continue
            for (availability in availabilities) {
                val a = availability.asMap() ?: continue
                val price = a["OrderManagementData"].asMap()?.get("Price").asMap()
                val actions = a["Actions"].asList()
                if (price == null || actions == null || "Purchase" !in actions) continue
                val listPrice = amount(price["ListPrice"])
                if (listPrice <= 0) continue
                val msrp = amount(price["MSRP"])
                if (best == null || listPrice < best.listPrice) {
                    val code = (price["CurrencyCode"] as? String)?.takeIf { it.isNotEmpty() }
                        ?: (price["WholesaleCurrencyCode"] as? String).orEmpty()
                    best = PriceInfo(listPrice, if (msrp > 0) msrp else listPrice, code, false)
                    bestEnd = a["Conditions"].asMap()?.get("EndDate") as? String
                }
            }
        }
        val found = best ?: return null
        val onSale = found.msrp > found.listPrice
        return found.copy(onSale = onSale, saleEndDate = if (onSale) bestEnd else null)
    }

    /** Store user rating, the AllTime aggregate first (extractRating). */
    fun extractRating(product: Map<*, *>): RatingInfo? {
        val usage = product["MarketProperties"].asList()?.firstOrNull().asMap()?.get("UsageData").asList()
            ?: return null
        var best: RatingInfo? = null
        for (entry in usage) {
            val u = entry.asMap() ?: continue
            val count = amount(u["RatingCount"])
            val average = amount(u["AverageRating"])
            if (count <= 0 || average <= 0) continue
            val info = RatingInfo(average, count.toLong())
            if (u["AggregateTimeSpan"] == "AllTime") return info
            if (best == null || info.count > best.count) best = info
        }
        return best
    }

    /** The store's genre, one English token (extractCategory). */
    fun extractCategory(product: Map<*, *>): String? =
        (product["Properties"].asMap()?.get("Category") as? String)?.trim()?.takeIf { it.isNotEmpty() }

    /** Included with a Game Pass subscription (extractInGamePass). */
    fun extractInGamePass(product: Map<*, *>): Boolean =
        product["DisplaySkuAvailabilities"].asList().orEmpty().any { sku ->
            sku.asMap()?.get("Availabilities").asList().orEmpty().any { availability ->
                availability.asMap()?.get("LicensingData").asMap()?.get("SatisfyingEntitlementKeys").asList()
                    .orEmpty().any { entry ->
                        entry.asMap()?.get("EntitlementKeys").asList().orEmpty().any { key ->
                            (key as? String)?.startsWith("xbx:Subscription:") == true
                        }
                    }
            }
        }

    /**
     * When a Game Pass title's listing ends (epoch ms): the earliest future EndDate among the
     * product's non-purchase availabilities (a purchase availability's window is a sale's, not
     * the catalog's). The far-future 9998 placeholder means "no end" and is ignored; null when
     * nothing ends.
     */
    fun extractLeavingEnd(product: Map<*, *>, nowMs: Long): Long? =
        product["DisplaySkuAvailabilities"].asList().orEmpty().flatMap { sku ->
            sku.asMap()?.get("Availabilities").asList().orEmpty().mapNotNull { availability ->
                val a = availability.asMap() ?: return@mapNotNull null
                if (a["Actions"].asList().orEmpty().contains("Purchase")) return@mapNotNull null
                val end = (a["Conditions"].asMap()?.get("EndDate") as? String) ?: return@mapNotNull null
                val ms = runCatching { java.time.Instant.parse(end).toEpochMilli() }.getOrNull() ?: return@mapNotNull null
                ms.takeIf { it > nowMs && it < NO_END_MS }
            }
        }.minOrNull()

    // The catalog's "no end" is the year 9998; anything past 9000 counts as no end.
    private val NO_END_MS = java.time.Instant.parse("9000-01-01T00:00:00Z").toEpochMilli()

    /** Name and cover for a product outside the account's catalog (extractBasics). */
    fun extractBasics(product: Map<*, *>): ProductBasics? {
        val lp = product["LocalizedProperties"].asList()?.firstOrNull().asMap() ?: return null
        val title = (lp["ProductTitle"] as? String)?.takeIf { it.isNotEmpty() } ?: return null
        val images = lp["Images"].asList().orEmpty().mapNotNull { it.asMap() }
        fun pick(purpose: String): String =
            images.firstOrNull { it["ImagePurpose"] == purpose && (it["Uri"] as? String).orEmpty().isNotEmpty() }
                ?.let { absUri(it["Uri"]) }
                .orEmpty()
        val imageUrl = pick("BoxArt").ifEmpty { pick("Tile") }.ifEmpty { pick("Poster") }.ifEmpty { pick("Logo") }
        return ProductBasics(title, imageUrl.ifEmpty { null })
    }

    /** DisplayCatalog Uris come back protocol-relative. */
    fun absUri(uri: Any?): String {
        val s = uri as? String
        return when {
            s.isNullOrEmpty() -> ""
            s.startsWith("//") -> "https:$s"
            s.startsWith("http") -> s
            else -> "https://" + s.trimStart('/')
        }
    }

    /** A price by Store id, tolerant of id case (getPrice). */
    fun <T> lookup(map: Map<String, T>, storeId: String?): T? =
        if (storeId.isNullOrEmpty()) null else map[storeId] ?: map[storeId.uppercase(Locale.ROOT)]

    /** "¥7,750", "$19.99", or "12.50 XYZ" for an unknown currency (formatPrice). */
    fun formatPrice(amount: Double, currencyCode: String): String {
        if (!amount.isFinite()) return ""
        val decimals = when (currencyCode) {
            in ZERO_DECIMAL_CURRENCIES -> 0
            in THREE_DECIMAL_CURRENCIES -> 3
            else -> 2
        }
        // BigDecimal(Double) is the exact binary value, which is what JS's toFixed rounds.
        val fixed = BigDecimal(amount).setScale(decimals, RoundingMode.HALF_UP).toPlainString()
        val intPart = fixed.substringBefore('.')
        val decPart = fixed.substringAfter('.', "")
        val negative = intPart.startsWith("-")
        val digits = intPart.removePrefix("-")
        val grouped = digits.reversed().chunked(3).joinToString(",").reversed()
        val number = (if (negative) "-" else "") + grouped + (if (decPart.isNotEmpty()) ".$decPart" else "")
        val symbol = CURRENCY_SYMBOLS[currencyCode]
        return when {
            symbol != null -> "$symbol$number"
            currencyCode.isNotEmpty() -> "$number $currencyCode"
            else -> number
        }
    }

    /** Whole-number percent off (discountPercent). */
    fun discountPercent(info: PriceInfo): Int {
        if (!info.onSale || info.msrp <= 0) return 0
        return jsRound((1 - info.listPrice / info.msrp) * 100)
    }

    /** On sale by at least 1% once rounded (isSaleForDisplay). */
    fun isSaleForDisplay(info: PriceInfo?): Boolean = info != null && info.onSale && discountPercent(info) > 0

    /** Math.round: halves round up, unlike Kotlin's roundToInt on negatives. */
    private fun jsRound(value: Double): Int = kotlin.math.floor(value + 0.5).roundToInt()
}

/** What one DisplayCatalog sweep returned, keyed by uppercase Store id. */
data class StoreProducts(
    val prices: Map<String, PriceInfo> = emptyMap(),
    val ratings: Map<String, RatingInfo> = emptyMap(),
    val genres: Map<String, String> = emptyMap(),
    val gamePass: Set<String> = emptySet(),
    val basics: Map<String, ProductBasics> = emptyMap(),
    /** True only when every batch answered. */
    val ok: Boolean = true,
)

/** What one batch of a sweep yielded, already reduced to the fields the app keeps. */
private class StoreBatch {
    val prices = HashMap<String, PriceInfo>()
    val ratings = HashMap<String, RatingInfo>()
    val genres = HashMap<String, String>()
    val gamePass = HashSet<String>()
    val basics = HashMap<String, ProductBasics>()

    /** One product with an unexpected shape is skipped; it must not fail the other 99 of its batch. */
    fun add(product: Map<*, *>) {
        val id = product["ProductId"] as? String ?: return
        val key = id.uppercase(Locale.ROOT)
        try {
            StorePrice.extractPrice(product)?.let { prices[key] = it }
            StorePrice.extractRating(product)?.let { ratings[key] = it }
            StorePrice.extractCategory(product)?.let { genres[key] = it }
            if (StorePrice.extractInGamePass(product)) gamePass += key
            StorePrice.extractBasics(product)?.let { basics[key] = it }
        } catch (e: RuntimeException) {
            // Keep whatever this product already contributed; the rest of the batch goes on.
            runCatching { Diagnostics.logError("store price product", e) }
        }
    }
}

/** fetchPrices / fetchProductBasics / fetchPricesWithRetry, over [DisplayCatalogClient]. */
class StorePriceClient(
    private val fetchProducts: (bigIds: String, market: String, language: String, onProduct: (Map<*, *>) -> Unit) -> Unit =
        DisplayCatalogClient::fetchProducts,
) {
    suspend fun fetch(storeIds: List<String>, market: String, language: String): StoreProducts {
        val ids = storeIds.filter { it.isNotEmpty() }.distinct()
        if (ids.isEmpty()) return StoreProducts()
        val semaphore = Semaphore(CHUNK_CONCURRENCY)
        // Each batch is reduced to the small result maps as it streams in, so the
        // raw product JSON of a batch is garbage by the time the next one starts.
        // Keeping every batch's parsed JSON until the end ran the heap out.
        val batches = coroutineScope {
            ids.chunked(BATCH_SIZE).map { chunk ->
                async(Dispatchers.IO) {
                    semaphore.withPermit {
                        try {
                            val batch = StoreBatch()
                            fetchProducts(chunk.joinToString(","), market, language, batch::add)
                            batch
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Exception) {
                            null
                        } catch (e: OutOfMemoryError) {
                            // The batch is out of scope here, so its heap is free again.
                            // A failed batch is retried by fetchWithRetry.
                            runCatching { Diagnostics.logError("store price batch", e) }
                            null
                        }
                    }
                }
            }.awaitAll()
        }
        val prices = HashMap<String, PriceInfo>()
        val ratings = HashMap<String, RatingInfo>()
        val genres = HashMap<String, String>()
        val gamePass = HashSet<String>()
        val basics = HashMap<String, ProductBasics>()
        for (batch in batches) {
            if (batch == null) continue
            prices += batch.prices
            ratings += batch.ratings
            genres += batch.genres
            gamePass += batch.gamePass
            basics += batch.basics
        }
        return StoreProducts(prices, ratings, genres, gamePass, basics, ok = batches.none { it == null })
    }

    /** [fetch], retried with backoff while a batch fails (fetchPricesWithRetry). */
    suspend fun fetchWithRetry(
        storeIds: List<String>,
        market: String,
        language: String,
        attempts: Int = 3,
        baseDelayMs: Long = 15_000,
    ): StoreProducts {
        var result = fetch(storeIds, market, language)
        var attempt = 1
        while (!result.ok && attempt < attempts) {
            delay(baseDelayMs * (1L shl (attempt - 1)))
            result = fetch(storeIds, market, language)
            attempt++
        }
        return result
    }

    private companion object {
        const val BATCH_SIZE = 100
        const val CHUNK_CONCURRENCY = 3
    }
}

/**
 * The RN app's Store price cache (model/priceCache.ts), shared with the
 * Library: `user.xcloud.prices` =
 * `{priceMap, ratingMap?, genreMap?, gamePassMap?, market, sig?, updatedAt}`.
 * Read and written in exactly that shape.
 */
class StorePriceCache(private val store: KeyValueStore, private val now: () -> Long = System::currentTimeMillis) {
    data class Entry(
        val prices: Map<String, PriceInfo>,
        val ratings: Map<String, RatingInfo>?,
        val genres: Map<String, String>?,
        val gamePass: Set<String>?,
        val market: String,
        val sig: String?,
        val updatedAt: Long,
    ) {
        /** Written before Game Pass ids or genres were stored: refetch once (hasGamePassIds/hasGenres). */
        val complete: Boolean get() = !gamePass.isNullOrEmpty() && !genres.isNullOrEmpty()
    }

    /** The cache when it holds prices for [market] younger than a day (getFreshPriceCache). */
    fun fresh(market: String): Entry? =
        read()?.takeIf { it.market == market && now() - it.updatedAt < TTL_MS }

    fun read(): Entry? {
        val root = try {
            store.getString(KEY)?.let { JsonParser.parseString(it) }?.takeIf { it.isJsonObject }?.asJsonObject
        } catch (e: Exception) {
            null
        } ?: return null
        fun obj(name: String): JsonObject? = root.get(name)?.takeIf { it.isJsonObject }?.asJsonObject
        fun str(o: JsonObject, name: String): String? =
            o.get(name)?.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isString }?.asString
        fun num(o: JsonObject, name: String): Number? =
            o.get(name)?.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isNumber }?.asNumber
        fun bool(o: JsonObject, name: String): Boolean =
            o.get(name)?.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isBoolean }?.asBoolean ?: false
        val prices = obj("priceMap")?.entrySet()?.mapNotNull { (id, value) ->
            val p = value.takeIf { it.isJsonObject }?.asJsonObject ?: return@mapNotNull null
            val list = num(p, "listPrice")?.toDouble() ?: return@mapNotNull null
            id to PriceInfo(
                listPrice = list,
                msrp = num(p, "msrp")?.toDouble() ?: list,
                currencyCode = str(p, "currencyCode").orEmpty(),
                onSale = bool(p, "onSale"),
                saleEndDate = str(p, "saleEndDate"),
            )
        }?.toMap() ?: emptyMap()
        val ratings = obj("ratingMap")?.entrySet()?.mapNotNull { (id, value) ->
            val r = value.takeIf { it.isJsonObject }?.asJsonObject ?: return@mapNotNull null
            val average = num(r, "average")?.toDouble() ?: return@mapNotNull null
            id to RatingInfo(average, num(r, "count")?.toLong() ?: 0L)
        }?.toMap()
        val genres = obj("genreMap")?.entrySet()?.mapNotNull { (id, value) ->
            value.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isString }?.let { id to it.asString }
        }?.toMap()
        val gamePass = obj("gamePassMap")?.entrySet()?.map { it.key }?.toSet()
        return Entry(
            prices = prices,
            ratings = ratings,
            genres = genres,
            gamePass = gamePass,
            market = str(root, "market").orEmpty(),
            sig = str(root, "sig"),
            updatedAt = num(root, "updatedAt")?.toLong() ?: 0L,
        )
    }

    fun save(products: StoreProducts, market: String, sig: String?) {
        val root = JsonObject().apply {
            add(
                "priceMap",
                JsonObject().apply {
                    products.prices.forEach { (id, p) ->
                        add(
                            id,
                            JsonObject().apply {
                                addProperty("listPrice", p.listPrice)
                                addProperty("msrp", p.msrp)
                                addProperty("currencyCode", p.currencyCode)
                                addProperty("onSale", p.onSale)
                                p.saleEndDate?.let { addProperty("saleEndDate", it) }
                            },
                        )
                    }
                },
            )
            add(
                "ratingMap",
                JsonObject().apply {
                    products.ratings.forEach { (id, r) ->
                        add(
                            id,
                            JsonObject().apply {
                                addProperty("average", r.average)
                                addProperty("count", r.count)
                            },
                        )
                    }
                },
            )
            add("genreMap", JsonObject().apply { products.genres.forEach { (id, g) -> addProperty(id, g) } })
            add("gamePassMap", JsonObject().apply { products.gamePass.forEach { addProperty(it, true) } })
            addProperty("market", market)
            sig?.let { addProperty("sig", it) }
            addProperty("updatedAt", now())
        }
        try {
            store.putString(KEY, root.toString())
        } catch (e: Exception) {
            // As in JS: a failed write only means prices refetch next time.
        }
    }

    companion object {
        /** Shared with the RN app; never rename. */
        const val KEY = "user.xcloud.prices"
        const val TTL_MS = 24L * 60 * 60 * 1000
    }
}
