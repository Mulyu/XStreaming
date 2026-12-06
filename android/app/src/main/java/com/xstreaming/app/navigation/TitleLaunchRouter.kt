package com.xstreaming.app.navigation

import com.xstreaming.app.AppContainer
import com.xstreaming.catalog.CatalogState
import com.xstreaming.catalog.normalizeTitle
import com.xstreaming.library.CatalogPreference
import com.xstreaming.library.LibraryModule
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
 * xCloud needs the catalog title for its product id: it streams when the
 * title is streamable, opens the detail otherwise, and reports [Target.Expired]
 * when the catalog doesn't have it.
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
        // The repository paints its cache first; wait for that (or the fetch).
        withTimeoutOrNull(CATALOG_WAIT_MS) {
            container.catalog.state.first { it !is CatalogState.Loading }
        }
        val key = library.titleKeyForProductId(productId) ?: return Target.Expired
        val title = container.catalog.find(key) ?: return Target.Detail(key)
        val request = library.launch(title, CatalogPreference.Xcloud)
        return if (request != null) Target.Stream(request) else Target.Detail(key)
    }
}
