package com.xstreaming.stream.xcloud

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class XcloudIceTest {
    @Test
    fun teredoDecodesClientAddressAndPort() {
        // RFC 4380 example: client 192.0.2.45, port 40000.
        assertEquals("192.0.2.45" to 40000, XcloudIce.teredo("2001:0000:4136:e378:8000:63bf:3fff:fdd2"))
        assertEquals("192.0.2.45" to 40000, XcloudIce.teredo("2001:0:4136:e378:8000:63bf:3fff:fdd2"))
    }

    @Test
    fun expandIpv6HandlesShorthandAndRejectsIpv4() {
        assertEquals(listOf(0x2001, 0xdb8, 0, 0, 0, 0, 0, 1), XcloudIce.expandIpv6("2001:db8::1")!!.toList())
        assertNull(XcloudIce.expandIpv6("192.168.1.1"))
        assertNull(XcloudIce.expandIpv6("1:2:3"))
    }

    @Test
    fun rewriteRenumbersAndEndsWithEndOfCandidates() {
        val answer = """
            {"0":{"candidate":"a=candidate:1 1 UDP 100 203.0.113.5 1000 typ host ","sdpMid":"0","sdpMLineIndex":0},
             "1":{"candidate":"a=candidate:2 1 UDP 50 2600:db8::5 1001 typ host ","sdpMid":"0","sdpMLineIndex":0}}
        """.trimIndent()
        val out = XcloudIce.rewriteRemoteCandidates(answer, preferIpv6 = false).map { it.candidate }
        assertEquals(
            listOf(
                "a=candidate:1 1 UDP 2130706431 203.0.113.5 1000 typ host ",
                "a=candidate:2 1 UDP 1 2600:db8::5 1001 typ host ",
                XcloudIce.END_OF_CANDIDATES,
            ),
            out,
        )
    }

    @Test
    fun rewritePutsIpv6FirstWhenAsked() {
        val answer = """[{"candidate":"a=candidate:1 1 UDP 1 203.0.113.5 1000 typ host "},
            {"candidate":"a=candidate:2 1 UDP 1 2600:1::5 1001 typ host "}]"""
        val out = XcloudIce.rewriteRemoteCandidates(answer, preferIpv6 = true)
        assertEquals("a=candidate:1 1 UDP 2130706431 2600:1::5 1001 typ host ", out[0].candidate)
        assertEquals("0", out[0].sdpMid)
        assertEquals(0, out[0].sdpMLineIndex)
    }

    @Test
    fun rewriteAddsHostCandidatesForTeredo() {
        val answer = """[{"candidate":"a=candidate:1 1 UDP 1 2001:0:4136:e378:8000:63bf:3fff:fdd2 3074 typ host "}]"""
        val out = XcloudIce.rewriteRemoteCandidates(answer, preferIpv6 = false).map { it.candidate }
        assertEquals(
            listOf(
                "a=candidate:1 1 UDP 2130706431 192.0.2.45 9002 typ host ",
                "a=candidate:2 1 UDP 1 192.0.2.45 40000 typ host ",
                "a=candidate:3 1 UDP 1 2001:0:4136:e378:8000:63bf:3fff:fdd2 3074 typ host ",
                XcloudIce.END_OF_CANDIDATES,
            ),
            out,
        )
    }
}
