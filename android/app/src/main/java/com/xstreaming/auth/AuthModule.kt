package com.xstreaming.auth

import android.content.Context
import com.xstreaming.app.AppContainer
import com.xstreaming.settings.GfnDeviceAuthClient
import com.xstreaming.settings.GfnTokenRefresh
import com.xstreaming.settings.clearXboxMembership
import com.xstreaming.settings.clearXcloudData
import com.xstreaming.settings.ensureMmkvInitialized
import com.xstreaming.settings.getGfnAccountStatus
import com.xstreaming.settings.getSettings

/**
 * Owned by S1. Builds the real [AuthRepository]; the `create` signature
 * stays as S0 defined it so AppContainer doesn't change.
 */
object AuthModule {
    fun create(container: AppContainer): AuthRepository {
        val context = container.appContext
        val api = OkHttpXboxTokenApi(container.http)
        val storage = XboxTokenStorage(container.keyValueStore)
        return DefaultAuthRepository(
            storage = storage,
            pipeline = XboxTokenPipeline(api, storage),
            // Read fresh each time: the RN app and the Settings screen write
            // "user.settings" behind any cached copy.
            settings = { authSettings(context) },
            gfnSource = AndroidGfnAccountSource(context),
            signOutHooks = AndroidXboxSignOutHooks(context),
            api = api,
        )
    }

    private fun authSettings(context: Context): AuthSettings {
        val s = getSettings(context)
        return AuthSettings(
            forceRegionIp = s.forceRegionIp,
            signalingCloudName = s.signalingCloudName,
            signalingHomeName = s.signalingHomeName,
        )
    }
}

/** GFN through the native clients the Settings screen already uses ("gfn.tokens"). */
private class AndroidGfnAccountSource(private val context: Context) : GfnAccountSource {
    override fun state(): GfnAccountState {
        val status = getGfnAccountStatus(context)
        return if (status.signedIn) {
            GfnAccountState.SignedIn(displayName = status.userName.orEmpty(), membershipTier = status.planTitle)
        } else {
            GfnAccountState.SignedOut
        }
    }

    override suspend fun accessToken(): String? = GfnTokenRefresh.getValidTokens(context)?.accessToken

    override suspend fun jwt(): String? = GfnTokenRefresh.getValidGfnJwt(context)

    override fun signOut() {
        ensureMmkvInitialized(context)
        GfnDeviceAuthClient.signOut()
    }
}

private class AndroidXboxSignOutHooks(private val context: Context) : XboxSignOutHooks {
    override fun clearMembership() = clearXboxMembership(context)
    override fun clearXcloudCatalog() = clearXcloudData(context)
}
