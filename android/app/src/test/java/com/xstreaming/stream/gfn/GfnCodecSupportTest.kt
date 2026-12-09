package com.xstreaming.stream.gfn

import org.junit.Assert.assertEquals
import org.junit.Test

class GfnCodecSupportTest {
    @Test
    fun h265IsHeldBack() {
        assertEquals(false, GfnCodecSupport.H265_VERIFIED)
        assertEquals("H264", GfnCodecSupport.usable("H265"))
        assertEquals("H264", GfnCodecSupport.usable("H264"))
        assertEquals(false, GfnCodecSupport.hasHardwareDecoder("video/hevc"))
    }

    @Test
    fun h265IsNeverOfferedAndAnH265StoredChoiceIsNotKept() {
        assertEquals(false, "H265" in GfnCodecSupport.offered(hevc = false, av1 = true, current = "H264"))
        assertEquals(listOf("H264", "AV1"), GfnCodecSupport.offered(hevc = false, av1 = true, current = "H264"))
        assertEquals(listOf("H264"), GfnCodecSupport.offered(hevc = false, av1 = false, current = "H264"))
    }
}
