package com.xstreaming.stream.ui

import com.xstreaming.core.data.KeyValueStore

/**
 * The input mode (off / virtual gamepad / mouse / touch) the player last chose in the control rail,
 * remembered per game and restored the next time that game starts.
 *
 * The key is the stream's game key ("gfn:<appId>", "xcloud:<titleId>" or "xcloud:<serverId>", the
 * same one the game's virtual-gamepad profile uses), so one title launched through GeForce NOW and
 * through xCloud keeps two separate choices: the two services run different input paths.
 * Keys are new ("stream.inputMode.<gameKey>"); nothing existing is renamed. Only a choice the player
 * made is stored; a game with nothing stored starts in the default mode.
 */
class StreamInputModeStore(private val store: KeyValueStore) {

    /** The stored mode of [gameKey], or null when none, an empty key, or an unreadable/unknown value. */
    fun get(gameKey: String): StreamInputMode? {
        if (gameKey.isEmpty()) return null
        val raw = runCatching { store.getString(key(gameKey)) }.getOrNull() ?: return null
        return StreamInputMode.values().firstOrNull { it.name == raw }
    }

    fun put(gameKey: String, mode: StreamInputMode) {
        if (gameKey.isEmpty()) return
        runCatching { store.putString(key(gameKey), mode.name) }
    }

    companion object {
        const val KEY_PREFIX = "stream.inputMode."
        private fun key(gameKey: String) = KEY_PREFIX + gameKey

        /** What a game with no stored choice starts in. */
        val DEFAULT_MODE = StreamInputMode.OFF

        /** The modes the rail offers: the trackpad mouse exists on GeForce NOW only. */
        fun isAvailable(mode: StreamInputMode, isGfn: Boolean): Boolean =
            mode != StreamInputMode.MOUSE || isGfn

        /** The mode to start in: the [stored] one when this stream offers it, else the default. */
        fun restore(stored: StreamInputMode?, isGfn: Boolean): StreamInputMode =
            if (stored != null && isAvailable(stored, isGfn)) stored else DEFAULT_MODE
    }
}
