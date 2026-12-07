package com.xstreaming.settings

import com.xstreaming.stream.gfn.GfnCloudMatchCodec
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GfnResolutionsTest {
    @Test
    fun ratioNamesTheCommonShapes() {
        assertEquals("16:9", aspectRatioLabel(1920, 1080))
        assertEquals("16:9", aspectRatioLabel(1366, 768))
        assertEquals("16:10", aspectRatioLabel(1920, 1200))
        assertEquals("16:10", aspectRatioLabel(1680, 1050))
        assertEquals("4:3", aspectRatioLabel(1024, 768))
        assertEquals("4:3", aspectRatioLabel(1440, 1080))
        assertEquals("5:4", aspectRatioLabel(1280, 1024))
        assertEquals("21:9", aspectRatioLabel(2560, 1080))
        assertEquals("21:9", aspectRatioLabel(3440, 1440))
        assertEquals("21:9", aspectRatioLabel(3840, 1600))
        assertEquals("32:9", aspectRatioLabel(3840, 1080))
        assertEquals("32:9", aspectRatioLabel(5120, 1440))
    }

    @Test
    fun unknownShapesFallBackToTheReducedRatio() {
        assertEquals("7:5", aspectRatioLabel(1400, 1000))
        assertEquals("1:1", aspectRatioLabel(1000, 1000))
        assertEquals("", aspectRatioLabel(0, 1080))
        assertEquals("", aspectRatioLabel(1920, -1))
    }

    @Test
    fun labelsKeepTheFriendlyNamesFor169() {
        assertEquals("720P · 16:9", resolutionLabel(1280, 720))
        assertEquals("1080P · 16:9", resolutionLabel(1920, 1080))
        assertEquals("1440P · 16:9", resolutionLabel(2560, 1440))
        assertEquals("4K · 16:9", resolutionLabel(3840, 2160))
        assertEquals("1920x1200 · 16:10", resolutionLabel(1920, 1200))
        assertEquals("1024x768 · 4:3", resolutionLabel(1024, 768))
        assertEquals("", resolutionLabel(0, 0))
    }

    @Test
    fun theOriginalThreeStoredValuesAreStillOffered() {
        val values = GFN_RESOLUTIONS.map { it.value }
        assertTrue(values.containsAll(listOf("1280x720", "1920x1080", "2560x1440")))
        assertEquals(values.size, values.toSet().size)
    }

    @Test
    fun everyOfferedSizeIsAValidRequestAndKeepsItsRatioGroupTogether() {
        GFN_RESOLUTIONS.forEach {
            // the CloudMatch request and the SDP both parse the same "WxH" string
            assertEquals(it.width to it.height, GfnCloudMatchCodec.parseResolution(it.value))
            assertEquals(it, parseGfnResolution(it.value))
        }
        // a ratio never reappears after another one started: the dialog's headings stay unique
        val seen = mutableSetOf<String>()
        var last: String? = null
        GFN_RESOLUTIONS.forEach {
            if (it.ratio != last) {
                assertTrue("ratio ${it.ratio} listed twice", seen.add(it.ratio))
                last = it.ratio
            }
        }
    }

    @Test
    fun parseRejectsMalformedValues() {
        assertNull(parseGfnResolution("bogus"))
        assertNull(parseGfnResolution("1920x"))
        assertNull(parseGfnResolution("0x720"))
        assertNull(parseGfnResolution("1920x1080x2"))
        assertEquals(GfnResolution(1920, 1080), parseGfnResolution(" 1920 x 1080 "))
    }
}
