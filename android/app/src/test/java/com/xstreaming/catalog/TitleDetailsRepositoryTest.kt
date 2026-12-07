package com.xstreaming.catalog

import com.xstreaming.chart.StoreRating
import com.xstreaming.core.data.InMemoryKeyValueStore
import com.xstreaming.core.data.KeyValueStore
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.atomic.AtomicInteger

class TitleDetailsRepositoryTest {
    private class FakeSources : TitleDetailsSources {
        val msCalls = AtomicInteger()
        val gfnCalls = AtomicInteger()
        val steamCalls = AtomicInteger()
        var ms: () -> TitleDetails? = { TitleDetails(tagline = "ms tagline", description = "ms description", developer = "MS Dev") }
        var gfn: () -> SourceResult = {
            SourceResult(TitleDetails(publisher = "GFN Pub", screenshots = listOf(MediaImage("https://gfn/1.jpg", null, MediaSource.GFN))))
        }
        override var gfnSignedIn: Boolean = true
        var steam: () -> SourceResult = {
            SourceResult(
                TitleDetails(
                    trailers = listOf(TitleTrailer(hlsUrl = "https://steam/t.m3u8", source = MediaSource.STEAM)),
                    steamRating = StoreRating.Review("Very Positive", StoreRating.Sentiment.POSITIVE, 92, 100),
                ),
            )
        }
        var gate: CompletableDeferred<Unit>? = null
        var lastGfnLocale = ""
        var lastSteam: List<String> = emptyList()

        override suspend fun microsoft(productId: String, market: String, language: String): TitleDetails? {
            msCalls.incrementAndGet()
            gate?.await()
            return ms()
        }

        override suspend fun gfn(gfnAppId: String, graphqlLocale: String): SourceResult {
            gfnCalls.incrementAndGet()
            lastGfnLocale = graphqlLocale
            return gfn()
        }

        override suspend fun steam(appId: String, title: String, cc: String, steamLanguage: String): SourceResult {
            steamCalls.incrementAndGet()
            lastSteam = listOf(appId, title, cc, steamLanguage)
            return steam()
        }
    }

    private class Env(
        val store: KeyValueStore = InMemoryKeyValueStore(),
        val sources: FakeSources = FakeSources(),
        var clock: Long = 10_000_000L,
        locale: String = "ja",
    ) {
        val repo = TitleDetailsRepository(
            kv = store,
            sources = sources,
            scope = CoroutineScope(SupervisorJob() + Dispatchers.Default),
            appLocale = { locale },
            now = { clock },
            failureCooldownMs = 120_000,
        )
    }

    private fun title(key: String = "neon harbor", xcloud: Boolean = true, gfn: Boolean = true, steamId: String? = "100") = CatalogTitle(
        key = key,
        title = "Neon Harbor",
        xcloud = if (xcloud) XcloudEntry(productId = "9XCLOUD", streamingId = "s", hasEntitlement = true) else null,
        gfn = if (gfn) GfnEntry(listOf(GfnVariant(appId = "v1", store = "Steam", title = "Neon Harbor", steamAppId = steamId, gfnAppId = "uuid-1"))) else null,
    )

    @Test fun mergesTheThreeSourcesAndCachesTheResult() = runBlocking {
        val env = Env()
        val d = env.repo.load(title(), "JP", "ja-JP")
        assertEquals("ms tagline", d.tagline)
        assertEquals("MS Dev", d.developer)
        assertEquals("GFN Pub", d.publisher)
        assertEquals(1, d.screenshots.size)
        assertEquals(1, d.trailers.size)
        assertNotNull(d.steamRating)
        assertEquals(listOf("100", "Neon Harbor", "JP", "japanese"), env.sources.lastSteam)
        assertEquals("ja_JP", env.sources.lastGfnLocale)

        // The second call needs no network, and the instant lookup has it too.
        val again = env.repo.load(title(), "JP", "ja-JP")
        assertEquals(d, again)
        assertEquals(1, env.sources.msCalls.get())
        assertEquals(1, env.sources.gfnCalls.get())
        assertEquals(1, env.sources.steamCalls.get())
        assertEquals(d, env.repo.cached("neon harbor"))
    }

    @Test fun onlyTheSourcesThatApplyAreAsked() = runBlocking {
        val xcloudOnly = Env()
        xcloudOnly.repo.load(title(gfn = false), "US", "en-US")
        assertEquals(listOf(1, 0, 0), listOf(xcloudOnly.sources.msCalls.get(), xcloudOnly.sources.gfnCalls.get(), xcloudOnly.sources.steamCalls.get()))

        val gfnOnly = Env()
        gfnOnly.repo.load(title(xcloud = false), "US", "en-US")
        assertEquals(listOf(0, 1, 1), listOf(gfnOnly.sources.msCalls.get(), gfnOnly.sources.gfnCalls.get(), gfnOnly.sources.steamCalls.get()))

        val noSteamId = Env()
        noSteamId.repo.load(title(steamId = null), "US", "en-US")
        assertEquals(0, noSteamId.sources.steamCalls.get())

        // A wishlisted title outside every catalog is found by its store refs.
        val wishlist = Env()
        wishlist.repo.load(title(xcloud = false, gfn = false), "US", "en-US", TitleRefs(xboxProductId = "9WISH", steamAppId = "555"))
        assertEquals(listOf(1, 0, 1), listOf(wishlist.sources.msCalls.get(), wishlist.sources.gfnCalls.get(), wishlist.sources.steamCalls.get()))
    }

    @Test fun concurrentCallersShareOneFetch() = runBlocking {
        val env = Env()
        env.sources.gate = CompletableDeferred()
        val a = async(start = CoroutineStart.UNDISPATCHED) { env.repo.load(title(), "JP", "ja-JP") }
        val b = async(start = CoroutineStart.UNDISPATCHED) { env.repo.load(title(), "JP", "ja-JP") }
        env.sources.gate!!.complete(Unit)
        assertEquals(a.await(), b.await())
        assertEquals(1, env.sources.msCalls.get())
    }

    @Test fun oneCallerLeavingDoesNotCancelTheFetchForTheOther() = runBlocking {
        val env = Env()
        env.sources.gate = CompletableDeferred()
        val leaving = async(start = CoroutineStart.UNDISPATCHED) { env.repo.load(title(), "JP", "ja-JP") }
        val staying = async(start = CoroutineStart.UNDISPATCHED) { env.repo.load(title(), "JP", "ja-JP") }
        leaving.cancelAndJoin()
        env.sources.gate!!.complete(Unit)
        assertEquals("ms tagline", staying.await().tagline)
    }

    @Test fun theCacheExpiresAfterADayAndFollowsTheRegion() = runBlocking {
        val env = Env()
        env.repo.load(title(), "JP", "ja-JP")
        env.repo.load(title(), "US", "en-US") // another market and language: fetched again
        assertEquals(2, env.sources.msCalls.get())
        env.repo.load(title(), "US", "en-US")
        assertEquals(2, env.sources.msCalls.get())

        env.clock += TitleDetailsRepository.TTL_MS - 1
        env.repo.load(title(), "US", "en-US")
        assertEquals(2, env.sources.msCalls.get())
        env.clock += 2
        assertNull(env.repo.cached("neon harbor"))
        env.repo.load(title(), "US", "en-US")
        assertEquals(3, env.sources.msCalls.get())
    }

    @Test fun theCacheSurvivesARestart() = runBlocking {
        val store = InMemoryKeyValueStore()
        val first = Env(store = store)
        val d = first.repo.load(title(), "JP", "ja-JP")

        val second = Env(store = store, clock = first.clock + 1000)
        assertEquals(d, second.repo.cached("neon harbor"))
        assertEquals(d, second.repo.load(title(), "JP", "ja-JP"))
        assertEquals(0, second.sources.msCalls.get())
        assertTrue(store.getString(TitleDetailsRepository.KEY)!!.contains("ms tagline"))
    }

    @Test fun onlyTheFortyMostRecentlyUsedTitlesAreKept() = runBlocking {
        val store = InMemoryKeyValueStore()
        val env = Env(store = store)
        for (i in 1..45) {
            env.clock += 1000
            env.repo.load(title(key = "title $i"), "JP", "ja-JP")
        }
        val restarted = Env(store = store, clock = env.clock)
        assertNull(restarted.repo.cached("title 1"))
        assertNull(restarted.repo.cached("title 5"))
        assertNotNull(restarted.repo.cached("title 6"))
        assertNotNull(restarted.repo.cached("title 45"))
        val saved = com.google.gson.JsonParser.parseString(store.getString(TitleDetailsRepository.KEY)).asJsonObject
        assertEquals(TitleDetailsRepository.MAX_ENTRIES, saved.size())
    }

    @Test fun aFailedSourceLeavesOutItsPartOnlyAndNothingIsCached() = runBlocking {
        val env = Env()
        env.sources.ms = { error("offline") }
        val d = env.repo.load(title(), "JP", "ja-JP")
        assertNull(d.developer) // MS failed
        assertEquals("GFN Pub", d.publisher) // the others are kept
        assertNotNull(d.steamRating)
        assertNull(env.repo.cached("neon harbor"))
        assertNull(env.store.getString(TitleDetailsRepository.KEY))
    }

    @Test fun anIncompleteSteamSourceIsNotCachedEither() = runBlocking {
        val env = Env()
        env.sources.steam = { SourceResult(TitleDetails(trailers = listOf(TitleTrailer(hlsUrl = "h", source = MediaSource.STEAM))), complete = false) }
        val d = env.repo.load(title(), "JP", "ja-JP")
        assertEquals(1, d.trailers.size)
        assertNull(env.repo.cached("neon harbor"))
    }

    @Test fun afterAFailureTheSameTitleIsLeftAloneUntilTheCooldownEnds() = runBlocking {
        val env = Env()
        env.sources.ms = { error("offline") }
        val first = env.repo.load(title(), "JP", "ja-JP")
        val calls = env.sources.msCalls.get()

        val during = env.repo.load(title(), "JP", "ja-JP")
        assertEquals(first, during) // the partial result again
        assertEquals(calls, env.sources.msCalls.get()) // nothing was fetched

        env.clock += 120_001
        env.sources.ms = { TitleDetails(developer = "MS Dev") }
        val after = env.repo.load(title(), "JP", "ja-JP")
        assertEquals("MS Dev", after.developer)
        assertTrue(env.sources.msCalls.get() > calls)
        assertNotNull(env.repo.cached("neon harbor")) // complete this time
    }

    @Test fun anotherTitleIsNotHeldBackByAFailure() = runBlocking {
        val env = Env()
        env.sources.ms = { error("offline") }
        env.repo.load(title(key = "a"), "JP", "ja-JP")
        env.sources.ms = { TitleDetails(developer = "Fine") }
        assertEquals("Fine", env.repo.load(title(key = "b"), "JP", "ja-JP").developer)
    }

    @Test fun nothingFoundIsCachedToo() = runBlocking {
        // A title no service knows is not asked about on every visit.
        val env = Env()
        env.sources.ms = { null }
        env.sources.gfn = { SourceResult(null) }
        env.sources.steam = { SourceResult(null) }
        assertTrue(env.repo.load(title(), "JP", "ja-JP").isEmpty)
        assertTrue(env.repo.load(title(), "JP", "ja-JP").isEmpty)
        assertEquals(1, env.sources.msCalls.get())
        assertNotNull(env.store.getString(TitleDetailsRepository.KEY))
    }

    @Test fun aGfnFailureWhileSignedInIsNotCached() = runBlocking {
        val env = Env()
        env.sources.gfn = { SourceResult(null, complete = false) } // token refresh failed, or GFN did not answer
        env.repo.load(title(), "JP", "ja-JP")
        assertNull(env.repo.cached("neon harbor"))
        assertNull(env.store.getString(TitleDetailsRepository.KEY))
    }

    @Test fun detailsMadeWhileSignedOutOfGfnAreFetchedAgainOnceItCanBeAsked() = runBlocking {
        val env = Env()
        env.sources.gfnSignedIn = false
        env.sources.gfn = { SourceResult(null) } // nothing to ask while signed out
        val signedOut = env.repo.load(title(), "JP", "ja-JP")
        assertNull(signedOut.screenshots.firstOrNull { it.source == MediaSource.GFN })
        env.repo.load(title(), "JP", "ja-JP") // still signed out: the cache serves it
        assertEquals(1, env.sources.msCalls.get())

        env.sources.gfnSignedIn = true
        env.sources.gfn = { SourceResult(TitleDetails(publisher = "GFN Pub", screenshots = listOf(MediaImage("https://gfn/1.jpg", null, MediaSource.GFN)))) }
        val signedIn = env.repo.load(title(), "JP", "ja-JP")
        assertEquals(2, env.sources.msCalls.get()) // fetched again
        assertEquals(MediaSource.GFN, signedIn.screenshots.single().source)

        env.repo.load(title(), "JP", "ja-JP") // now complete with GFN: cached
        assertEquals(2, env.sources.msCalls.get())
    }

    @Test fun aTitleWithoutAGfnEntryDoesNotCareAboutTheGfnSignIn() = runBlocking {
        val env = Env()
        env.sources.gfnSignedIn = false
        env.repo.load(title(gfn = false), "JP", "ja-JP")
        env.sources.gfnSignedIn = true
        env.repo.load(title(gfn = false), "JP", "ja-JP")
        assertEquals(1, env.sources.msCalls.get())
    }

    @Test fun aCacheWriteFailureStillReturnsTheDetails() = runBlocking {
        val failing = object : KeyValueStore {
            override fun getString(key: String): String? = null
            override fun putString(key: String, value: String) = error("disk full")
            override fun remove(key: String) = Unit
        }
        val env = Env(store = failing)
        assertEquals("ms tagline", env.repo.load(title(), "JP", "ja-JP").tagline)
        // ...and the title is not stuck: it can be loaded again (the memory copy serves it).
        assertEquals("ms tagline", env.repo.load(title(), "JP", "ja-JP").tagline)
        assertEquals(1, env.sources.msCalls.get())
    }

    @Test fun aDamagedCacheIsTreatedAsEmpty() = runBlocking {
        val store = InMemoryKeyValueStore().apply { putString(TitleDetailsRepository.KEY, "{not json") }
        val env = Env(store = store)
        assertNull(env.repo.cached("neon harbor"))
        assertEquals("ms tagline", env.repo.load(title(), "JP", "ja-JP").tagline)
        assertFalse(store.getString(TitleDetailsRepository.KEY)!!.startsWith("{not"))
    }

    @Test fun everyFieldSurvivesTheCacheRoundTrip() = runBlocking {
        val full = TitleDetails(
            tagline = "t", description = "d", developer = "dev", publisher = "pub", releaseDate = "2021-11-09",
            ageRating = AgeRating("CERO", "B"), capabilities = listOf("single", "4k"),
            screenshots = listOf(MediaImage("u", "t", MediaSource.MS_STORE), MediaImage("u2", null, MediaSource.STEAM)),
            trailers = listOf(TitleTrailer("h", "d", "p", "n", MediaSource.STEAM, "m")),
            steamRating = StoreRating.Review("Mixed", StoreRating.Sentiment.MIXED, 55, 12),
        )
        assertEquals(full, TitleDetailsJson.fromJson(TitleDetailsJson.toJson(full)))
        assertEquals(TitleDetails(), TitleDetailsJson.fromJson(TitleDetailsJson.toJson(TitleDetails())))
    }

    @Test fun truncationNeverSplitsASurrogatePair() {
        val text = "a".repeat(3999) + "😀" + "tail" // the emoji spans units 3999 and 4000
        val cut = TitleDetailsMerge.truncate(text, TitleDetailsMerge.MAX_DESCRIPTION_CHARS)
        assertEquals(3999, cut.length)
        assertFalse(Character.isHighSurrogate(cut.last()))
        assertEquals("short", TitleDetailsMerge.truncate("short", 10))
    }
}
