package com.xstreaming.gfn

import org.junit.Assert.assertEquals
import org.junit.Test

class GfnCandidateShapeTest {
    @Test fun ipv4HostCandidate() {
        assertEquals("udp host ipv4", describeIceCandidate("candidate:1 1 UDP 2130706431 66.22.144.47 49005 typ host"))
    }

    @Test fun hostnameIsNotLoggedAsAnAddress() {
        val text = describeIceCandidate("candidate:1 1 udp 2130706431 66-22-144-47.example.net 49005 typ host")
        assertEquals("udp host hostname", text)
    }

    @Test fun ipv6AndOtherTypesAndPrefix() {
        assertEquals("udp srflx ipv6", describeIceCandidate("a=candidate:2 1 udp 1694498815 2001:db8::1 3478 typ srflx raddr :: rport 0"))
        assertEquals("tcp relay ipv4", describeIceCandidate("candidate:3 1 tcp 100 10.0.0.1 9 typ relay"))
    }

    @Test fun garbageDoesNotThrow() {
        assertEquals("? ? noaddr", describeIceCandidate("garbage"))
        assertEquals("? ? noaddr", describeIceCandidate(""))
    }

    @Test fun aMissingMidIsTakenFromTheOffersMLine() {
        val mids = listOf("0", "1", "2")
        assertEquals("0", resolveCandidateMid(null, 0, mids))
        assertEquals("2", resolveCandidateMid(null, 2, mids))
        assertEquals("", resolveCandidateMid("", 1, listOf("0", null)))
    }

    @Test fun anExistingMidIsKeptAndAnUnknownIndexGivesAnEmptyString() {
        assertEquals("video", resolveCandidateMid("video", 0, listOf("0")))
        assertEquals("", resolveCandidateMid(null, 5, listOf("0")))
        assertEquals("", resolveCandidateMid(null, 0, emptyList()))
    }

    @Test fun midsComeFromTheOffersMLines() {
        val offer = listOf(
            "v=0", "o=- 1 2 IN IP4 127.0.0.1", "s=-", "t=0 0",
            "m=audio 9 UDP/TLS/RTP/SAVPF 111", "a=mid:0", "a=recvonly",
            "m=video 9 UDP/TLS/RTP/SAVPF 96", "a=mid:1", "a=recvonly",
            "m=application 9 UDP/DTLS/SCTP webrtc-datachannel", "a=mid:2",
        ).joinToString("\r\n") + "\r\n"
        val mids = parseSdpMedia(offer).map { it.mid }
        assertEquals(listOf<String?>("0", "1", "2"), mids)
        assertEquals("1", resolveCandidateMid(null, 1, mids))
    }
}
