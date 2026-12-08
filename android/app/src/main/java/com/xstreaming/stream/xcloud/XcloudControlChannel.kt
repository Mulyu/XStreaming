package com.xstreaming.stream.xcloud

import com.google.gson.JsonObject

/**
 * Port of lib/webrtc/Channel/Control.ts: the "control" data channel's JSON
 * messages (authorization, which pads are connected, keyframe requests).
 *
 * [send] writes one text frame and returns false when the channel is not
 * open; [schedule] runs a task later and returns a handle that cancels it.
 * All calls must come from one thread.
 */
class XcloudControlChannel(
    private val send: (String) -> Boolean,
    private val schedule: (delayMs: Long, task: () -> Unit) -> () -> Unit,
    private val coop: Boolean,
) {
    private var cancelGamepadSync: (() -> Unit)? = null
    private val coopPads = if (coop) COOP_PADS else 1

    /**
     * Control.ts start(), called once the message channel's handshake is
     * acked: authorize, then re-announce pad 0 (and 1 in co-op) as removed
     * and, 500 ms later, as added, so the console picks the pads up fresh.
     * The caller starts the input channel itself (Control.ts did it through
     * `_inputDriver.start()`).
     */
    fun start() {
        clearSync()
        sendControl(
            JsonObject().apply {
                addProperty("message", "authorizationRequest")
                addProperty("accessKey", ACCESS_KEY)
            },
        )
        sendGamepadChanged(0, added = false)
        for (i in 1 until coopPads) sendGamepadChanged(i, added = false)
        cancelGamepadSync = schedule(GAMEPAD_SYNC_DELAY_MS) {
            cancelGamepadSync = null
            sendGamepadChanged(0, added = true)
            for (i in 1 until coopPads) sendGamepadChanged(i, added = true)
        }
    }

    fun sendVideoKeyframeRequested(ifrRequested: Boolean = false) {
        sendControl(
            JsonObject().apply {
                addProperty("message", "videoKeyframeRequested")
                addProperty("ifrRequested", ifrRequested)
            },
        )
    }

    fun sendGamepadChanged(gamepadIndex: Int, added: Boolean) {
        sendControl(
            JsonObject().apply {
                addProperty("message", "gamepadChanged")
                addProperty("gamepadIndex", gamepadIndex)
                addProperty("wasAdded", added)
            },
        )
    }

    /** onClose() and destroy(): tell the console the pads are gone (a no-op once closed). */
    fun onClose() = removePads()

    fun destroy() = removePads()

    private fun removePads() {
        clearSync()
        sendGamepadChanged(0, added = false)
        for (i in 1 until coopPads) sendGamepadChanged(i, added = false)
    }

    private fun clearSync() {
        cancelGamepadSync?.invoke()
        cancelGamepadSync = null
    }

    private fun sendControl(message: JsonObject) {
        send(message.toString())
    }

    companion object {
        const val ACCESS_KEY = "4BDB3609-C1F1-4195-9B37-FEFF45DA8B8E"
        const val GAMEPAD_SYNC_DELAY_MS = 500L
        const val COOP_PADS = 4
    }
}
