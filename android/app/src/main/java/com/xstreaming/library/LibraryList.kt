package com.xstreaming.library

import com.xstreaming.catalog.CatalogTitle
import com.xstreaming.catalog.isOwned
import java.text.Collator

/**
 * The Library screen's two halves (RN HubTabBar's Library and Store tabs,
 * one screen with a `mode` param): [OWNED] lists titles playable now,
 * [STORE] everything else (wishlist first).
 */
enum class LibraryMode { OWNED, STORE }

/**
 * Orders offered per mode. The RN app also has Popular, Newest and Biggest
 * discount; those need ranking and price data the Kotlin catalog doesn't
 * provide yet, so they are left out rather than shown doing nothing.
 */
enum class SortMode { RECENT, NAME }

fun sortOptions(mode: LibraryMode): List<SortMode> = when (mode) {
    LibraryMode.OWNED -> listOf(SortMode.RECENT, SortMode.NAME)
    LibraryMode.STORE -> listOf(SortMode.NAME)
}

fun defaultSort(mode: LibraryMode): SortMode = sortOptions(mode).first()

/** One cell: a catalog title, or a wishlisted title none of the catalogs contain. */
data class LibraryItem(
    val title: CatalogTitle,
    /** Set only for an out-of-catalog wishlist entry (RN buildWishlistCatalogTitle). */
    val wishlistOnly: WishlistEntry? = null,
) {
    val key: String get() = title.key
}

/** The filter chips and search box (useLibraryScreen.ts's filter state). */
data class LibraryFilters(
    val mode: LibraryMode = LibraryMode.OWNED,
    val keyword: String = "",
    val xcloud: Boolean = false,
    val gfn: Boolean = false,
    val favorite: Boolean = false,
    /** On by default: the Store side opens on the user's own wishlist. */
    val wishlist: Boolean = true,
    val sort: SortMode = defaultSort(mode),
)

object LibraryList {

    /**
     * Port of useLibraryScreen.ts's providerOwnedFiltered + filtered + sorted
     * (without the price/rank sorts and the Game Pass catalog chip).
     *
     * [catalog] is expected in the catalog's own (name) order; ties keep it.
     */
    fun build(
        catalog: List<CatalogTitle>,
        filters: LibraryFilters,
        favoriteKeys: Set<String>,
        wishlist: List<WishlistEntry>,
        playHistory: Map<String, Long>,
    ): List<LibraryItem> {
        val ownedMode = filters.mode == LibraryMode.OWNED
        val wishlistOn = !ownedMode && filters.wishlist
        val wishlistKeys = wishlist.mapTo(HashSet()) { it.key }

        var list: List<LibraryItem> = catalog.map { LibraryItem(it) }
        if (wishlistOn) {
            val inCatalog = catalog.mapTo(HashSet()) { it.key }
            list = list + wishlist.filter { it.key !in inCatalog }.map(::wishlistStub)
        }
        val providerFilterActive = filters.xcloud || filters.gfn
        if (providerFilterActive) {
            list = list.filter { (filters.xcloud && it.title.xcloud != null) || (filters.gfn && it.title.gfn != null) }
        }
        if (wishlistOn) {
            list = list.filter { it.key in wishlistKeys }
        }
        if (ownedMode && filters.favorite) {
            list = list.filter { it.key in favoriteKeys && it.title.isOwned }
        }
        // With a provider chip on, "owned" means owned on that service, not
        // merely listed there and owned through the other one.
        fun owned(title: CatalogTitle): Boolean =
            if (providerFilterActive) {
                (filters.xcloud && title.xcloud?.hasEntitlement == true) ||
                    (filters.gfn && title.gfn?.variants?.any { it.owned } == true)
            } else {
                title.isOwned
            }
        list = list.filter { owned(it.title) == ownedMode }

        val query = filters.keyword.trim().lowercase()
        if (query.isNotEmpty()) {
            list = list.filter { it.title.title.lowercase().contains(query) }
        }

        return when (filters.sort) {
            // The catalog comes name-sorted already; wishlist stubs are appended, so sort again.
            SortMode.NAME -> {
                val collator = Collator.getInstance()
                list.sortedWith { a, b -> collator.compare(a.title.title, b.title.title) }
            }
            // A title never launched from this device sorts last; sortedBy is stable.
            SortMode.RECENT -> list.sortedByDescending { playHistory[it.key] ?: 0L }
        }
    }

    /** buildWishlistCatalogTitle: what a wishlisted title outside every catalog shows as. */
    fun wishlistStub(entry: WishlistEntry): LibraryItem = LibraryItem(
        title = CatalogTitle(key = entry.key, title = entry.title, imageUrl = entry.imageUrl),
        wishlistOnly = entry,
    )

    /**
     * Grid columns (useLibraryScreen.ts's numColumns): roughly 2 on a phone
     * in portrait, 4-5 on a 1080p TV.
     */
    fun columns(widthDp: Float, heightDp: Float, isTv: Boolean): Int {
        val target = when {
            isTv -> 170f
            widthDp > heightDp -> 260f
            else -> 190f
        }
        val max = if (isTv) 5 else 8
        return (widthDp / target).toInt().coerceIn(2, max)
    }
}
