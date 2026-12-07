package com.xstreaming.catalog

import com.xstreaming.chart.StoreRating
import com.xstreaming.core.data.HttpStubHook
import com.xstreaming.e2e.FakeAuthRepository
import com.xstreaming.e2e.StubNetwork
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.IOException

/**
 * The real sources against a stubbed network (no real request can leave): the URLs they ask for
 * and how they read the answers, with the services' real response shapes.
 */
class TitleDetailsSourcesStubTest {
    private val network = StubNetwork()
    private val sources = DefaultTitleDetailsSources(FakeAuthRepository())

    private val displayCatalog = """
    {"Products": [{
      "LocalizedProperties": [{
        "ProductDescription": "Race through a rain-soaked harbor city.",
        "ShortDescription": "Race all night.",
        "DeveloperName": "Kestrel Works", "PublisherName": "Northlight Games",
        "Images": [
          {"ImagePurpose": "SuperHeroArt", "Uri": "//store-images.s-microsoft.com/image/apps.hero"},
          {"ImagePurpose": "Screenshot", "Uri": "//store-images.s-microsoft.com/image/apps.shot1"},
          {"ImagePurpose": "Screenshot", "Uri": "//store-images.s-microsoft.com/image/apps.shot2"}
        ],
        "Videos": []
      }],
      "Properties": {"Attributes": [{"Name": "XblOnlineCoop"}, {"Name": "Capability4k"}, {"Name": "XboxLive"}]},
      "MarketProperties": [{"OriginalReleaseDate": "2021-11-09T05:00:00.0000000Z",
        "ContentRatings": [{"RatingSystem": "CERO", "RatingId": "CERO:B"}, {"RatingSystem": "ESRB", "RatingId": "ESRB:E"}]}]
    }]}
    """.trimIndent()

    private val appDetails = """
    {"100": {"success": true, "data": {
      "short_description": "Steam short.", "about_the_game": "About<br>the game.",
      "developers": ["Kestrel Works"], "publishers": ["Northlight Games"],
      "categories": [{"id": 2, "description": "Single-player"}],
      "screenshots": [{"id": 0, "path_thumbnail": "https://cdn/s0t.jpg", "path_full": "https://cdn/s0.jpg"}],
      "movies": [{"id": 1, "name": "Trailer", "thumbnail": "https://cdn/m.jpg", "hls_h264": "https://v/hls.m3u8", "dash_h264": "https://v/d.mpd", "highlight": true}]
    }}}
    """.trimIndent()

    private val searchResults = """
    {"success": 1, "results_html": "<a href=\"https://store.steampowered.com/app/999/Other/?snr=1\"><span class=\"title\">Other</span><div class=\"search_review_summary negative\" data-tooltip-html=\"Negative&lt;br&gt;20% of the 10 user reviews\"></div></a><a href=\"https://store.steampowered.com/app/100/Neon_Harbor/?snr=1\"><span class=\"title\">Neon Harbor</span><div class=\"search_review_summary positive\" data-tooltip-html=\"Very Positive&lt;br&gt;92% of the 1,234 user reviews are positive.\"></div></a>"}
    """.trimIndent()

    @Before fun install() {
        HttpStubHook.stub = network
    }

    @After fun uninstall() {
        HttpStubHook.stub = null
    }

    @Test fun microsoftAsksForOneProductAndReadsItsDetails() = runBlocking {
        network.stub("displaycatalog.mp.microsoft.com", "/v7.0/products", displayCatalog, method = "GET")
        val d = sources.microsoft("9XCLOUD", "JP", "ja-JP")!!
        val url = network.requests.single().url
        assertTrue(url, "bigIds=9XCLOUD" in url && "market=JP" in url && "languages=ja-JP" in url && "fieldsTemplate=details" in url)
        assertEquals("Race all night.", d.tagline)
        assertEquals("Kestrel Works", d.developer)
        assertEquals("2021-11-09", d.releaseDate)
        assertEquals(AgeRating("CERO", "B"), d.ageRating)
        assertEquals(listOf("coop", "4k"), d.capabilities)
        assertEquals(2, d.screenshots.size)
        assertTrue(d.screenshots[0].url.startsWith("https://store-images.s-microsoft.com/image/apps.shot1?w=1920"))
        network.assertNoUnstubbedRequests()
    }

    @Test fun microsoftFailsLoudlyWhenTheRequestFails() {
        network.stub("displaycatalog.mp.microsoft.com", "/v7.0/products", "oops", status = 503)
        val failure = runCatching { runBlocking { sources.microsoft("9XCLOUD", "JP", "ja-JP") } }.exceptionOrNull()
        assertTrue(failure is IOException)
    }

    @Test fun microsoftWithAnEmptyAnswerHasNothing() = runBlocking {
        network.stub("displaycatalog.mp.microsoft.com", "/v7.0/products", """{"Products": []}""")
        assertNull(sources.microsoft("9XCLOUD", "JP", "ja-JP"))
    }

    @Test fun steamReadsTheDetailsAndFindsTheRatingBeforeEveryOtherApp() = runBlocking {
        network.stub("store.steampowered.com", "/api/appdetails", appDetails)
        network.stub("store.steampowered.com", "/search/results/", searchResults)
        val result = sources.steam("100", "Neon Harbor", "JP", "japanese")
        assertTrue(result.complete)
        val d = result.details!!
        assertEquals("Steam short.", d.tagline)
        assertEquals("About\nthe game.", d.description)
        assertEquals(listOf("single"), d.capabilities)
        assertEquals("https://v/hls.m3u8", d.trailers.single().hlsUrl)
        assertEquals(StoreRating.Review("Very Positive", StoreRating.Sentiment.POSITIVE, 92, 1234), d.steamRating)
        val urls = network.requests.map { it.url }
        assertTrue(urls.any { "appids=100" in it && "cc=JP" in it && "l=japanese" in it })
        assertTrue(urls.any { "term=Neon+Harbor" in it || "term=Neon%20Harbor" in it })
        network.assertNoUnstubbedRequests()
    }

    @Test fun aFailedRatingKeepsTheDetailsAndStaysComplete() = runBlocking {
        network.stub("store.steampowered.com", "/api/appdetails", appDetails)
        network.stub("store.steampowered.com", "/search/results/", "busy", status = 429)
        val result = sources.steam("100", "Neon Harbor", "US", "english")
        assertTrue(result.complete)
        assertEquals("Steam short.", result.details!!.tagline)
        assertNull(result.details!!.steamRating)
    }

    @Test fun aFailedDetailsRequestIsIncompleteEvenWhenTheRatingWorks() = runBlocking {
        network.stub("store.steampowered.com", "/api/appdetails", "busy", status = 500)
        network.stub("store.steampowered.com", "/search/results/", searchResults)
        val result = sources.steam("100", "Neon Harbor", "US", "english")
        assertFalse(result.complete)
        assertNotNull(result.details!!.steamRating)
    }

    @Test fun steamHavingNoDataForTheAppIsStillComplete() = runBlocking {
        network.stub("store.steampowered.com", "/api/appdetails", """{"100": {"success": false}}""")
        network.stub("store.steampowered.com", "/search/results/", """{"results_html": ""}""")
        val result = sources.steam("100", "Neon Harbor", "US", "english")
        assertTrue(result.complete)
        assertNull(result.details)
    }

    @Test fun gfnSignedOutAsksNothingAndIsNotAFailure() = runBlocking {
        assertFalse(sources.gfnSignedIn)
        val result = sources.gfn("uuid-1", "ja_JP")
        assertNull(result.details)
        assertTrue(result.complete) // the repository records that GFN was not asked, and asks again after a sign-in
        assertTrue(network.requests.isEmpty())
    }
}
