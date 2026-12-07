package com.xstreaming.catalog

import com.xstreaming.chart.StoreRating
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TitleDetailsMergeTest {
    private fun shot(url: String, source: MediaSource, thumb: String? = null) = MediaImage(url, thumb, source)

    @Test fun theFirstSourceWithAValueWinsEachField() {
        val ms = TitleDetails(tagline = "ms tagline", description = "ms description", developer = "MS Dev", releaseDate = "2021-11-09")
        val gfn = TitleDetails(tagline = "gfn tagline", description = "gfn description", developer = "GFN Dev", publisher = "GFN Pub")
        val steam = TitleDetails(tagline = "steam tagline", developer = "Steam Dev", publisher = "Steam Pub", releaseDate = "2020-01-01")
        val merged = TitleDetailsMerge.merge(ms, gfn, steam)
        assertEquals("ms tagline", merged.tagline)
        assertEquals("ms description", merged.description)
        assertEquals("MS Dev", merged.developer)
        assertEquals("GFN Pub", merged.publisher) // MS has none, GFN comes before Steam
        assertEquals("2021-11-09", merged.releaseDate)
    }

    @Test fun blankValuesAreAbsent() {
        val ms = TitleDetails(tagline = "  ", description = "", developer = "\n")
        val steam = TitleDetails(tagline = "from steam", description = "steam text", developer = "Steam Dev")
        val merged = TitleDetailsMerge.merge(ms, null, steam)
        assertEquals("from steam", merged.tagline)
        assertEquals("steam text", merged.description)
        assertEquals("Steam Dev", merged.developer)
    }

    @Test fun nothingAnywhereIsEmpty() {
        assertTrue(TitleDetailsMerge.merge(null, null, null).isEmpty)
        assertTrue(TitleDetailsMerge.merge(TitleDetails(), TitleDetails(), null).isEmpty)
    }

    @Test fun capabilitiesComeFromTheFirstSourceThatHasAny() {
        val ms = TitleDetails(capabilities = emptyList())
        val gfn = TitleDetails(capabilities = listOf("single"))
        val steam = TitleDetails(capabilities = listOf("single", "multi", "coop"))
        assertEquals(listOf("single"), TitleDetailsMerge.merge(ms, gfn, steam).capabilities)
        assertEquals(listOf("single", "multi", "coop"), TitleDetailsMerge.merge(ms, null, steam).capabilities)
    }

    @Test fun screenshotsAreInSourceOrderWithoutDuplicates() {
        val ms = TitleDetails(screenshots = listOf(shot("https://a/1.jpg?w=1920", MediaSource.MS_STORE, "https://a/1.jpg?w=480")))
        val gfn = TitleDetails(screenshots = listOf(shot("https://b/2.jpg", MediaSource.GFN)))
        val steam = TitleDetails(
            screenshots = listOf(
                shot("https://a/1.jpg?t=9", MediaSource.STEAM), // the same picture as MS's, only a different query
                shot("https://c/3.jpg", MediaSource.STEAM, "https://c/3t.jpg"),
            ),
        )
        val merged = TitleDetailsMerge.merge(ms, gfn, steam).screenshots
        assertEquals(listOf("https://a/1.jpg?w=1920", "https://b/2.jpg", "https://c/3.jpg"), merged.map { it.url })
        assertEquals("https://a/1.jpg?w=480", merged[0].thumbUrl)
        assertEquals(listOf(MediaSource.MS_STORE, MediaSource.GFN, MediaSource.STEAM), merged.map { it.source })
    }

    @Test fun screenshotsAreCappedAtTwelve() {
        val ms = TitleDetails(screenshots = (1..24).map { shot("https://ms/$it.jpg", MediaSource.MS_STORE) })
        val steam = TitleDetails(screenshots = (1..15).map { shot("https://steam/$it.jpg", MediaSource.STEAM) })
        val merged = TitleDetailsMerge.merge(ms, null, steam).screenshots
        assertEquals(TitleDetailsMerge.MAX_SCREENSHOTS, merged.size)
        assertTrue(merged.all { it.source == MediaSource.MS_STORE })
    }

    @Test fun steamTrailersLeadAndAreKeptInTheirOrder() {
        val ms = TitleDetails(trailers = listOf(TitleTrailer(mp4Url = "https://ms/t.mp4", source = MediaSource.MS_STORE)))
        val steam = TitleDetails(
            trailers = listOf(
                TitleTrailer(hlsUrl = "https://steam/a.m3u8", name = "Launch", source = MediaSource.STEAM),
                TitleTrailer(hlsUrl = "https://steam/b.m3u8", name = "Gameplay", source = MediaSource.STEAM),
            ),
        )
        val trailers = TitleDetailsMerge.merge(ms, null, steam).trailers
        assertEquals(listOf("Launch", "Gameplay", null), trailers.map { it.name })
        assertEquals(MediaSource.MS_STORE, trailers.last().source)
    }

    @Test fun theSteamRatingAndAgeRatingPassThrough() {
        val rating = StoreRating.Review("Very Positive", StoreRating.Sentiment.POSITIVE, 92, 1234)
        val merged = TitleDetailsMerge.merge(
            TitleDetails(ageRating = AgeRating("CERO", "B")),
            null,
            TitleDetails(steamRating = rating, ageRating = AgeRating("PEGI", "3")),
        )
        assertEquals(AgeRating("CERO", "B"), merged.ageRating)
        assertEquals(rating, merged.steamRating)
        assertNull(TitleDetailsMerge.merge(TitleDetails(tagline = "x"), null, null).steamRating)
    }

    @Test fun theDescriptionIsCapped() {
        val merged = TitleDetailsMerge.merge(TitleDetails(description = "x".repeat(9000)), null, null)
        assertEquals(TitleDetailsMerge.MAX_DESCRIPTION_CHARS, merged.description!!.length)
    }
}
