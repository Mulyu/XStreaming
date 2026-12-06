package com.xstreaming.app.navigation

import com.xstreaming.app.AppContainer
import com.google.gson.JsonParser
import com.xstreaming.catalog.CatalogState
import com.xstreaming.catalog.CatalogStore
import com.xstreaming.catalog.CatalogTitle
import com.xstreaming.catalog.XcloudEntry
import com.xstreaming.catalog.normalizeTitle
import com.xstreaming.library.CatalogPreference
import com.xstreaming.library.LibraryModule
import com.xstreaming.library.TitleLauncher
import com.xstreaming.platform.PlatformModule
import com.xstreaming.platform.launch.TitleLaunch
import com.xstreaming.stream.StreamRequest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Where a pinned shortcut or widget tile goes (the RN App.tsx's
 * openTitleShortcut). GFN streams straight from the shortcut's app id.
 * xCloud needs the catalog title for its product id (or the raw item saved
 * when the shortcut was pinned): it streams when the title is streamable,
 * opens the detail otherwise, and reports [Target.Expired] when neither has it.
 */
internal object TitleLaunchRouter {
    sealed class Target {
        data class Stream(val request: StreamRequest) : Target()
        data class Detail(val key: String) : Target()
        object Expired : Target()
    }

    private const val CATALOG_WAIT_MS = 30_000L

    suspend fun resolve(container: AppContainer, launch: TitleLaunch): Target? {
        val library = LibraryModule.get(container)
        if (launch.isGfn) {
            val request = launch.toStreamRequestOrNull() ?: return null
            if (launch.titleName.isNotEmpty()) {
                library.store.recordPlayed(normalizeTitle(launch.titleName))
                library.changed()
            }
            withContext(Dispatchers.IO) {
                runCatching { PlatformModule.get(container).recentLaunches.record(launch) }
            }
            return Target.Stream(request)
        }

        val productId = launch.productId?.takeIf { it.isNotEmpty() } ?: return null
        library.refreshOnce(container)
        // The repository paints its cache first. Like the RN app, go as soon
        // as the cached (or freshly published) catalog has the title; only
        // when it doesn't, wait for the refresh, so a title the refresh
        // brings back isn't reported gone.
        withTimeoutOrNull(CATALOG_WAIT_MS) {
            container.catalog.state.first { state ->
                state is CatalogState.Failed ||
                    (state is CatalogState.Ready && (!state.refreshing || library.titleKeyForProductId(productId) != null))
            }
        }
        val key = library.titleKeyForProductId(productId)
        // Not in the catalog (any more): the raw item saved when the shortcut
        // was pinned, as the RN app's findTitleByProductId fell back to.
        val title = key?.let { container.catalog.find(it) }
            ?: snapshotTitle(container, productId)
            ?: return key?.let { Target.Detail(it) } ?: Target.Expired
        val request = library.launch(title, CatalogPreference.Xcloud, remember = false)
        return when {
            request != null -> Target.Stream(request)
            container.catalog.find(title.key) != null -> Target.Detail(title.key)
            else -> Target.Expired
        }
    }
}

private fun snapshotTitle(container: AppContainer, productId: String): CatalogTitle? {
    val raw = runCatching {
        val all = container.keyValueStore.getString(TitleLauncher.SHORTCUT_SNAPSHOTS_KEY)
            ?.let { JsonParser.parseString(it) }
            ?.takeIf { it.isJsonObject }?.asJsonObject
            ?: return null
        val item = (all.get(productId) ?: all.get(productId.uppercase()))
            ?.takeIf { it.isJsonObject } ?: return null
        @Suppress("UNCHECKED_CAST")
        CatalogStore.gson.fromJson(item, Map::class.java) as Map<String, Any?>
    }.getOrNull() ?: return null
    val name = (raw["ProductTitle"] as? String)?.takeIf { it.isNotEmpty() } ?: return null
    return CatalogTitle(
        key = normalizeTitle(name),
        title = name,
        xcloud = XcloudEntry(
            productId = TitleLauncher.productIdOf(raw) ?: productId,
            streamingId = TitleLauncher.streamingIdOf(raw),
            hasEntitlement = true,
            raw = raw,
        ),
    )
}
