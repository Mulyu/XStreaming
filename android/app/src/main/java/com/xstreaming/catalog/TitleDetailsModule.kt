package com.xstreaming.catalog

import com.xstreaming.app.AppContainer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob

/** One [TitleDetailsRepository] per [AppContainer]. */
object TitleDetailsModule {
    @Volatile
    private var instance: Pair<AppContainer, TitleDetailsRepository>? = null

    fun get(container: AppContainer): TitleDetailsRepository {
        instance?.let { (owner, repository) -> if (owner === container) return repository }
        return synchronized(this) {
            instance?.takeIf { it.first === container }?.second ?: TitleDetailsRepository(
                kv = container.keyValueStore,
                sources = DefaultTitleDetailsSources(container.auth),
                scope = CoroutineScope(SupervisorJob() + Dispatchers.IO),
                appLocale = { container.settings.settings.value.locale },
            ).also { instance = container to it }
        }
    }
}
