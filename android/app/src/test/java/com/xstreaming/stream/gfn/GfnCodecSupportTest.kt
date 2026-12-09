package com.xstreaming.stream.gfn

import org.junit.Assert.assertEquals
import org.junit.Test

class GfnCodecSupportTest {
    @Test
    fun heldBackCodecsFallBackToH264() {
        assertEquals(false, GfnCodecSupport.H26X_AV1_VERIFIED)
        assertEquals("H264", GfnCodecSupport.usable("H265"))
        assertEquals("H264", GfnCodecSupport.usable("AV1"))
        assertEquals("H264", GfnCodecSupport.usable("H264"))
    }

    @Test
    fun onlyH264IsOfferedWhileHeldBack() {
        assertEquals(listOf("H264"), GfnCodecSupport.offeredHere("H265"))
        assertEquals(listOf("H264"), GfnCodecSupport.offeredHere("H264"))
    }
}
