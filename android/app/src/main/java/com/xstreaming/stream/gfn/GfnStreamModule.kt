package com.xstreaming.stream.gfn

import com.xstreaming.app.AppContainer
import com.xstreaming.stream.StreamSessionFactory
import com.xstreaming.stream.UnavailableStreamSession

/**
 * Owned by S6. Replace the stub with a factory for GeForce NOW sessions built
 * on the existing gfn/GfnWebRtcClient.kt and GfnSignalingClient.kt.
 */
object GfnStreamModule {
    fun create(@Suppress("UNUSED_PARAMETER") container: AppContainer): StreamSessionFactory =
        StreamSessionFactory { request -> UnavailableStreamSession(request) }
}
