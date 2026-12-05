package com.xstreaming.stream

import com.xstreaming.input.GamepadFrame
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.webrtc.VideoSink

/** Session that immediately fails; used by stubs until S5/S6 land. */
class UnavailableStreamSession(override val request: StreamRequest) : StreamSession {
    private val stateFlow = MutableStateFlow<StreamState>(StreamState.Idle)
    override val state: StateFlow<StreamState> = stateFlow
    override val stats: StateFlow<StreamStats?> = MutableStateFlow(null)
    override val rumble: StateFlow<Map<Int, Pair<Float, Float>>> = MutableStateFlow(emptyMap())

    override suspend fun start() {
        stateFlow.value = StreamState.Failed("Not migrated yet", retryable = false)
    }

    override fun stop() {
        stateFlow.value = StreamState.Ended()
    }

    override fun attachVideo(sink: VideoSink) = Unit
    override fun detachVideo(sink: VideoSink) = Unit
    override fun sendGamepad(frame: GamepadFrame) = Unit
}
