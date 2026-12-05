package com.xstreaming.auth

import com.xstreaming.app.AppContainer
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * Owned by S1. Replace [StubAuthRepository] with the real implementation;
 * keep the `create` signature so AppContainer doesn't change.
 */
object AuthModule {
    fun create(@Suppress("UNUSED_PARAMETER") container: AppContainer): AuthRepository =
        StubAuthRepository()
}

private class StubAuthRepository : AuthRepository {
    override val xbox: StateFlow<XboxAccountState> = MutableStateFlow(XboxAccountState.Unknown)
    override val gfn: StateFlow<GfnAccountState> = MutableStateFlow(GfnAccountState.Unknown)
    override suspend fun refreshXbox(): Result<Unit> = Result.success(Unit)
    override suspend fun xcloudStreamToken(): StreamToken? = null
    override suspend fun xhomeStreamToken(): StreamToken? = null
    override suspend fun gfnAccessToken(): String? = null
    override suspend fun signOutXbox() = Unit
    override suspend fun signOutGfn() = Unit
}
