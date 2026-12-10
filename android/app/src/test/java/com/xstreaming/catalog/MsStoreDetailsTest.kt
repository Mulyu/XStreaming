package com.xstreaming.catalog

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MsStoreDetailsTest {
    private val uri1 = "//store-images.s-microsoft.com/image/apps.1.aaa"
    private val uri2 = "//store-images.s-microsoft.com/image/apps.2.bbb"

    private fun product(
        localized: Map<String, Any?>? = null,
        attributes: List<String> = emptyList(),
        ratings: List<Pair<String, String>> = emptyList(),
        release: String? = "2021-11-09T05:00:00.0000000Z",
    ): Map<String, Any?> = mapOf(
        "LocalizedProperties" to listOf(
            localized ?: mapOf(
                "ProductDescription" to "A long description.",
                "ShortDescription" to "Short.",
                "DeveloperName" to "Kestrel Works",
                "PublisherName" to "Northlight Games",
                "Images" to listOf(
                    mapOf("ImagePurpose" to "SuperHeroArt", "Uri" to "//hero/x"),
                    mapOf("ImagePurpose" to "Screenshot", "Uri" to uri1),
                    mapOf("ImagePurpose" to "Screenshot", "Uri" to uri2),
                    mapOf("ImagePurpose" to "Screenshot", "Uri" to uri1), // repeated
                ),
            ),
        ),
        "Properties" to mapOf("Attributes" to attributes.map { mapOf("Name" to it) }),
        "MarketProperties" to listOf(
            mapOf(
                "OriginalReleaseDate" to release,
                "ContentRatings" to ratings.map { (system, level) -> mapOf("RatingSystem" to system, "RatingId" to "$system:$level") },
            ),
        ),
    )

    @Test fun readsTheDisplayFields() {
        val d = MsStoreDetails.extract(product(), "US")!!
        assertEquals("A long description.", d.description)
        assertEquals("Short.", d.tagline)
        assertEquals("Kestrel Works", d.developer)
        assertEquals("Northlight Games", d.publisher)
        assertEquals("2021-11-09", d.releaseDate)
    }

    @Test fun screenshotsAreAbsoluteScaledAndDistinct() {
        val shots = MsStoreDetails.extract(product(), "US")!!.screenshots
        assertEquals(2, shots.size) // the hero art is not a screenshot, the repeat is dropped
        assertEquals("https://store-images.s-microsoft.com/image/apps.1.aaa?w=1920&h=1080&q=85&mode=scale&format=jpg", shots[0].url)
        assertEquals("https://store-images.s-microsoft.com/image/apps.1.aaa?w=480&h=270&q=80&mode=scale&format=jpg", shots[0].thumbUrl)
        assertTrue(shots.all { it.source == MediaSource.MS_STORE })
    }

    @Test fun anImageOutsideTheStoreCdnIsLeftAlone() {
        val d = MsStoreDetails.extract(
            product(localized = mapOf("Images" to listOf(mapOf("ImagePurpose" to "Screenshot", "Uri" to "https://other.example/a.jpg")))),
            "US",
        )!!
        assertEquals("https://other.example/a.jpg", d.screenshots.single().url)
    }

    @Test fun capabilitiesFollowTheDisplayOrderAndUnderstandTheRealAttributeNames() {
        // Names seen on real products: XblOnlineCoop, XblOnlineMultiPlayer, XblCrossPlatformMultiPlayer, ...
        val attrs = listOf(
            "XblCloudSaves", "Capability4k", "XblOnlineMultiPlayer", "SinglePlayer", "XblOnlineCoop", "DolbyAtmos",
            "XblCrossPlatformMultiPlayer", "ConsoleGen9Optimized", "CapabilityHDR", "SpatialSound", "XblAchievements", "XboxLive",
        )
        val caps = MsStoreDetails.extract(product(attributes = attrs), "US")!!.capabilities
        assertEquals(
            listOf("single", "multi", "coop", "crossplat", "optimized", "4k", "hdr", "atmos", "spatial", "achievements", "cloudsaves"),
            caps,
        )
        assertEquals(emptyList<String>(), MsStoreDetails.extract(product(attributes = listOf("XboxLive")), "US")!!.capabilities)
    }

    @Test fun theAgeRatingFollowsTheMarket() {
        val ratings = listOf("ESRB" to "T", "PEGI" to "12", "CERO" to "B", "USK" to "12")
        assertEquals(AgeRating("CERO", "B"), MsStoreDetails.extract(product(ratings = ratings), "JP")!!.ageRating)
        assertEquals(AgeRating("ESRB", "T"), MsStoreDetails.extract(product(ratings = ratings), "US")!!.ageRating)
        assertEquals(AgeRating("USK", "12"), MsStoreDetails.extract(product(ratings = ratings), "DE")!!.ageRating)
        // A market with no preferred board falls back to PEGI, then ESRB.
        assertEquals(AgeRating("PEGI", "12"), MsStoreDetails.extract(product(ratings = ratings), "FR")!!.ageRating)
        assertEquals(AgeRating("ESRB", "T"), MsStoreDetails.extract(product(ratings = listOf("ESRB" to "T", "OTHER" to "1")), "FR")!!.ageRating)
        assertEquals(AgeRating("ZZ", "1"), MsStoreDetails.extract(product(ratings = listOf("ZZ" to "1")), "FR")!!.ageRating)
        assertNull(MsStoreDetails.extract(product(ratings = emptyList()), "US")!!.ageRating)
    }

    @Test fun aMissingDescriptionFallsBackToTheShortOne() {
        val d = MsStoreDetails.extract(product(localized = mapOf("ShortDescription" to "Only short.")), "US")!!
        assertEquals("Only short.", d.description)
        assertEquals("Only short.", d.tagline)
    }

    @Test fun releaseDatesThatAreNotIsoOrAreStorePlaceholdersAreDropped() {
        assertNull(MsStoreDetails.extract(product(release = "yesterday"), "US")!!.releaseDate)
        assertNull(MsStoreDetails.extract(product(release = null), "US")!!.releaseDate)
        assertNull(MsStoreDetails.extract(product(release = "1753-01-01T00:00:00.0000000Z"), "US")!!.releaseDate)
        assertNull(MsStoreDetails.extract(product(release = "9999-12-31T00:00:00.0000000Z"), "US")!!.releaseDate)
        assertEquals("1999-12-31", MsStoreDetails.extract(product(release = "1999-12-31T00:00:00Z"), "US")!!.releaseDate)
    }

    @Test fun videosAreKeptByKind() {
        val videos = listOf(
            mapOf("Uri" to "//v/a.mp4", "PreviewImage" to mapOf("Uri" to "//v/a.jpg")),
            mapOf("Uri" to "https://v/b.m3u8"),
            mapOf("Uri" to "//v/c.mpd?x=1"),
        )
        val d = MsStoreDetails.extract(product(localized = mapOf("Videos" to videos, "ProductDescription" to "x")), "US")!!
        assertEquals(3, d.trailers.size)
        assertEquals("https://v/a.mp4", d.trailers[0].mp4Url)
        assertEquals("https://v/a.jpg", d.trailers[0].previewUrl)
        assertEquals("https://v/b.m3u8", d.trailers[1].hlsUrl)
        assertEquals("https://v/c.mpd?x=1", d.trailers[2].dashUrl)
    }

    @Test fun cmsVideosAreTheStoresTrailers() {
        val cms = listOf(
            mapOf(
                "HLS" to "https://cdn/x-AVS.m3u8?packagedStreaming=true", "DASH" to "https://cdn/x-AVS.mpd",
                "VideoPurpose" to "trailer", "Caption" to "Rules of Spycraft",
                "PreviewImage" to mapOf("Uri" to "//img/p.jpg"),
            ),
            mapOf("HLS" to "https://cdn/y.m3u8", "VideoPurpose" to "gameplay"),
            mapOf("VideoPurpose" to "trailer"),
        )
        val d = MsStoreDetails.extract(product(localized = mapOf("CMSVideos" to cms, "Videos" to emptyList<Any>(), "ProductDescription" to "x")), "JP")!!
        assertEquals(1, d.trailers.size)
        assertEquals("https://cdn/x-AVS.m3u8?packagedStreaming=true", d.trailers[0].hlsUrl)
        assertEquals("https://cdn/x-AVS.mpd", d.trailers[0].dashUrl)
        assertEquals("https://img/p.jpg", d.trailers[0].previewUrl)
        assertEquals("Rules of Spycraft", d.trailers[0].name)
    }

    @Test fun aProductWithoutLocalizedPropertiesIsUnusable() {
        assertNull(MsStoreDetails.extract(mapOf("Properties" to emptyMap<String, Any>()), "US"))
        assertNull(MsStoreDetails.extract(mapOf("LocalizedProperties" to emptyList<Any>()), "US"))
    }
}
