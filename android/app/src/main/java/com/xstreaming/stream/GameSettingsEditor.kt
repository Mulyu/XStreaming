package com.xstreaming.stream

/**
 * The per-game settings the detail screen's dialog edits. A null field follows the app-wide setting
 * (see [StreamGameSettings]); the dialog stores only what the player set. GeForce NOW's setting is
 * shared by every store of a game, so it is read from the first store that has one and written to all.
 */
object GameSettingsEditor {
    fun keys(target: GameSettingsTarget): List<String> = when (target) {
        is GameSettingsTarget.Xcloud -> listOf(target.titleId).filter { it.isNotEmpty() }.map { "xcloud:$it" }
        is GameSettingsTarget.Gfn -> target.appIds.filter { it.isNotEmpty() }.distinct().map { "gfn:$it" }
    }

    fun load(store: StreamGameSettingsStore, target: GameSettingsTarget): StreamGameSettings =
        keys(target).map { store.get(it) }.firstOrNull { !it.isEmpty } ?: StreamGameSettings()

    fun save(store: StreamGameSettingsStore, target: GameSettingsTarget, settings: StreamGameSettings) {
        keys(target).forEach { store.put(it, settings) }
    }

    /** How many settings the game overrides: shown as the badge on the provider row. */
    fun overrideCount(s: StreamGameSettings): Int = listOf(
        s.gfnResolution, s.gfnFps, s.gfnBitrateMode, s.gfnCodec, s.resolution, s.codec,
    ).count { it != null }

    /** The bitrate steps the dialog's slider offers (Mbps). */
    val bitrateSteps: List<Double> get() = StreamSettingRows.GFN_BITRATES

    /** [custom] bitrate set: mode "custom" at [mbps]; [auto]: mode "auto"; null: follow the app. */
    fun withBitrate(s: StreamGameSettings, mode: String?, mbps: Double?): StreamGameSettings = when (mode) {
        null -> s.copy(gfnBitrateMode = null, gfnBitrate = null)
        "auto" -> s.copy(gfnBitrateMode = "auto", gfnBitrate = null)
        else -> s.copy(gfnBitrateMode = "custom", gfnBitrate = snapBitrate(mbps ?: 50.0))
    }

    /** The slider step nearest to [mbps], so what the dialog shows is what is stored and used. */
    fun snapBitrate(mbps: Double): Double = bitrateSteps.minByOrNull { kotlin.math.abs(it - mbps) } ?: mbps
}
