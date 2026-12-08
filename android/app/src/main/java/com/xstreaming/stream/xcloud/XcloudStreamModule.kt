package com.xstreaming.stream.xcloud

import com.xstreaming.stream.StreamGameSettingsStore
import com.xstreaming.stream.gameKey
import com.xstreaming.app.AppContainer
import com.xstreaming.auth.XboxAuthMethod
import com.xstreaming.auth.XboxTokenStorage
import com.xstreaming.core.ui.isTelevision
import com.xstreaming.gamepad.model.GamepadProfileStore
import com.xstreaming.gfn.GfnWebRtcFactory
import com.xstreaming.input.MouseAim
import com.xstreaming.input.MouseLookStore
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
            settings = { request -> readSettings(container, request) },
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
            mouseAim = { request -> readMouseAim(container, request) },
        )
        return StreamSessionFactory { request ->
            when (request) {
                is StreamRequest.XcloudCloud, is StreamRequest.XcloudHome -> XcloudStreamSession(request, deps)
                is StreamRequest.Gfn -> UnavailableStreamSession(request)
            }
        }
    }

    private fun readSettings(container: AppContainer, request: StreamRequest): XcloudSettings {
        val base = runCatching { getSettings(container.appContext) }.getOrNull() ?: return XcloudSettings()
        // This game's own choices (set in the stream's side panel) over the app-wide defaults.
        val s = StreamGameSettingsStore(container.keyValueStore).effective(base, request.gameKey)
        return XcloudSettings(
            resolution = s.resolution.toInt(),
            locale = s.preferredGameLanguage.ifEmpty { "en-US" },
            preferIpv6 = s.ipv6,
            codec = s.codec,
            pollingRateHz = s.pollingRate,
            coop = s.coop,
            vibration = s.vibration,
            stereoAudio = s.stereoAudio,
            touch = !runCatching { container.appContext.isTelevision() }.getOrDefault(false),
        )
    }

    /** The game's swipe-aim profile (as StreamController picks it) and the mouse-look up/down choice. */
    private fun readMouseAim(container: AppContainer, request: StreamRequest): MouseAim {
        val store = container.keyValueStore
        val gameKey = when (request) {
            is StreamRequest.XcloudCloud -> if (request.titleId.isNotEmpty()) "xcloud:${request.titleId}" else ""
            is StreamRequest.XcloudHome -> if (request.serverId.isNotEmpty()) "xcloud:${request.serverId}" else ""
            is StreamRequest.Gfn -> ""
        }
        val profile = if (gameKey.isEmpty()) {
            GamepadProfileStore.DEFAULT_PROFILE
        } else {
            GamepadProfileStore.gameProfileName(gameKey)
        }
        val swipe = GamepadProfileStore(store).swipeConfig(profile)
        return MouseAim(
            swipeSensitivity = swipe.sensitivity,
            swipeAcceleration = swipe.acceleration,
            swipeInvertY = swipe.invertY,
            reverseY = MouseLookStore(store).reverseYXbox(),
        )
    }
}
