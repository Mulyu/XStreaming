package com.xstreaming.catalog

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Ported from src/entities/catalog-title/model/__tests__/unifiedCatalog.test.ts. */
class UnifiedCatalogTest {
    private fun xcloud(entitled: Boolean, programs: List<String>? = null): Map<String, Any?> = mapOf(
        "ProductTitle" to "Halo",
        "details" to buildMap<String, Any?> {
            put("hasEntitlement", entitled)
            if (programs != null) put("userPrograms", programs)
        },
    )

    @Test fun keepsEntitlementWhenActiveOrUnknown() {
        assertTrue(buildUnifiedCatalog(listOf(xcloud(true)), emptyList())[0].isOwned)
        assertTrue(buildUnifiedCatalog(listOf(xcloud(true)), emptyList(), xboxActive = true)[0].isOwned)
    }

    @Test fun lapsedMembershipReadsXboxSideNotOwned() {
        val item = buildUnifiedCatalog(listOf(xcloud(true)), emptyList(), xboxActive = false)[0]
        assertEquals(false, item.xcloud?.hasEntitlement)
        assertFalse(item.isOwned)
    }

    @Test fun boughtGameStaysOwnedWithAds() {
        val item = buildUnifiedCatalog(listOf(xcloud(true, listOf("FERDINAND"))), emptyList(), xboxActive = false)[0]
        assertEquals(true, item.xcloud?.hasEntitlement)
        assertEquals(true, item.xcloud?.playableWithAds)
        assertTrue(item.isOwned)
    }

    @Test fun gamePassOnlyLapses() {
        val item = buildUnifiedCatalog(listOf(xcloud(true, listOf("GPULTIMATE"))), emptyList(), xboxActive = false)[0]
        assertEquals(false, item.xcloud?.hasEntitlement)
    }

    @Test fun boughtAndGamePassStaysOwned() {
        val item = buildUnifiedCatalog(listOf(xcloud(true, listOf("GPULTIMATE", "FERDINAND"))), emptyList(), xboxActive = false)[0]
        assertEquals(true, item.xcloud?.hasEntitlement)
    }

    @Test fun noEntitlementNoOwnership() {
        val item = buildUnifiedCatalog(listOf(xcloud(false, listOf("FERDINAND"))), emptyList(), xboxActive = false)[0]
        assertEquals(false, item.xcloud?.hasEntitlement)
    }

    private val gfn = listOf(
        GfnGame("1", "Halo", "XBOX", owned = true, subscription = "XBOX_GAME_PASS"),
        GfnGame("2", "Halo", "STEAM", owned = true),
    )

    @Test fun gamePassListingsOwnedWhileActive() {
        assertEquals(listOf(true, true), buildUnifiedCatalog(emptyList(), gfn)[0].gfn?.variants?.map { it.owned })
        assertEquals(listOf(true, true), buildUnifiedCatalog(emptyList(), gfn, xboxActive = true)[0].gfn?.variants?.map { it.owned })
    }

    @Test fun gamePassListingsLapseBoughtOnesStay() {
        val item = buildUnifiedCatalog(emptyList(), gfn, xboxActive = false)[0]
        assertEquals(listOf(false, true), item.gfn?.variants?.map { it.owned })
        assertTrue(item.isOwned)
        assertFalse(buildUnifiedCatalog(emptyList(), listOf(gfn[0]), xboxActive = false)[0].isOwned)
    }

    @Test fun listingStaysOwnedWhenXcloudSaysBought() {
        val kept = buildUnifiedCatalog(listOf(xcloud(true, listOf("FERDINAND"))), listOf(gfn[0]), xboxActive = false)[0]
        assertEquals(listOf(true), kept.gfn?.variants?.map { it.owned })
        val lapsed = buildUnifiedCatalog(listOf(xcloud(true, listOf("GPULTIMATE"))), listOf(gfn[0]), xboxActive = false)[0]
        assertEquals(listOf(false), lapsed.gfn?.variants?.map { it.owned })
    }

    @Test fun mergesServicesByKeyAndReadsXcloudFields() {
        val item = mapOf(
            "ProductTitle" to " Forza Horizon 5 ",
            "productId" to "9NKX70BBCDRN",
            "XCloudTitleId" to "FORZAHORIZON5",
            "Image_Tile" to mapOf("URL" to "//store-images.example/tile.png"),
            "LocalizedCategories" to listOf("Racing"),
            "details" to mapOf("hasEntitlement" to true),
        )
        val titles = buildUnifiedCatalog(
            listOf(item),
            listOf(GfnGame("100", "FORZA HORIZON 5", "STEAM", steamAppId = "1551360", appId = "uuid-1")),
        )
        assertEquals(1, titles.size)
        val t = titles[0]
        assertEquals("forza horizon 5", t.key)
        assertEquals("Forza Horizon 5", t.title)
        assertEquals("https://store-images.example/tile.png", t.imageUrl)
        assertEquals(listOf("Racing"), t.genres)
        assertEquals("9NKX70BBCDRN", t.xcloud?.productId)
        assertEquals("FORZAHORIZON5", t.xcloud?.streamingId)
        val v = t.gfn!!.variants.single()
        assertEquals("100", v.appId)
        assertEquals("1551360", v.steamAppId)
        assertEquals("uuid-1", v.gfnAppId)
    }

    @Test fun sortsByTitleAndSkipsBlankTitles() {
        val titles = buildUnifiedCatalog(
            listOf(mapOf("ProductTitle" to "Zoo"), mapOf("ProductTitle" to "  "), mapOf("x" to 1)),
            listOf(GfnGame("1", "apple", "STEAM")),
        )
        assertEquals(listOf("apple", "Zoo"), titles.map { it.title })
    }
}
