package com.xstreaming.stream.gfn

import com.xstreaming.stream.StreamStats

/** One WebRTC stats entry, decoupled from org.webrtc.RTCStats for unit tests. */
data class GfnStatEntry(
    val type: String,
    val id: String,
    val timestampUs: Double,
    val members: Map<String, Any?>,
) {
    fun num(key: String): Double? = (members[key] as? Number)?.toDouble()?.takeIf { it.isFinite() }
    fun str(key: String): String? = members[key] as? String
}

/**
 * Turns WebRTC stats into [StreamStats] for the performance overlay. Port of
 * streamAdapter.ts's getStreamState(): keeps the previous inbound-video
 * sample for per-second deltas (bitrate, decode time).
 */
class GfnStatsCollector {
    private var last: GfnStatEntry? = null

    fun collect(entries: List<GfnStatEntry>, regionLabel: String?): StreamStats {
        var stats = StreamStats(regionLabel = regionLabel?.takeIf { it.isNotEmpty() })
        for (stat in entries) {
            val kind = stat.str("kind") ?: stat.str("mediaType")
            if (stat.type == "inbound-rtp" && kind == "video") {
                val lost = stat.num("packetsLost")
                val received = stat.num("packetsReceived") ?: 0.0
                val lossPercent = if (lost != null) lost * 100.0 / ((lost + received).takeIf { it != 0.0 } ?: 1.0) else 0.0
                stats = stats.copy(
                    widthPx = stat.num("frameWidth")?.toInt() ?: stats.widthPx,
                    heightPx = stat.num("frameHeight")?.toInt() ?: stats.heightPx,
                    fps = stat.num("framesPerSecond") ?: 0.0,
                    packetLossPercent = lossPercent,
                )
                val prev = last
                if (prev != null) {
                    val timeDiffMs = (stat.timestampUs - prev.timestampUs) / 1000.0
                    val bytes = stat.num("bytesReceived")
                    val prevBytes = prev.num("bytesReceived")
                    if (timeDiffMs > 0 && bytes != null && prevBytes != null) {
                        // bits per millisecond == kbps
                        stats = stats.copy(bitrateKbps = 8 * (bytes - prevBytes) / timeDiffMs)
                    }
                    val decodeDiff = (stat.num("totalDecodeTime") ?: 0.0) - (prev.num("totalDecodeTime") ?: 0.0)
                    val framesDiff = (stat.num("framesDecoded") ?: 0.0) - (prev.num("framesDecoded") ?: 0.0)
                    if (framesDiff > 0) {
                        var decodeMs = decodeDiff / framesDiff * 1000
                        // Decode time reads high on Android; same correction as xCloud/RN.
                        if (decodeMs > 20) decodeMs -= 20
                        if (decodeMs > 17) decodeMs -= 15
                        stats = stats.copy(decodeMs = decodeMs)
                    }
                }
                last = stat
            } else if (stat.type == "candidate-pair" &&
                (stat.str("state") == "succeeded" || stat.members["nominated"] == true)
            ) {
                stat.num("currentRoundTripTime")?.let { stats = stats.copy(rttMs = it * 1000) }
            }
        }
        return stats
    }
}
