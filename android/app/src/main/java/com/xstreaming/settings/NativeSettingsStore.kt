package com.xstreaming.settings

import com.xstreaming.core.data.MmkvDefault

/**
 * Fixed-key accessors on the app's MMKV store, kept with the names the
 * settings and auth code already call (they used to be JNI functions patched
 * into react-native-mmkv). Same keys and same values as before; the store
 * itself is [MmkvDefault].
 */
object NativeSettingsStore {
    fun nativeGetUserSettingsJson(): String? = MmkvDefault.getString("user.settings")
    fun nativeSetUserSettingsJson(json: String) = MmkvDefault.putString("user.settings", json)

    fun nativeGetGfnTokensJson(): String? = MmkvDefault.getString("gfn.tokens")
    fun nativeSetGfnTokensJson(json: String) = MmkvDefault.putString("gfn.tokens", json)
    fun nativeClearGfnTokens() = MmkvDefault.remove("gfn.tokens")
    fun nativeGetGfnDeviceId(): String? = MmkvDefault.getString("gfn.deviceId")
    fun nativeSetGfnDeviceId(deviceId: String) = MmkvDefault.putString("gfn.deviceId", deviceId)

    // A separate device id from "gfn.deviceId": NVIDIA's device-authorize
    // OAuth flow uses that one, the CloudMatch session API this one.
    fun nativeGetGfnCloudMatchDeviceId(): String? = MmkvDefault.getString("gfn.cloudMatchDeviceId")
    fun nativeSetGfnCloudMatchDeviceId(deviceId: String) = MmkvDefault.putString("gfn.cloudMatchDeviceId", deviceId)

    fun nativeGetXboxTokenStoreJson(): String? = MmkvDefault.getString("user.tokenstore")
    fun nativeGetXboxProfileCacheJson(): String? = MmkvDefault.getString("xbox.profile.cache")

    // Session caches a settings change (e.g. force_region_ip) invalidates;
    // see SessionCaches.kt. The token "clears" store "{}", as the RN app did.
    fun nativeClearStreamToken() = MmkvDefault.putString("user.streamToken", "{}")
    fun nativeClearWebToken() = MmkvDefault.putString("user.webToken", "{}")
    fun nativeClearXboxProfileCache() = MmkvDefault.remove("xbox.profile.cache")
    fun nativeClearXboxMembership() = MmkvDefault.remove("xbox.membership.active")
    fun nativeGetXcloudDataJson(): String? = MmkvDefault.getString("user.xcloud")
    fun nativeSetXcloudDataJson(json: String) = MmkvDefault.putString("user.xcloud", json)

    // Generic, key-parameterized access, for keys that vary (e.g. GFN's
    // locale-suffixed catalog cache keys, see GfnCatalogCache.kt).
    fun nativeGetMmkvString(key: String): String? = MmkvDefault.getString(key)
    fun nativeSetMmkvString(key: String, value: String) = MmkvDefault.putString(key, value)
    fun nativeRemoveMmkvKey(key: String) = MmkvDefault.remove(key)
}
