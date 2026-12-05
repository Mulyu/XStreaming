package com.xstreaming.catalog

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * The network side of [DefaultCatalogRepository], so the repository can be
 * tested against a fake. [Default] reuses the existing clients the RN bridge
 * modules already call; their requests and parsing are unchanged.
 */
interface CatalogRemote {
    /** loadXcloudCatalog.ts: entitled title list, hydrated with Game Pass product data. */
    suspend fun xcloudTitles(host: String, gsToken: String, lang: String): XcloudLoad

    suspend fun gfnOwnedGames(token: String, graphqlLocale: String): GfnCatalogClient.OwnedGamesResult

    suspend fun gfnFullCatalog(token: String, graphqlLocale: String): GfnCatalogClient.FullCatalogResult

    object Default : CatalogRemote {
        override suspend fun xcloudTitles(host: String, gsToken: String, lang: String): XcloudLoad =
            withContext(Dispatchers.IO) {
                // getTitles resolves the parsed {results: [...]} body on success
                // and a bare list on failure; that shape is the only failure signal.
                val res = XcloudCatalogClient.getTitles(host, gsToken)
                val entitled = (res as? Map<*, *>)?.get("results") as? List<*>
                when {
                    entitled == null -> XcloudLoad.Failed
                    entitled.isEmpty() -> XcloudLoad.Empty
                    else -> XcloudLoad.Loaded(
                        entitledCount = entitled.size,
                        titles = XcloudCatalogClient.getGamePassProducts(entitled, lang),
                    )
                }
            }

        override suspend fun gfnOwnedGames(token: String, graphqlLocale: String) =
            withContext(Dispatchers.IO) {
                try {
                    GfnCatalogClient.getOwnedGames(token, graphqlLocale)
                } catch (e: Exception) {
                    GfnCatalogClient.OwnedGamesResult(emptyList(), false)
                }
            }

        override suspend fun gfnFullCatalog(token: String, graphqlLocale: String) =
            withContext(Dispatchers.IO) {
                try {
                    GfnCatalogClient.getFullCatalog(token, graphqlLocale)
                } catch (e: Exception) {
                    GfnCatalogClient.FullCatalogResult(emptyList(), false, null)
                }
            }
    }
}

sealed class XcloudLoad {
    object Failed : XcloudLoad()
    object Empty : XcloudLoad()
    data class Loaded(val entitledCount: Int, val titles: List<Map<String, Any?>>) : XcloudLoad()
}
