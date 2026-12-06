package com.xstreaming.stream.xcloud

import com.google.gson.JsonObject
import com.xstreaming.stream.StreamPrompt
import java.util.concurrent.atomic.AtomicBoolean

/**
 * The stream screen's handleSystemUiEvent()/handleStreamingMessage() from
 * native-stream/index.tsx, minus the UI: turns message-channel targets into
 * [StreamPrompt]s and answers the ones the screen never needs to see.
 */
internal class XcloudSystemUi(
    private val emit: (StreamPrompt) -> Unit,
    /** True once the user asked to leave: every prompt is then cancelled at once. */
    private val exiting: () -> Boolean = { false },
) {
    fun onSystemUi(message: XcloudIncomingMessage): Boolean {
        if (message.target.isEmpty()) return false
        if (exiting()) {
            if (message.isTransaction) message.completion?.cancel()
            return true
        }
        val payload = message.payload.asObjectOrNull() ?: JsonObject()
        return when (message.target) {
            SHOW_MESSAGE_DIALOG -> {
                emit(messageDialog(message, payload))
                true
            }
            SHOW_GAME_TIME -> {
                gameTime(payload)?.let(emit)
                if (message.isTransaction) message.completion?.cancel()
                true
            }
            SHOW_VIRTUAL_KEYBOARD -> {
                emit(textInput(message, payload))
                true
            }
            else -> false
        }
    }

    /** Touch-control layout requests: xCloud's own touch layouts are not used, so decline them. */
    fun onMessage(message: XcloudIncomingMessage): Boolean {
        if (!message.target.startsWith(TOUCH_CONTROLS_SCOPE)) return false
        if (message.isTransaction) message.completion?.cancel()
        return true
    }

    private fun messageDialog(message: XcloudIncomingMessage, payload: JsonObject): StreamPrompt.MessageDialog {
        val buttons = (1..3).mapNotNull { n ->
            payload.string("CommandLabel$n")?.takeIf { it.isNotEmpty() }
                ?.let { StreamPrompt.MessageDialog.Button(it, n - 1) }
        }
        val defaultIndex = payload.int("DefaultIndex") ?: 0
        val responded = AtomicBoolean(false)
        // A dialog the service cancelled (SenderCancel) must not answer later.
        message.completion?.setOnRemoteCancellation { responded.set(true) }
        return StreamPrompt.MessageDialog(
            title = payload.string("TitleText").orEmpty(),
            content = payload.string("ContentText").orEmpty(),
            buttons = buttons,
            defaultIndex = defaultIndex,
            cancelIndex = payload.int("CancelIndex") ?: defaultIndex,
            respond = { result ->
                if (responded.compareAndSet(false, true) && message.isTransaction) {
                    message.completion?.complete(JsonObject().apply { addProperty("Result", result) }.toString())
                }
            },
        )
    }

    private fun textInput(message: XcloudIncomingMessage, payload: JsonObject): StreamPrompt.TextInput {
        val answered = AtomicBoolean(false)
        message.completion?.setOnRemoteCancellation { answered.set(true) }
        return StreamPrompt.TextInput(
            title = payload.string("TitleText").orEmpty(),
            description = payload.string("DescriptionText").orEmpty(),
            defaultText = payload.string("DefaultText").orEmpty(),
            maxLength = payload.int("MaxLength")?.takeIf { it > 0 },
            inputScope = payload.int("InputScope") ?: 0,
            submit = { text ->
                if (answered.compareAndSet(false, true) && message.isTransaction) {
                    if (text != null) {
                        message.completion?.complete(JsonObject().apply { addProperty("Text", text) }.toString())
                    } else {
                        message.completion?.cancel()
                    }
                }
            },
        )
    }

    companion object {
        const val SHOW_MESSAGE_DIALOG = "/streaming/systemUi/messages/ShowMessageDialog"
        const val SHOW_VIRTUAL_KEYBOARD = "/streaming/systemUi/messages/ShowVirtualKeyboard"
        const val SHOW_GAME_TIME = "/streaming/systemUi/messages/ShowGameTimeNotification"
        const val TOUCH_CONTROLS_SCOPE = "/streaming/touchcontrols"

        /** The system UIs the RN stream screen declares: 10, 19 and 42 (game time). */
        val SUPPORTED_SYSTEM_UIS = listOf(10, 19, 42)

        /** gameTime.ts parseGameTime(): {"SecondsLeft": 1800, "IsTimerActive": true}. */
        fun gameTime(payload: JsonObject): StreamPrompt.GameTime? {
            val seconds = payload.get("SecondsLeft")?.let { runCatching { it.asDouble }.getOrNull() } ?: return null
            if (!seconds.isFinite() || seconds < 0) return null
            val active = payload.get("IsTimerActive")?.let { runCatching { it.asBoolean }.getOrNull() } == true
            return StreamPrompt.GameTime(seconds.toLong(), active)
        }

        private fun JsonObject.int(key: String): Int? {
            val v = get(key) ?: return null
            if (!v.isJsonPrimitive || !v.asJsonPrimitive.isNumber) return null
            return v.asInt
        }
    }
}
