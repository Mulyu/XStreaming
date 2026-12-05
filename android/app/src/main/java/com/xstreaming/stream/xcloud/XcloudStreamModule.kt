package com.xstreaming.stream.xcloud

import com.xstreaming.app.AppContainer
import com.xstreaming.stream.StreamSessionFactory
import com.xstreaming.stream.UnavailableStreamSession

/**
 * Owned by S5. Replace the stub with a factory for xCloud / xHome sessions
 * built on the existing xcloud/XcloudWebRtcClient.kt; keep the signature.
 */
object XcloudStreamModule {
    fun create(@Suppress("UNUSED_PARAMETER") container: AppContainer): StreamSessionFactory =
        StreamSessionFactory { request -> UnavailableStreamSession(request) }
}
