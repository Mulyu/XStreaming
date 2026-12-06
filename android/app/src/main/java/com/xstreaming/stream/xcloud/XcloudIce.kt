package com.xstreaming.stream.xcloud

import com.xstreaming.xcloud.XcloudIceCandidateInfo

/**
 * The remote-candidate rewrite xcloudSessionClient.ts's checkIceResponse()
 * does before handing candidates to WebRTC: add the IPv4 host candidates a
 * Teredo address hides, renumber every candidate as UDP with the first one
 * at host priority, optionally put IPv6 first, and end with
 * `a=end-of-candidates`.
 */
object XcloudIce {
    const val END_OF_CANDIDATES = "a=end-of-candidates"
    private const val FIRST_PRIORITY = 2130706431L

    private val CANDIDATE = Regex(
        "^(?:a=)?candidate:(\\d+) (\\d+) (\\w+) (\\d+) ([^\\s]+) (\\d+) (.*)",
    )

    private data class Parsed(val ip: String, val port: String, val rest: String)

    /** [exchangeResponse] is the `/ice` answer's exchangeResponse: a JSON object or array of {candidate, ...}. */
    fun rewriteRemoteCandidates(exchangeResponse: String, preferIpv6: Boolean): List<XcloudIceCandidateInfo> {
        val element = parseJson(exchangeResponse)
            ?: throw XcloudSessionException("ice: unreadable answer")
        val entries = when {
            element.isJsonArray -> element.asJsonArray.toList()
            element.isJsonObject -> element.asJsonObject.entrySet().map { it.value }
            else -> emptyList()
        }
        val computed = ArrayList<String>()
        for (entry in entries) {
            val candidate = entry.asObjectOrNull()?.string("candidate") ?: continue
            val parts = candidate.split(' ')
            if (parts.size > 4 && parts[4].startsWith("2001")) {
                teredo(parts[4])?.let { (client4, udpPort) ->
                    computed.add("a=candidate:10 1 UDP 1 $client4 9002 typ host ")
                    computed.add("a=candidate:11 1 UDP 1 $client4 $udpPort typ host ")
                }
            }
            computed.add(candidate)
        }

        var parsed = computed
            .filter { it != END_OF_CANDIDATES }
            .mapNotNull { line ->
                CANDIDATE.find(line)?.groupValues?.let { g -> Parsed(ip = g[5], port = g[6], rest = g[7]) }
            }
        if (preferIpv6) {
            // The TS comparator only ever moved IPv6 ahead of IPv4; a stable
            // partition does that without its inconsistent ordering.
            val (v6, v4) = parsed.partition { it.ip.contains(':') }
            parsed = v6 + v4
        }

        val result = ArrayList<XcloudIceCandidateInfo>(parsed.size + 1)
        parsed.forEachIndexed { index, item ->
            val foundation = index + 1
            val priority = if (foundation == 1) FIRST_PRIORITY else 1L
            result.add(candidate("a=candidate:$foundation 1 UDP $priority ${item.ip} ${item.port} ${item.rest}"))
        }
        result.add(candidate(END_OF_CANDIDATES))
        return result
    }

    private fun candidate(line: String) = XcloudIceCandidateInfo(candidate = line, sdpMid = "0", sdpMLineIndex = 0)

    /**
     * ip-address's Address6.inspectTeredo(): the client's public IPv4 is the
     * last 32 bits inverted, its UDP port the 7th group inverted. Null when
     * [address] is not a parseable IPv6 address.
     */
    fun teredo(address: String): Pair<String, Int>? {
        val groups = expandIpv6(address) ?: return null
        val port = groups[5] xor 0xFFFF
        val high = groups[6] xor 0xFFFF
        val low = groups[7] xor 0xFFFF
        val ipv4 = "${high shr 8}.${high and 0xFF}.${low shr 8}.${low and 0xFF}"
        return ipv4 to port
    }

    /** The eight 16-bit groups of [address], or null when it is not IPv6. */
    fun expandIpv6(address: String): IntArray? {
        val clean = address.substringBefore('%').removePrefix("[").removeSuffix("]")
        if (!clean.contains(':')) return null
        val halves = clean.split("::")
        if (halves.size > 2) return null
        fun groupsOf(part: String): List<String> = if (part.isEmpty()) emptyList() else part.split(':')
        val head = groupsOf(halves[0])
        val tail = if (halves.size == 2) groupsOf(halves[1]) else emptyList()
        val missing = 8 - head.size - tail.size
        if (halves.size == 1 && missing != 0) return null
        if (missing < 0) return null
        val all = head + List(missing) { "0" } + tail
        if (all.size != 8) return null
        return IntArray(8) { i ->
            val g = all[i]
            if (g.isEmpty() || g.length > 4) return null
            g.toIntOrNull(16) ?: return null
        }
    }
}
