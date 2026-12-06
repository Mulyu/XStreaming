package com.xstreaming.library

import com.google.gson.JsonArray
import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.xstreaming.core.data.KeyValueStore

/**
 * The per-title data the Library keeps in MMKV, read and written with the
 * RN app's keys and JSON shapes (src/entities/catalog-title/model/*.ts) so
 * both apps see the same favorites, wishlist, play history and remembered
 * provider while they coexist, and nothing is lost at cutover:
 *
 * - `user.catalogFavorites`: `["<key>", ...]` (favorites.ts)
 * - `user.catalogWishlist`: `[WishlistEntry, ...]` (wishlist.ts)
 * - `user.catalogWishlist.migratedFavorites`: `["<key>", ...]`
 * - `user.catalogPlayHistory`: `{"<key>": epochMs}` (playHistory.ts)
 * - `catalogPref.<key>`: `{"provider":"xcloud"}` or
 *   `{"provider":"gfn","store":"STEAM","gfnId":"..."}` (preferences.ts)
 *
 * Keys are [com.xstreaming.catalog.CatalogTitle.key]. Every read is lenient
 * the way the JS side is: anything malformed reads as empty.
 */
class LibraryStore(private val store: KeyValueStore) {

    // ---- favorites (owned titles only) ----

    fun favoriteKeys(): List<String> = readStringArray(FAVORITES_KEY)

    fun isFavorite(key: String): Boolean = key in favoriteKeys()

    /** Adds or removes [key]; returns the new list, like setCatalogTitleFavorite. */
    fun setFavorite(key: String, favorite: Boolean): List<String> {
        val current = favoriteKeys()
        val next = when {
            favorite && key in current -> current
            favorite -> current + key
            else -> current.filter { it != key }
        }
        writeStringArray(FAVORITES_KEY, next)
        return next
    }

    // ---- wishlist (titles not owned) ----

    fun wishlist(): List<WishlistEntry> = readArray(WISHLIST_KEY).mapNotNull { element ->
        if (element.isJsonObject) WishlistEntry.fromJson(element.asJsonObject) else null
    }

    fun saveWishlist(list: List<WishlistEntry>): List<WishlistEntry> {
        val array = JsonArray().apply { list.forEach { add(it.toJson()) } }
        write(WISHLIST_KEY, array)
        return list
    }

    fun isWishlisted(key: String): Boolean = wishlist().any { it.key == key }

    fun addToWishlist(entry: WishlistEntry): List<WishlistEntry> =
        saveWishlist(WishlistLogic.upsert(wishlist(), entry))

    fun removeFromWishlist(key: String): List<WishlistEntry> =
        saveWishlist(WishlistLogic.remove(wishlist(), key))

    fun migratedFavoriteKeys(): List<String> = readStringArray(MIGRATED_FAVORITES_KEY)

    fun markFavoritesMigrated(keys: Collection<String>) {
        writeStringArray(MIGRATED_FAVORITES_KEY, (migratedFavoriteKeys() + keys).distinct())
    }

    // ---- play history ("Recently played") ----

    fun playHistory(): Map<String, Long> {
        val obj = readObject(PLAY_HISTORY_KEY) ?: return emptyMap()
        val result = HashMap<String, Long>(obj.size())
        for ((key, value) in obj.entrySet()) {
            val ms = runCatching { value.asJsonPrimitive.asNumber.toLong() }.getOrNull() ?: continue
            result[key] = ms
        }
        return result
    }

    fun recordPlayed(key: String, now: Long = System.currentTimeMillis()) {
        // Rewrites the stored object with one key replaced, keeping the rest as stored.
        val obj = readObject(PLAY_HISTORY_KEY) ?: JsonObject()
        obj.addProperty(key, now)
        write(PLAY_HISTORY_KEY, obj)
    }

    // ---- remembered provider per title ----

    fun preference(key: String): CatalogPreference? =
        readObject(PREFERENCE_PREFIX + key)?.let(CatalogPreference::fromJson)

    fun setPreference(key: String, preference: CatalogPreference) {
        write(PREFERENCE_PREFIX + key, preference.toJson())
    }

    // ---- helpers ----

    private fun parse(key: String): JsonElement? = try {
        store.getString(key)?.takeIf { it.isNotEmpty() }?.let { JsonParser.parseString(it) }
    } catch (e: Exception) {
        null
    }

    private fun readArray(key: String): JsonArray =
        parse(key)?.takeIf { it.isJsonArray }?.asJsonArray ?: JsonArray()

    private fun readObject(key: String): JsonObject? =
        parse(key)?.takeIf { it.isJsonObject }?.asJsonObject

    private fun readStringArray(key: String): List<String> = readArray(key).mapNotNull { element ->
        element.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isString }?.asString
    }

    private fun writeStringArray(key: String, values: List<String>) {
        write(key, JsonArray().apply { values.forEach { add(it) } })
    }

    private fun write(key: String, value: JsonElement) {
        try {
            store.putString(key, value.toString())
        } catch (e: Exception) {
            // Same as the JS side's try/catch: a failed write only loses this change.
        }
    }

    companion object {
        /** Shared with the RN app; never rename. */
        const val FAVORITES_KEY = "user.catalogFavorites"
        const val WISHLIST_KEY = "user.catalogWishlist"
        const val MIGRATED_FAVORITES_KEY = "user.catalogWishlist.migratedFavorites"
        const val PLAY_HISTORY_KEY = "user.catalogPlayHistory"
        const val PREFERENCE_PREFIX = "catalogPref."
    }
}

/**
 * Which provider (and for GeForce NOW, which linked store copy) a title
 * launches on from a Library tap. Port of preferences.ts's CatalogPreference.
 */
sealed class CatalogPreference {
    object Xcloud : CatalogPreference()

    /** [gfnId] is [com.xstreaming.catalog.GfnVariant.appId]. */
    data class Gfn(val store: String, val gfnId: String) : CatalogPreference()

    fun toJson(): JsonObject = JsonObject().apply {
        when (this@CatalogPreference) {
            Xcloud -> addProperty("provider", PROVIDER_XCLOUD)
            is Gfn -> {
                addProperty("provider", PROVIDER_GFN)
                addProperty("store", store)
                addProperty("gfnId", gfnId)
            }
        }
    }

    companion object {
        const val PROVIDER_XCLOUD = "xcloud"
        const val PROVIDER_GFN = "gfn"

        fun fromJson(obj: JsonObject): CatalogPreference? {
            fun str(name: String): String? =
                obj.get(name)?.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isString }?.asString
            return when (str("provider")) {
                PROVIDER_XCLOUD -> Xcloud
                // The JS side treats any non-xcloud provider as GFN.
                null -> null
                else -> Gfn(store = str("store").orEmpty(), gfnId = str("gfnId").orEmpty())
            }
        }
    }
}
