package com.xstreaming.app

import android.content.Context
import com.xstreaming.auth.AuthModule
import com.xstreaming.auth.AuthRepository
import com.xstreaming.catalog.CatalogModule
import com.xstreaming.catalog.CatalogRepository
import com.xstreaming.core.data.CoreHttp
import com.xstreaming.core.data.KeyValueStore
import com.xstreaming.core.data.MmkvKeyValueStore
import com.xstreaming.core.data.SettingsRepository
import com.xstreaming.input.InputBindingsRepository
import com.xstreaming.input.InputModule
import com.xstreaming.stream.StreamModule
import com.xstreaming.stream.StreamSessionFactory
import okhttp3.OkHttpClient

/**
 * Manual dependency container (no Hilt: build time and APK size). Owned by
 * S0. Each feature stream fills in its own `XxxModule.create(container)` and
 * never edits this file; a new top-level dependency is added here in the PR
 * that introduces it.
 */
class AppContainer private constructor(context: Context) {
    val appContext: Context = context.applicationContext

    val keyValueStore: KeyValueStore by lazy { MmkvKeyValueStore(appContext) }
    val http: OkHttpClient get() = CoreHttp.client
    val settings: SettingsRepository by lazy { SettingsRepository(appContext) }

    val auth: AuthRepository by lazy { AuthModule.create(this) }
    val catalog: CatalogRepository by lazy { CatalogModule.create(this) }
    val inputBindings: InputBindingsRepository by lazy { InputModule.create(this) }
    val streams: StreamSessionFactory by lazy { StreamModule.create(this) }

    companion object {
        @Volatile
        private var instance: AppContainer? = null

        fun get(context: Context): AppContainer =
            instance ?: synchronized(this) {
                instance ?: AppContainer(context).also { instance = it }
            }
    }
}
