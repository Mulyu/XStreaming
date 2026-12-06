package com.xstreaming.catalog

import com.xstreaming.auth.AuthRepository
import com.xstreaming.auth.GfnAccountState
import com.xstreaming.auth.StreamToken
import com.xstreaming.auth.XboxAccountState
import com.xstreaming.core.data.KeyValueStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CatalogRepositoryTest {
    private class MapStore : KeyValueStore {
        val map = HashMap<String, String>()
        override fun getString(key: String) = map[key]
        override fun putString(key: String, value: String) { map[key] = value }
        override fun remove(key: String) { map.remove(key) }
    }

    private class FakeAuth(
        var xcloud: StreamToken? = StreamToken("gs", "https://host"),
        var gfnJwt: String? = "jwt",
    ) : AuthRepository {
        override val xbox = MutableStateFlow<XboxAccountState>(XboxAccountState.SignedIn("tag", gamePassActive = true))
        override val gfn = MutableStateFlow<GfnAccountState>(GfnAccountState.Unknown)
        override suspend fun refreshXbox() = Result.success(Unit)
        override suspend fun xcloudStreamToken() = xcloud
        override suspend fun xhomeStreamToken(): StreamToken? = null
        override suspend fun gfnAccessToken() = gfnJwt
        override suspend fun signOutXbox() = Unit
        override suspend fun signOutGfn() = Unit
    }

    private class FakeRemote : CatalogRemote {
        var xcloud: XcloudLoad = XcloudLoad.Loaded(
            1,
            listOf(mapOf("ProductTitle" to "Halo", "productId" to "P1", "titleId" to "HALO", "details" to mapOf("hasEntitlement" to true))),
        )
        var owned = GfnCatalogClient.OwnedGamesResult(
            listOf(mapOf("id" to "2", "title" to "Diablo IV", "store" to "STEAM", "genres" to emptyList<String>(), "owned" to true)),
            true,
        )
        var full = GfnCatalogClient.FullCatalogResult(
            listOf(mapOf("id" to "2", "title" to "Diablo IV", "store" to "STEAM", "genres" to emptyList<String>())),
            true,
            1,
        )
        var calls = 0
        var lastLang: String? = null
        var lastLocale: String? = null

        override suspend fun xcloudTitles(host: String, gsToken: String, lang: String): XcloudLoad {
            calls++; lastLang = lang; return xcloud
        }
        override suspend fun gfnOwnedGames(token: String, graphqlLocale: String): GfnCatalogClient.OwnedGamesResult {
            calls++; lastLocale = graphqlLocale; return owned
        }
        override suspend fun gfnFullCatalog(token: String, graphqlLocale: String): GfnCatalogClient.FullCatalogResult {
            calls++; return full
        }
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val kv = MapStore()
    private val auth = FakeAuth()
    private val remote = FakeRemote()
    private var now = 1_000_000_000_000L

    private fun repo() = DefaultCatalogRepository(
        auth = auth,
        store = CatalogStore(kv) { now },
        remote = remote,
        scope = scope,
        appLocale = { "ja" },
        preferredGameLanguage = { "zh-CN" },
        failureMessage = { "failed" },
    )

    @After fun tearDown() = scope.cancel()

    private suspend fun DefaultCatalogRepository.settled(): CatalogState =
        withTimeout(5_000) { state.first { it !is CatalogState.Loading } }

    @Test fun refreshLoadsBothServicesAndCaches() = runBlocking {
        val r = repo()
        r.refresh()
        val s = r.state.value as CatalogState.Ready
        assertEquals(listOf("Diablo IV", "Halo"), s.titles.map { it.title })
        assertTrue(r.find("diablo iv")!!.isOwned)
        assertEquals("HALO", r.find("halo")?.xcloud?.streamingId)
        assertEquals("zh-TW", remote.lastLang)
        assertEquals("ja_JP", remote.lastLocale)
        assertNotNull(kv.getString("gfn.fullCatalog.v3.ja-JP"))
        assertNotNull(kv.getString("gfn.ownedGames.v3.ja-JP"))
        assertTrue(kv.getString("xcloud.catalog.status")!!.contains("\"loaded\""))
    }

    @Test fun secondInstancePaintsFromCacheWithoutFetching() = runBlocking {
        repo().refresh()
        remote.calls = 0
        val r2 = repo()
        val s = r2.settled() as CatalogState.Ready
        assertEquals(2, s.titles.size)
        r2.refresh()
        assertEquals(0, remote.calls)
        r2.refresh(force = true)
        assertEquals(3, remote.calls)
    }

    @Test fun staleCachesAreRefetched() = runBlocking {
        repo().refresh()
        remote.calls = 0
        now += 25L * 60 * 60 * 1000
        repo().refresh()
        assertEquals(3, remote.calls)
    }

    @Test fun keepsOtherFieldsOfTheSharedXcloudBlob() = runBlocking {
        kv.putString("user.xcloud", """{"starTitles":["A"],"newTitles":[{"id":1}],"cacheTime":5}""")
        repo().refresh()
        val blob = kv.getString("user.xcloud")!!
        assertTrue(blob, blob.contains("\"starTitles\":[\"A\"]"))
        assertTrue(blob, blob.contains("\"newTitles\":[{\"id\":1}]"))
        assertTrue(blob, blob.contains("\"titlesAt\":$now"))
        assertFalse(blob, blob.contains("E12"))
    }

    @Test fun failedWhenEverySourceFailsKeepsStaleTitles() = runBlocking {
        repo().refresh()
        remote.xcloud = XcloudLoad.Failed
        remote.owned = GfnCatalogClient.OwnedGamesResult(emptyList(), false)
        remote.full = GfnCatalogClient.FullCatalogResult(emptyList(), false, null)
        val r = repo()
        r.refresh(force = true)
        val s = r.state.value as CatalogState.Failed
        assertEquals("failed", s.message)
        assertEquals(2, s.stale.size)
    }

    @Test fun partialFailureIsReady() = runBlocking {
        remote.xcloud = XcloudLoad.Failed
        val r = repo()
        r.refresh()
        val s = r.state.value as CatalogState.Ready
        assertEquals(listOf("Diablo IV"), s.titles.map { it.title })
    }

    @Test fun signedOutEverywhereIsEmptyReady() = runBlocking {
        auth.xcloud = null
        auth.gfnJwt = null
        val r = repo()
        r.refresh()
        assertEquals(CatalogState.Ready(emptyList()), r.state.value)
        assertEquals(0, remote.calls)
        assertNull(r.find("halo"))
    }

    @Test fun lapsedGamePassRebuildsLive() = runBlocking {
        val r = repo()
        r.refresh()
        assertTrue(r.find("halo")!!.isOwned)
        auth.xbox.value = XboxAccountState.SignedIn("tag", gamePassActive = false)
        withTimeout(5_000) {
            r.state.first { (it as? CatalogState.Ready)?.titles?.firstOrNull { t -> t.key == "halo" }?.isOwned == false }
        }
        Unit
    }
}
