package com.xstreaming.library

import com.xstreaming.catalog.CatalogTitle
import com.xstreaming.catalog.GfnEntry
import com.xstreaming.catalog.GfnVariant
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * The Library grid is a Lazy list keyed by [LibraryItem.key]: two items with
 * one key make Compose throw `Key "..." was already used` while measuring.
 */
class LibraryListKeysTest {
    private fun gfnTitle(key: String, name: String) = CatalogTitle(
        key = key,
        title = name,
        gfn = GfnEntry(listOf(GfnVariant(appId = "1$key", store = "Steam", title = name, owned = false, steamAppId = "9$key"))),
    )

    private fun entry(key: String, title: String, addedAt: Long, imageUrl: String? = null) =
        WishlistEntry(key = key, title = title, imageUrl = imageUrl, addedAt = addedAt)

    private fun storeList(wishlist: List<WishlistEntry>, catalog: List<CatalogTitle>, sort: SortMode): List<LibraryItem> =
        LibraryList.build(
            catalog,
            LibraryFilters(mode = LibraryMode.STORE, wishlist = true, sort = sort),
            favoriteKeys = emptySet(),
            wishlist = wishlist,
            playHistory = emptyMap(),
        )

    @Test
    fun duplicateWishlistEntriesOutsideTheCatalogShowOnce() {
        // The same key twice in the stored wishlist (e.g. added from two devices / services).
        val wishlist = listOf(
            entry("halo", "Halo", addedAt = 1, imageUrl = "first.png"),
            entry("forza", "Forza", addedAt = 2),
            entry("halo", "Halo (again)", addedAt = 3, imageUrl = "second.png"),
        )
        for (sort in sortOptions(LibraryMode.STORE)) {
            val keys = storeList(wishlist, catalog = emptyList(), sort = sort).map { it.key }
            assertEquals("sort=$sort", keys.size, keys.toSet().size)
            assertEquals("sort=$sort", setOf("halo", "forza"), keys.toSet())
        }
    }

    @Test
    fun theFirstDuplicateWinsAndTheOrderIsKept() {
        val wishlist = listOf(
            entry("b", "Beta", addedAt = 1, imageUrl = "first.png"),
            entry("a", "Alpha", addedAt = 2),
            entry("b", "Beta again", addedAt = 3, imageUrl = "second.png"),
        )
        val items = storeList(wishlist, catalog = emptyList(), sort = SortMode.POPULAR)
        assertEquals(listOf("b", "a"), items.map { it.key })
        assertEquals("first.png", items.first().wishlistOnly?.imageUrl)
    }

    @Test
    fun wishlistDuplicatesOfACatalogTitleStillShowTheCatalogTitleOnce() {
        val catalog = listOf(gfnTitle("c", "Gamma"))
        val wishlist = listOf(entry("c", "Gamma", addedAt = 1), entry("c", "Gamma", addedAt = 2), entry("d", "Delta", addedAt = 3))
        val keys = storeList(wishlist, catalog, SortMode.NAME).map { it.key }
        assertEquals(listOf("d", "c").sorted(), keys.sorted())
        assertEquals(keys.size, keys.toSet().size)
    }

    @Test
    fun theStoredWishlistIsNotTouched() {
        val wishlist = listOf(entry("x", "X", 1), entry("x", "X", 2))
        storeList(wishlist, emptyList(), SortMode.NAME)
        assertEquals(2, wishlist.size)
    }

    @Test
    fun wishlistSaleCountCountsADuplicatedKeyOnce() {
        val onSale = WishlistEntry(
            key = "x",
            title = "X",
            addedAt = 1,
            snapshot = WishlistSnapshot(price = "¥500", originalPrice = "¥1000", discountPercent = 50),
        )
        val scope = ProviderScope.of(false, false)
        assertEquals(1, LibraryList.wishlistSaleCount(emptyMap(), listOf(onSale, onSale.copy(addedAt = 2)), LibraryExtras(), scope))
    }

    @Test
    fun aRepeatedCatalogKeyShowsOnce() {
        val catalog = listOf(gfnTitle("c", "Gamma"), gfnTitle("c", "Gamma 2"))
        val keys = LibraryList.build(
            catalog,
            LibraryFilters(mode = LibraryMode.STORE, wishlist = false, sort = SortMode.NAME),
            emptySet(),
            emptyList(),
            emptyMap(),
        ).map { it.key }
        assertEquals(listOf("c"), keys)
    }
}
