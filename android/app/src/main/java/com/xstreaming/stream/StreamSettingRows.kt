package com.xstreaming.stream

import com.xstreaming.settings.GFN_RESOLUTIONS
import com.xstreaming.settings.Settings
import com.xstreaming.settings.parseGfnResolution

/** The stream settings the side panel's display tab can change per game. */
enum class StreamSettingId { GFN_RESOLUTION, GFN_FPS, GFN_BITRATE, GFN_CODEC, XCLOUD_RESOLUTION, XCLOUD_CODEC }

/** One row of the panel: which setting and the label of its current value. */
data class StreamSettingRow(val id: StreamSettingId, val valueLabel: String)

/**
 * The per-game stream settings of the side panel: what each row shows and what a tap changes.
 * [effective] is the game's settings as the stream launched with (app-wide values with the game's
 * own over them). Pure, so the cycling is unit-tested.
 */
object StreamSettingRows {
    internal val GFN_FPS_CHOICES = listOf(30.0, 60.0, 120.0)
    internal val GFN_BITRATES = listOf(10.0, 20.0, 30.0, 40.0, 50.0, 75.0, 100.0, 125.0, 150.0)
    internal val XCLOUD_RESOLUTIONS = listOf(720.0 to "720p", 1080.0 to "1080p", 1081.0 to "1080p HQ")
    internal val XCLOUD_CODECS = listOf(
        "" to "Auto",
        "video/H264-4d" to "H264 High",
        "video/H264-42e" to "H264 Medium",
        "video/H264-420" to "H264 Low",
    )

    fun rows(isGfn: Boolean, effective: Settings, gfnCodecs: List<String>, autoLabel: String): List<StreamSettingRow> =
        if (isGfn) {
            listOf(
                StreamSettingRow(StreamSettingId.GFN_RESOLUTION, resolutionLabel(effective.gfnResolution)),
                StreamSettingRow(StreamSettingId.GFN_FPS, "${effective.gfnFps.toInt()} FPS"),
                StreamSettingRow(StreamSettingId.GFN_BITRATE, bitrateLabel(effective, autoLabel)),
                // Only worth a row when the device offers more than H.264.
            ) + if (gfnCodecs.size > 1) {
                listOf(StreamSettingRow(StreamSettingId.GFN_CODEC, codecLabel(effective.gfnCodec)))
            } else {
                emptyList()
            }
        } else {
            listOf(
                StreamSettingRow(
                    StreamSettingId.XCLOUD_RESOLUTION,
                    XCLOUD_RESOLUTIONS.firstOrNull { it.first == effective.resolution }?.second ?: "${effective.resolution.toInt()}p",
                ),
                StreamSettingRow(
                    StreamSettingId.XCLOUD_CODEC,
                    XCLOUD_CODECS.firstOrNull { it.first == effective.codec }?.second ?: autoLabel,
                ),
            )
        }

    /**
     * The game's stored settings after a tap on [id]: the next choice of that setting, written
     * into [stored] (so only what the player touched is stored).
     */
    fun cycle(id: StreamSettingId, effective: Settings, stored: StreamGameSettings, gfnCodecs: List<String>): StreamGameSettings =
        when (id) {
            StreamSettingId.GFN_RESOLUTION -> {
                val values = GFN_RESOLUTIONS.map { it.value }
                stored.copy(gfnResolution = next(values, effective.gfnResolution))
            }
            StreamSettingId.GFN_FPS -> stored.copy(gfnFps = next(GFN_FPS_CHOICES, effective.gfnFps))
            StreamSettingId.GFN_BITRATE -> {
                // auto -> 10 -> 20 -> ... -> 50 -> 75 -> ... -> 150 -> auto
                val steps: List<Double?> = listOf<Double?>(null) + GFN_BITRATES
                val current: Double? = if (effective.gfnBitrateMode == "custom") effective.gfnBitrate else null
                val nextStep = next(steps, current)
                if (nextStep == null) {
                    stored.copy(gfnBitrateMode = "auto")
                } else {
                    stored.copy(gfnBitrateMode = "custom", gfnBitrate = nextStep)
                }
            }
            StreamSettingId.GFN_CODEC -> stored.copy(gfnCodec = next(gfnCodecs, normalizedCodec(effective.gfnCodec)))
            StreamSettingId.XCLOUD_RESOLUTION -> stored.copy(resolution = next(XCLOUD_RESOLUTIONS.map { it.first }, effective.resolution))
            StreamSettingId.XCLOUD_CODEC -> stored.copy(codec = next(XCLOUD_CODECS.map { it.first }, effective.codec))
        }

    private fun <T> next(values: List<T>, current: T): T {
        val index = values.indexOf(current)
        return values[(index + 1).mod(values.size)]
    }

    private fun normalizedCodec(raw: String): String =
        listOf("H264", "H265", "AV1").firstOrNull { it.equals(raw, ignoreCase = true) } ?: "H264"

    private fun codecLabel(raw: String): String = when (normalizedCodec(raw)) {
        "H265" -> "H.265"
        "AV1" -> "AV1"
        else -> "H.264"
    }

    private fun resolutionLabel(value: String): String = parseGfnResolution(value)?.label ?: value

    private fun bitrateLabel(s: Settings, autoLabel: String): String =
        if (s.gfnBitrateMode == "custom") "${s.gfnBitrate.toInt()} Mbps" else autoLabel
}
