package com.xstreaming.chart

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.async
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.security.MessageDigest
import java.util.Locale

/**
 * The full-catalog price sweep, shared by the Library and the Chart.
 *
 * Both screens ask for the same prices as soon as the catalog loads, so each used to
 * run its own sweep side by side (twice the traffic and twice the memory), and the
 * Library started the whole sweep again on every later catalog update after a failure.
 * Here a sweep of the same ids runs once and every caller waits for that one result,
 * and after a failed sweep the same ids are not fetched again for [failureCooldownMs].
 */
class StorePriceSweeper(
    private val client: StorePriceClient,
    private val cache: StorePriceCache,
    /** Owns the running sweep, so one caller leaving does not cancel it for the others. */
    private val scope: CoroutineScope,
    private val now: () -> Long = System::currentTimeMillis,
    private val failureCooldownMs: Long = 2 * 60_000L,
    private val retryDelayMs: Long = 15_000,
) {
    private val lock = Mutex()
    private val inFlight = HashMap<String, Deferred<StoreProducts>>()
    private val failedAt = HashMap<String, Long>()
    private val lastFailed = HashMap<String, StoreProducts>()

    /**
     * Prices for [ids]; a good result is saved to the shared price cache. While the
     * same ids are cooling down from a failed sweep nothing is fetched and that
     * sweep's (partial, `ok == false`) result is returned again.
     * [sig] names the id set, as the callers' own signatures do.
     */
    suspend fun sweep(ids: List<String>, market: String, language: String, sig: String): StoreProducts {
        // The ids are part of the key: two id sets with the same count are not the same sweep.
        val key = "$market|$language|$sig|${idsDigest(ids)}"
        val sweep = lock.withLock {
            // A failed sweep's partial result is only kept while it can still be handed back.
            val stale = failedAt.filterValues { now() - it >= failureCooldownMs }.keys
            stale.forEach { failedAt.remove(it); lastFailed.remove(it) }
            inFlight[key] ?: run {
                val failed = failedAt[key]
                val last = lastFailed[key]
                if (failed != null && last != null && now() - failed < failureCooldownMs) return last
                scope.async {
                    val result = try {
                        client.fetchWithRetry(ids, market, language, baseDelayMs = retryDelayMs)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        StoreProducts(ok = false)
                    }
                    try {
                        if (result.ok) withContext(Dispatchers.IO) { cache.save(result, market, sig) }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        // The cache could not be written; the prices themselves are good.
                    } finally {
                        // Always leave the map clean, or this key could never be swept again.
                        withContext(NonCancellable) {
                            lock.withLock {
                                inFlight.remove(key)
                                if (result.ok) {
                                    failedAt.remove(key)
                                    lastFailed.remove(key)
                                } else {
                                    failedAt[key] = now()
                                    lastFailed[key] = result
                                }
                            }
                        }
                    }
                    result
                }.also { inFlight[key] = it }
            }
        }
        return sweep.await()
    }

    private fun idsDigest(ids: List<String>): String {
        val joined = ids.map { it.uppercase(Locale.ROOT) }.distinct().sorted().joinToString(",")
        return MessageDigest.getInstance("SHA-1").digest(joined.toByteArray()).joinToString("") { "%02x".format(it) }
    }
}
