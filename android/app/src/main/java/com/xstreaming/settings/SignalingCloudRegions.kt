package com.xstreaming.settings

import android.content.Context

/** Kotlin port of entities/xbox-token/model/streamingtoken.ts's StreamingRegion -- only the fields the "Signal server" row needs (name to show/pick, isDefault for the no-match fallback). */
data class SignalingCloudRegion(val name: String, val isDefault: Boolean)

// Read side of entities/xbox-token/model/signalingCloudRegions.ts's cache:
// the signed-in account's xCloud streaming token's own getRegions(),
// mirrored into MMKV by authSession.ts's authenticationCompleted() every
// time the still-JS silent/interactive auth flow refreshes it (there's no
// bridge, this just reads the same key). Empty when nobody is signed in, or
// this device hasn't completed a silent refresh yet.
fun getSignalingCloudRegions(context: Context): List<SignalingCloudRegion> {
    ensureMmkvInitialized(context)
    val raw = NativeSettingsStore.nativeGetMmkvString("xbox.signalingCloudRegions")
    val array = parseJsonArrayOrNull(raw) ?: return emptyList()
    return array.mapNotNull { element ->
        val obj = element.takeIf { it.isJsonObject }?.asJsonObject ?: return@mapNotNull null
        val name = stringOrNull(obj, "name") ?: return@mapNotNull null
        val isDefault = obj.get("isDefault")?.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isBoolean }?.asBoolean ?: false
        SignalingCloudRegion(name, isDefault)
    }
}
