package com.xstreaming.stream.xcloud

/**
 * native-stream/index.tsx's setCodec(): with the "codec" setting set to
 * `video/H264-<profile>` (4d high, 42e medium, 420 low), move the H.264
 * payload types whose profile-level-id starts with that profile to the
 * front of the offer's m=video line, so the console picks that profile.
 *
 * The TS version only looked at the profile's first character (so all three
 * choices behaved the same); this one matches the whole prefix the setting
 * names. Any other or empty value leaves the SDP alone.
 */
object XcloudSdp {
    private val H264_FMTP = Regex("a=fmtp:(\\d+).*profile-level-id=([0-9a-fA-F]{6})")

    fun preferCodec(sdp: String, codecSetting: String): String {
        val parts = codecSetting.split('-', limit = 2)
        val mimeType = parts.getOrNull(0).orEmpty()
        val profile = parts.getOrNull(1).orEmpty().lowercase()
        if (!mimeType.contains("H264", ignoreCase = true) || profile.isEmpty()) return sdp

        val preferred = H264_FMTP.findAll(sdp)
            .filter { it.groupValues[2].lowercase().startsWith(profile) }
            .map { it.groupValues[1] }
            .distinct()
            .toList()
        if (preferred.isEmpty()) return sdp

        val lines = sdp.split("\r\n").toMutableList()
        val index = lines.indexOfFirst { it.startsWith("m=video") }
        if (index < 0) return sdp
        val tokens = lines[index].trim().split(' ')
        if (tokens.size < 4) return sdp
        val rest = tokens.drop(3).filter { it !in preferred }
        lines[index] = (tokens.take(3) + preferred.filter { it in tokens.drop(3) } + rest).joinToString(" ")
        return lines.joinToString("\r\n")
    }
}
