package com.xstreaming.stream.gfn

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

// Same cases as features/gfn-session/lib/__tests__/signalingEndpoint.test.ts.
class GfnSignalingEndpointTest {
    private fun c(
        usage: Int?,
        ip: String? = null,
        port: Int? = null,
        path: String? = null,
        proto: Int? = null,
        ips: List<String>? = null,
    ) = GfnConnectionInfo(ips ?: listOfNotNull(ip), port, usage, path, proto)

    @Test
    fun prefersWebRtcEntryOverNativeListedFirst() {
        val result = GfnSignalingEndpoints.select(
            listOf(
                c(14, "10.0.0.1", 48322, "rtsps://10.0.0.1:48322", 6),
                c(14, "80.1.2.3", 443, "/nvst/"),
            ),
        )
        assertEquals(GfnSignalingEndpoint("wss://80.1.2.3/nvst/", "80.1.2.3", 1), result)
    }

    @Test
    fun usesExplicitWssPath() {
        val result = GfnSignalingEndpoints.select(
            listOf(
                c(14, "1.1.1.1", path = "/nvst/", proto = 1),
                c(14, "2.2.2.2", path = "wss://sig.example.net/nvst/"),
            ),
        )
        assertEquals("wss://sig.example.net/nvst/", result?.url)
        assertEquals("2.2.2.2", result?.serverIp)
    }

    @Test
    fun convertsLoneRtspsEntryToWssHost() {
        val result = GfnSignalingEndpoints.select(listOf(c(14, path = "rtsps://80-250-97-40.server.net:48322")))
        assertEquals(
            GfnSignalingEndpoint("wss://80-250-97-40.server.net/nvst/", "80-250-97-40.server.net", 0),
            result,
        )
    }

    @Test
    fun fallsBackToUsage16IgnoringPort() {
        val result = GfnSignalingEndpoints.select(listOf(c(2, "9.9.9.9", 1000), c(16, "5.5.5.5", 49100, "/nvst/")))
        assertEquals("wss://5.5.5.5/nvst/", result?.url)
    }

    @Test
    fun keepsNonDefaultPortAndBracketsIpv6() {
        assertEquals(
            "wss://3.3.3.3:8443/nvst/",
            GfnSignalingEndpoints.select(listOf(c(14, "3.3.3.3", 8443, "/nvst/")))?.url,
        )
        assertEquals(
            "wss://[2001:db8::1]/nvst/",
            GfnSignalingEndpoints.select(listOf(c(14, ips = listOf("2001:db8::1"), path = "/nvst/")))?.url,
        )
    }

    @Test
    fun skipsUnusableEntries() {
        assertNull(
            GfnSignalingEndpoints.select(
                listOf(c(14, "0.0.0.0", path = "/nvst/"), c(14, "4.4.4.4", 99999, "/nvst/"), c(2, "4.4.4.4")),
            ),
        )
        assertNull(GfnSignalingEndpoints.select(emptyList()))
    }

    @Test
    fun defaultsPathToNvst() {
        assertEquals("wss://6.6.6.6/nvst/", GfnSignalingEndpoints.select(listOf(c(14, "6.6.6.6")))?.url)
    }

    @Test
    fun describeMarksChosenEntry() {
        val connections = listOf(c(14, "1.1.1.1", proto = 1), c(14, "2.2.2.2", path = "/nvst/"))
        val text = GfnSignalingEndpoints.describe(connections, GfnSignalingEndpoints.select(connections))
        assertTrue(text.contains(">[1] usage=14"))
        assertTrue(text.contains(" [0] usage=14 proto=1"))
        assertTrue(text.contains("=> wss://2.2.2.2/nvst/"))
    }
}
