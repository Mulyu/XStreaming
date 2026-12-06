package com.xstreaming.library

import com.google.gson.JsonObject
import com.xstreaming.catalog.CatalogTitle
import com.xstreaming.catalog.isOwned

/** Store ids a wishlisted title is known by on each service (wishlistLogic.ts's WishlistRefs). */
data class WishlistRefs(
    val xbox: String? = null,
    val steam: String? = null,
) {
    val isEmpty: Boolean get() = xbox.isNullOrEmpty() && steam.isNullOrEmpty()

    /** `{...prev, ...next}` with JS's undefined-means-absent semantics. */
    fun mergedWith(next: WishlistRefs?): WishlistRefs =
        if (next == null) this else WishlistRefs(xbox = next.xbox ?: xbox, steam = next.steam ?: steam)
}

/** Display price last seen for the title (wishlistLogic.ts's WishlistSnapshot). */
data class WishlistSnapshot(
    val price: String? = null,
    val originalPrice: String? = null,
    /** Whole-number percent off; 0 or null when not on sale. */
    val discountPercent: Int? = null,
)

/**
 * One wishlisted title, in the JSON shape the RN app stores under
 * `user.catalogWishlist`. Optional fields are left out of the JSON when null,
 * as JSON.stringify leaves out undefined.
 */
data class WishlistEntry(
    val key: String,
    val title: String,
    val imageUrl: String? = null,
    val addedAt: Long,
    val refs: WishlistRefs? = null,
    val snapshot: WishlistSnapshot? = null,
) {
    fun toJson(): JsonObject = JsonObject().apply {
        addProperty("key", key)
        addProperty("title", title)
        imageUrl?.let { addProperty("imageUrl", it) }
        addProperty("addedAt", addedAt)
        refs?.let { r ->
            add(
                "refs",
                JsonObject().apply {
                    r.xbox?.let { addProperty("xbox", it) }
                    r.steam?.let { addProperty("steam", it) }
                },
            )
        }
        snapshot?.let { s ->
            add(
                "snapshot",
                JsonObject().apply {
                    s.price?.let { addProperty("price", it) }
                    s.originalPrice?.let { addProperty("originalPrice", it) }
                    s.discountPercent?.let { addProperty("discountPercent", it) }
                },
            )
        }
    }

    companion object {
        fun fromJson(obj: JsonObject): WishlistEntry? {
            fun JsonObject.str(name: String): String? =
                get(name)?.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isString }?.asString
            fun JsonObject.num(name: String): Number? =
                get(name)?.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isNumber }?.asNumber
            val key = obj.str("key") ?: return null
            val refs = obj.get("refs")?.takeIf { it.isJsonObject }?.asJsonObject?.let {
                WishlistRefs(xbox = it.str("xbox"), steam = it.str("steam"))
            }
            val snapshot = obj.get("snapshot")?.takeIf { it.isJsonObject }?.asJsonObject?.let {
                WishlistSnapshot(
                    price = it.str("price"),
                    originalPrice = it.str("originalPrice"),
                    discountPercent = it.num("discountPercent")?.toInt(),
                )
            }
            return WishlistEntry(
                key = key,
                title = obj.str("title").orEmpty(),
                imageUrl = obj.str("imageUrl"),
                addedAt = obj.num("addedAt")?.toLong() ?: 0L,
                refs = refs,
                snapshot = snapshot,
            )
        }
    }
}

/** Pure wishlist rules, ported from wishlistLogic.ts and unifiedCatalog.ts. */
object WishlistLogic {
    /**
     * wishlistPrices.ts's refreshWishlistSnapshots, minus the fetch: each
     * entry's price from the service it was wishlisted with, keeping the
     * deepest discount (the first that answered when none is discounted).
     */
    fun snapshotsFrom(
        entries: List<WishlistEntry>,
        xboxPrices: Map<String, com.xstreaming.chart.PriceInfo>,
        steamPrices: Map<String, com.xstreaming.catalog.SteamPriceInfo>,
    ): Map<String, WishlistSnapshot> {
        val store = com.xstreaming.chart.StorePrice
        val result = LinkedHashMap<String, WishlistSnapshot>()
        for (entry in entries) {
            val candidates = ArrayList<WishlistSnapshot>(2)
            entry.refs?.xbox?.takeIf { it.isNotEmpty() }?.let { store.lookup(xboxPrices, it) }?.let { info ->
                val sale = store.isSaleForDisplay(info)
                candidates += WishlistSnapshot(
                    price = store.formatPrice(info.listPrice, info.currencyCode),
                    originalPrice = if (sale) store.formatPrice(info.msrp, info.currencyCode) else null,
                    discountPercent = if (sale) store.discountPercent(info) else 0,
                )
            }
            entry.refs?.steam?.takeIf { it.isNotEmpty() }?.let { steamPrices[it] }?.let { info ->
                val sale = info.discountPercent > 0
                candidates += WishlistSnapshot(
                    price = store.formatPrice(info.final / 100.0, info.currencyCode),
                    originalPrice = if (sale) store.formatPrice(info.initial / 100.0, info.currencyCode) else null,
                    discountPercent = if (sale) info.discountPercent else 0,
                )
            }
            var best: WishlistSnapshot? = null
            for (c in candidates) {
                if (best == null || (c.discountPercent ?: 0) > (best.discountPercent ?: 0)) best = c
            }
            best?.let { result[entry.key] = it }
        }
        return result
    }

    fun upsert(list: List<WishlistEntry>, entry: WishlistEntry): List<WishlistEntry> {
        val index = list.indexOfFirst { it.key == entry.key }
        if (index < 0) return list + entry
        // Keep the original add time; take fresher display data and merge ids
        // so a title added from the Xbox side keeps its id when added from GFN.
        val prev = list[index]
        val merged = entry.copy(
            addedAt = prev.addedAt,
            imageUrl = entry.imageUrl ?: prev.imageUrl,
            refs = (prev.refs ?: WishlistRefs()).mergedWith(entry.refs),
            snapshot = entry.snapshot ?: prev.snapshot,
        )
        return list.mapIndexed { i, item -> if (i == index) merged else item }
    }

    fun remove(list: List<WishlistEntry>, key: String): List<WishlistEntry> =
        list.filter { it.key != key }

    /**
     * Splits the wishlist into what to keep and what has become owned. A key
     * the loaded catalogs don't know is kept.
     */
    fun splitAcquired(
        list: List<WishlistEntry>,
        ownedByKey: Map<String, Boolean>,
    ): Pair<List<WishlistEntry>, List<WishlistEntry>> =
        list.partition { ownedByKey[it.key] != true }

    data class FavoriteInfo(val title: String, val imageUrl: String?, val owned: Boolean)

    /**
     * Favorites are owned-only; favorites that aren't owned are copied (not
     * moved) onto the wishlist once.
     */
    fun favoritesToWishlist(
        favoriteKeys: List<String>,
        wishlist: List<WishlistEntry>,
        lookup: Map<String, FavoriteInfo>,
        now: Long,
    ): List<WishlistEntry> {
        var next = wishlist
        favoriteKeys.forEach { key ->
            val info = lookup[key] ?: return@forEach
            if (info.owned || next.any { it.key == key }) return@forEach
            next = next + WishlistEntry(key = key, title = info.title, imageUrl = info.imageUrl, addedAt = now)
        }
        return next
    }

    /** What to save when [title] is added (buildWishlistEntry), ids read off its streaming entries. */
    fun entryFor(title: CatalogTitle, now: Long, fallbackRefs: WishlistRefs? = null): WishlistEntry {
        val refs = WishlistRefs(
            xbox = title.xcloud?.productId?.takeIf { it.isNotEmpty() } ?: fallbackRefs?.xbox,
            steam = title.gfn?.variants?.firstOrNull { !it.steamAppId.isNullOrEmpty() }?.steamAppId
                ?: fallbackRefs?.steam,
        )
        return WishlistEntry(
            key = title.key,
            title = title.title,
            imageUrl = title.imageUrl,
            addedAt = now,
            refs = refs,
        )
    }

    /**
     * Runs the RN Library's two wishlist upkeep rules against a loaded
     * catalog: unowned favorites are copied onto the wishlist once, and
     * wishlisted titles that became owned are taken off it. Returns the
     * titles taken off (for the "now owned" toast).
     */
    fun reconcile(
        store: LibraryStore,
        catalogByKey: Map<String, CatalogTitle>,
        now: Long = System.currentTimeMillis(),
    ): List<WishlistEntry> {
        if (catalogByKey.isEmpty()) return emptyList()
        val migrated = store.migratedFavoriteKeys().toSet()
        val pending = store.favoriteKeys().filter { it !in migrated }
        if (pending.isNotEmpty()) {
            val lookup = pending.mapNotNull { key ->
                catalogByKey[key]?.let { key to FavoriteInfo(it.title, it.imageUrl, it.isOwned) }
            }.toMap()
            if (lookup.isNotEmpty()) {
                store.saveWishlist(favoritesToWishlist(pending, store.wishlist(), lookup, now))
                store.markFavoritesMigrated(lookup.keys)
            }
        }
        val wishlist = store.wishlist()
        val ownedByKey = wishlist.mapNotNull { entry ->
            catalogByKey[entry.key]?.let { entry.key to it.isOwned }
        }.toMap()
        val (kept, acquired) = splitAcquired(wishlist, ownedByKey)
        if (acquired.isNotEmpty()) store.saveWishlist(kept)
        return acquired
    }
}
