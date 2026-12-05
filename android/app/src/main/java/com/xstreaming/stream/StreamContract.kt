package com.xstreaming.stream

import android.net.Uri
import com.xstreaming.input.GamepadFrame
import com.xstreaming.input.KeyInput
import com.xstreaming.input.PointerInput
import kotlinx.coroutines.flow.StateFlow
import org.webrtc.VideoSink

/**
 * Contract between the session streams (S5 xcloud, S6 gfn) and the stream
 * screen (S7). S7 only ever sees [StreamSession]; it never imports
 * stream.xcloud or stream.gfn. Add members with defaults; don't break callers.
 */
sealed class StreamRequest {
    abstract val title: String

    /** xCloud cloud gaming. RN route: NativeStream {streamType: 'cloud', sessionId}. */
    data class XcloudCloud(
        val titleId: String,
        override val title: String,
        val posterUrl: String? = null,
    ) : StreamRequest()

    /** Xbox console streaming. RN route: NativeStream {streamType: 'home', sessionId}. */
    data class XcloudHome(
        val serverId: String,
        override val title: String,
    ) : StreamRequest()

    /** GeForce NOW. RN route: NativeStream {streamType: 'gfn', appId}. */
    data class Gfn(
        val appId: String,
        override val title: String,
    ) : StreamRequest()

    /** Navigation route query string ("kind=...&id=...&title=..."), see [fromArgs]. */
    fun toQuery(): String {
        val (kind, id, extra) = when (this) {
            is XcloudCloud -> Triple(KIND_CLOUD, titleId, posterUrl)
            is XcloudHome -> Triple(KIND_HOME, serverId, null)
            is Gfn -> Triple(KIND_GFN, appId, null)
        }
        return "kind=$kind&id=${Uri.encode(id)}&title=${Uri.encode(title)}" +
            (extra?.let { "&extra=${Uri.encode(it)}" } ?: "")
    }

    companion object {
        const val KIND_CLOUD = "cloud"
        const val KIND_HOME = "home"
        const val KIND_GFN = "gfn"

        fun fromArgs(kind: String?, id: String?, title: String?, extra: String?): StreamRequest? {
            if (id.isNullOrEmpty()) return null
            val name = title.orEmpty()
            return when (kind) {
                KIND_CLOUD -> XcloudCloud(id, name, extra?.takeIf { it.isNotEmpty() })
                KIND_HOME -> XcloudHome(id, name)
                KIND_GFN -> Gfn(id, name)
                else -> null
            }
        }
    }
}

sealed class StreamState {
    object Idle : StreamState()

    /** Waiting in a service queue (GFN, or xCloud provisioning). */
    data class Queued(val position: Int?, val etaSeconds: Int? = null) : StreamState()

    /** Handshake in progress; [phase] drives StreamHandshakeOverlay. */
    data class Connecting(val phase: ConnectPhase) : StreamState()

    object Streaming : StreamState()

    data class Ended(val reason: String? = null) : StreamState()

    data class Failed(val message: String, val retryable: Boolean = true) : StreamState()
}

enum class ConnectPhase { AUTHENTICATING, PROVISIONING, SIGNALING, ICE, WAITING_FOR_VIDEO }

data class StreamStats(
    val widthPx: Int = 0,
    val heightPx: Int = 0,
    val fps: Double = 0.0,
    val bitrateKbps: Double = 0.0,
    val rttMs: Double = 0.0,
    val packetLossPercent: Double = 0.0,
    val decodeMs: Double = 0.0,
)

interface StreamSession {
    val request: StreamRequest
    val state: StateFlow<StreamState>
    val stats: StateFlow<StreamStats?>

    /** Starts the session (auth, provisioning, signaling, WebRTC). Idempotent. */
    suspend fun start()

    /** Ends the session and releases WebRTC resources. Safe to call twice. */
    fun stop()

    fun attachVideo(sink: VideoSink)
    fun detachVideo(sink: VideoSink)

    fun sendGamepad(frame: GamepadFrame)
    fun sendKey(input: KeyInput) = Unit
    fun sendPointer(input: PointerInput) = Unit

    /** Rumble from the service, as (strongMotor, weakMotor) 0..1 per pad index. */
    val rumble: StateFlow<Map<Int, Pair<Float, Float>>>
}

fun interface StreamSessionFactory {
    fun create(request: StreamRequest): StreamSession
}
