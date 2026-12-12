package com.xstreaming.catalog

import com.google.gson.JsonParser
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Request
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

/** Steam's own positive / negative review totals for one app, as its review summary gives them. */
data class SteamReviewSummary(val positive: Long, val negative: Long)

/**
 * What a sweep of review summaries got: the [summaries] answered (an app with no reviews is
 * answered with 0 / 0), and whether the sweep [gaveUp] early because Steam throttled it or kept
 * failing. Ids that failed are simply missing.
 */
data class SteamReviewFetch(val summaries: Map<String, SteamReviewSummary>, val gaveUp: Boolean)

/**
 * Steam's public review summary (`/appreviews/<appid>?json=1&num_per_page=0`): no key, no auth,
 * one app per request. A sweep is small by design (the caller only asks for the titles the
 * Store's rating filter is looking at), runs a few requests at a time, and stops at the first
 * sign of throttling.
 */
object SteamReviewClient {
    private const val REVIEWS_URL = "https://store.steampowered.com/appreviews/"
    private const val CONCURRENCY = 4

    /** Consecutive failures after which the sweep stops asking (Steam is throttling or unreachable). */
    private const val GIVE_UP_AFTER = 6

    /**
     * Fetches [appIds] (already deduplicated). [onProgress] is called with each answered
     * summary, from IO threads; it must be quick and thread-safe.
     */
    suspend fun fetch(
        appIds: List<String>,
        onProgress: (id: String, summary: SteamReviewSummary) -> Unit = { _, _ -> },
    ): SteamReviewFetch = withContext(Dispatchers.IO) {
        val ids = appIds.filter { it.isNotEmpty() }.distinct()
        val summaries = ConcurrentHashMap<String, SteamReviewSummary>()
        val streak = AtomicInteger(0)
        val semaphore = Semaphore(CONCURRENCY)
        coroutineScope {
            ids.forEach { id ->
                launch {
                    semaphore.acquire()
                    try {
                        if (streak.get() >= GIVE_UP_AFTER) return@launch
                        val summary = fetchOne(id)
                        if (summary == null) {
                            streak.incrementAndGet()
                        } else {
                            streak.set(0)
                            summaries[id] = summary
                            onProgress(id, summary)
                        }
                    } finally {
                        semaphore.release()
                    }
                }
            }
        }
        SteamReviewFetch(summaries, gaveUp = streak.get() >= GIVE_UP_AFTER)
    }

    /** The summary of one app, or null when Steam did not answer with one (throttle, redirect, transport error). */
    private fun fetchOne(appId: String): SteamReviewSummary? = try {
        val url = (REVIEWS_URL + appId).toHttpUrl().newBuilder()
            .addQueryParameter("json", "1")
            .addQueryParameter("language", "all")
            .addQueryParameter("purchase_type", "all")
            .addQueryParameter("num_per_page", "0")
            .build()
        CatalogHttpClient.instance.newCall(Request.Builder().url(url).build()).execute().use { response ->
            if (!response.isSuccessful) return@use null
            parse(response.body?.string().orEmpty())
        }
    } catch (e: IOException) {
        null
    } catch (e: RuntimeException) {
        null
    }

    /** `{success: 1, query_summary: {total_positive, total_negative, ...}}`; null for anything else. */
    fun parse(body: String): SteamReviewSummary? = try {
        val root = JsonParser.parseString(body).asJsonObject
        if (root.get("success")?.asInt != 1) {
            null
        } else {
            val summary = root.getAsJsonObject("query_summary")
            SteamReviewSummary(
                positive = summary.get("total_positive")?.asLong ?: 0L,
                negative = summary.get("total_negative")?.asLong ?: 0L,
            )
        }
    } catch (e: RuntimeException) {
        // Not JSON (Steam redirected to its home page) or an unexpected shape.
        null
    }
}
