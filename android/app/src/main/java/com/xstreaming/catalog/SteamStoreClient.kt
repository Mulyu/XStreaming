package com.xstreaming.catalog

import com.google.gson.JsonArray
import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.xstreaming.chart.SteamChartClient
import com.xstreaming.chart.StoreRating
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Request
import java.io.IOException

/**
 * The Steam Store's public (no key, no login) app details: description, media and
 * feature flags for the title detail screen, and the review verdict (found the way
 * the RN app did, through the store search, which is the one place the localized
 * verdict label comes ready-made). Prices are [SteamPriceClient]'s job.
 *
 * Steam throttles per IP (about 200 requests / 5 minutes), so callers cache.
 */
object SteamStoreClient {
    private const val APPDETAILS_URL = "https://store.steampowered.com/api/appdetails"
    private const val SEARCH_URL = "https://store.steampowered.com/search/results/"

    // Steam "categories" ids, checked against a real response (ja): 2 Single-player, 1 Multi-player,
    // 49 PvP, 36 Online PvP, 47 LAN PvP, 9 Co-op, 38 Online Co-op, 48 LAN Co-op, 27 Cross-Platform
    // Multiplayer, 22 Achievements; 23 is Steam Cloud.
    private val CAPABILITY_BY_CATEGORY = mapOf(
        2 to "single",
        1 to "multi", 36 to "multi", 47 to "multi", 49 to "multi",
        9 to "coop", 38 to "coop", 48 to "coop",
        27 to "crossplat",
        22 to "achievements",
        23 to "cloudsaves",
    )
    private val CAPABILITY_ORDER = listOf("single", "multi", "coop", "crossplat", "achievements", "cloudsaves")
    private const val MAX_SCREENSHOTS = 15

    /**
     * The details of [appId]. Null when Steam has no data for it (unlisted, region-locked);
     * throws [IOException] when the request itself fails, so the caller can tell the two apart.
     */
    suspend fun fetchDetails(appId: String, cc: String, language: String): TitleDetails? = withContext(Dispatchers.IO) {
        val url = APPDETAILS_URL.toHttpUrl().newBuilder()
            .addQueryParameter("appids", appId)
            .addQueryParameter("cc", cc)
            .addQueryParameter("l", language)
            .build()
        val body = get(url.toString()) ?: throw IOException("Steam appdetails failed")
        parseAppDetails(body, appId)
    }

    /** Steam's review verdict for [appId]; null when the search does not list it or it has no verdict yet. */
    suspend fun fetchRating(appId: String, title: String, cc: String, language: String): StoreRating? =
        withContext(Dispatchers.IO) {
            val term = title.trim()
            if (appId.isEmpty() || term.isEmpty()) return@withContext null
            val url = SEARCH_URL.toHttpUrl().newBuilder()
                .addQueryParameter("term", term)
                .addQueryParameter("query", "")
                .addQueryParameter("start", "0")
                .addQueryParameter("count", "25")
                .addQueryParameter("dynamic_data", "")
                .addQueryParameter("infinite", "1")
                .addQueryParameter("cc", cc)
                .addQueryParameter("l", language)
                .addQueryParameter("category1", "998")
                .build()
            val body = get(url.toString()) ?: throw IOException("Steam search failed")
            val html = JsonParser.parseString(body).takeIf { it.isJsonObject }?.asJsonObject
                ?.get("results_html")?.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isString }?.asString
                ?: return@withContext null
            SteamChartClient.parseResultsHtml(html).firstOrNull { it.appId == appId }?.rating
        }

    /** `{ "<id>": { success, data } }` -> the display fields, or null without data. */
    internal fun parseAppDetails(body: String, appId: String): TitleDetails? {
        val root = JsonParser.parseString(body).takeIf { it.isJsonObject }?.asJsonObject ?: return null
        val entry = root.get(appId)?.takeIf { it.isJsonObject }?.asJsonObject ?: return null
        if (!entry.bool("success")) return null
        val data = entry.get("data")?.takeIf { it.isJsonObject }?.asJsonObject ?: return null

        val short = HtmlText.plain(data.str("short_description"))
        val description = HtmlText.plain(data.str("about_the_game")) ?: short
        val screenshots = data.objects("screenshots").mapNotNull { shot ->
            val full = shot.str("path_full")?.takeIf { it.isNotEmpty() } ?: return@mapNotNull null
            MediaImage(url = full, thumbUrl = shot.str("path_thumbnail")?.takeIf { it.isNotEmpty() }, source = MediaSource.STEAM)
        }.take(MAX_SCREENSHOTS)
        // The highlighted trailer first. Steam serves HLS/DASH only (no mp4).
        val trailers = data.objects("movies")
            .sortedByDescending { it.bool("highlight") }
            .mapNotNull { movie ->
                val hls = movie.str("hls_h264")?.takeIf { it.isNotEmpty() }
                val dash = movie.str("dash_h264")?.takeIf { it.isNotEmpty() }
                if (hls == null && dash == null) return@mapNotNull null
                TitleTrailer(
                    hlsUrl = hls,
                    dashUrl = dash,
                    previewUrl = movie.str("thumbnail")?.takeIf { it.isNotEmpty() },
                    name = movie.str("name")?.takeIf { it.isNotEmpty() },
                    source = MediaSource.STEAM,
                )
            }
        val ids = data.objects("categories").mapNotNull { it.int("id") }
        val found = ids.mapNotNull { CAPABILITY_BY_CATEGORY[it] }.toSet()
        return TitleDetails(
            tagline = short,
            description = description,
            developer = data.strings("developers").take(2).joinToString(", ").takeIf { it.isNotEmpty() },
            publisher = data.strings("publishers").take(2).joinToString(", ").takeIf { it.isNotEmpty() },
            // release_date.date is in the page language ("2019年12月3日"), so it is not used.
            capabilities = CAPABILITY_ORDER.filter { it in found },
            screenshots = screenshots,
            trailers = trailers,
        ).takeUnless { it.isEmpty }
    }

    private fun JsonObject.str(name: String): String? =
        get(name)?.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isString }?.asString

    // One malformed value costs that value only, not the whole answer.
    private fun JsonObject.int(name: String): Int? =
        get(name)?.takeIf { it.isJsonPrimitive }?.let { runCatching { it.asInt }.getOrNull() }

    private fun JsonObject.bool(name: String): Boolean =
        get(name)?.takeIf { it.isJsonPrimitive }?.let { runCatching { it.asBoolean }.getOrNull() } == true

    private fun JsonObject.array(name: String): JsonArray? = get(name)?.takeIf { it.isJsonArray }?.asJsonArray

    private fun JsonObject.objects(name: String): List<JsonObject> =
        array(name)?.mapNotNull { e: JsonElement -> e.takeIf { it.isJsonObject }?.asJsonObject }.orEmpty()

    private fun JsonObject.strings(name: String): List<String> =
        array(name)?.mapNotNull { e: JsonElement ->
            e.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isString }?.asString?.trim()?.takeIf { it.isNotEmpty() }
        }.orEmpty()

    private fun get(url: String): String? {
        val request = Request.Builder().url(url).build()
        CatalogHttpClient.instance.newCall(request).execute().use { response ->
            return if (response.isSuccessful) response.body?.string() else null
        }
    }
}
