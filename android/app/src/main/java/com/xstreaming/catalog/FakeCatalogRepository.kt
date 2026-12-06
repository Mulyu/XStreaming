package com.xstreaming.catalog

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * In-memory [CatalogRepository] for previews and tests of the screens built
 * on the catalog (S3 library, S4 chart). [refresh] does nothing; set [state]
 * directly to show loading or failure.
 */
class FakeCatalogRepository(titles: List<CatalogTitle> = SAMPLE_TITLES) : CatalogRepository {
    override val state = MutableStateFlow<CatalogState>(CatalogState.Ready(titles))

    override suspend fun refresh(force: Boolean) = Unit

    override fun find(key: String): CatalogTitle? = when (val s = state.value) {
        is CatalogState.Ready -> s.titles.firstOrNull { it.key == key }
        is CatalogState.Failed -> s.stale.firstOrNull { it.key == key }
        CatalogState.Loading -> null
    }

    companion object {
        val SAMPLE_TITLES: List<CatalogTitle> = listOf(
            CatalogTitle(
                key = normalizeTitle("Forza Horizon 5"),
                title = "Forza Horizon 5",
                genres = listOf("Racing & flying"),
                xcloud = XcloudEntry(productId = "9NKX70BBCDRN", streamingId = "FORZAHORIZON5", hasEntitlement = true),
                gfn = GfnEntry(
                    listOf(
                        GfnVariant(appId = "100000001", store = "STEAM", title = "Forza Horizon 5", owned = true, steamAppId = "1551360"),
                        GfnVariant(appId = "100000002", store = "XBOX", title = "Forza Horizon 5", subscription = "XBOX_GAME_PASS"),
                    ),
                ),
            ),
            CatalogTitle(
                key = normalizeTitle("Halo Infinite"),
                title = "Halo Infinite",
                genres = listOf("Shooter"),
                xcloud = XcloudEntry(productId = "9PP5G1F0C2B6", streamingId = "HALOINFINITE", hasEntitlement = false),
            ),
            CatalogTitle(
                key = normalizeTitle("モンスターハンターワイルズ"),
                title = "モンスターハンターワイルズ",
                genres = listOf("Action"),
                gfn = GfnEntry(
                    listOf(GfnVariant(appId = "100000003", store = "STEAM", title = "モンスターハンターワイルズ", owned = true)),
                ),
            ),
        )
    }
}
