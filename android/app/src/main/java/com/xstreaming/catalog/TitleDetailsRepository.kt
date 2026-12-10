package com.xstreaming.catalog

import com.google.gson.JsonArray
import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.xstreaming.auth.AuthRepository
import com.xstreaming.auth.GfnAccountState
import com.xstreaming.chart.SteamChartClient
import com.xstreaming.chart.StoreRating
import com.xstreaming.core.data.KeyValueStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.util.Locale

/** The ids a wishlisted title outside every catalog is known by (the catalog entry has none of them). */
data class TitleRefs(val xboxProductId: String? = null, val steamAppId: String? = null)

/** What one source returned. [complete] is false when its request failed, so the result is not cached. */
data class SourceResult(val details: TitleDetails?, val complete: Boolean = true)

/** The three places [TitleDetailsRepository] asks, so tests can replace them. */
interface TitleDetailsSources {
    /** Microsoft Store details of one product. Throws when the request fails. */
    suspend fun microsoft(productId: String, market: String, language: String): TitleDetails?

    /**
     * GeForce NOW's own details of [gfnAppId]. Signed out there is nothing to ask: an empty, complete
     * result (see [gfnSignedIn]). Signed in, a failed token refresh or an answer without the app is incomplete.
     */
    suspend fun gfn(gfnAppId: String, graphqlLocale: String): SourceResult

    /** Whether GFN can be asked at all right now; a result made without it is refetched once it can. */
    val gfnSignedIn: Boolean

    /** Steam's details plus its review verdict. A failed rating makes the result incomplete. */
    suspend fun steam(appId: String, title: String, cc: String, steamLanguage: String): SourceResult
}

class DefaultTitleDetailsSources(private val auth: AuthRepository) : TitleDetailsSources {
    override suspend fun microsoft(productId: String, market: String, language: String): TitleDetails? =
        withContext(Dispatchers.IO) {
            var details: TitleDetails? = null
            // Streamed, one product at a time: the details template is ~100KB per product.
            DisplayCatalogClient.fetchProducts(productId, market, language) { product ->
                if (details == null) details = MsStoreDetails.extract(product, market)
            }
            details
        }

    override val gfnSignedIn: Boolean get() = auth.gfn.value is GfnAccountState.SignedIn

    override suspend fun gfn(gfnAppId: String, graphqlLocale: String): SourceResult {
        val token = try {
            auth.gfnJwt()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            return SourceResult(null, complete = false)
        }
        if (token.isNullOrEmpty()) return SourceResult(null)
        // getAppDetails answers null for a failure and for an app GFN does not know alike. GFN only adds
        // to Microsoft and Steam, so a null counts as "nothing there" (complete); otherwise a delisted
        // title would be refetched from every source on each visit.
        val item = GfnCatalogClient.getAppDetails(token, graphqlLocale, gfnAppId)
            ?: return SourceResult(null)
        val short = HtmlText.plain(item["shortDescription"] as? String)
        @Suppress("UNCHECKED_CAST")
        val screenshots = (item["screenshots"] as? List<String>).orEmpty()
            .map { MediaImage(url = it, source = MediaSource.GFN) }
        val details = TitleDetails(
            tagline = short,
            description = HtmlText.plain(item["longDescription"] as? String) ?: short,
            developer = (item["developerName"] as? String)?.trim()?.takeIf { it.isNotEmpty() },
            publisher = (item["publisherName"] as? String)?.trim()?.takeIf { it.isNotEmpty() },
            screenshots = screenshots,
        ).takeUnless { it.isEmpty }
        return SourceResult(details)
    }

    override suspend fun steam(appId: String, title: String, cc: String, steamLanguage: String): SourceResult =
        coroutineScope {
            val details = async { runCatching { SteamStoreClient.fetchDetails(appId, cc, steamLanguage) } }
            val rating = async { runCatching { SteamStoreClient.fetchRating(appId, title, cc, steamLanguage) } }
            val d = details.await()
            val r = rating.await()
            listOf(d.exceptionOrNull(), r.exceptionOrNull()).filterIsInstance<CancellationException>().firstOrNull()?.let { throw it }
            val merged = (d.getOrNull() ?: TitleDetails()).copy(steamRating = r.getOrNull()).takeUnless { it.isEmpty }
            // The rating is a scraped extra: only a failed details request makes the result incomplete.
            SourceResult(merged, complete = d.isSuccess)
        }
}

/**
 * Everything the title detail screen shows beyond the catalog entry, merged from
 * Microsoft Store, GeForce NOW and Steam ([TitleDetailsMerge]).
 *
 * - One fetch per title at a time: concurrent callers wait for the same result, and a caller
 *   leaving does not cancel it for the others.
 * - The sources run in parallel and fail independently; a failed one only leaves its part out.
 * - Only complete results are cached (24 hours, the 40 most recently used titles, key
 *   `title.details.v1`); after a failure the same title is not fetched again for
 *   [failureCooldownMs] and the partial result is handed back instead.
 */
class TitleDetailsRepository(
    private val kv: KeyValueStore,
    private val sources: TitleDetailsSources,
    /** Owns running fetches (and the cache writes); should run on an IO dispatcher. */
    private val scope: CoroutineScope,
    private val appLocale: () -> String,
    private val now: () -> Long = System::currentTimeMillis,
    private val failureCooldownMs: Long = 2 * 60_000L,
) {
    private class Entry(
        val details: TitleDetails,
        val savedAt: Long,
        var usedAt: Long,
        val market: String,
        val language: String,
        /** Whether GFN could be asked when this was fetched. */
        val gfnIncluded: Boolean,
    )

    private val lock = Mutex()
    private val inFlight = HashMap<String, Deferred<TitleDetails>>()
    private val failedAt = HashMap<String, Long>()
    private val lastFailed = HashMap<String, TitleDetails>()

    private val cacheLock = Any()
    private var cache: LinkedHashMap<String, Entry>? = null

    /**
     * The saved details of [titleKey], whatever region they were fetched for, for showing
     * something at once. Null when there are none or they are older than a day. Reads the
     * store the first time, so prefer calling it off the main thread.
     */
    fun cached(titleKey: String): TitleDetails? = synchronized(cacheLock) {
        val entry = entries()[titleKey]?.takeIf { now() - it.savedAt < TTL_MS } ?: return null
        entry.usedAt = now()
        entry.details
    }

    suspend fun load(title: CatalogTitle, market: String, language: String, refs: TitleRefs = TitleRefs()): TitleDetails {
        // Details saved while signed out of GFN lack its part: fetch again once it can be asked.
        val wantsGfn = gfnAppIdOf(title) != null && sources.gfnSignedIn
        synchronized(cacheLock) {
            entries()[title.key]
                ?.takeIf { now() - it.savedAt < TTL_MS && it.market == market && it.language == language }
                ?.takeIf { !wantsGfn || it.gfnIncluded }
                ?.let { it.usedAt = now(); return it.details }
        }
        val flightKey = "${title.key}|$market|$language"
        val flight = lock.withLock {
            val stale = failedAt.filterValues { now() - it >= failureCooldownMs }.keys
            stale.forEach { failedAt.remove(it); lastFailed.remove(it) }
            inFlight[flightKey] ?: run {
                val failed = failedAt[flightKey]
                val last = lastFailed[flightKey]
                if (failed != null && last != null && now() - failed < failureCooldownMs) return last
                scope.async { fetch(title, market, language, refs, flightKey) }.also { inFlight[flightKey] = it }
            }
        }
        return flight.await()
    }

    private suspend fun fetch(
        title: CatalogTitle,
        market: String,
        language: String,
        refs: TitleRefs,
        flightKey: String,
    ): TitleDetails {
        var complete = false
        var merged = TitleDetails()
        try {
            val productId = (title.xcloud?.productId?.takeIf { it.isNotEmpty() } ?: refs.xboxProductId?.takeIf { it.isNotEmpty() })
            val gfnAppId = gfnAppIdOf(title)
            val gfnIncluded = gfnAppId != null && sources.gfnSignedIn
            val steamAppId = title.gfn?.variants?.firstNotNullOfOrNull { it.steamAppId?.takeIf(String::isNotEmpty) }
                ?: refs.steamAppId?.takeIf { it.isNotEmpty() }
            val locale = appLocale()
            val cc = market.uppercase(Locale.ROOT)
            val results = coroutineScope {
                val ms = productId?.let { id -> async { guarded { SourceResult(sources.microsoft(id, market, language)) } } }
                val gfn = gfnAppId?.let { id ->
                    async { guarded { sources.gfn(id, CatalogLocale.gfnGraphqlLocale(locale)) } }
                }
                val steam = steamAppId?.let { id ->
                    async { guarded { sources.steam(id, title.title, cc, SteamChartClient.steamLanguageFor(locale)) } }
                }
                Triple(ms?.await(), gfn?.await(), steam?.await())
            }
            complete = listOfNotNull(results.first, results.second, results.third).all { it.complete }
            merged = TitleDetailsMerge.merge(results.first?.details, results.second?.details, results.third?.details)
            if (complete) {
                // Written inside the fetch, off the caller's thread; a write failure only costs the cache.
                // An empty result is kept too, so a title nothing knows is not asked about on every visit.
                runCatching { store(title.key, merged, market, language, gfnIncluded) }
            }
        } finally {
            // Always leave the maps clean, or this title could never be fetched again.
            withContext(NonCancellable) {
                lock.withLock {
                    inFlight.remove(flightKey)
                    if (complete) {
                        failedAt.remove(flightKey)
                        lastFailed.remove(flightKey)
                    } else {
                        failedAt[flightKey] = now()
                        lastFailed[flightKey] = merged
                    }
                }
            }
        }
        return merged
    }

    private fun gfnAppIdOf(title: CatalogTitle): String? =
        title.gfn?.variants?.firstNotNullOfOrNull { it.gfnAppId?.takeIf(String::isNotEmpty) }

    private suspend fun guarded(block: suspend () -> SourceResult): SourceResult =
        try {
            block()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            SourceResult(null, complete = false)
        }

    // --- disk cache -----------------------------------------------------------

    private fun entries(): LinkedHashMap<String, Entry> {
        cache?.let { return it }
        val loaded = LinkedHashMap<String, Entry>()
        try {
            val root = kv.getString(KEY)?.let { JsonParser.parseString(it) }?.takeIf { it.isJsonObject }?.asJsonObject
            root?.entrySet()?.forEach { (key, value) ->
                // One bad entry is skipped on its own; the others stay.
                try {
                    val obj = value.takeIf { it.isJsonObject }?.asJsonObject ?: return@forEach
                    val details = obj.get("d")?.takeIf { it.isJsonObject }?.asJsonObject?.let(TitleDetailsJson::fromJson) ?: return@forEach
                    val saved = obj.get("ts")?.takeIf { it.isJsonPrimitive }?.asLong ?: return@forEach
                    loaded[key] = Entry(
                        details = details,
                        savedAt = saved,
                        usedAt = obj.get("used")?.takeIf { it.isJsonPrimitive }?.asLong ?: saved,
                        market = obj.get("market")?.takeIf { it.isJsonPrimitive }?.asString.orEmpty(),
                        language = obj.get("lang")?.takeIf { it.isJsonPrimitive }?.asString.orEmpty(),
                        gfnIncluded = obj.get("gfn")?.takeIf { it.isJsonPrimitive }?.asBoolean ?: false,
                    )
                } catch (e: Exception) {
                    // skip
                }
            }
        } catch (e: Exception) {
            // A damaged cache is an empty one.
        }
        cache = loaded
        return loaded
    }

    private fun store(titleKey: String, details: TitleDetails, market: String, language: String, gfnIncluded: Boolean) {
        // The write stays inside the lock: two titles finishing together must not leave the older snapshot on disk.
        synchronized(cacheLock) {
            val map = entries()
            map[titleKey] = Entry(details, now(), now(), market, language, gfnIncluded)
            while (map.size > MAX_ENTRIES) {
                val oldest = map.entries.minByOrNull { it.value.usedAt }?.key ?: break
                map.remove(oldest)
            }
            val json = JsonObject().apply {
                map.forEach { (key, entry) ->
                    add(key, JsonObject().apply {
                        addProperty("ts", entry.savedAt)
                        addProperty("used", entry.usedAt)
                        addProperty("market", entry.market)
                        addProperty("lang", entry.language)
                        addProperty("gfn", entry.gfnIncluded)
                        add("d", TitleDetailsJson.toJson(entry.details))
                    })
                }
            }.toString()
            kv.putString(KEY, json)
        }
    }

    companion object {
        // v2: details saved before Microsoft Store trailers were read (CMSVideos) have none; they are refetched.
        const val KEY = "title.details.v2"
        const val MAX_ENTRIES = 40
        const val TTL_MS = 24L * 60 * 60 * 1000
    }
}

/** The JSON the cache keeps. Compact: absent fields are left out. */
internal object TitleDetailsJson {
    fun toJson(d: TitleDetails): JsonObject = JsonObject().apply {
        d.tagline?.let { addProperty("tagline", it) }
        d.description?.let { addProperty("description", TitleDetailsMerge.truncate(it, TitleDetailsMerge.MAX_DESCRIPTION_CHARS)) }
        d.developer?.let { addProperty("developer", it) }
        d.publisher?.let { addProperty("publisher", it) }
        d.releaseDate?.let { addProperty("releaseDate", it) }
        d.ageRating?.let { add("age", JsonObject().apply { addProperty("system", it.system); addProperty("level", it.level) }) }
        if (d.capabilities.isNotEmpty()) add("caps", JsonArray().apply { d.capabilities.forEach { add(it) } })
        if (d.screenshots.isNotEmpty()) {
            add("shots", JsonArray().apply {
                d.screenshots.forEach { s ->
                    add(JsonObject().apply {
                        addProperty("u", s.url)
                        s.thumbUrl?.let { addProperty("t", it) }
                        addProperty("s", s.source.name)
                    })
                }
            })
        }
        if (d.trailers.isNotEmpty()) {
            add("trailers", JsonArray().apply {
                d.trailers.forEach { t ->
                    add(JsonObject().apply {
                        t.hlsUrl?.let { addProperty("hls", it) }
                        t.dashUrl?.let { addProperty("dash", it) }
                        t.mp4Url?.let { addProperty("mp4", it) }
                        t.previewUrl?.let { addProperty("p", it) }
                        t.name?.let { addProperty("n", it) }
                        addProperty("s", t.source.name)
                    })
                }
            })
        }
        d.steamRating?.let { add("steamRating", it.toJson()) }
    }

    fun fromJson(o: JsonObject): TitleDetails {
        fun str(obj: JsonObject, name: String): String? =
            obj.get(name)?.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isString }?.asString
        fun objects(name: String): List<JsonObject> =
            o.get(name)?.takeIf { it.isJsonArray }?.asJsonArray
                ?.mapNotNull { e: JsonElement -> e.takeIf { it.isJsonObject }?.asJsonObject }.orEmpty()
        fun source(value: String?): MediaSource? = MediaSource.values().firstOrNull { it.name == value }
        return TitleDetails(
            tagline = str(o, "tagline"),
            description = str(o, "description"),
            developer = str(o, "developer"),
            publisher = str(o, "publisher"),
            releaseDate = str(o, "releaseDate"),
            ageRating = o.get("age")?.takeIf { it.isJsonObject }?.asJsonObject?.let { age ->
                val system = str(age, "system") ?: return@let null
                AgeRating(system, str(age, "level").orEmpty())
            },
            capabilities = o.get("caps")?.takeIf { it.isJsonArray }?.asJsonArray
                ?.mapNotNull { it.takeIf { e -> e.isJsonPrimitive }?.asString }.orEmpty(),
            screenshots = objects("shots").mapNotNull { s ->
                MediaImage(str(s, "u") ?: return@mapNotNull null, str(s, "t"), source(str(s, "s")) ?: return@mapNotNull null)
            },
            trailers = objects("trailers").mapNotNull { t ->
                TitleTrailer(
                    hlsUrl = str(t, "hls"),
                    dashUrl = str(t, "dash"),
                    mp4Url = str(t, "mp4"),
                    previewUrl = str(t, "p"),
                    name = str(t, "n"),
                    source = source(str(t, "s")) ?: return@mapNotNull null,
                )
            },
            steamRating = o.get("steamRating")?.takeIf { it.isJsonObject }?.asJsonObject?.let(StoreRating::fromJson),
        )
    }
}
