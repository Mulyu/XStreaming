package com.xstreaming.e2e

import com.xstreaming.auth.AuthRepository
import com.xstreaming.auth.GfnAccountState
import com.xstreaming.auth.StreamToken
import com.xstreaming.auth.XboxAccountState
import com.xstreaming.input.GamepadFrame
import com.xstreaming.stream.StreamRequest
import com.xstreaming.stream.StreamSession
import com.xstreaming.stream.StreamSessionFactory
import com.xstreaming.stream.StreamState
import com.xstreaming.stream.StreamStats
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.webrtc.VideoSink

/**
 * The signed-in state tests start from, with no sign-in flow behind it (the
 * real ones need a WebView or a device-code round trip). The Xbox user is
 * signed in with an active Game Pass; GFN is signed out. Change the flows or
 * [xcloud] in a test to cover other states.
 */
class FakeAuthRepository(
    var xcloud: StreamToken? = StreamToken(token = "stub-gs-token", baseUri = "https://$XCLOUD_STUB_HOST", market = "US"),
    var xhome: StreamToken? = null,
    var gfnToken: String? = null,
) : AuthRepository {
    override val xbox = MutableStateFlow<XboxAccountState>(XboxAccountState.SignedIn("StubGamer", gamePassActive = true))
    override val gfn = MutableStateFlow<GfnAccountState>(GfnAccountState.SignedOut)

    override suspend fun refreshXbox() = Result.success(Unit)
    override suspend fun xcloudStreamToken() = xcloud
    override suspend fun xhomeStreamToken() = xhome
    override suspend fun gfnAccessToken() = gfnToken
    override suspend fun signOutXbox() {
        xbox.value = XboxAccountState.SignedOut
    }

    override suspend fun signOutGfn() {
        gfn.value = GfnAccountState.SignedOut
    }
}

/** Never talks to WebRTC: sessions just sit in [StreamState.Streaming]. [created] lists what the app asked for. */
class FakeStreamSessionFactory : StreamSessionFactory {
    val created = mutableListOf<StreamRequest>()

    override fun create(request: StreamRequest): StreamSession {
        created.add(request)
        return FakeStreamSession(request)
    }
}

class FakeStreamSession(override val request: StreamRequest) : StreamSession {
    override val state = MutableStateFlow<StreamState>(StreamState.Streaming)
    override val stats: StateFlow<StreamStats?> = MutableStateFlow(null)
    override val rumble = MutableStateFlow<Map<Int, Pair<Float, Float>>>(emptyMap())

    val sentFrames = mutableListOf<GamepadFrame>()

    override suspend fun start() = Unit
    override fun stop() {
        state.value = StreamState.Ended()
    }

    override fun attachVideo(sink: VideoSink) = Unit
    override fun detachVideo(sink: VideoSink) = Unit
    override fun sendGamepad(frame: GamepadFrame) {
        sentFrames.add(frame)
    }
}
