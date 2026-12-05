package com.xstreaming.auth

import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.xstreaming.core.data.KeyValueStore
import com.xstreaming.settings.firstXuiClaim
import com.xstreaming.settings.longOrNull
import com.xstreaming.settings.objOrNull
import com.xstreaming.settings.parseJsonObjectOrNull
import com.xstreaming.settings.stringOrNull
import java.time.Instant
import java.time.temporal.ChronoUnit

/**
 * The Xbox token caches the RN app keeps in MMKV, read and written with the
 * exact keys and JSON shapes entities/xbox-token writes, so the RN app and
 * the native app can hand a signed-in user back and forth:
 *
 * - "user.tokenstore"            tokenstore.ts: {userToken, sisuToken?, tokenUpdateTime}
 * - "user.streamToken"           streamTokenStore.ts: {xHomeToken?, xCloudToken?}, each a
 *                                serialized StreamingToken {data, _objectCreateTime}
 * - "user.webToken"              webTokenStore.ts: a serialized XstsToken {data}
 * - "xbox.profile.cache"         profileCache.ts: {profile: {gamertag?, accountTier?}, ts}
 * - "xbox.signalingCloudRegions" signalingCloudRegions.ts: [{name, isDefault}]
 *
 * Plain functions over [KeyValueStore] so they run in JVM tests against
 * InMemoryKeyValueStore. Never rename a key or reshape a value here.
 */
internal object XboxTokenKeys {
    const val TOKEN_STORE = "user.tokenstore"
    const val STREAM_TOKEN = "user.streamToken"
    const val WEB_TOKEN = "user.webToken"
    const val PROFILE_CACHE = "xbox.profile.cache"
    const val SIGNALING_CLOUD_REGIONS = "xbox.signalingCloudRegions"
}

/** Which sign-in produced the stored tokens (tokenstore.ts's getAuthenticationMethod()). */
internal enum class XboxAuthMethod { XAL, MSAL, NONE }

/** Seconds from [nowMs] until the ISO instant [iso] (Token.calculateSecondsLeft()); null when unparseable. */
internal fun secondsUntil(iso: String?, nowMs: Long): Long? {
    if (iso.isNullOrEmpty()) return null
    return try {
        Math.floorDiv(Instant.parse(iso).toEpochMilli() - nowMs, 1000L)
    } catch (e: Exception) {
        null
    }
}

internal data class StoredXboxTokens(
    /** Raw oauth20_token.srf / MSAL token response plus the `expires_on` tokenstore.ts adds. */
    val userToken: JsonObject?,
    /** Raw SISU authorize response (XAL sign-ins only). */
    val sisuToken: JsonObject?,
    val tokenUpdateTime: Long,
) {
    val method: XboxAuthMethod
        get() = when {
            sisuToken != null -> XboxAuthMethod.XAL
            userToken != null -> XboxAuthMethod.MSAL
            else -> XboxAuthMethod.NONE
        }

    val refreshToken: String? get() = stringOrNull(userToken, "refresh_token")
    val accessToken: String? get() = stringOrNull(userToken, "access_token")

    /** The SISU UserToken.Token every XAL XSTS authorize call is made from. */
    val sisuUserTokenValue: String? get() = stringOrNull(objOrNull(sisuToken, "UserToken"), "Token")

    fun userTokenSecondsLeft(nowMs: Long): Long =
        secondsUntil(stringOrNull(userToken, "expires_on"), nowMs) ?: 0L

    /** SisuToken.isValid(): Title, User and Authorization tokens all still valid. */
    fun sisuValid(nowMs: Long): Boolean {
        val sisu = sisuToken ?: return false
        return listOf("TitleToken", "UserToken", "AuthorizationToken").all { key ->
            (secondsUntil(stringOrNull(objOrNull(sisu, key), "NotAfter"), nowMs) ?: 0L) > 0L
        }
    }

    /** SisuToken.getGamertag(), with the "mgt" fallback AccountStatus.kt also reads. */
    val sisuGamertag: String?
        get() {
            val claim = firstXuiClaim(objOrNull(sisuToken, "AuthorizationToken"))
            return stringOrNull(claim, "gtg")?.takeIf { it.isNotEmpty() }
                ?: stringOrNull(claim, "mgt")?.takeIf { it.isNotEmpty() }
        }
}

/** A serialized StreamingToken: the gssv /v2/login/user response and when it was fetched. */
internal data class CachedStreamingToken(val data: JsonObject, val createdAt: Long) {
    val gsToken: String? get() = stringOrNull(data, "gsToken")
    val market: String? get() = stringOrNull(data, "market")

    /** streamTokenStore.ts's isStreamTokenValid(): more than a minute left. */
    fun isFresh(nowMs: Long): Boolean {
        val duration = longOrNull(data, "durationInSeconds") ?: return false
        if (duration <= 0L) return false
        return createdAt + duration * 1000L - nowMs > 60_000L
    }

    fun regions(): List<StreamRegion> {
        val array = try {
            objOrNull(data, "offeringSettings")?.getAsJsonArray("regions")
        } catch (e: Exception) {
            null
        } ?: return emptyList()
        return array.mapNotNull { element ->
            val obj = element.takeIf { it.isJsonObject }?.asJsonObject ?: return@mapNotNull null
            val name = stringOrNull(obj, "name") ?: return@mapNotNull null
            val baseUri = stringOrNull(obj, "baseUri") ?: return@mapNotNull null
            val isDefault = obj.get("isDefault")?.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isBoolean }?.asBoolean ?: false
            StreamRegion(name, baseUri, isDefault)
        }
    }

    fun toJson(): JsonObject = JsonObject().apply {
        add("data", data)
        addProperty("_objectCreateTime", createdAt)
    }

    companion object {
        fun fromJson(obj: JsonObject?): CachedStreamingToken? {
            val data = objOrNull(obj, "data") ?: return null
            return CachedStreamingToken(data, longOrNull(obj, "_objectCreateTime") ?: 0L)
        }
    }
}

internal data class CachedStreamingTokens(
    val xHome: CachedStreamingToken?,
    val xCloud: CachedStreamingToken?,
)

/** An XSTS token response ({Token, NotAfter, DisplayClaims}). */
internal data class XstsToken(val data: JsonObject) {
    val token: String? get() = stringOrNull(data, "Token")
    val userHash: String? get() = stringOrNull(firstXuiClaim(data), "uhs")
    val gamertag: String? get() = stringOrNull(firstXuiClaim(data), "gtg")?.takeIf { it.isNotEmpty() }

    fun secondsLeft(nowMs: Long): Long = secondsUntil(stringOrNull(data, "NotAfter"), nowMs) ?: 0L
}

internal data class XboxProfile(val gamertag: String?, val accountTier: String?)

internal data class CachedXboxProfile(val profile: XboxProfile, val ts: Long)

/**
 * StreamingToken.getDefaultRegion(): the region the user picked in Settings
 * (signaling_home_name for xHome tokens, signaling_cloud_name otherwise),
 * else the one the service marks as default.
 */
internal fun pickRegion(regions: List<StreamRegion>, homeName: String, cloudName: String): StreamRegion? {
    val isXHome = regions.any { it.baseUri.contains("xhome") }
    val wanted = if (isXHome) homeName else cloudName
    return regions.lastOrNull { it.name == wanted } ?: regions.firstOrNull { it.isDefault }
}

/** profile.ts's parseXboxProfile(): null unless it carries a gamertag or a tier. */
internal fun parseXboxProfile(body: JsonObject?): XboxProfile? {
    val users = try {
        body?.getAsJsonArray("profileUsers")
    } catch (e: Exception) {
        null
    }
    val first = users?.firstOrNull()?.takeIf { it.isJsonObject }?.asJsonObject
    val settings = try {
        first?.getAsJsonArray("settings")
    } catch (e: Exception) {
        null
    } ?: return null
    fun value(id: String): String? = settings
        .mapNotNull { it.takeIf { e -> e.isJsonObject }?.asJsonObject }
        .firstOrNull { stringOrNull(it, "id") == id }
        ?.let { stringOrNull(it, "value") }
        ?.takeIf { it.isNotEmpty() }
    val profile = XboxProfile(gamertag = value("Gamertag"), accountTier = value("AccountTier"))
    return if (profile.gamertag != null || profile.accountTier != null) profile else null
}

internal class XboxTokenStorage(private val store: KeyValueStore) {

    fun loadTokens(): StoredXboxTokens {
        val json = parseJsonObjectOrNull(store.getString(XboxTokenKeys.TOKEN_STORE))
        return StoredXboxTokens(
            userToken = objOrNull(json, "userToken"),
            sisuToken = objOrNull(json, "sisuToken"),
            tokenUpdateTime = longOrNull(json, "tokenUpdateTime") ?: 0L,
        )
    }

    /**
     * tokenstore.ts's setUserToken() + save(): adds `expires_on` (from the
     * raw response's relative `expires_in`) and stamps tokenUpdateTime.
     * A null [sisuToken] leaves the key out entirely, as JSON.stringify
     * drops an undefined one.
     */
    fun saveTokens(rawUserToken: JsonObject, sisuToken: JsonObject?, nowMs: Long): StoredXboxTokens {
        val userToken = normalizeUserToken(rawUserToken, nowMs)
        val payload = JsonObject()
        payload.add("userToken", userToken)
        if (sisuToken != null) payload.add("sisuToken", sisuToken)
        payload.addProperty("tokenUpdateTime", nowMs)
        store.putString(XboxTokenKeys.TOKEN_STORE, payload.toString())
        return StoredXboxTokens(userToken, sisuToken, nowMs)
    }

    fun clearTokens() = store.remove(XboxTokenKeys.TOKEN_STORE)

    fun loadStreamingTokens(): CachedStreamingTokens {
        val json = parseJsonObjectOrNull(store.getString(XboxTokenKeys.STREAM_TOKEN))
        return CachedStreamingTokens(
            xHome = CachedStreamingToken.fromJson(objOrNull(json, "xHomeToken")),
            xCloud = CachedStreamingToken.fromJson(objOrNull(json, "xCloudToken")),
        )
    }

    fun saveStreamingTokens(tokens: CachedStreamingTokens) {
        val payload = JsonObject()
        tokens.xHome?.let { payload.add("xHomeToken", it.toJson()) }
        tokens.xCloud?.let { payload.add("xCloudToken", it.toJson()) }
        store.putString(XboxTokenKeys.STREAM_TOKEN, payload.toString())
    }

    /** streamTokenStore.ts's clearStreamToken() writes "{}", not a delete. */
    fun clearStreamingTokens() = store.putString(XboxTokenKeys.STREAM_TOKEN, "{}")

    fun loadWebToken(): XstsToken? =
        objOrNull(parseJsonObjectOrNull(store.getString(XboxTokenKeys.WEB_TOKEN)), "data")?.let { XstsToken(it) }

    fun saveWebToken(token: XstsToken) {
        store.putString(XboxTokenKeys.WEB_TOKEN, JsonObject().apply { add("data", token.data) }.toString())
    }

    /** webTokenStore.ts's clearWebToken() writes "{}" (and drops the profile cache, done by the caller). */
    fun clearWebToken() = store.putString(XboxTokenKeys.WEB_TOKEN, "{}")

    fun loadProfile(): CachedXboxProfile? {
        val json = parseJsonObjectOrNull(store.getString(XboxTokenKeys.PROFILE_CACHE)) ?: return null
        val profile = objOrNull(json, "profile") ?: return null
        val ts = longOrNull(json, "ts") ?: return null
        return CachedXboxProfile(
            XboxProfile(stringOrNull(profile, "gamertag"), stringOrNull(profile, "accountTier")),
            ts,
        )
    }

    fun saveProfile(profile: XboxProfile, nowMs: Long) {
        val inner = JsonObject()
        profile.gamertag?.let { inner.addProperty("gamertag", it) }
        profile.accountTier?.let { inner.addProperty("accountTier", it) }
        val payload = JsonObject()
        payload.add("profile", inner)
        payload.addProperty("ts", nowMs)
        store.putString(XboxTokenKeys.PROFILE_CACHE, payload.toString())
    }

    fun clearProfile() = store.remove(XboxTokenKeys.PROFILE_CACHE)

    /** signalingCloudRegions.ts's saveSignalingCloudRegions(): names and default flags only. */
    fun saveSignalingCloudRegions(regions: List<StreamRegion>) {
        val array = JsonArray()
        regions.forEach { region ->
            array.add(JsonObject().apply {
                addProperty("name", region.name)
                addProperty("isDefault", region.isDefault)
            })
        }
        store.putString(XboxTokenKeys.SIGNALING_CLOUD_REGIONS, array.toString())
    }

    private fun normalizeUserToken(raw: JsonObject, nowMs: Long): JsonObject {
        val expiresIn = longOrNull(raw, "expires_in") ?: 0L
        val expiresOn = Instant.ofEpochMilli(nowMs).plusSeconds(expiresIn).truncatedTo(ChronoUnit.MILLIS).toString()
        return raw.deepCopy().apply { addProperty("expires_on", expiresOn) }
    }
}
