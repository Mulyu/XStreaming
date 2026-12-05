package com.xstreaming.stream.xcloud

import com.xstreaming.stream.StreamStats

/** One RTCStats entry, reduced to what [XcloudStatsTracker] reads (no org.webrtc types). */
data class XcloudStatSample(
    val type: String,
    val timestampUs: Double,
    val members: Map<String, Any?>,
)

/**
 * lib/webrtc-native getStreamState()'s numbers, as [StreamStats]: inbound
 * video size, fps, loss and the bitrate / decode time between two samples;
 * RTT from the succeeded candidate pair. Keeps the previous video sample,
 * so use one tracker per session.
 */
class XcloudStatsTracker {
    private var last: XcloudStatSample? = null

    fun reset() {
        last = null
    }

    fun update(samples: List<XcloudStatSample>): StreamStats {
        var stats = StreamStats()
        for (sample in samples) {
            val m = sample.members
            val kind = (m["kind"] ?: m["mediaType"]) as? String
            if (sample.type == "inbound-rtp" && kind == "video") {
                val lost = m.num("packetsLost")
                val received = m.num("packetsReceived")
                stats = stats.copy(
                    widthPx = m.num("frameWidth")?.toInt() ?: stats.widthPx,
                    heightPx = m.num("frameHeight")?.toInt() ?: stats.heightPx,
                    fps = m.num("framesPerSecond") ?: 0.0,
                    packetLossPercent = if (lost != null) lost * 100.0 / ((lost + (received ?: 0.0)).takeIf { it != 0.0 } ?: 1.0) else 0.0,
                )
                val previous = last
                if (previous != null) {
                    val p = previous.members
                    val dtMs = (sample.timestampUs - previous.timestampUs) / 1000.0
                    val bytes = m.num("bytesReceived")
                    val prevBytes = p.num("bytesReceived")
                    if (dtMs > 0 && bytes != null && prevBytes != null) {
                        stats = stats.copy(bitrateKbps = 8.0 * (bytes - prevBytes) / dtMs)
                    }
                    val decodeDiff = (m.num("totalDecodeTime") ?: 0.0) - (p.num("totalDecodeTime") ?: 0.0)
                    val framesDiff = (m.num("framesDecoded") ?: 0.0) - (p.num("framesDecoded") ?: 0.0)
                    if (framesDiff > 0) {
                        stats = stats.copy(decodeMs = correctedDecodeMs(decodeDiff / framesDiff * 1000.0))
                    }
                }
                last = sample
            } else if (sample.type == "candidate-pair" && m["state"] == "succeeded") {
                m.num("currentRoundTripTime")?.let { stats = stats.copy(rttMs = it * 1000.0) }
            }
        }
        return stats
    }

    companion object {
        /** Decode time reads high on Android; the RN client subtracts the same offsets. */
        fun correctedDecodeMs(raw: Double): Double {
            var value = raw
            if (value > 20) value -= 20
            if (value > 17) value -= 15
            return value
        }

        private fun Map<String, Any?>.num(key: String): Double? = when (val v = this[key]) {
            is Number -> v.toDouble()
            is String -> v.toDoubleOrNull()
            else -> null
        }
    }
}
