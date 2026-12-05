package com.xstreaming.core.data

import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit

/**
 * One OkHttpClient for the whole app. Features derive their own client with
 * `CoreHttp.client.newBuilder()...build()` when they need other timeouts, so
 * the connection pool and dispatcher stay shared.
 */
object CoreHttp {
    val client: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(20, TimeUnit.SECONDS)
            .build()
    }
}
