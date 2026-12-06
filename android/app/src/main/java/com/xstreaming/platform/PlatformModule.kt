package com.xstreaming.platform

import com.xstreaming.app.AppContainer
import com.xstreaming.platform.launch.RecentLaunches
import com.xstreaming.platform.launch.TitleShortcuts
import com.xstreaming.platform.update.AppUpdater

/** Platform services of the Kotlin app. Get them with [PlatformModule.get]. */
class Platform internal constructor(container: AppContainer) {
    val updater = AppUpdater(container.appContext, container.http)
    val recentLaunches = RecentLaunches(container.appContext, container.keyValueStore)
    val shortcuts = TitleShortcuts(container.appContext, container.http)
}

/**
 * One [Platform] per [AppContainer] (one per process). Kept here rather than
 * as an AppContainer member because AppContainer is S0's file; cutover may
 * move it there as `container.platform`.
 */
object PlatformModule {
    @Volatile
    private var instance: Pair<AppContainer, Platform>? = null

    fun get(container: AppContainer): Platform {
        instance?.let { (owner, platform) -> if (owner === container) return platform }
        return synchronized(this) {
            instance?.takeIf { it.first === container }?.second
                ?: Platform(container).also { instance = container to it }
        }
    }
}
