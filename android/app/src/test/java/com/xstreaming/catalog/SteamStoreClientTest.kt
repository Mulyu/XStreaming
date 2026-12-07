package com.xstreaming.catalog

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SteamStoreClientTest {
    // The shape of a real appdetails answer (verified live), trimmed.
    private val sample = """
    {"976730": {"success": true, "data": {
      "name": "Halo MCC",
      "short_description": "Six epic games in one &amp; more.",
      "about_the_game": "First line.<br><br><span class=\"bb_img_ctn\"><video class=\"bb_img\" autoplay muted loop poster=\"https://x/p.jpg\"><source src=\"https://x/a.webm\"></video></span><ul class=\"bb_ul\"><li>Item one</li><li>Item &#38; two</li></ul><p>Closing paragraph.</p>",
      "developers": ["343 Industries", "Splash Damage", "Ruffian Games"],
      "publishers": ["Xbox Game Studios"],
      "release_date": {"coming_soon": false, "date": "2019年12月3日"},
      "categories": [{"id": 2, "description": "Single-player"}, {"id": 1, "description": "Multi-player"}, {"id": 49, "description": "PvP"},
                     {"id": 9, "description": "Co-op"}, {"id": 27, "description": "Cross-Platform Multiplayer"}, {"id": 22, "description": "Steam Achievements"},
                     {"id": 28, "description": "Full controller support"}, {"id": 62, "description": "Family Sharing"}],
      "screenshots": [
        {"id": 0, "path_thumbnail": "https://cdn/ss1.600x338.jpg?t=1", "path_full": "https://cdn/ss1.1920x1080.jpg?t=1"},
        {"id": 1, "path_thumbnail": "https://cdn/ss2.600x338.jpg?t=1", "path_full": "https://cdn/ss2.1920x1080.jpg?t=1"},
        {"id": 2, "path_full": ""}
      ],
      "movies": [
        {"id": 1, "name": "Gameplay", "thumbnail": "https://cdn/m1.jpg", "hls_h264": "https://v/1/hls_264_master.m3u8?t=1", "dash_h264": "https://v/1/dash_h264.mpd?t=1", "dash_av1": "https://v/1/dash_av1.mpd", "highlight": false},
        {"id": 2, "name": "Accolades", "thumbnail": "https://cdn/m2.jpg", "hls_h264": "https://v/2/hls_264_master.m3u8?t=1", "dash_h264": "https://v/2/dash_h264.mpd?t=1", "highlight": true},
        {"id": 3, "name": "No usable file", "thumbnail": "https://cdn/m3.jpg"}
      ]
    }}}
    """.trimIndent()

    @Test fun parsesTheDisplayFields() {
        val d = SteamStoreClient.parseAppDetails(sample, "976730")!!
        assertEquals("Six epic games in one & more.", d.tagline)
        assertEquals("343 Industries, Splash Damage", d.developer) // two at most
        assertEquals("Xbox Game Studios", d.publisher)
        assertNull(d.releaseDate) // Steam's date is written in the page language
        assertEquals(listOf("single", "multi", "coop", "crossplat", "achievements"), d.capabilities)
    }

    @Test fun theDescriptionIsPlainText() {
        val d = SteamStoreClient.parseAppDetails(sample, "976730")!!
        assertEquals("First line.\n\n- Item one\n- Item & two\nClosing paragraph.", d.description)
        assertFalse(d.description!!.contains("<"))
        assertFalse(d.description!!.contains("webm"))
    }

    @Test fun screenshotsKeepTheFullAndPreviewUrls() {
        val shots = SteamStoreClient.parseAppDetails(sample, "976730")!!.screenshots
        assertEquals(2, shots.size) // the one without a file is dropped
        assertEquals("https://cdn/ss1.1920x1080.jpg?t=1", shots[0].url)
        assertEquals("https://cdn/ss1.600x338.jpg?t=1", shots[0].thumbUrl)
        assertTrue(shots.all { it.source == MediaSource.STEAM })
    }

    @Test fun trailersAreHlsOrDashWithTheHighlightFirst() {
        val trailers = SteamStoreClient.parseAppDetails(sample, "976730")!!.trailers
        assertEquals(listOf("Accolades", "Gameplay"), trailers.map { it.name }) // the one with no file is dropped
        assertEquals("https://v/2/hls_264_master.m3u8?t=1", trailers[0].hlsUrl)
        assertEquals("https://v/2/dash_h264.mpd?t=1", trailers[0].dashUrl)
        assertEquals("https://cdn/m2.jpg", trailers[0].previewUrl)
        assertNull(trailers[0].mp4Url)
    }

    @Test fun anEmptyMovieListIsFine() {
        val body = """{"1": {"success": true, "data": {"short_description": "Hi.", "movies": [], "screenshots": []}}}"""
        val d = SteamStoreClient.parseAppDetails(body, "1")!!
        assertEquals("Hi.", d.tagline)
        assertEquals("Hi.", d.description) // no about text: the short one
        assertTrue(d.trailers.isEmpty())
        assertTrue(d.screenshots.isEmpty())
    }

    @Test fun oneMalformedValueCostsOnlyThatValue() {
        val body = """
        {"1": {"success": true, "data": {"short_description": "Hi.",
          "categories": [{"id": "not a number", "description": "x"}, {"id": 2, "description": "Single-player"}],
          "movies": [{"id": 1, "name": "T", "hls_h264": "https://v/h.m3u8", "highlight": "maybe"}]}}}
        """.trimIndent()
        val d = SteamStoreClient.parseAppDetails(body, "1")!!
        assertEquals(listOf("single"), d.capabilities)
        assertEquals("https://v/h.m3u8", d.trailers.single().hlsUrl)
        assertEquals("Hi.", d.tagline)
    }

    @Test fun noDataIsNull() {
        assertNull(SteamStoreClient.parseAppDetails("""{"1": {"success": false}}""", "1"))
        assertNull(SteamStoreClient.parseAppDetails("""{"1": {"success": true, "data": []}}""", "1"))
        assertNull(SteamStoreClient.parseAppDetails("""{"2": {"success": true, "data": {"short_description": "x"}}}""", "1"))
        assertNull(SteamStoreClient.parseAppDetails("[]", "1"))
        assertNull(SteamStoreClient.parseAppDetails("""{"1": {"success": true, "data": {"name": "only a name"}}}""", "1"))
    }
}
