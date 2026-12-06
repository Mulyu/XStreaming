package com.xstreaming.chart

import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.xstreaming.catalog.CatalogHttpClient
import com.xstreaming.core.data.KeyValueStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Request

enum class SteamChartKind(val value: String) {
    TOP_SELLERS("topsellers"),
    NEW("new"),
}

data class SteamChartEntry(
    val appId: String,
    val title: String,
    val imageUrl: String? = null,
    val price: String? = null,
    val originalPrice: String? = null,
    val discountPercent: Int? = null,
    /** The verdict of Steam's review summary, when it has enough reviews for one. */
    val rating: StoreRating? = null,
) {
    fun toJson(): JsonObject = JsonObject().apply {
        addProperty("appId", appId)
        addProperty("title", title)
        imageUrl?.let { addProperty("imageUrl", it) }
        price?.let { addProperty("price", it) }
        originalPrice?.let { addProperty("originalPrice", it) }
        discountPercent?.let { addProperty("discountPercent", it) }
        rating?.let { add("rating", it.toJson()) }
    }

    companion object {
        fun fromJson(obj: JsonObject): SteamChartEntry? {
            fun str(name: String): String? =
                obj.get(name)?.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isString }?.asString
            val appId = str("appId")?.takeIf { it.isNotEmpty() } ?: return null
            return SteamChartEntry(
                appId = appId,
                title = str("title").orEmpty(),
                imageUrl = str("imageUrl"),
                price = str("price"),
                originalPrice = str("originalPrice"),
                discountPercent = obj.get("discountPercent")
                    ?.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isNumber }?.asInt,
                rating = obj.get("rating")?.takeIf { it.isJsonObject }?.asJsonObject?.let(StoreRating::fromJson),
            )
        }
    }
}

data class SteamChartPage(val entries: List<SteamChartEntry>, val totalCount: Int? = null)

/**
 * Port of features/store-charts/api/steamCharts.ts: the Steam Store's own
 * search results (the HTML fragment its search page loads), games only,
 * Windows only, ranked by top sellers or release date for the store region
 * [cc]. Only the first page is cached (12h), under the RN app's key
 * `store.steamChart.v3.<kind>.<cc>` = `{ts, entries}`.
 */
class SteamChartClient(
    private val store: KeyValueStore,
    private val get: (url: String) -> String? = ::httpGet,
    private val now: () -> Long = System::currentTimeMillis,
) {
    fun cachedFirstPage(kind: SteamChartKind, cc: String): List<SteamChartEntry>? {
        val root = try {
            store.getString(cacheKey(kind, cc))?.let { JsonParser.parseString(it) }
                ?.takeIf { it.isJsonObject }?.asJsonObject
        } catch (e: Exception) {
            null
        } ?: return null
        val ts = root.get("ts")?.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isNumber }?.asLong ?: return null
        if (now() - ts >= CACHE_TTL_MS) return null
        val entries = root.get("entries")?.takeIf { it.isJsonArray }?.asJsonArray ?: return null
        return entries.mapNotNull { e -> e.takeIf { it.isJsonObject }?.asJsonObject?.let(SteamChartEntry::fromJson) }
    }

    /** One page from [start]. Empty on any failure. */
    suspend fun fetchPage(
        kind: SteamChartKind,
        cc: String,
        language: String,
        start: Int = 0,
        count: Int = PAGE_SIZE,
    ): SteamChartPage = withContext(Dispatchers.IO) {
        val url = SEARCH_URL.toHttpUrl().newBuilder().apply {
            addQueryParameter("query", "")
            addQueryParameter("start", start.toString())
            addQueryParameter("count", count.toString())
            addQueryParameter("dynamic_data", "")
            addQueryParameter("infinite", "1")
            addQueryParameter("cc", cc)
            addQueryParameter("l", language)
            addQueryParameter("category1", "998")
            addQueryParameter("os", "win")
            if (kind == SteamChartKind.TOP_SELLERS) {
                addQueryParameter("filter", "topsellers")
            } else {
                addQueryParameter("sort_by", "Released_DESC")
            }
        }.build().toString()
        val root = try {
            get(url)?.let { JsonParser.parseString(it) }?.takeIf { it.isJsonObject }?.asJsonObject
        } catch (e: Exception) {
            com.xstreaming.core.diag.Diagnostics.logError("chart steam page", e)
            null
        } ?: return@withContext SteamChartPage(emptyList())
        val html = root.get("results_html")?.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isString }?.asString
            ?: return@withContext SteamChartPage(emptyList())
        val total = root.get("total_count")?.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isNumber }?.asInt
        val entries = parseResultsHtml(html)
        if (start == 0 && entries.isNotEmpty()) save(kind, cc, entries)
        SteamChartPage(entries, total)
    }

    private fun save(kind: SteamChartKind, cc: String, entries: List<SteamChartEntry>) {
        val json = JsonObject().apply {
            addProperty("ts", now())
            add("entries", JsonArray().apply { entries.forEach { add(it.toJson()) } })
        }
        try {
            store.putString(cacheKey(kind, cc), json.toString())
        } catch (e: Exception) {
            // Cache only.
        }
    }

    companion object {
        private const val SEARCH_URL = "https://store.steampowered.com/search/results/"
        private const val CACHE_TTL_MS = 12L * 60 * 60 * 1000
        private const val ROW_SPLIT = "<a href=\"https://store.steampowered.com/app/"

        const val PAGE_SIZE = 100

        fun cacheKey(kind: SteamChartKind, cc: String) = "store.steamChart.v3.${kind.value}.$cc"

        /** Steam's `l` for each app language. */
        private val STEAM_LANGUAGE = mapOf(
            "en" to "english",
            "zh" to "schinese",
            "zht" to "tchinese",
            "de" to "german",
            "es" to "spanish",
            "pt" to "brazilian",
            "ko" to "koreana",
            "ja" to "japanese",
            "hi" to "english",
        )

        fun steamLanguageFor(locale: String): String = STEAM_LANGUAGE[locale] ?: "english"

        private val ID = Regex("^(\\d+)")
        private val TITLE = Regex("<span class=\"title\">([^<]+)</span>")
        private val IMAGE = Regex("<img src=\"([^\"]+)\"")
        private val FINAL_PRICE = Regex("discount_final_price[^\"]*\">([^<]+)</div>")
        private val ORIGINAL_PRICE = Regex("discount_original_price\">([^<]+)</div>")
        private val PCT = Regex("discount_pct\"[^>]*>\\s*-?(\\d+)%")
        private val DATA_DISCOUNT = Regex("data-discount=\"(\\d+)\"")
        private val REVIEW =
            Regex("search_review_summary\\s+(positive|mixed|negative)[^\"]*\"\\s+data-tooltip-html=\"([^\"]*)\"")
        private val BR = Regex("<br\\s*/?>", RegexOption.IGNORE_CASE)
        private val NUMBER = Regex("(\\d[\\d,.]*)(%?)")

        private fun decodeEntities(text: String): String = text
            .replace("&lt;", "<")
            .replace("&gt;", ">")
            .replace("&quot;", "\"")
            .replace("&#39;", "'")
            .replace("&amp;", "&")

        /** A row's review summary: verdict from the class, label and numbers from the tooltip. */
        fun parseReviewSummary(row: String): StoreRating? {
            val match = REVIEW.find(row) ?: return null
            val sentiment = StoreRating.Sentiment.of(match.groupValues[1]) ?: return null
            val tooltip = decodeEntities(match.groupValues[2])
            val label = tooltip.split(BR)[0].trim()
            if (label.isEmpty()) return null
            var percent: Int? = null
            var count: Long? = null
            for (m in NUMBER.findAll(tooltip)) {
                val raw = m.groupValues[1]
                val value = raw.replace(",", "").replace(".", "").toLongOrNull() ?: continue
                if (m.groupValues[2] == "%") {
                    if (percent == null) percent = raw.toDoubleOrNull()?.toInt()
                } else if (count == null) {
                    count = value
                }
            }
            return StoreRating.Review(label, sentiment, percent, count)
        }

        fun parseResultsHtml(html: String): List<SteamChartEntry> =
            html.split(ROW_SPLIT).drop(1).mapNotNull { row ->
                val id = ID.find(row)?.groupValues?.get(1) ?: return@mapNotNull null
                val title = TITLE.find(row)?.groupValues?.get(1) ?: return@mapNotNull null
                val pct = (PCT.find(row) ?: DATA_DISCOUNT.find(row))?.groupValues?.get(1)?.toIntOrNull()
                SteamChartEntry(
                    appId = id,
                    title = title,
                    imageUrl = IMAGE.find(row)?.groupValues?.get(1),
                    price = FINAL_PRICE.find(row)?.groupValues?.get(1),
                    originalPrice = ORIGINAL_PRICE.find(row)?.groupValues?.get(1),
                    discountPercent = pct?.takeIf { it > 0 },
                    rating = parseReviewSummary(row),
                )
            }

        private fun httpGet(url: String): String? {
            val request = Request.Builder().url(url).build()
            CatalogHttpClient.instance.newCall(request).execute().use { response ->
                return if (response.isSuccessful) response.body?.string() else null
            }
        }
    }
}
