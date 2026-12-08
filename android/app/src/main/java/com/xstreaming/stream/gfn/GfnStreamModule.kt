package com.xstreaming.stream.gfn

import com.xstreaming.stream.StreamGameSettingsStore
import com.xstreaming.app.AppContainer
import com.xstreaming.stream.StreamRequest
import com.xstreaming.stream.StreamSessionFactory
import com.xstreaming.stream.UnavailableStreamSession

/**
 * Owned by S6. GeForce NOW sessions: CloudMatch (stream/gfn/GfnCloudMatch.kt)
 * plus the existing gfn/GfnWebRtcClient.kt and GfnSignalingClient.kt.
 */
object GfnStreamModule {
    fun create(container: AppContainer): StreamSessionFactory {
        val cloudMatch = GfnCloudMatchApi(
            store = container.keyValueStore,
            locale = {
                val appLocale = container.settings.settings.value.locale
                GfnSettingsMapping.localeSlug(appLocale) to GfnSettingsMapping.languageCode(appLocale)
            },
            http = container.http,
        )
        return StreamSessionFactory { request ->
            when (request) {
                is StreamRequest.Gfn -> GfnStreamSession(
                    request = request,
                    appContext = container.appContext,
                    auth = container.auth,
                    settingsRepository = container.settings,
                    gameSettings = StreamGameSettingsStore(container.keyValueStore),
                    cloudMatch = cloudMatch,
                )
                else -> UnavailableStreamSession(request)
            }
        }
    }
}
