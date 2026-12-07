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
}
