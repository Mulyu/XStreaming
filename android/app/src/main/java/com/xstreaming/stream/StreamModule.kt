package com.xstreaming.stream

import com.xstreaming.app.AppContainer
import com.xstreaming.stream.gfn.GfnStreamModule
import com.xstreaming.stream.xcloud.XcloudStreamModule

/**
 * Owned by S0; stable. Routes each request to the session implementation
 * owned by S5 (xcloud) or S6 (gfn), so neither touches this file.
 */
object StreamModule {
    fun create(container: AppContainer): StreamSessionFactory {
        val xcloud = XcloudStreamModule.create(container)
        val gfn = GfnStreamModule.create(container)
        return StreamSessionFactory { request ->
            when (request) {
                is StreamRequest.XcloudCloud, is StreamRequest.XcloudHome -> xcloud.create(request)
                is StreamRequest.Gfn -> gfn.create(request)
            }
        }
    }
}
