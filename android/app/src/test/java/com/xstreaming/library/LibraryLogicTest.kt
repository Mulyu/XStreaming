package com.xstreaming.library

import com.xstreaming.catalog.CatalogTitle
import com.xstreaming.catalog.GfnEntry
import com.xstreaming.catalog.GfnVariant
import com.xstreaming.catalog.XcloudEntry
import com.xstreaming.core.data.InMemoryKeyValueStore
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LibraryLogicTest {
    private fun xcloudTitle(key: String, name: String, owned: Boolean) = CatalogTitle(
        key = key,
        title = name,
        xcloud = XcloudEntry(productId = key.uppercase(), streamingId = "s-$key", hasEntitlement = owned),
    )

    private fun gfnTitle(key: String, name: String, owned: Boolean) = CatalogTitle(
        key = key,
        title = name,
        gfn = GfnEntry(listOf(GfnVariant(appId = "1$key", store = "Steam", title = name, owned = owned, steamAppId = "9$key"))),
    )

    @Test
    fun storeKeepsRnKeysAndShapes() {
        val kv = InMemoryKeyValueStore()
        val store = LibraryStore(kv)
        store.setFavorite("a", true)
        store.setPreference("a", CatalogPreference.Gfn(store = "Steam", gfnId = "12"))
        store.recordPlayed("a", now = 5)
        assertEquals("[\"a\"]", kv.getString("user.catalogFavorites"))
        assertEquals(CatalogPreference.Gfn("Steam", "12"), store.preference("a"))
        assertEquals(5L, store.playHistory()["a"])
        assertTrue(kv.getString("catalogPref.a")!!.contains("\"provider\":\"gfn\""))
        store.setFavorite("a", false)
        assertFalse(store.isFavorite("a"))
    }

    @Test
    fun corruptValuesReadAsEmpty() {
        val kv = InMemoryKeyValueStore()
        kv.putString("user.catalogWishlist", "{not json")
        kv.putString("catalogPref.x", "\"oops\"")
        val store = LibraryStore(kv)
        assertTrue(store.wishlist().isEmpty())
        assertNull(store.preference("x"))
    }

    @Test
    fun wishlistRoundTripAndAcquired() {
        val store = LibraryStore(InMemoryKeyValueStore())
        val unowned = gfnTitle("g", "Game G", owned = false)
        store.addToWishlist(WishlistLogic.entryFor(unowned, now = 1))
        assertTrue(store.isWishlisted("g"))
        assertEquals("9g", store.wishlist().single().refs?.steam)

        val acquired = WishlistLogic.reconcile(store, mapOf("g" to gfnTitle("g", "Game G", owned = true)), now = 2)
        assertEquals(listOf("g"), acquired.map { it.key })
        assertFalse(store.isWishlisted("g"))
    }

    @Test
    fun listFiltersOwnedAndSortsByRecent() {
        val titles = listOf(
            xcloudTitle("b", "Beta", owned = true),
            xcloudTitle("a", "Alpha", owned = true),
            gfnTitle("c", "Gamma", owned = false),
        )
        val owned = LibraryList.build(
            titles,
            LibraryFilters(mode = LibraryMode.OWNED, favorite = false, sort = SortMode.RECENT),
            favoriteKeys = emptySet(),
            wishlist = emptyList(),
            playHistory = mapOf("a" to 10L),
        )
        assertEquals(listOf("a", "b"), owned.map { it.key })

        val byName = LibraryList.build(
            titles,
            LibraryFilters(mode = LibraryMode.OWNED, favorite = false, sort = SortMode.NAME),
            emptySet(),
            emptyList(),
            emptyMap(),
        )
        assertEquals(listOf("a", "b"), byName.map { it.key })
    }

    @Test
    fun columnsStayInRange() {
        assertEquals(2, LibraryList.columns(360f, 800f, isTv = false))
        assertEquals(5, LibraryList.columns(1920f, 1080f, isTv = true))
    }
}
