package com.xstreaming.settings

import com.xstreaming.catalog.CatalogHttpClient
import kotlinx.coroutines.suspendCancellableCoroutine
import okhttp3.Call
import okhttp3.Callback
import okhttp3.Headers
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.io.IOException
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * HTTP plumbing shared by every GFN API caller in this package
 * (GfnDeviceAuthClient's device-code sign-in, GfnTokenRefresh's token
 * refresh, and later GFN API callers) -- static headers impersonating
 * NVIDIA's own Steam Deck browser client, and the suspendCancellableCoroutine
 * + enqueue()/call.cancel() pattern that makes a request actually abort when
 * its caller's coroutine is cancelled. Extracted out of GfnDeviceAuthClient.kt
 * (which had all of this inline before any other caller needed it) rather
 * than duplicated into each new caller.
 */
internal object GfnHttp {
    const val FORM_CONTENT_TYPE = "application/x-www-form-urlencoded; charset=UTF-8"

    // Shared by GfnDeviceAuthClient.kt (sign-in) and GfnTokenRefresh.kt
    // (refresh) -- one definition instead of two copies that could drift
    // apart on a future change.
    const val TOKEN_ENDPOINT = "https://login.nvidia.com/token"

    // NVIDIA's Steam Deck OAuth client -- its device-code flow needs no
    // client secret and grants the streaming scopes needed here; the
    // refresh/client-token grants reuse the same client id.
    const val STEAM_DECK_CLIENT_ID = "q61ddeJrVt7O90Nl-P-N7I36yctih4Ml6FyXLrb6j-U"

    private const val GFN_PLAY_ORIGIN = "https://play.geforcenow.com"
    private const val GFN_PLAY_REFERER = "https://play.geforcenow.com/"
    private const val STEAM_DECK_USER_AGENT =
        "Mozilla/5.0 (X11; Linux x86_64; Steam Deck) AppleWebKit/537.36 (KHTML, like Gecko) " +
            "Chrome/128.0.0.0 Safari/537.36"

    // CatalogHttpClient.instance already has a 15s callTimeout, the same
    // every caller here needs -- no reason to rebuild it with an identical
    // one.
    val client get() = CatalogHttpClient.instance

    fun requestBuilder(contentType: String? = null): Request.Builder {
        val builder = Request.Builder()
            .header("Accept", "application/json, text/plain, */*")
            .header("Origin", GFN_PLAY_ORIGIN)
            .header("Referer", GFN_PLAY_REFERER)
            .header("User-Agent", STEAM_DECK_USER_AGENT)
        if (contentType != null) {
            builder.header("Content-Type", contentType)
        }
        return builder
    }

    // Uses enqueue()/call.cancel() rather than execute() inside
    // withContext(Dispatchers.IO): a blocking execute() isn't itself
    // cancellation-aware -- cancelling the coroutine wouldn't actually stop
    // it, it would just keep running on its IO thread until it finishes or
    // times out. invokeOnCancellation here cancels the real underlying
    // OkHttp Call immediately instead.
    //
    // [client] defaults to the shared 15s-timeout instance above, but a
    // caller whose own reference source uses a different timeout (e.g.
    // GfnCloudMatchApi's 30s, matching session.ts's CLOUDMATCH_TIMEOUT_MS)
    // passes its own derived client instead.
    suspend fun execute(request: Request, client: OkHttpClient = this.client): Pair<Int, String> {
        val (code, body, _) = executeWithHeaders(request, client)
        return code to body
    }

    // Same as execute(), but also returns the response headers -- needed by
    // callers that read a header the body doesn't carry (e.g. XboxAuthClient
    // reading SISU authenticate's own x-sessionid, the way Xal.ts's
    // doSisuAuthentication() reads `res.headers['x-sessionid']`).
    suspend fun executeWithHeaders(request: Request, client: OkHttpClient = this.client): Triple<Int, String, Headers> =
        enqueueCall(request, client) { Triple(it.code, it.body?.string() ?: "", it.headers) }

    // Same shape, but the raw response bytes instead of a decoded String --
    // needed by a caller whose response isn't text (e.g. XboxContentAccessApi's
    // protobuf body): ResponseBody.string() decodes as text using the
    // response's charset (UTF-8 if unspecified), which is lossy/destructive
    // for arbitrary binary data.
    suspend fun executeForBytes(request: Request, client: OkHttpClient = this.client): Pair<Int, ByteArray> =
        enqueueCall(request, client) { it.code to (it.body?.bytes() ?: ByteArray(0)) }

    // Shared enqueue()/call.cancel() plumbing for execute()/executeWithHeaders()/
    // executeForBytes(): a blocking execute() inside withContext(Dispatchers.IO)
    // isn't itself cancellation-aware -- cancelling the coroutine wouldn't
    // actually stop it, it would just keep running on its IO thread until it
    // finishes or times out. invokeOnCancellation here cancels the real
    // underlying OkHttp Call immediately instead. [extract] reads whatever
    // the caller needs from the still-open Response (its body consumed at
    // most once).
    private suspend fun <T> enqueueCall(request: Request, client: OkHttpClient, extract: (Response) -> T): T =
        suspendCancellableCoroutine { continuation ->
            val call = client.newCall(request)
            continuation.invokeOnCancellation { call.cancel() }
            call.enqueue(object : Callback {
                override fun onResponse(call: Call, response: Response) {
                    // Caught here, not left to propagate out of onResponse():
                    // OkHttp's own AsyncCall.run() already marks this call
                    // "successful" once onResponse() is invoked, so ANY
                    // exception thrown while reading the response (e.g. the
                    // connection resets mid-stream, IOException; or a
                    // malformed response making [extract] throw some other
                    // RuntimeException) is only logged, not turned into a
                    // callback.onFailure() -- which would leave this
                    // coroutine suspended forever, with no timeout left to
                    // rescue it either. Catches Exception, not Throwable: an
                    // Error (e.g. OutOfMemoryError) is deliberately not
                    // caught here.
                    val result = try {
                        response.use(extract)
                    } catch (e: Exception) {
                        if (continuation.isActive) {
                            continuation.resumeWithException(e)
                        }
                        return
                    }
                    continuation.resume(result)
                }

                override fun onFailure(call: Call, e: IOException) {
                    // NOT call.isCanceled(): OkHttp itself calls
                    // call.cancel() internally when its own callTimeout
                    // fires, before invoking onFailure -- checking that
                    // would wrongly suppress a real timeout failure too,
                    // leaving the coroutine suspended forever. Checking the
                    // continuation's own state instead correctly
                    // distinguishes "the user cancelled" (continuation no
                    // longer active, nothing to resume) from "OkHttp failed
                    // or timed out" (still active, must propagate).
                    if (continuation.isActive) {
                        continuation.resumeWithException(e)
                    }
                }
            })
        }
}
