package com.xstreaming.stream.xcloud

import com.xstreaming.app.AppContainer
import com.xstreaming.auth.XboxAuthMethod
import com.xstreaming.auth.XboxTokenStorage
import com.xstreaming.gfn.GfnWebRtcFactory
import com.xstreaming.settings.getSettings
import com.xstreaming.stream.StreamRequest
import com.xstreaming.stream.StreamSessionFactory
import com.xstreaming.stream.UnavailableStreamSession

/**
 * Owned by S5. Builds xCloud / xHome sessions ([XcloudStreamSession]) on the
 * existing xcloud/XcloudWebRtcClient.kt. Settings are read fresh for every
 * session, so a change on the RN settings screen applies to the next stream.
 */
object XcloudStreamModule {
    fun create(container: AppContainer): StreamSessionFactory {
        val http = OkHttpXcloudHttp(container.http)
        val tokenStorage by lazy { XboxTokenStorage(container.keyValueStore) }
        val deps = XcloudSessionDeps(
            auth = container.auth,
            http = http,
            // Shared process-wide factory (also used by GFN): one native
            // WebRTC stack and EGL context per app.
            factory = { GfnWebRtcFactory.get(container.appContext) },
            settings = { readSettings(container) },
            transferToken = XcloudTransferToken(
                http = http,
                grant = {
                    val tokens = tokenStorage.loadTokens()
                    val refresh = tokens.refreshToken
                    if (refresh.isNullOrEmpty() || tokens.method == XboxAuthMethod.NONE) {
                        null
                    } else {
                        XboxRefreshGrant(msal = tokens.method == XboxAuthMethod.MSAL, refreshToken = refresh)
                    }
                },
                forceRegionIp = {
                    runCatching { getSettings(container.appContext).forceRegionIp }.getOrDefault("")
                },
            ),
            keyMouseBindings = { container.inputBindings.keyMouse.bindings.value },
        )
        return StreamSessionFactory { request ->
            when (request) {
                is StreamRequest.XcloudCloud, is StreamRequest.XcloudHome -> XcloudStreamSession(request, deps)
                is StreamRequest.Gfn -> UnavailableStreamSession(request)
            }
        }
    }

    private fun readSettings(container: AppContainer): XcloudSettings {
        val s = runCatching { getSettings(container.appContext) }.getOrNull() ?: return XcloudSettings()
        return XcloudSettings(
            resolution = s.resolution.toInt(),
            locale = s.preferredGameLanguage.ifEmpty { "en-US" },
            preferIpv6 = s.ipv6,
            codec = s.codec,
            pollingRateHz = s.pollingRate,
            coop = s.coop,
            vibration = s.vibration,
        )
    }
}
