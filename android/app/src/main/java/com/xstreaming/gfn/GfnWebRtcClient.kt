package com.xstreaming.gfn

import com.xstreaming.core.diag.Diagnostics
import org.webrtc.AddIceObserver
import org.webrtc.AudioSource
import org.webrtc.AudioTrack
import org.webrtc.DataChannel
import org.webrtc.IceCandidate
import org.webrtc.MediaConstraints
import org.webrtc.MediaStream
import org.webrtc.PeerConnection
import org.webrtc.PeerConnectionFactory
import org.webrtc.RtpReceiver
import org.webrtc.RtpTransceiver
import org.webrtc.SdpObserver
import org.webrtc.SessionDescription
import org.webrtc.VideoTrack
import java.nio.ByteBuffer
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledExecutorService
import java.util.concurrent.TimeUnit

/**
 * GeForce NOW WebRTC streaming client -- a Kotlin port of
 * features/gfn-session/lib/webrtcClient.ts for org.webrtc directly (no
 * react-native-webrtc / RN bridge in this class at all). Given a ready
 * CloudMatch session (still resolved in JS -- session.ts's own CloudMatch
 * REST polling is a separate concern from the WebRTC layer and is not
 * ported here), it connects the nvst signaling socket, answers the server's
 * WebRTC offer (with the nvstSdp blob), trickles ICE, surfaces the remote
 * video/audio tracks, and -- once the input handshake arrives -- sends
 * gamepad/mouse/keyboard state over the input data channels.
 *
 * Not yet carried over from the TS version: the 3-tier escalating "no offer
 * yet" watchdog (collapsed here to one 15s check) and wiring the remote
 * VideoTrack into a renderer (RTCFsrVideoView) -- the latter is a separate,
 * deliberately-not-yet-made decision about how a native view attaches to a
 * track created outside react-native-webrtc's own registry; onTrack below
 * still reports the track so that wiring can be added without touching this
 * class again.
 */

data class GfnIceServerInfo(val urls: List<String>, val username: String? = null, val credential: String? = null)

data class GfnStreamSettingsInfo(
    val resolution: String,
    val fps: Int,
    val maxBitrateMbps: Double,
    val codec: String, // "H264" | "H265" | "AV1"
)

data class GfnSessionInfo(
    val sessionId: String,
    val signalingUrl: String,
    val iceServers: List<GfnIceServerInfo>,
    val settings: GfnStreamSettingsInfo,
)

enum class GfnConnectionState {
    CONNECTING,
    SIGNALING,
    NEGOTIATING,
    CONNECTED,
    DISCONNECTED,
    FAILED,
}

private const val DEFAULT_PARTIAL_RELIABLE_MS = 30
private const val OFFER_WAIT_MS = 15_000L
// Connected + XInput-style bitmap for controller 0 (bit 0 | bit 8).
private const val CONTROLLER0_BITMAP = 0x0101

private fun parseResolution(input: String): Pair<Int, Int> {
    val parts = input.split("x")
    val width = parts.getOrNull(0)?.toIntOrNull()
    val height = parts.getOrNull(1)?.toIntOrNull()
    if (width == null || height == null || width <= 0 || height <= 0) {
        return 1920 to 1080
    }
    return width to height
}

// SdpObserver has four callbacks; most call sites only care about one of
// them. Delegate the rest to this no-op so each use site reads like the
// corresponding single `await` in the TS version.
private object NoopSdpObserver : SdpObserver {
    override fun onCreateSuccess(sdp: SessionDescription) {}
    override fun onSetSuccess() {}
    override fun onCreateFailure(error: String?) {}
    override fun onSetFailure(error: String?) {}
}

class GfnWebRtcClient(
    private val session: GfnSessionInfo,
    private val factory: PeerConnectionFactory,
    private val onTrack: (VideoTrack?, AudioTrack?) -> Unit = { _, _ -> },
    private val onState: (GfnConnectionState, String?) -> Unit = { _, _ -> },
    private val onMicAvailable: () -> Unit = {},
    /** A timer warning the server sent on one of its data channels (session limit, idle timeout). */
    private val onTimerNotification: (GfnTimerNotification) -> Unit = {},
) {
    private var pc: PeerConnection? = null
    // The data channels the server opened itself (its control channel) and the stats channel: only
    // read to log what the server sends and to catch its timer warnings. Held so they are not collected.
    private val serverChannels = java.util.concurrent.CopyOnWriteArrayList<DataChannel>()
    private val controlLog = GfnControlMessageLog()
    private val signaling = GfnSignalingClient(session.signalingUrl, session.sessionId)
    private var reliableInput: DataChannel? = null
    private var partiallyReliableInput: DataChannel? = null
    private val encoder = GfnInputEncoder()
    @Volatile private var inputReady = false
    private var answerSent = false
    @Volatile private var disposed = false
    private var partialReliableThresholdMs = DEFAULT_PARTIAL_RELIABLE_MS
    // Both queues, answerSent and the flush are touched from the signaling and the
    // WebRTC threads: every check-and-queue and the flush take [iceLock], so a candidate
    // can neither be queued after the flush nor lost between toList() and clear().
    private val iceLock = Any()
    private val queuedLocalIce = mutableListOf<GfnIceCandidate>()
    private val queuedRemoteIce = mutableListOf<GfnIceCandidate>()

    // The mids of the offer's m-lines, to name the m-line of a candidate that has no sdpMid.
    // Set at the start of handleOffer, before any candidate can be flushed.
    @Volatile private var offerMids: List<String?> = emptyList()

    // Transceiver the server offered for receiving our microphone, if any.
    private var micTransceiver: RtpTransceiver? = null
    private var micSource: AudioSource? = null
    private var micTrack: AudioTrack? = null

    private var heartbeat: ScheduledExecutorService? = null
    private var offerWatchdog: ScheduledExecutorService? = null

    private fun setState(state: GfnConnectionState, detail: String? = null) {
        onState(state, detail)
    }

    // org.webrtc's PeerConnection.Observer/SdpObserver callbacks fire later,
    // asynchronously, on WebRTC's own native-managed threads -- unlike the
    // TS version's await chain, where every step after setRemoteDescription/
    // createAnswer/setLocalDescription runs inside the SAME async function
    // and is covered by its single call-site `.catch()`, each callback here
    // is its own separate entry point, reached only through a try/catch
    // wrapped around the *call that registers* it, not around what it later
    // does. An exception thrown inside one of these bodies (e.g. a
    // malformed/unexpected SDP from an edge-case session) would otherwise
    // escape uncaught across the JNI boundary and crash the whole app --
    // confirmed as the cause of a real crash right at negotiation/track-
    // attach time (exactly when a game would start). Every
    // PeerConnection.Observer/SdpObserver callback in this file routes
    // through this instead, so any such exception becomes a normal FAILED
    // state (like the TS version's catch) rather than a fatal crash.
    private inline fun safeCallback(where: String, action: () -> Unit) {
        try {
            action()
        } catch (e: Exception) {
            // The fallback itself must not be able to escape either -- a
            // throwing onState implementation here would otherwise crash
            // exactly as before this function existed.
            try {
                setState(GfnConnectionState.FAILED, "$where crashed: ${e.message}")
            } catch (ignored: Exception) {
            }
        }
    }

    fun connect() {
        setState(GfnConnectionState.SIGNALING)
        signaling.onEvent { event -> handleSignalingEvent(event) }
        signaling.connect()
    }

    private fun handleSignalingEvent(event: GfnSignalingEvent) {
        if (disposed) {
            return
        }
        when (event) {
            is GfnSignalingEvent.Connected -> {
                setState(GfnConnectionState.SIGNALING, "signaling connected")
                armOfferWatchdog()
            }
            is GfnSignalingEvent.Offer -> {
                clearOfferWatchdog()
                Diagnostics.trace(
                    "gfn",
                    "signaling: offer received ${event.sdp.length}B video=${videoCodecOrder(event.sdp).joinToString(",")}",
                )
                try {
                    handleOffer(event.sdp)
                } catch (e: Exception) {
                    setState(GfnConnectionState.FAILED, "offer handling failed: ${e.message}")
                }
            }
            is GfnSignalingEvent.RemoteIce -> addRemoteCandidate(event.candidate)
            is GfnSignalingEvent.Disconnected -> setState(GfnConnectionState.DISCONNECTED, event.reason)
            is GfnSignalingEvent.Error -> setState(GfnConnectionState.FAILED, event.message)
        }
    }

    // The server sends the offer right after sign-in. If nothing arrives,
    // say so -- collapsed from the TS version's 3-tier escalating watchdog
    // (which also dumped the session's own diagnostics strings, not carried
    // over here) to a single check.
    private fun armOfferWatchdog() {
        clearOfferWatchdog()
        val executor = Executors.newSingleThreadScheduledExecutor()
        offerWatchdog = executor
        executor.schedule(
            {
                if (!disposed && pc == null) {
                    setState(GfnConnectionState.SIGNALING, "no offer after ${OFFER_WAIT_MS / 1000}s")
                }
            },
            OFFER_WAIT_MS,
            TimeUnit.MILLISECONDS,
        )
    }

    private fun clearOfferWatchdog() {
        offerWatchdog?.shutdownNow()
        offerWatchdog = null
    }

    private fun handleOffer(offerSdp: String) {
        offerMids = parseSdpMedia(offerSdp).map { it.mid }
        setState(GfnConnectionState.NEGOTIATING)
        Regex("a=ri\\.partialReliableThresholdMs:(\\d+)").find(offerSdp)?.let {
            partialReliableThresholdMs = it.groupValues[1].toIntOrNull() ?: partialReliableThresholdMs
        }

        val iceServers = session.iceServers.map { s ->
            PeerConnection.IceServer.builder(s.urls)
                .setUsername(s.username ?: "")
                .setPassword(s.credential ?: "")
                .createIceServer()
        }
        val rtcConfig = PeerConnection.RTCConfiguration(iceServers).apply {
            bundlePolicy = PeerConnection.BundlePolicy.MAXBUNDLE
            rtcpMuxPolicy = PeerConnection.RtcpMuxPolicy.REQUIRE
            sdpSemantics = PeerConnection.SdpSemantics.UNIFIED_PLAN
        }

        val observer = object : PeerConnection.Observer {
            override fun onIceCandidate(candidate: IceCandidate) {
                safeCallback("onIceCandidate") {
                    val c = GfnIceCandidate(candidate.sdp, candidate.sdpMid, candidate.sdpMLineIndex, null)
                    val queued = synchronized(iceLock) {
                        if (!answerSent) {
                            queuedLocalIce.add(c)
                            true
                        } else {
                            false
                        }
                    }
                    if (!queued) signaling.sendIceCandidate(c)
                }
            }

            override fun onAddTrack(receiver: RtpReceiver, mediaStreams: Array<out MediaStream>) {
                safeCallback("onAddTrack") {
                    when (val track = receiver.track()) {
                        is VideoTrack -> onTrack(track, null)
                        is AudioTrack -> onTrack(null, track)
                        else -> {}
                    }
                }
            }

            override fun onConnectionChange(newState: PeerConnection.PeerConnectionState) {
                safeCallback("onConnectionChange") {
                    when (newState) {
                        PeerConnection.PeerConnectionState.CONNECTED -> setState(GfnConnectionState.CONNECTED)
                        PeerConnection.PeerConnectionState.FAILED -> setState(GfnConnectionState.FAILED, "peer connection failed")
                        PeerConnection.PeerConnectionState.DISCONNECTED -> setState(GfnConnectionState.DISCONNECTED, "peer disconnected")
                        else -> {}
                    }
                }
            }

            override fun onSignalingChange(newState: PeerConnection.SignalingState) {}
            override fun onIceConnectionChange(newState: PeerConnection.IceConnectionState) {}
            override fun onIceConnectionReceivingChange(receiving: Boolean) {}
            override fun onIceGatheringChange(newState: PeerConnection.IceGatheringState) {}
            override fun onIceCandidatesRemoved(candidates: Array<out IceCandidate>) {}
            override fun onAddStream(stream: MediaStream) {}
            override fun onRemoveStream(stream: MediaStream) {}
            override fun onDataChannel(dataChannel: DataChannel) {
                // Never fail the stream over a channel we only listen to.
                try {
                    Diagnostics.log("gfn", "datachannel: remote channel label=${dataChannel.label()} state=${dataChannel.state()}")
                    watchServerChannel(dataChannel)
                } catch (e: Exception) {
                    Diagnostics.logError("gfn: remote data channel", e)
                }
            }
            override fun onRenegotiationNeeded() {}
        }

        Diagnostics.trace("gfn", "peerconnection: creating (ice servers=${iceServers.size})")
        val connection = factory.createPeerConnection(rtcConfig, observer)
        if (connection == null) {
            setState(GfnConnectionState.FAILED, "createPeerConnection returned null")
            return
        }
        pc = connection

        createDataChannels(connection)

        Diagnostics.trace("gfn", "peerconnection: setting the remote description")
        connection.setRemoteDescription(
            object : SdpObserver by NoopSdpObserver {
                override fun onSetSuccess() {
                    Diagnostics.trace("gfn", "peerconnection: remote description set")
                    safeCallback("setRemoteDescription.onSetSuccess") {
                        prepareMicTransceiver(connection, offerSdp)
                        answerOffer(connection)
                    }
                }

                override fun onSetFailure(error: String?) {
                    safeCallback("setRemoteDescription.onSetFailure") {
                        setState(GfnConnectionState.FAILED, "setRemoteDescription failed: $error")
                    }
                }
            },
            SessionDescription(SessionDescription.Type.OFFER, offerSdp),
        )
    }

    // Match the encoder settings this session was actually requested with
    // (CloudMatch was told the same resolution/fps/bitrate/codec) rather than
    // an independent, possibly-stale hardcoded copy.
    private fun answerOffer(connection: PeerConnection) {
        val maxBitrateKbps = Math.round(session.settings.maxBitrateMbps * 1000).toInt()
        connection.createAnswer(
            object : SdpObserver by NoopSdpObserver {
                override fun onCreateSuccess(answer: SessionDescription) {
                    safeCallback("createAnswer.onCreateSuccess") {
                        // createAnswer() has no codec preference of its own -- force
                        // the codec actually asked for so negotiation can't land on
                        // one that needs a slow software decode path under load.
                        var sdp = preferVideoCodec(answer.description, session.settings.codec)
                        // The asked-for codec missing from the answer: H.264 (hardware) beats
                        // whatever the offer happened to list first.
                        if (videoCodecOrder(sdp).firstOrNull()?.equals(session.settings.codec, ignoreCase = true) != true) {
                            sdp = preferVideoCodec(sdp, "H264")
                        }
                        Diagnostics.trace(
                            "gfn",
                            "peerconnection: answer created video=${videoCodecOrder(sdp).joinToString(",")}",
                        )
                        // Match the official web client: "b=AS:<kbps>" + "stereo=1".
                        sdp = mungeAnswerSdp(sdp, maxBitrateKbps)
                        val finalDescription = SessionDescription(SessionDescription.Type.ANSWER, sdp)
                        connection.setLocalDescription(
                            object : SdpObserver by NoopSdpObserver {
                                override fun onSetSuccess() {
                                    safeCallback("setLocalDescription.onSetSuccess") {
                                        finishAnswer(connection, sdp, maxBitrateKbps)
                                    }
                                }

                                override fun onSetFailure(error: String?) {
                                    safeCallback("setLocalDescription.onSetFailure") {
                                        setState(GfnConnectionState.FAILED, "setLocalDescription failed: $error")
                                    }
                                }
                            },
                            finalDescription,
                        )
                    }
                }

                override fun onCreateFailure(error: String?) {
                    safeCallback("createAnswer.onCreateFailure") {
                        setState(GfnConnectionState.FAILED, "createAnswer failed: $error")
                    }
                }
            },
            MediaConstraints(),
        )
    }

    private fun finishAnswer(connection: PeerConnection, fallbackSdp: String, maxBitrateKbps: Int) {
        val finalSdp = connection.localDescription?.description ?: fallbackSdp
        val credentials = extractIceCredentials(finalSdp)
        val (width, height) = parseResolution(session.settings.resolution)
        val nvstSdp = buildNvstSdp(
            NvstParams(
                width = width,
                height = height,
                fps = session.settings.fps,
                maxBitrateKbps = maxBitrateKbps,
                partialReliableThresholdMs = partialReliableThresholdMs,
                codec = session.settings.codec,
                credentials = credentials,
            ),
        )

        signaling.sendAnswer(GfnAnswer(finalSdp, nvstSdp))
        Diagnostics.trace("gfn", "signaling: answer sent ${finalSdp.length}B nvst=${nvstSdp.length}B")

        // Flush candidates queued in both directions.
        val localQueued: List<GfnIceCandidate>
        val remoteQueued: List<GfnIceCandidate>
        synchronized(iceLock) {
            answerSent = true
            localQueued = queuedLocalIce.toList()
            queuedLocalIce.clear()
            remoteQueued = queuedRemoteIce.toList()
            queuedRemoteIce.clear()
        }
        localQueued.forEach { signaling.sendIceCandidate(it) }
        remoteQueued.forEach { addRemoteCandidateNow(it) }
    }

    // Locate the audio line the server offers for our microphone and make
    // the answer send on it (recvonly -> sendonly). Done between
    // setRemoteDescription and createAnswer, like the official client, so no
    // renegotiation is needed.
    private fun prepareMicTransceiver(connection: PeerConnection, offerSdp: String) {
        val media = parseSdpMedia(offerSdp)
        val section = findMicSection(media) ?: return
        val transceivers = connection.transceivers
        val transceiver = transceivers.firstOrNull { section.mid != null && it.mid == section.mid }
            ?: transceivers.getOrNull(section.index)
            ?: return
        try {
            transceiver.direction = if (section.direction == SdpDirection.INACTIVE) {
                RtpTransceiver.RtpTransceiverDirection.SEND_ONLY
            } else {
                RtpTransceiver.RtpTransceiverDirection.SEND_RECV
            }
            micTransceiver = transceiver
            onMicAvailable()
        } catch (e: Exception) {
            // Matches the TS version's own best-effort catch.
        }
    }

    // True when the server offered a microphone line this session.
    val micAvailable: Boolean
        get() = micTransceiver != null

    // True while a microphone track is attached and sending.
    val micSending: Boolean
        get() = micTrack != null

    // Start sending the microphone. Returns false (never throws) when the
    // server offered no mic line or capture fails. Unlike the TS version,
    // there is no getUserMedia() permission prompt here -- RECORD_AUDIO must
    // already be granted by the time this is called.
    fun startMic(): Boolean {
        val sender = micTransceiver?.sender ?: return false
        if (disposed) {
            return false
        }
        if (micTrack != null) {
            micTrack?.setEnabled(true)
            com.xstreaming.gfn.GfnWebRtcFactory.setMicrophoneMute(false)
            return true
        }
        try {
            val constraints = MediaConstraints().apply {
                mandatory.add(MediaConstraints.KeyValuePair("googEchoCancellation", "true"))
                optional.add(MediaConstraints.KeyValuePair("googNoiseSuppression", "false"))
                optional.add(MediaConstraints.KeyValuePair("googAutoGainControl", "false"))
            }
            val source = factory.createAudioSource(constraints)
            val track = factory.createAudioTrack("gfn_mic", source)
            track.setEnabled(true)
            sender.setTrack(track, false)
            com.xstreaming.gfn.GfnWebRtcFactory.setMicrophoneMute(false)
            micSource = source
            micTrack = track
            return true
        } catch (e: Exception) {
            return false
        }
    }

    fun stopMic() {
        val track = micTrack
        val source = micSource
        // Silence first: nothing may reach the network or the recorder once the user turned the mic off.
        runCatching { track?.setEnabled(false) }
        com.xstreaming.gfn.GfnWebRtcFactory.setMicrophoneMute(true)
        micTrack = null
        micSource = null
        try {
            micTransceiver?.sender?.setTrack(null, false)
        } catch (e: Exception) {
        }
        try {
            track?.dispose()
        } catch (e: Exception) {
        }
        try {
            source?.dispose()
        } catch (e: Exception) {
        }
    }

    private fun createDataChannels(connection: PeerConnection) {
        // Stats channel (server -> client): unreliable. The TS version never used it, only opened
        // it because the server's own m-line count expects it. It is listened to now so a device
        // log shows what the server sends on it (sampled, see GfnControlMessageLog).
        val stats = connection.createDataChannel("stats_channel", DataChannel.Init().apply { ordered = false; maxRetransmits = 0 })
        try {
            watchServerChannel(stats)
        } catch (e: Exception) {
            Diagnostics.logError("gfn: stats channel", e)
        }

        // Reliable input channel -- the server's input handshake arrives here.
        val reliable = connection.createDataChannel("input_channel_v1", DataChannel.Init().apply { ordered = true })
        reliable.registerObserver(
            object : DataChannel.Observer {
                override fun onBufferedAmountChange(previousAmount: Long) {}
                override fun onStateChange() {}
                override fun onMessage(buffer: DataChannel.Buffer) {
                    safeCallback("inputChannel.onMessage") {
                        val bytes = ByteArray(buffer.data.remaining())
                        buffer.data.get(bytes)
                        onInputChannelMessage(bytes)
                    }
                }
            },
        )
        reliableInput = reliable

        // Partially reliable input channel -- lower latency for gamepad.
        // org.webrtc's DataChannel.Init names this field maxRetransmitTimeMs,
        // not maxPacketLifeTime (the WebRTC spec's own name for it, and what
        // the JS/react-native-webrtc binding this was ported from calls it).
        val pr = connection.createDataChannel(
            "input_channel_partially_reliable",
            DataChannel.Init().apply { ordered = false; maxRetransmitTimeMs = partialReliableThresholdMs },
        )
        partiallyReliableInput = pr
    }

    private fun watchServerChannel(channel: DataChannel) {
        serverChannels.add(channel)
        val label = channel.label()
        channel.registerObserver(
            object : DataChannel.Observer {
                override fun onBufferedAmountChange(previousAmount: Long) {}
                override fun onStateChange() {
                    try {
                        Diagnostics.log("gfn", "datachannel: $label state=${channel.state()}")
                    } catch (e: Exception) {
                    }
                }

                override fun onMessage(buffer: DataChannel.Buffer) {
                    // Parsing must never take the stream down, so this does not use safeCallback.
                    try {
                        val bytes = ByteArray(buffer.data.remaining())
                        buffer.data.get(bytes)
                        onServerChannelMessage(label, bytes)
                    } catch (e: Exception) {
                        Diagnostics.logError("gfn: $label message", e)
                    }
                }
            },
        )
    }

    private fun onServerChannelMessage(label: String, bytes: ByteArray) {
        val text = GfnControlMessages.decodeText(bytes)
        if (controlLog.shouldLog(label, text)) {
            Diagnostics.log("gfn", "control: " + GfnControlMessages.describe(label, bytes, text))
        }
        val notification = text?.let { GfnTimerNotification.parse(it) } ?: return
        Diagnostics.log("gfn", "control: timer code=${notification.code} kind=${notification.kind} secondsLeft=${notification.secondsLeft}")
        if (notification.kind == null) return
        onTimerNotification(notification)
    }

    private fun onInputChannelMessage(bytes: ByteArray) {
        if (inputReady) {
            // Post-handshake messages are haptics; ignored for now.
            return
        }
        val version = parseInputHandshake(bytes) ?: return
        GfnInputClock.start()
        encoder.setProtocolVersion(version)
        inputReady = true
        Diagnostics.log("gfn", "input: handshake protocol=$version")
        startInputHeartbeat()
    }

    private fun startInputHeartbeat() {
        stopInputHeartbeat()
        val executor = Executors.newSingleThreadScheduledExecutor()
        heartbeat = executor
        executor.scheduleWithFixedDelay(
            {
                if (reliableInput?.state() == DataChannel.State.OPEN) {
                    try {
                        sendOnChannel(reliableInput, encoder.encodeHeartbeat())
                    } catch (e: Exception) {
                    }
                }
            },
            1,
            1,
            TimeUnit.SECONDS,
        )
    }

    private fun stopInputHeartbeat() {
        heartbeat?.shutdownNow()
        heartbeat = null
    }

    private fun sendOnChannel(channel: DataChannel?, bytes: ByteArray) {
        channel?.send(DataChannel.Buffer(ByteBuffer.wrap(bytes), true))
    }

    // Send a controller state snapshot. Safe to call before input is ready (no-op).
    fun sendGamepad(input: GamepadInput) {
        if (!inputReady) {
            return
        }
        val usePr = partiallyReliableInput?.state() == DataChannel.State.OPEN
        val channel = if (usePr) partiallyReliableInput else reliableInput
        if (channel?.state() != DataChannel.State.OPEN) {
            return
        }
        try {
            sendOnChannel(channel, encoder.encodeGamepadState(input, CONTROLLER0_BITMAP, usePr))
        } catch (e: Exception) {
        }
    }

    // Mouse move (relative delta, in pixels). Prefers the partially-reliable
    // channel like gamepad state -- a dropped move is imperceptible, unlike a
    // dropped click, so it doesn't need the reliable channel's guarantees.
    fun sendMouseMove(dx: Int, dy: Int) {
        if (!inputReady) {
            return
        }
        val usePr = partiallyReliableInput?.state() == DataChannel.State.OPEN
        val channel = if (usePr) partiallyReliableInput else reliableInput
        if (channel?.state() != DataChannel.State.OPEN) {
            return
        }
        try {
            sendOnChannel(channel, encoder.encodeMouseMove(dx, dy))
        } catch (e: Exception) {
        }
    }

    // Absolute pointer position (touch tap/drag emulation). x/y are
    // normalized 0..1 within the video viewport.
    fun sendMouseAbsolute(normalizedX: Float, normalizedY: Float, reliable: Boolean = false) {
        if (!inputReady) {
            return
        }
        val usePr = !reliable && partiallyReliableInput?.state() == DataChannel.State.OPEN
        val channel = if (usePr) partiallyReliableInput else reliableInput
        if (channel?.state() != DataChannel.State.OPEN) {
            return
        }
        val extent = 65535
        val x = (normalizedX * extent).let { Math.round(it) }.coerceIn(0, extent)
        val y = (normalizedY * extent).let { Math.round(it) }.coerceIn(0, extent)
        try {
            sendOnChannel(channel, encoder.encodeMouseAbsolute(x, y, extent, extent))
        } catch (e: Exception) {
        }
    }

    // Mouse buttons and wheel always go over the reliable channel -- unlike
    // move deltas, dropping one of these leaves a button stuck down or a
    // click that never registers.
    fun sendMouseButtonDown(button: Int) {
        if (!inputReady || reliableInput?.state() != DataChannel.State.OPEN) {
            return
        }
        try {
            sendOnChannel(reliableInput, encoder.encodeMouseButtonDown(button))
        } catch (e: Exception) {
        }
    }

    fun sendMouseButtonUp(button: Int) {
        if (!inputReady || reliableInput?.state() != DataChannel.State.OPEN) {
            return
        }
        try {
            sendOnChannel(reliableInput, encoder.encodeMouseButtonUp(button))
        } catch (e: Exception) {
        }
    }

    fun sendMouseWheel(delta: Int, horizontal: Int = 0) {
        if (!inputReady || reliableInput?.state() != DataChannel.State.OPEN) {
            return
        }
        try {
            sendOnChannel(reliableInput, encoder.encodeMouseWheel(delta, horizontal))
        } catch (e: Exception) {
        }
    }

    // Keyboard, like mouse buttons, always goes over the reliable channel.
    fun sendKeyDown(virtualKey: Int, modifiers: Int) {
        if (!inputReady || reliableInput?.state() != DataChannel.State.OPEN) {
            return
        }
        try {
            sendOnChannel(reliableInput, encoder.encodeKeyDown(virtualKey, modifiers))
        } catch (e: Exception) {
        }
    }

    fun sendKeyUp(virtualKey: Int, modifiers: Int) {
        if (!inputReady || reliableInput?.state() != DataChannel.State.OPEN) {
            return
        }
        try {
            sendOnChannel(reliableInput, encoder.encodeKeyUp(virtualKey, modifiers))
        } catch (e: Exception) {
        }
    }

    private fun addRemoteCandidate(candidate: GfnIceCandidate) {
        val queued = synchronized(iceLock) {
            val connection = pc
            if (connection == null || connection.remoteDescription == null) {
                queuedRemoteIce.add(candidate)
                true
            } else {
                false
            }
        }
        if (!queued) addRemoteCandidateNow(candidate)
    }

    private fun addRemoteCandidateNow(candidate: GfnIceCandidate) {
        val connection = pc ?: return
        // The same text goes to the log and to native code: no "a=" prefix, no line end.
        val text = candidate.candidate.trim().removePrefix("a=").trim()
        // An empty candidate is the end-of-candidates marker, not something to add.
        if (text.isEmpty()) {
            Diagnostics.trace("gfn", "peerconnection: end of remote candidates")
            return
        }
        // Written before the native call: a crash inside it must leave this line behind.
        val index = candidate.sdpMLineIndex ?: 0
        val mid = resolveCandidateMid(candidate.sdpMid, index, offerMids)
        Diagnostics.trace("gfn", "peerconnection: add remote candidate ${describeIceCandidate(text)} mid=${candidate.sdpMid} -> \"$mid\" index=$index")
        try {
            // The observer overload, as react-native-webrtc used. The plain
            // addIceCandidate(IceCandidate) one aborted the process (SIGABRT inside
            // libjingle_peerconnection_so, right after the answer was sent) on the
            // first candidate GFN sent; this one reports a bad candidate instead.
            connection.addIceCandidate(
                IceCandidate(mid, index, text),
                object : AddIceObserver {
                    override fun onAddSuccess() = Unit

                    override fun onAddFailure(error: String?) {
                        Diagnostics.trace("gfn", "peerconnection: remote candidate rejected: $error")
                    }
                },
            )
        } catch (e: Exception) {
            Diagnostics.trace("gfn", "peerconnection: adding a remote candidate threw ${e.javaClass.simpleName}")
        }
    }

    // Expose the peer connection's WebRTC stats for the performance overlay.
    // Calls back with null before the connection exists.
    fun getStats(callback: (org.webrtc.RTCStatsReport?) -> Unit) {
        val connection = pc
        if (connection == null) {
            callback(null)
            return
        }
        connection.getStats { report -> callback(report) }
    }

    fun dispose() {
        Diagnostics.trace("gfn", "peerconnection: dispose")
        disposed = true
        clearOfferWatchdog()
        stopMic()
        micTransceiver = null
        stopInputHeartbeat()
        signaling.disconnect()
        try {
            reliableInput?.close()
        } catch (e: Exception) {
        }
        try {
            partiallyReliableInput?.close()
        } catch (e: Exception) {
        }
        for (channel in serverChannels) {
            try {
                channel.unregisterObserver()
                channel.close()
            } catch (e: Exception) {
            }
        }
        serverChannels.clear()
        try {
            pc?.close()
        } catch (e: Exception) {
        }
        pc = null
    }
}
