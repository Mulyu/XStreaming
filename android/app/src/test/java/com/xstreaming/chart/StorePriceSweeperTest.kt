package com.xstreaming.chart

import com.xstreaming.core.data.InMemoryKeyValueStore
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
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.atomic.AtomicInteger

/** The Library and the Chart share one price sweep, and a failed one is not repeated at once. */
class StorePriceSweeperTest {
    private val ids = (1..120).map { "id$it" } // two batches
    private val product = { id: String -> mapOf<String, Any?>("ProductId" to id, "Properties" to mapOf("Category" to "C")) }

    private class Env(fetch: (String, (Map<*, *>) -> Unit) -> Unit) {
        val store = InMemoryKeyValueStore()
        var clock = 1_000_000L
        val sweeper = StorePriceSweeper(
            client = StorePriceClient { batch, _, _, onProduct -> fetch(batch, onProduct) },
            cache = StorePriceCache(store) { clock },
            scope = CoroutineScope(SupervisorJob() + Dispatchers.Default),
            now = { clock },
            failureCooldownMs = 120_000,
            retryDelayMs = 1,
        )
    }

    @Test fun callersOfTheSameIdsShareOneSweep() = runBlocking {
        val fetches = AtomicInteger()
        val release = CompletableDeferred<Unit>()
        val env = Env { batch, onProduct ->
            fetches.incrementAndGet()
            runBlocking { release.await() }
            batch.split(",").forEach { onProduct(product(it)) }
        }
        // UNDISPATCHED: each call has reached its wait on the sweep before the next line runs.
        val a = async(start = CoroutineStart.UNDISPATCHED) { env.sweeper.sweep(ids, "US", "en-US", "US:120") }
        val b = async(start = CoroutineStart.UNDISPATCHED) { env.sweeper.sweep(ids, "US", "en-US", "US:120") }
        release.complete(Unit)
        val ra = a.await()
        val rb = b.await()
        assertTrue(ra === rb)
        assertEquals(120, ra.genres.size)
        assertEquals(2, fetches.get()) // two batches, once
    }

    @Test fun aGoodSweepIsSavedToTheSharedCache() = runBlocking {
        val env = Env { batch, onProduct -> batch.split(",").forEach { onProduct(product(it)) } }
        env.sweeper.sweep(ids, "US", "en-US", "US:120")
        val saved = StorePriceCache(env.store) { env.clock }.fresh("US")
        assertNotNull(saved)
        assertEquals("US:120", saved!!.sig)
        assertEquals(120, saved.genres!!.size)
    }

    @Test fun aFailedSweepIsNotRepeatedUntilTheCooldownEnds() = runBlocking {
        val fetches = AtomicInteger()
        val env = Env { _, _ -> fetches.incrementAndGet(); error("offline") }
        val first = env.sweeper.sweep(ids, "US", "en-US", "US:120")
        assertFalse(first.ok)
        val afterFirst = fetches.get()
        assertTrue(afterFirst > 0)

        val cooling = env.sweeper.sweep(ids, "US", "en-US", "US:120") // cooling down: nothing fetched
        assertFalse(cooling.ok)
        assertEquals(afterFirst, fetches.get())

        env.clock += 120_001
        env.sweeper.sweep(ids, "US", "en-US", "US:120")
        assertTrue(fetches.get() > afterFirst)
    }

    @Test fun otherIdsAreNotHeldBackByAFailure() = runBlocking {
        val env = Env { batch, onProduct ->
            if ("id1," in "$batch,") error("offline")
            batch.split(",").forEach { onProduct(product(it)) }
        }
        assertFalse(env.sweeper.sweep(ids, "US", "en-US", "US:120").ok)
        val other = env.sweeper.sweep(listOf("x1", "x2"), "US", "en-US", "US:2")
        assertTrue(other.ok)
    }

    @Test fun oneCallerLeavingDoesNotCancelTheSweepForTheOther() = runBlocking {
        val release = CompletableDeferred<Unit>()
        val env = Env { batch, onProduct ->
            runBlocking { release.await() }
            batch.split(",").forEach { onProduct(product(it)) }
        }
        val leaving = async(start = CoroutineStart.UNDISPATCHED) { env.sweeper.sweep(ids, "US", "en-US", "US:120") }
        val staying = async(start = CoroutineStart.UNDISPATCHED) { env.sweeper.sweep(ids, "US", "en-US", "US:120") }
        leaving.cancelAndJoin()
        release.complete(Unit)
        assertEquals(120, staying.await().genres.size)
    }

    @Test fun aCacheWriteFailureDoesNotBlockLaterSweeps() = runBlocking {
        val fetches = AtomicInteger()
        val failingStore = object : com.xstreaming.core.data.KeyValueStore {
            override fun getString(key: String): String? = null
            override fun putString(key: String, value: String) = error("disk full")
            override fun remove(key: String) = Unit
        }
        val sweeper = StorePriceSweeper(
            client = StorePriceClient { batch, _, _, onProduct -> fetches.incrementAndGet(); batch.split(",").forEach { onProduct(product(it)) } },
            cache = StorePriceCache(failingStore),
            scope = CoroutineScope(SupervisorJob() + Dispatchers.Default),
        )
        assertTrue(sweeper.sweep(ids, "US", "en-US", "US:120").ok)
        val afterFirst = fetches.get()
        assertTrue(sweeper.sweep(ids, "US", "en-US", "US:120").ok) // not stuck on the first one
        assertTrue(fetches.get() > afterFirst)
    }

    @Test fun idSetsOfTheSameSizeAreNotTheSameSweep() = runBlocking {
        val fetches = AtomicInteger()
        val env = Env { batch, onProduct -> fetches.incrementAndGet(); batch.split(",").forEach { onProduct(product(it)) } }
        env.sweeper.sweep(listOf("a", "b"), "US", "en-US", "US:2")
        val afterFirst = fetches.get()
        val other = env.sweeper.sweep(listOf("a", "c"), "US", "en-US", "US:2")
        assertTrue(fetches.get() > afterFirst)
        assertTrue("C" in other.genres)
    }
}
