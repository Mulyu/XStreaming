package com.xstreaming.catalog

import com.google.gson.Gson
import com.google.gson.GsonBuilder
import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.google.gson.JsonPrimitive
import com.google.gson.JsonSerializer
import com.xstreaming.core.data.KeyValueStore

/**
 * The catalog caches the RN app keeps in MMKV, read and written with the same
 * keys, JSON shapes and freshness windows so a user switching from the RN
 * build keeps an instant-painting library (and the RN build keeps reading
 * what this one writes while both coexist):
 *
 * - `user.xcloud`: blob shared with other xCloud data (starTitles, newTitles,
 *   ...); this only touches `titles`, `titlesAt` and `cacheTime`
 *   (entities/catalog-title/model/xcloudCache.ts)
 * - `xcloud.catalog.status` (api/loadXcloudCatalog.ts)
 * - `gfn.ownedGames.v3.<slug>`, `gfn.fullCatalog.v3.<slug>`,
 *   `gfn.fullCatalog.status.v3.<slug>` (api/gfnCatalog.ts)
 */
class CatalogStore(
    private val store: KeyValueStore,
    private val now: () -> Long = System::currentTimeMillis,
) {
    // ---- xCloud ----

    /** The stored title list, however old (the Library paints it immediately). */
    fun xcloudTitles(): List<Map<String, Any?>> {
        val blob = readObject(XCLOUD_KEY) ?: return emptyList()
        return mapList(blob["titles"])
    }

    fun isXcloudTitlesFresh(): Boolean {
        val blob = readObject(XCLOUD_KEY) ?: return false
        val titles = blob["titles"] as? List<*>
        val titlesAt = (blob["titlesAt"] as? Number)?.toLong() ?: return false
        return !titles.isNullOrEmpty() && now() - titlesAt < XCLOUD_TITLES_TTL_MS
    }

    fun saveXcloudTitles(titles: List<Map<String, Any?>>) {
        // Keep every other field of the shared blob exactly as stored.
        val blob = readJsonObject(XCLOUD_KEY) ?: JsonObject()
        val ts = now()
        blob.add("titles", gson.toJsonTree(titles))
        blob.addProperty("titlesAt", ts)
        blob.addProperty("cacheTime", ts)
        write(XCLOUD_KEY, blob)
    }

    /**
     * Microsoft display-catalog release dates by product id, kept in the same
     * shared blob as `user.xcloud.releaseDates` (useLibraryScreen.ts).
     */
    fun xcloudReleaseDates(): Map<String, String> {
        val dates = readObject(XCLOUD_KEY)?.get("releaseDates") as? Map<*, *> ?: return emptyMap()
        return dates.entries.mapNotNull { (k, v) -> (k as? String)?.let { key -> (v as? String)?.let { key to it } } }.toMap()
    }

    fun saveXcloudReleaseDates(dates: Map<String, String>) {
        val blob = readJsonObject(XCLOUD_KEY) ?: JsonObject()
        blob.add("releaseDates", JsonObject().apply { dates.forEach { (id, date) -> addProperty(id, date) } })
        write(XCLOUD_KEY, blob)
    }

    fun saveXcloudStatus(status: XcloudCatalogStatus) {
        write(
            XCLOUD_STATUS_KEY,
            JsonObject().apply {
                addProperty("ts", status.ts)
                addProperty("state", status.state.json)
                addProperty("entitledCount", status.entitledCount)
                addProperty("hydratedCount", status.hydratedCount)
            },
        )
    }

    fun xcloudStatus(): XcloudCatalogStatus? {
        val obj = readObject(XCLOUD_STATUS_KEY) ?: return null
        val ts = (obj["ts"] as? Number)?.toLong() ?: return null
        val state = XcloudCatalogStatus.State.values().firstOrNull { it.json == obj["state"] }
            ?: return null
        return XcloudCatalogStatus(
            ts = ts,
            state = state,
            entitledCount = (obj["entitledCount"] as? Number)?.toInt() ?: 0,
            hydratedCount = (obj["hydratedCount"] as? Number)?.toInt() ?: 0,
        )
    }

    // ---- GFN owned library ----

    fun freshOwnedGames(slug: String): List<Map<String, Any?>>? =
        readGames(ownedKey(slug), OWNED_TTL_MS)

    fun saveOwnedGames(slug: String, games: List<Map<String, Any?>>) =
        writeGames(ownedKey(slug), games)

    // ---- GFN full catalog ----

    fun freshFullCatalog(slug: String): List<Map<String, Any?>>? =
        readGames(fullKey(slug), FULL_CATALOG_TTL_MS)

    /** However old; the Library paints it while a refresh runs. */
    fun cachedFullCatalog(slug: String): List<Map<String, Any?>>? =
        readGames(fullKey(slug), ttlMs = null)

    fun saveFullCatalog(slug: String, games: List<Map<String, Any?>>) =
        writeGames(fullKey(slug), games)

    fun saveFullCatalogStatus(slug: String, complete: Boolean, count: Int, totalCount: Int?) {
        write(
            fullStatusKey(slug),
            JsonObject().apply {
                addProperty("ts", now())
                addProperty("complete", complete)
                addProperty("count", count)
                // JSON.stringify drops an undefined totalCount entirely.
                if (totalCount != null) addProperty("totalCount", totalCount)
            },
        )
    }

    // ---- helpers ----

    private fun readGames(key: String, ttlMs: Long?): List<Map<String, Any?>>? {
        val obj = readObject(key) ?: return null
        val games = obj["games"] as? List<*> ?: return null
        if (ttlMs != null) {
            val ts = (obj["ts"] as? Number)?.toLong() ?: return null
            if (now() - ts >= ttlMs) return null
        }
        return mapList(games)
    }

    private fun writeGames(key: String, games: List<Map<String, Any?>>) {
        write(
            key,
            JsonObject().apply {
                addProperty("ts", now())
                add("games", gson.toJsonTree(games))
            },
        )
    }

    private fun readJsonObject(key: String): JsonObject? = try {
        store.getString(key)?.let { JsonParser.parseString(it) }?.takeIf { it.isJsonObject }?.asJsonObject
    } catch (e: Exception) {
        null
    }

    private fun readObject(key: String): Map<*, *>? = try {
        store.getString(key)?.let { gson.fromJson(it, Any::class.java) } as? Map<*, *>
    } catch (e: Exception) {
        null
    }

    private fun write(key: String, value: JsonElement) {
        try {
            store.putString(key, gson.toJson(value))
        } catch (e: Exception) {
            // A failed cache write only costs the next launch a fetch.
        }
    }

    @Suppress("UNCHECKED_CAST")
    private fun mapList(value: Any?): List<Map<String, Any?>> =
        (value as? List<*>).orEmpty().filterIsInstance<Map<*, *>>() as List<Map<String, Any?>>

    companion object {
        const val XCLOUD_KEY = "user.xcloud"
        const val XCLOUD_STATUS_KEY = "xcloud.catalog.status"
        const val XCLOUD_TITLES_TTL_MS = 6L * 60 * 60 * 1000
        const val OWNED_TTL_MS = 6L * 60 * 60 * 1000
        const val FULL_CATALOG_TTL_MS = 24L * 60 * 60 * 1000

        fun ownedKey(slug: String) = "gfn.ownedGames.v3.$slug"
        fun fullKey(slug: String) = "gfn.fullCatalog.v3.$slug"
        fun fullStatusKey(slug: String) = "gfn.fullCatalog.status.v3.$slug"

        /**
         * Gson's untyped parse turns every JSON number into a Double; written
         * back as-is, 1755052925902 would become 1.755052925902E12. Integral
         * values are written as integers, the way JSON.stringify does.
         */
        internal val gson: Gson = GsonBuilder()
            .serializeNulls()
            .registerTypeAdapter(
                java.lang.Double::class.java,
                JsonSerializer<Double> { value, _, _ ->
                    if (value == Math.floor(value) && !value.isInfinite() && Math.abs(value) < 9.007199254740992E15) {
                        JsonPrimitive(value.toLong())
                    } else {
                        JsonPrimitive(value)
                    }
                },
            )
            .create()
    }
}

/** loadXcloudCatalog.ts's XcloudCatalogStatus, for the Settings screen. */
data class XcloudCatalogStatus(
    val ts: Long,
    val state: State,
    val entitledCount: Int,
    val hydratedCount: Int,
) {
    enum class State(val json: String) { FAILED("failed"), EMPTY("empty"), LOADED("loaded") }
}
