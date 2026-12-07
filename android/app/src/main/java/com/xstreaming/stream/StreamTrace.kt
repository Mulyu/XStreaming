package com.xstreaming.stream

import com.xstreaming.core.diag.Diagnostics

/**
 * One-line, secret-free descriptions of a stream session's steps for the app log
 * (Settings > Others > Download logs): which kind of stream, and every state it
 * goes through. A process that dies in a native call leaves the last line here
 * as the place it got to.
 */
object StreamTrace {
    fun kind(request: StreamRequest): String = when (request) {
        is StreamRequest.Gfn -> "gfn"
        is StreamRequest.XcloudCloud -> "xcloud-cloud"
        is StreamRequest.XcloudHome -> "xcloud-home"
    }

    fun describe(state: StreamState): String = when (state) {
        StreamState.Idle -> "idle"
        is StreamState.Queued -> "queued position=${state.position ?: "?"}"
        is StreamState.Connecting -> "connecting ${state.phase.name.lowercase()}"
        StreamState.Streaming -> "streaming"
        is StreamState.Ended -> "ended" + (state.reason?.let { ": $it" }.orEmpty())
        is StreamState.Failed -> "failed (retryable=${state.retryable}): ${state.message}"
    }

    fun step(request: StreamRequest, message: String) = Diagnostics.trace(kind(request), message)
}
