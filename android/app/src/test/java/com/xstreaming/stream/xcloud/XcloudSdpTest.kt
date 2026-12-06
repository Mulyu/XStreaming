package com.xstreaming.stream.xcloud

import org.junit.Assert.assertEquals
import org.junit.Test

class XcloudSdpTest {
    private val sdp = listOf(
        "v=0",
        "m=video 9 UDP/TLS/RTP/SAVPF 96 102 104 106",
        "a=rtpmap:102 H264/90000",
        "a=fmtp:102 level-asymmetry-allowed=1;packetization-mode=1;profile-level-id=42e01f",
        "a=rtpmap:104 H264/90000",
        "a=fmtp:104 level-asymmetry-allowed=1;packetization-mode=1;profile-level-id=4d001f",
        "a=rtpmap:106 H264/90000",
        "a=fmtp:106 level-asymmetry-allowed=1;packetization-mode=1;profile-level-id=42001f",
        "",
    ).joinToString("\r\n")

    private fun videoLine(out: String) = out.split("\r\n").first { it.startsWith("m=video") }

    @Test
    fun movesTheChosenProfileFirst() {
        assertEquals("m=video 9 UDP/TLS/RTP/SAVPF 104 96 102 106", videoLine(XcloudSdp.preferCodec(sdp, "video/H264-4d")))
        assertEquals("m=video 9 UDP/TLS/RTP/SAVPF 102 96 104 106", videoLine(XcloudSdp.preferCodec(sdp, "video/H264-42e")))
        assertEquals("m=video 9 UDP/TLS/RTP/SAVPF 106 96 102 104", videoLine(XcloudSdp.preferCodec(sdp, "video/H264-420")))
    }

    @Test
    fun leavesSdpAloneForOtherSettings() {
        assertEquals(sdp, XcloudSdp.preferCodec(sdp, ""))
        assertEquals(sdp, XcloudSdp.preferCodec(sdp, "video/VP9"))
        assertEquals(sdp, XcloudSdp.preferCodec(sdp, "video/H264-640"))
    }
}
