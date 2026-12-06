package com.xstreaming.core.data

import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Response
import java.util.concurrent.TimeUnit

/**
 * One OkHttpClient for the whole app. Features derive their own client with
 * `CoreHttp.client.newBuilder()...build()` when they need other timeouts, so
 * the connection pool and dispatcher stay shared.
 */
object CoreHttp {
    val client: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .addInterceptor(HttpStubHook.interceptor)
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(20, TimeUnit.SECONDS)
            .build()
    }
}

/**
 * Test seam (docs/e2e-testing.md): the e2e tests install an Interceptor here
 * that answers every request from fixtures. Added to every OkHttpClient the
 * app builds (CoreHttp, CatalogHttpClient, GfnSignalingClient; derived clients
 * inherit it); with nothing installed it just proceeds, so release behavior
 * is unchanged. internal: only the app module and its tests can reach it.
 */
internal object HttpStubHook {
    @Volatile
    var stub: Interceptor? = null

    val interceptor: Interceptor = Interceptor { chain ->
        val installed = stub
        if (installed == null) chain.proceed(chain.request()) else installed.intercept(chain)
    }
}
