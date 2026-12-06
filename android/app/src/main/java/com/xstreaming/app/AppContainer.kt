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
class AppContainer private constructor(context: Context, private val overrides: Overrides?) {
    /**
     * Test seam (docs/e2e-testing.md): what the e2e tests replace. Anything
     * left null is built the normal way. Never set in the app.
     */
    internal class Overrides(
        val keyValueStore: KeyValueStore? = null,
        val auth: AuthRepository? = null,
        val streams: StreamSessionFactory? = null,
    )

    val appContext: Context = context.applicationContext

    val keyValueStore: KeyValueStore by lazy { overrides?.keyValueStore ?: MmkvKeyValueStore(appContext) }
    val http: OkHttpClient get() = CoreHttp.client
    val settings: SettingsRepository by lazy { SettingsRepository(appContext) }

    val auth: AuthRepository by lazy { overrides?.auth ?: AuthModule.create(this) }
    val catalog: CatalogRepository by lazy { CatalogModule.create(this) }
    val inputBindings: InputBindingsRepository by lazy { InputModule.create(this) }
    val streams: StreamSessionFactory by lazy { overrides?.streams ?: StreamModule.create(this) }

    companion object {
        @Volatile
        private var instance: AppContainer? = null

        fun get(context: Context): AppContainer =
            instance ?: synchronized(this) {
                instance ?: AppContainer(context, null).also { instance = it }
            }

        /** Test seam: replaces the process-wide container. */
        internal fun installForTest(context: Context, overrides: Overrides): AppContainer =
            synchronized(this) { AppContainer(context, overrides).also { instance = it } }
    }
}
