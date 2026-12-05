package com.xstreaming.catalog

import com.xstreaming.R
import com.xstreaming.app.AppContainer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob

/** Owned by S2. Builds the app-wide [CatalogRepository]; keep the `create` signature. */
object CatalogModule {
    fun create(container: AppContainer): CatalogRepository =
        DefaultCatalogRepository(
            auth = container.auth,
            store = CatalogStore(container.keyValueStore),
            remote = CatalogRemote.Default,
            scope = CoroutineScope(SupervisorJob() + Dispatchers.IO),
            appLocale = { container.settings.settings.value.locale },
            preferredGameLanguage = { container.settings.settings.value.preferredGameLanguage },
            failureMessage = { container.appContext.getString(R.string.catalog_load_failed) },
        )
}
