package com.xstreaming.stream.xcloud

import kotlinx.coroutines.suspendCancellableCoroutine
import okhttp3.Call
import okhttp3.Callback
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import java.io.IOException
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/** [XcloudHttp] over the app's shared OkHttpClient; cancelling the caller cancels the call. */
internal class OkHttpXcloudHttp(private val client: OkHttpClient) : XcloudHttp {
    override suspend fun execute(request: XcloudHttpRequest): XcloudHttpResponse {
        val contentType = request.headers.entries
            .firstOrNull { it.key.equals("Content-Type", ignoreCase = true) }
            ?.value?.toMediaTypeOrNull()
        val body = when {
            request.body != null -> request.body.toRequestBody(contentType)
            request.method == "POST" || request.method == "PUT" -> ByteArray(0).toRequestBody(contentType)
            else -> null
        }
        val builder = Request.Builder().url(request.url).method(request.method, body)
        request.headers.forEach { (name, value) -> builder.header(name, value) }
        val okRequest = builder.build()

        return suspendCancellableCoroutine { continuation ->
            val call = client.newCall(okRequest)
            continuation.invokeOnCancellation { call.cancel() }
            call.enqueue(object : Callback {
                override fun onResponse(call: Call, response: Response) {
                    val result = try {
                        response.use { XcloudHttpResponse(it.code, it.body?.string().orEmpty()) }
                    } catch (e: Exception) {
                        if (continuation.isActive) continuation.resumeWithException(e)
                        return
                    }
                    if (continuation.isActive) continuation.resume(result)
                }

                override fun onFailure(call: Call, e: IOException) {
                    if (continuation.isActive) continuation.resumeWithException(e)
                }
            })
        }
    }
}
