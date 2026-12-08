package com.xstreaming.stream

import com.google.gson.Gson
import com.xstreaming.core.data.KeyValueStore
import com.xstreaming.settings.Settings

/**
 * A game's own stream settings. Anything left null follows the app-wide setting (Settings), which
 * therefore acts as the default for every game; only what the player changed in the stream's side
 * panel is stored. The service fixes resolution, frame rate, bitrate and codec when the session is
 * created, so a change here is read by the next launch of the game, not the running stream.
 */
data class StreamGameSettings(
    // GeForce NOW
    val gfnResolution: String? = null,
    val gfnFps: Double? = null,
    val gfnBitrateMode: String? = null,
    val gfnBitrate: Double? = null,
    val gfnCodec: String? = null,
    // xCloud
    val resolution: Double? = null,
    val codec: String? = null,
) {
    val isEmpty: Boolean
        get() = gfnResolution == null && gfnFps == null && gfnBitrateMode == null && gfnBitrate == null &&
            gfnCodec == null && resolution == null && codec == null

    /** [base] (the app-wide settings) with this game's choices laid over it. */
    fun applyTo(base: Settings): Settings = base.copy(
        gfnResolution = gfnResolution ?: base.gfnResolution,
        gfnFps = gfnFps ?: base.gfnFps,
        gfnBitrateMode = gfnBitrateMode ?: base.gfnBitrateMode,
        gfnBitrate = gfnBitrate ?: base.gfnBitrate,
        gfnCodec = gfnCodec ?: base.gfnCodec,
        resolution = resolution ?: base.resolution,
        codec = codec ?: base.codec,
    )
}

/**
 * Per-game stream settings, one JSON object per game under the new key
 * "stream.settings.<gameKey>" (the same game key the input mode and virtual gamepad use). Nothing
 * existing is renamed; a game with nothing stored uses the app-wide settings.
 */
class StreamGameSettingsStore(private val store: KeyValueStore) {
    private val gson = Gson()

    fun get(gameKey: String): StreamGameSettings {
        if (gameKey.isEmpty()) return StreamGameSettings()
        val raw = runCatching { store.getString(key(gameKey)) }.getOrNull() ?: return StreamGameSettings()
        return runCatching { gson.fromJson(raw, StreamGameSettings::class.java) }.getOrNull() ?: StreamGameSettings()
    }

    fun put(gameKey: String, settings: StreamGameSettings) {
        if (gameKey.isEmpty()) return
        runCatching {
            if (settings.isEmpty) store.remove(key(gameKey)) else store.putString(key(gameKey), gson.toJson(settings))
        }
    }

    fun clear(gameKey: String) = put(gameKey, StreamGameSettings())

    /** The settings a stream of [gameKey] launches with. */
    fun effective(base: Settings, gameKey: String): Settings = get(gameKey).applyTo(base)

    companion object {
        const val KEY_PREFIX = "stream.settings."
        private fun key(gameKey: String) = KEY_PREFIX + gameKey
    }
}

/** One option of a cyclable stream setting: the stored value and its label. */
data class StreamSettingChoice<T>(val value: T, val label: String)

/** Picks the choice after [current] in [choices], wrapping; the first when [current] is not listed. */
fun <T> nextChoice(choices: List<StreamSettingChoice<T>>, current: T): StreamSettingChoice<T> {
    if (choices.isEmpty()) error("no choices")
    val index = choices.indexOfFirst { it.value == current }
    return choices[(index + 1).mod(choices.size)]
}

/** The key per-game data is stored under: per game and per service ("gfn:<appId>", "xcloud:<id>"); "" when unknown. */
val StreamRequest.gameKey: String
    get() = when (this) {
        is StreamRequest.Gfn -> if (appId.isNotEmpty()) "gfn:$appId" else ""
        is StreamRequest.XcloudCloud -> if (titleId.isNotEmpty()) "xcloud:$titleId" else ""
        is StreamRequest.XcloudHome -> if (serverId.isNotEmpty()) "xcloud:$serverId" else ""
    }
