package com.xstreaming.catalog

import com.xstreaming.app.AppContainer
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** Owned by S2. Replace the stub; keep the `create` signature. */
object CatalogModule {
    fun create(@Suppress("UNUSED_PARAMETER") container: AppContainer): CatalogRepository =
        StubCatalogRepository()
}

private class StubCatalogRepository : CatalogRepository {
    override val state: StateFlow<CatalogState> =
        MutableStateFlow(CatalogState.Ready(emptyList()))

    override suspend fun refresh(force: Boolean) = Unit
    override fun find(key: String): CatalogTitle? = null
}
